/*
 * Copyright (C) 2023 Dynamia Soluciones IT S.A.S - NIT 900302344-1
 * Colombia / South America
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package tools.dynamia.actions.replay;

import tools.dynamia.actions.ActionFlowStep;
import tools.dynamia.actions.ActionFlowStepType;
import tools.dynamia.ui.MessageType;
import tools.dynamia.commons.ClassMessages;
import tools.dynamia.ui.UIFacades;
import tools.dynamia.ui.files.DownloadSource;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The state of one headless pass of an action: the answers the user already gave, how many were consumed, the first
 * question without an answer, and the messages shown on the way.
 * <p>
 * It is what every headless implementation of a UI facade shares. {@link ReplayInteractions} (messages and questions)
 * is one; the implementation of any other facade (forms, downloads, choices...) takes the session of the execution
 * with {@link #current()} and calls {@link #interact(ActionFlowStep, Consumer)} with the step the client must show.
 * That keeps the numbering of the interactions in one place, which is what makes replay line the answers up.
 */
public final class ReplaySession {

    private final List<Object> answers;
    private final List<ReplayInteractions.Notification> notifications = new ArrayList<>();
    private final List<DownloadSource> downloads = new ArrayList<>();
    private String clipboardText;
    private String pagePath;
    private java.util.Map<String, Object> pageParams = java.util.Map.of();
    private boolean refreshRequested;
    private boolean cancelled;
    private final java.util.Set<DownloadSource> inline = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private final List<String> consumedRefs = new ArrayList<>();
    private final List<String> consumedJobs = new ArrayList<>();
    private String redirectUrl;
    private boolean redirectInNewWindow;
    private int cursor;
    private String pendingFingerprint;
    private Throwable failure;

    /**
     * An answer of the user together with the fingerprint of the question it answered. On resume the answer is only used if
     * the action asks the same question now.
     *
     * @param fp    fingerprint of the question, see {@link #fingerprint(ActionFlowStep)}
     * @param value the answer
     */
    public record Answer(String fp, Object value) {
    }
    private ActionFlowStep pending;

    /**
     * @param answers the answers of the user so far, in the order of the interactions
     */
    public ReplaySession(List<Object> answers) {
        this.answers = answers;
    }

    /**
     * @return the session of the headless execution running on this thread, or {@code null} when the code is not
     * running under {@link ReplayExecutor} (for example in ZK)
     */
    public static ReplaySession current() {
        return UIFacades.current().port(ReplaySession.class).orElse(null);
    }

    /**
     * Runs {@code work} with {@code session} as the {@link #current()} one.
     */
    public static <T> T run(ReplaySession session, java.util.function.Supplier<T> work) {
        return UIFacades.with(ReplaySession.class, session, work);
    }

    /**
     * Registers the n-th interaction of the action. If the user already answered it, {@code onAnswer} runs right
     * here with the answer; otherwise {@code question} becomes {@link #pending()} and nothing else of this pass
     * reaches the user. Interactions after the pending one are ignored.
     * <p>
     * An answer stored as {@link Answer} is only applied when its fingerprint matches the question the action asks now;
     * if it does not (the action is not deterministic, or the data changed between passes) the answer and the ones after
     * it are dropped and the question is asked again with a warning. If {@code onAnswer} throws {@link ReplayRetry} the
     * answer is dropped too and the question is asked again with the reason.
     *
     * @param question what the client must show to get the answer
     * @param onAnswer what the action does with the answer
     * @return {@code true} when this call made {@code question} the pending one for the first time (a new question), so the
     * caller may start what the question depends on; {@code false} when it was answered, repeated after a retry, or ignored
     */
    public boolean interact(ActionFlowStep question, Consumer<Object> onAnswer) {
        if (pending != null) {
            return false; // the action already stopped at an earlier question
        }
        String fp = fingerprint(question);
        if (cursor < answers.size()) {
            int start = cursor;
            Object stored = answers.get(cursor++);
            Object value = stored;
            if (stored instanceof Answer answer) {
                if (!answer.fp().equals(fp)) {
                    dropFrom(start);
                    ask(question, fp, null, ClassMessages.get(ReplaySession.class).get("flow.stepChanged"), MessageType.WARNING, null);
                    return true;
                }
                value = answer.value();
            }
            try {
                onAnswer.accept(value);
            } catch (ReplayRetry retry) {
                dropFrom(start);
                ask(question, fp, value, retry.getMessage(), retry.getMessage() == null ? null : MessageType.ERROR, retry.getField());
                return false; // the same question again, not a new one
            }
            return false;
        }
        ask(question, fp, null, null, null, null);
        return true;
    }

    private void dropFrom(int index) {
        while (answers.size() > index) {
            answers.remove(answers.size() - 1);
        }
        cursor = index;
        pending = null;
    }

    private void ask(ActionFlowStep question, String fp, Object submitted, String notice, MessageType noticeType, String field) {
        if (submitted != null && (question.getType() == ActionFlowStepType.DIALOG)) {
            question.setData(submitted);
        }
        if (notice != null) {
            boolean messageIsTheQuestion = question.getType() == ActionFlowStepType.CONFIRM
                    || question.getType() == ActionFlowStepType.INPUT;
            question.setMessage(messageIsTheQuestion && question.getMessage() != null
                    ? notice + "\n\n" + question.getMessage() : notice);
            question.setMessageType(noticeType);
            if (field != null) {
                question.setFieldErrors(java.util.Map.of(field, notice));
            }
        }
        pending = question;
        pendingFingerprint = fp;
    }

    /**
     * Fingerprint of a question: what makes two questions the same one for the user. The answer of the user is only valid for
     * a question with the same type, view, title, text and options.
     *
     * @param step the question
     * @return a short hash
     */
    public static String fingerprint(ActionFlowStep step) {
        var canonical = new StringBuilder();
        canonical.append(step.getType()).append('|')
                .append(step.getViewDescriptor() != null ? step.getViewDescriptor() : step.getViewClass()).append('|')
                .append(step.getTitle()).append('|');
        if (step.getType() == ActionFlowStepType.CONFIRM || step.getType() == ActionFlowStepType.INPUT) {
            canonical.append(step.getMessage());
        }
        canonical.append('|');
        if (step.getData() instanceof java.util.Map<?, ?> data && data.get("options") instanceof List<?> options) {
            for (Object option : options) {
                canonical.append(option instanceof java.util.Map<?, ?> map ? map.get("key") : option).append(',');
            }
        }
        try {
            byte[] hash = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(canonical.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(hash, 0, 8);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** @return the fingerprint of {@link #pending()}, or null when the pass ran to the end */
    public String pendingFingerprint() {
        return pendingFingerprint;
    }

    /**
     * Records that something the action ran failed even though the action itself did not throw (for example the task of a
     * {@code UIProgress} whose error the action handled). The pass is then rolled back.
     *
     * @param error what failed
     */
    public void fail(Throwable error) {
        if (failure == null) {
            failure = error;
        }
    }

    /** @return whether something failed in this pass, see {@link #fail(Throwable)} */
    public boolean failed() {
        return failure != null;
    }

    /**
     * Records that the action consumed the result of a background job. When the flow ends the runtime forgets the job.
     *
     * @param jobId the job id
     */
    public void consumeJob(String jobId) {
        if (!consumedJobs.contains(jobId)) {
            consumedJobs.add(jobId);
        }
    }

    /** @return the jobs whose result was consumed in this pass */
    public List<String> consumedJobs() {
        return List.copyOf(consumedJobs);
    }

    /**
     * Records something the action told the user that is not a question. Ignored once the pass has stopped.
     */
    public void notify(String message, String title, MessageType type) {
        if (pending == null) {
            notifications.add(new ReplayInteractions.Notification(message, title, type));
        }
    }

    /**
     * Records a file for the user; the content is read only when the flow ends. Ignored once the pass has stopped at a question; like messages, only the downloads
     * of the pass that ran to the end reach the client.
     */
    public void download(DownloadSource source) {
        if (pending == null) {
            downloads.add(source);
        }
    }

    /**
     * Records a file the user must see instead of saving it. Like {@link #download(DownloadSource)} it is ignored once the
     * pass has stopped at a question, and it is only published by the pass that ran to the end.
     */
    public void preview(DownloadSource source) {
        if (pending == null) {
            downloads.add(source);
            inline.add(source);
        }
    }

    /**
     * Records a text for the user's clipboard. Ignored once the pass has stopped at a question; the last text wins.
     */
    public void copyToClipboard(String text) {
        if (pending == null) {
            clipboardText = text;
        }
    }

    /**
     * Records the page the user must go to when the action ends. Ignored once the pass has stopped at a question; the first
     * page wins.
     */
    public void openPage(String path, java.util.Map<String, Object> params) {
        if (pending == null && pagePath == null) {
            pagePath = path;
            pageParams = params == null ? java.util.Map.of() : java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(params));
        }
    }

    /** @return the virtual path of the page the action opened, or {@code null} */
    public String pagePath() {
        return pagePath;
    }

    /** @return the parameters of the page the action opened */
    public java.util.Map<String, Object> pageParams() {
        return pageParams;
    }

    /** Records that the user backed out: answered no to a question with nothing to do on no, or gave no input. */
    void cancel() {
        cancelled = true;
    }

    /** @return whether the user cancelled a question of this pass */
    public boolean cancelled() {
        return cancelled;
    }

    /** Records that the view must be reloaded when the action ends. Ignored once the pass has stopped at a question. */
    public void requestRefresh() {
        if (pending == null) {
            refreshRequested = true;
        }
    }

    /** @return {@code true} when the action asked to reload the view */
    public boolean refreshRequested() {
        return refreshRequested;
    }

    /** @return the text the action put in the clipboard, or {@code null} */
    public String clipboardText() {
        return clipboardText;
    }

    /** @return {@code true} when the action asked to show {@code source} instead of saving it */
    public boolean isPreview(DownloadSource source) {
        return inline.contains(source);
    }

    /**
     * Records that the action read an uploaded file from the {@code TransferStore}. When the flow ends successfully the
     * runtime deletes the references; if it is abandoned, the store expires them.
     *
     * @param ref the reference id
     */
    public void consume(String ref) {
        if (!consumedRefs.contains(ref)) {
            consumedRefs.add(ref);
        }
    }

    /** @return the references of the uploads read in this pass */
    public List<String> consumedRefs() {
        return List.copyOf(consumedRefs);
    }

    /**
     * Records where the user must go when the action ends. Ignored once the pass has stopped at a question; the first
     * redirect wins.
     */
    public void redirect(String url, boolean newWindow) {
        if (pending == null && redirectUrl == null) {
            redirectUrl = url;
            redirectInNewWindow = newWindow;
        }
    }

    /** @return the URL the user must go to when the action ended, or {@code null} */
    public String redirectUrl() {
        return redirectUrl;
    }

    public boolean redirectInNewWindow() {
        return redirectInNewWindow;
    }

    /** @return the files of this pass, in order; they are only meaningful when the pass completed */
    public List<DownloadSource> downloads() {
        return downloads;
    }

    /** @return the question waiting for an answer, or {@code null} when the action ran to the end */
    public ActionFlowStep pending() {
        return pending;
    }

    public boolean isPending() {
        return pending != null;
    }

    /** @return the messages of this pass, in order; they are only meaningful when the pass completed */
    public List<ReplayInteractions.Notification> notifications() {
        return notifications;
    }
}
