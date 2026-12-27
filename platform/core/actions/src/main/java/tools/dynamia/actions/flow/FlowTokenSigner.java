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
package tools.dynamia.actions.flow;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import tools.dynamia.commons.StringPojoParser;
import tools.dynamia.commons.StringUtils;
import tools.dynamia.commons.logger.LoggingService;

import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import tools.dynamia.ui.files.FlowPrincipal;
import java.util.Map;
import java.util.Objects;

/**
 * Signs and verifies {@code resumeToken}s: an opaque, HMAC-signed, self-contained continuation for a
 * {@link tools.dynamia.actions.FlowRemoteAction} flow (see
 * {@code docs/design/SERVER_DRIVEN_ACTION_FLOWS.md} §4).
 * <p>
 * The token is {@code base64url(json-payload) + "." + base64url(HMAC-SHA256 signature)}. Signing prevents
 * a client from forging or replaying a tampered token (e.g. jumping straight to a fabricated result, or
 * altering accumulated ids); it deliberately does not provide secrecy — the payload is visible to whoever
 * holds the token, by design (see the design doc for why this is an accepted trade-off, not a gap).
 * <p>
 * The signing key is read from {@code dynamia.actions.flow.secret} (falls back to a random per-JVM secret
 * with a warning, same defensive pattern as {@code JWTServiceImpl} in the security extension — this module
 * cannot depend on that extension, so it manages its own independent secret). The token TTL is read from
 * {@code dynamia.actions.flow.token-ttl} (an ISO-8601 duration, e.g. {@code PT10M}), defaulting to 10 minutes.
 *
 * @author Mario A. Serrano Leones
 */
@Component
public class FlowTokenSigner {

    private static final LoggingService LOGGER = LoggingService.get(FlowTokenSigner.class);
    public static final String SECRET_PROPERTY = "dynamia.actions.flow.secret";
    public static final String TTL_PROPERTY = "dynamia.actions.flow.token-ttl";
    public static final Duration DEFAULT_TTL = Duration.ofMinutes(10);
    /** When {@code true}, startup fails without a secret. It is also required with the {@code prod} profile. */
    public static final String REQUIRE_SECRET_PROPERTY = "dynamia.actions.flow.require-secret";
    /** Largest resume token accepted, in characters. */
    public static final String MAX_TOKEN_BYTES_PROPERTY = "dynamia.actions.flow.max-token-bytes";
    public static final int DEFAULT_MAX_TOKEN_BYTES = 16 * 1024;

    private static final String SCOPE_CLAIM = "scp";

    private final SecretKey secretKey;
    private final Duration ttl;
    private final int maxTokenBytes;

    public FlowTokenSigner(Environment environment) {
        String secret = environment != null ? environment.getProperty(SECRET_PROPERTY) : null;
        if (secret == null || secret.length() < 32) {
            if (secretRequired(environment)) {
                throw new IllegalStateException(SECRET_PROPERTY + " must be set (at least 32 characters) in production: "
                        + "with a per-JVM random secret, tokens break on restart and between nodes");
            }
            LOGGER.warn(SECRET_PROPERTY + " is not set or too short (min 32 chars). Using a temporal, " +
                    "per-JVM secret for action flow tokens — flows won't resume across a restart/rolling deploy.");
            secret = StringUtils.randomString() + StringUtils.randomString();
        }
        this.secretKey = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");

        String ttlProperty = environment != null ? environment.getProperty(TTL_PROPERTY) : null;
        this.ttl = ttlProperty != null ? Duration.parse(ttlProperty) : DEFAULT_TTL;

        String maxProperty = environment != null ? environment.getProperty(MAX_TOKEN_BYTES_PROPERTY) : null;
        this.maxTokenBytes = maxProperty != null ? Integer.parseInt(maxProperty.trim()) : DEFAULT_MAX_TOKEN_BYTES;
    }

    private static boolean secretRequired(Environment environment) {
        return environment != null && (Boolean.parseBoolean(environment.getProperty(REQUIRE_SECRET_PROPERTY, "false"))
                || environment.acceptsProfiles(org.springframework.core.env.Profiles.of("prod")));
    }

    /** Signs {@code payload}, producing an opaque token to hand to the client as {@code resumeToken}. */
    public String sign(FlowTokenPayload payload) {
        Map<String, Object> claims = payload.toMap();
        if (FlowScope.current() != null) {
            claims.put(SCOPE_CLAIM, FlowScope.current());
        }
        String json = StringPojoParser.convertMapToJson(claims);
        String encodedPayload = base64Encode(json.getBytes(StandardCharsets.UTF_8));
        String signature = hmac(encodedPayload);
        String token = encodedPayload + "." + signature;
        if (token.length() > maxTokenBytes) {
            throw new IllegalStateException("The state of this flow does not fit in a resume token (" + token.length()
                    + " bytes, limit " + maxTokenBytes + " set by " + MAX_TOKEN_BYTES_PROPERTY + "). Big values such as files "
                    + "must travel as references, not inside the flow.");
        }
        return token;
    }

    /**
     * Verifies {@code token}'s signature and expiry, and that it was issued for {@code expectedActionId}.
     *
     * @throws FlowTokenException if the token is malformed, tampered with, expired, or belongs to a
     *                            different action
     */
    public FlowTokenPayload verify(String token, String expectedActionId) {
        String[] parts = token != null ? token.split("\\.", 2) : new String[0];
        if (parts.length != 2) {
            throw new FlowTokenException("Malformed flow token");
        }

        String expectedSignature = hmac(parts[0]);
        if (!MessageDigest.isEqual(
                expectedSignature.getBytes(StandardCharsets.UTF_8),
                parts[1].getBytes(StandardCharsets.UTF_8))) {
            throw new FlowTokenException("Invalid flow token signature");
        }

        String json = new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8);
        Map<String, Object> map = StringPojoParser.parseJsonToMap(json);
        FlowTokenPayload payload = FlowTokenPayload.fromMap(map);

        if (payload.expiresAt() < Instant.now().toEpochMilli()) {
            throw new FlowTokenException("Flow token expired");
        }
        if (!Objects.equals(payload.actionId(), expectedActionId)) {
            throw new FlowTokenException("Flow token does not match action");
        }
        FlowPrincipal caller = FlowPrincipal.current();
        if (!Objects.equals(payload.subject(), caller.subject()) || !Objects.equals(payload.tenant(), caller.tenant())) {
            throw new FlowTokenException("Flow token belongs to another user");
        }
        if (!Objects.equals(map.get(SCOPE_CLAIM), FlowScope.current())) {
            throw new FlowTokenException("Flow token was issued elsewhere");
        }
        return payload;
    }

    /** TTL applied to every newly signed token. */
    public Duration ttl() {
        return ttl;
    }

    private String hmac(String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(secretKey);
            return base64Encode(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Unable to sign action flow token", e);
        }
    }

    private static String base64Encode(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
