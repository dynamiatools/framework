# Headless actions: one action, many front ends

**Status:** implemented for the CRUD actions `DeleteAction` and `SaveAction`; the rest of
the action catalog is the plan below. Writing guide: [DEVELOPMENT_PATTERNS.md](../backend/DEVELOPMENT_PATTERNS.md).

## The three layers

| Layer | What it is | Who uses it |
|---|---|---|
| **Headless actions (replay)** | A `LocalAction` written once against `UIMessages` / `CrudControllerAPI`, marked `HeadlessCapable` | Almost every action; ZK runs it as always, REST clients through the replay runtime |
| **`FlowRemoteAction`** | An explicit state machine (`start` / `resume`) | Actions that exist only for REST clients, need a step replay does not produce yet, or are not deterministic |
| **Flow protocol** | `ActionFlowStep`, signed `resumeToken`, `ActionFlows`, `runActionFlow` on the client | The two above produce it, every client consumes it; see [SERVER_DRIVEN_ACTION_FLOWS.md](SERVER_DRIVEN_ACTION_FLOWS.md) |

The protocol is the stable border: a new front end implements the steps once and never needs to know how an action was written.

## Problem it solves

A `LocalAction` such as `DeleteAction` talks to the user through UI-neutral ports. `UIMessages.showQuestion("Delete?", () -> delete())`
keeps *what happens after the answer* as a callback in the Java stack. ZK holds that stack between events; a REST server cannot.
So the actions that matter used to be written again as `RemoteAction`s (`DeleteFlowRemoteAction`, `SaveFlowRemoteAction`, and
their one-shot `*Direct` variants, all removed): two sources of truth per action and one more copy for every new front end.

Only 15 of the 53 local action classes of the framework import ZK; the other 72 % already use the ports.

## How: replay

The action runs from the start; its questions are answered, in order, with the answers the user already gave; the first
question without an answer stops the pass and goes to the client as an `ActionFlowStep`; the original request and the answers
travel in the signed, expiring resume token (`FlowTokenSigner`). With the answer, the action runs again from the start.

```
POST /entities/Review/action/delete {dataId}              -> PENDING  CONFIRM "Are you sure you want to delete Review Elena: 9/10?"  + token(request, [])
POST ... {resumeToken, data:true}   runs again, answers=[true] -> SUCCESS  DONE    "Review deleted successfully!"
```

No server state, no sticky sessions, nothing to serialize but plain data, the wire protocol of `FlowRemoteAction`.

Rules that make it safe:

1. **Every pass runs in a transaction (`ReplayTransactions`) that only the pass that ran to the end commits.** A pass that
   stopped at a question is rolled back. What is not a database write (mail, files) must wait for the last callback.
2. The action must be deterministic: same request and answers, same questions in the same order.
3. `HeadlessCapable` declares that the action only uses the ports. `headlessSupported()` lets a subclass opt out
   (`SaveAndEditAction` and `SaveAndNewAction` leave the form on a record: that is the client's job).
4. The token is signed and expires (`dynamia.actions.flow.secret`, `dynamia.actions.flow.token-ttl`), is bound to the action
   id and carries the original request, so a client cannot change what it confirmed.

## Pieces

| Module | Piece |
|---|---|
| `ui-shared` | `UIMessages.withDisplayer(...)`: a `ScopedValue` displayer per execution |
| `actions` | `ReplayInteractions` (answers from the token, records the pending question), `ReplayExecutor`, `ReplayTransactions`, `HeadlessCapable` |
| `crud` | `HeadlessCrudController`, `HeadlessCrudView`, `HeadlessCrudRemoteAction` (adapts a `CrudAction` to the REST endpoint; handles one record and bulk `ids`) |
| `app` | `SpringReplayTransactions`; `ApplicationMetadataLoader` publishes headless actions in the entity metadata and the controller builds a fresh adapter per request |

The entity class of an entity action comes from the URL (`EntityMetadata.getClassName()`), never from the client.
Restrictions (`ActionRestrictions`), state checks and `ActionFilter`s apply as for any `RemoteAction`.

## Actions of a page

The entity endpoints (`/apps/api/metadata/entities/{id}/action/{action}`) know the entity, not the screen. A client that
shows a `CrudPage` should use the page endpoints, which apply the rules of that page:

| Endpoint | Answer |
| --- | --- |
| `GET /apps/api/metadata/pages/actions?page={virtualPath}` | the executable actions of the page's entity that the current user may run on it (`ActionMetadata`) |
| `POST /apps/api/metadata/pages/actions/{action}?page={virtualPath}` | runs one; same `ActionExecutionRequest`/`ActionExecutionResponse` and flow protocol as the entity endpoint |

- The page, and so the entity, come from the URL; the body's `dataType` is ignored.
- Every record the request points to (`dataId`, `data.id`, `data.ids`, a list body; numeric ids only) is loaded in the scope of
  the page. Fields in `data` are written like a REST `PATCH` of the page: read-only and tenant fields are left alone, and
  references are checked with `RestNavigationAuthorizer`.
- `actions.<ActionId>.enabled: false` in the entity's `crud` descriptor turns an action off.
- A resume token is only valid on the page that issued it, and permission and scope are checked on every pass.
- The built-in writes also need the page's `RestNavigationAuthorizer`s to allow them, decided by the class of the action:
  `SaveAction` and its subclasses need `CREATE` without a record and `UPDATE` with one; `DeleteAction` and its
  subclasses need `DELETE`. A resumed flow is judged by the request it started with. The list shows save when either
  operation is allowed.
- Failures are real statuses with an `ErrorResult` body: 400 bad request, 403 page, action or token not allowed, 404
  page, action or record not found, 409 not applicable to the state, 422 `ValidationError`.

### The entity endpoint when authorizers exist

Without any `RestNavigationAuthorizer` the entity endpoint behaves as always. With one or more:

- The built-in writes (`SaveAction`, `DeleteAction` and their subclasses) are refused with the usual "not allowed" body
  (`statusCode` 403): without a page their rule cannot be evaluated. Use the page endpoints for them.
- Every record the request or its token points to must pass `isReferenceAllowed`, with a null page. A refused record is
  answered as one that does not exist.
- References written through `data` pass the same check, and `data` is written like a REST `PATCH`.

In `platform/packages`, this affects callers of `ActionsApi.executeEntity` (`sdk/src/metadata/actions.ts`) that run save
or delete: `dispatchCrudSave`/`dispatchCrudDelete` (`vue/src/actions/crudActionDispatch.ts`) and `runActionFlow` when they
have no page. They must send the CrudPage, so the action runs on the page endpoint.

### Restrictions

An `ActionRestriction` receives the action itself (for a headless one, the delegate, whose id is what permissions store).
There is no current page in the session of a REST client, so ask `RemoteActionContext`: `isRemote()` tells a remote call
from a screen, and `currentPage()` is the page of a page endpoint, or null on the entity and global endpoints. It is not
inherited by background jobs.

A restriction that returns `null` decides nothing; when none decides, the action is allowed, as `ActionLoader` does.

The entity metadata (`GET /apps/api/metadata/entities...`) is cached with every action and filtered for each request, as a
remote call without page.

## What is not done

- `HeadlessCrudController` copies the save/delete flow of `zk.crud.CrudController`. Next step: extract it into one class both use.
- Ports still missing for the other actions: navigation / refresh, dialogs with a form (`UIToolsProvider`), long operations.
  Files are done: `UIFiles` (`download`, `upload`) over the `FileTransfer` SPI; headless, an upload is an `UPLOAD` step answered with
  Base64 files (limit 1 MB) and downloads travel in `params.downloads` of the final response (limit 10 MB). Bigger files need a
  stream endpoint. See [dynamia-ui.md](../next/dynamia-ui.md) for the facade pattern.
  Until then `DIALOG`, `REDIRECT`, `CALL` and `CUSTOM` steps come from `FlowRemoteAction`.
- Deferring non-database side effects (`afterCommit`) is a rule, not an API yet.
- Actions that are pure UI (`FindAction`, `FiltersAction`, renderers): the server publishes nothing. They are `FRONTEND`; a front end writes its own client action in TypeScript (`registerClientAction`).
- A test that walks every `@InstallAction` and fails when an action is neither `HeadlessCapable` nor declared `FRONTEND`.
