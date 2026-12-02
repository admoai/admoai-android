# Interactive experience contract pack

The one place where the Lead Generation interactive experience declares its limits, catalogs,
message shapes and error codes (decision D13, issue #7127). The Ad Manager editor and preview,
the hosted form, the form service, the decision engine and the three SDK suites all read these
files, so no layer invents its own rule. Feature documentation:
[`docs/features/lead-generation-ads/`](../../../docs/features/lead-generation-ads/README.md).

## The rule

**A limit lives only here.** Never write a length, count, range, font, color or pattern as a
literal in a consumer: read it from this pack. To change one, edit the JSON, run
`go test ./...` in `shared/interactiveexperience` and `bun run sync:lead-form-contract` in
`ui/platform`, and ship the consumers' changes in the same PR. The limits are proposals
(`"status": "proposed"`) until the owner confirms them (ruling R16).

## Files

| File | What it holds | Consumers |
| ---- | ------------- | --------- |
| `validation-manifest.json` | Text lengths (Unicode code points), question, field and option counts, answer rules (short text, email, phone and age, with the regular expressions every platform runs identically), URL rule, webhook URL rule (https, port 443 only, length: syntax only, never DNS or IP ranges, which the delivery worker judges), request-body and webhook-test capture limits, fonts, radius, colors and logo formats | Editor, preview, hosted form, form service, SDK suites |
| `standard-fields.json` | The seven standard contact keys (default label, input type, stable `column_id`), the gender choices in order, the allowed prefill keys | Editor, hosted form, form service, decision engine, SDKs |
| `bridge-messages.json` | Every app-to-runtime and runtime-to-app message, its payload fields and bounds, and `after`: the messages one of which must have been exchanged earlier in the same instance | Hosted form, SDKs |
| `error-codes.json` | Stable runtime API error codes with HTTP status, retryability and the generic message each returns; the reasons a field value is refused | Form service, hosted form, SDKs |
| `fixtures/bridge/` | One valid message per type, by direction; `context.json` is the identity the SDK minted for one controller: `instanceId` is the descriptor's `formInstanceId`; `channel` is random per controller and reaches the page only in the launch URL's fragment (`#instanceId=…&channel=…`); `invalid/` holds messages a receiver must refuse; `handshake-deadlines.json` names, for each handshake deadline of `bridge-messages.json`, what starts it, what ends it and the outcome when it passes (rule 8); `tolerated/` holds messages a receiver accepts while dropping entries (a prefill with an unknown key or an over-bound value), each paired with an `.outcome.json`; `back-before-visible.json` is valid shape, refused by order: sent when only `bridge_ready`, `initialize`, `prepared`, `activate`, `activated`, `prefill` and `prefill_applied` were exchanged | Hosted form, SDK suites |
| `fixtures/decision/` | Decision request bodies (extension with keys, with empty keys, omitted, malformed, with an unknown key) and the per-creative descriptor | Decision engine, SDK suites |
| `fixtures/runtime/` | The bootstrap, activation and submission-status requests (method, path, header shape, body); bootstrap and activation responses (`activation-response-consumed.json`: the activation of an instance already submitted, carrying its `receipt`), a submission request (scalar, single and multiple choice), its success response, and the `pending` and `accepted` receipt states (there is no deleted state, ruling R4; a revoked instance is the `revoked` error); `invalid/` holds submission requests the service refuses | Form service, hosted form |
| `fixtures/webhook/` | Webhook payload goldens: a standard form, a Journey form, a multiple-choice answer, a test send (`is_test: true`); `invalid/` holds payloads that break ruling R19 | Delivery worker, editor's test send |

Runtime responses use the established API envelope (`success`, `data`, `errors`, `warnings`); an
error entry carries `code`, `message` and, for `invalid_field_value` only, `details.fieldId` and
`details.reason`. No message ever repeats a submitted value.

In a served form, `review.privacyPolicy.consentText` (the sentence before the Privacy Policy
link) is optional. The form service omits it when the stored form has none, which is every form
saved before it existed, and the renderer then shows the built-in sentence of the form's locale,
so no consumer may require it. Only the editor requires it, for a form to be complete (readiness
reason `privacy_consent_text_missing`). The bootstrap and activation goldens show a complete form.

A served form's `introductoryText` and `review.supportingText` are optional (owner ruling F23 for
the supporting text): the form service omits each when it is blank, and the renderer then draws
nothing in its place, no empty paragraph and no gap; only the Ad Manager preview names a blank
one in italics. No consumer may require either key. `bootstrap-response-without-optional-texts.json`
is a bootstrap response whose form has neither.

An activation response's `data.receipt` is optional and present only when the form instance is
already consumed: a lead was accepted for it, so the viewer who re-opens the form sees its
Confirmation screen instead of an empty form. Its shape is exactly the submit route's receipt
(the `data` of `submission-success-response.json`: `state` `accepted`, `leadId`, `submittedAt`),
never a pending one. It does not replace the `submission` credential (`{token, expiresAt}`),
which stays required: a repeat activation returns the same credentials, and `receipt` is the
only difference (`activation-response-consumed.json` against `activation-response.json`).

All ids, values and hosts are synthetic: ids follow the `<prefix>_<ULID>` convention and hosts sit
under the reserved `example.invalid` domain.

## Handshake and transport

The bridge is the same on Android, iOS and Flutter; only the native plumbing differs.

1. **Identity before the first message.** The SDK mints a random `channel` per controller
   (pattern from `bridge-messages.json`, 32 URL-safe characters) and loads
   `<launchUrl>#instanceId=<formInstanceId>&channel=<channel>`. A fragment is never sent to a
   server and carries no credential: the preparation token travels only inside `initialize`.
   The shell reads both values from `location.hash` once at start-up and puts them in the
   envelope of every message it sends.
2. **One injected object.** The page talks to the app only through a global object named
   `AdmoaiBridge`:
   - page → app: `AdmoaiBridge.postMessage(text)`, where `text` is one JSON envelope as a string;
   - app → page: a `message` event on the same object
     (`AdmoaiBridge.addEventListener("message", e => …)`), where `e.data` is one JSON envelope as a
     string.
   The app accepts it only from the main frame of the launch URL's origin. Android injects it with
   `WebViewCompat.addWebMessageListener("AdmoaiBridge", {launch origin})`, which also reaches
   same-origin iframes, so the listener drops every message whose `isMainFrame` is false before
   it reads the handshake or keeps the `JavaScriptReplyProxy`, and replies through that proxy;
   the origin rule stays a separate check. iOS registers a `WKScriptMessageHandler` named `AdmoaiBridge`
   (main frame and origin checked on every message) and defines the event target with a
   main-frame-only user script, delivering each reply with `callAsyncJavaScript` and the JSON as an
   argument, never interpolated into source.
3. **Order.** The page sends nothing before it has read its identity. The app sends nothing before
   a valid `bridge_ready`. Each side validates every message against `bridge-messages.json`
   (size, envelope, instance, channel, type, payload, `after`) and drops one that fails, without
   echoing it.
4. **Bridge version.** `bridge_ready.bridgeVersion` names the protocol the page speaks. An SDK
   that does not know that version sends no `initialize`: the creative's form is unavailable on
   that app version and the app keeps its normal behaviour. The controller ends in
   `bridge_error`, which is not retryable, and so does a `bridge_ready` the SDK refuses for any
   other reason (envelope, payload); no handshake deadline runs after it.
5. **Reload.** A second `bridge_ready` in one instance means the page reloaded. Before
   `activated`, the SDK answers it with `initialize` again. After `activated`, the SDK fails the
   controller without retry. Answers typed in memory are gone, and reloading is never a retry
   strategy. The one exception is the reload the SDK itself starts to retry a passed handshake
   deadline (rule 8): every deadline ends before `became_visible`, so no answer can be lost, and
   that reload starts the handshake over from `bridge_ready`.
6. **Dispose.** `dispose` is the last message of an instance. The page drops answers from
   memory, cancels its requests and sends nothing more. The SDK ignores anything that still
   arrives.
7. **Back.** On a platform with a system back button, the SDK sends `back` when the viewer presses
   it while the form is visible. The page does exactly what its own Back arrow does: it returns
   to the previous stage with every answer kept (Review returns to Contact information). On the
   first stage (inline and full-screen) and on Confirmation it sends `request_close` instead. The
   review's separate "Not now" button is not Back and is never triggered by `back`. While a
   submission is in progress the page ignores `back`. The app never closes the form on back by
   itself; it hands the press to the SDK, which consumes it while the form is visible.
8. **Handshake deadlines.** The SDK never waits for the page without a bound. Each step where it
   waits has a deadline in `bridge-messages.json`, each larger than the page's own bound for that
   step; `fixtures/bridge/handshake-deadlines.json` names what starts and what ends each one:

   | Deadline | Starts when the SDK | Ends when the page sends | Page's own bound |
   | -------- | ------------------- | ------------------------ | ---------------- |
   | `bridgeReadyTimeoutMs` (20000) | starts loading the launch URL | `bridge_ready` | none (page load) |
   | `preparedTimeoutMs` (30000) | sends `initialize` or `retry_prepare` | `prepared` or `prepare_failed` | 22 s: a 10 s request, a 429 wait of at most 2 s, a second 10 s request |
   | `activatedTimeoutMs` (30000) | sends `activate` | `activated` or `prepare_failed` | 22 s, as above |
   | `prefillAppliedTimeoutMs` (5000) | sends `prefill` | `prefill_applied` | none: the page answers at once |

   When one passes, the SDK fails the controller with `handshakeTimeoutErrorCode`
   (`temporary_failure`, retryable in `error-codes.json`). The app's retry reloads the launch URL
   in the same view with the same identity, and the viewer's pending open survives it: after
   `prepared` the SDK sends `activate` again, and the activation returns the same instance. The
   15-minute preparation deadline still applies.
9. **Who retries a load failure.** The app. After `prepare_failed` with `retryable: true`, the
   page shows its failure screen with Close only (`request_close`), never a "Try again" of its
   own, and waits for `retry_prepare` (a failed preparation) or `activate` (a failed activation).
   The page has no message that asks the app for a retry, and a page that retried by itself
   would answer `prepared` or `activated` to an SDK that already failed the controller.

### Rules no `after` list can express

- `request_external_url` with `purpose: website_cta` is valid only after `submitted` in the same
  instance session, and so is `event {website_cta_click}`. A form re-opened on its Confirmation
  from an activation `receipt` sends no `submitted`, so it draws its Confirmation with no Website
  button and sends neither (owner ruling, 2026-12-01). `privacy_policy` is valid any time after
  `became_visible`. Both are HTTPS. The app opens them
  outside the form, without the instance token, answers or form values.
- `prefill.values` is judged entry by entry, never as a whole. An entry whose key is not one of
  the allowed prefill keys, or whose value is longer than its bound, is dropped; the other entries
  are applied, and the page always answers `prefill_applied` after a structurally valid `prefill`.
  An SDK newer than the page must never freeze a form: a key it learned before the page did, or
  a value it did not bound, costs that one entry and nothing else. The tolerance stops at the
  entry. The envelope (type, instance, channel), an unknown top-level or payload property, a value
  that is not a string, a repeated key, a malformed structure and a message over `maxMessageBytes`
  still refuse the whole message. A dropped key or value is never echoed in an error or a log
  line: a reason names the rule only (`unknown_field`, `too_long`), and a key only when it is
  an allowed one. The SDK sends only keys of the last `activated.requestedAttributeKeys`.
  `gender` is one of `standard-fields.json` `genderOptions[].value`. Prefill fills only empty,
  untouched fields, once. `EvaluatePrefill` (Go) and `evaluatePrefill` (TypeScript) return the
  applied entries and the dropped ones with their reason, both in document order (an
  integer-like unknown key such as `"7"` keeps its place), on the payload of a message the
  whole-message check already accepted (the envelope and `maxMessageBytes` are judged there). A
  value's length is in code points, and a lone surrogate is applied as U+FFFD on both
  platforms; `fixtures/bridge/tolerated/` holds
  messages that are accepted as a whole, each with an `.outcome.json` naming what is applied and
  what is dropped.
- `event.name` must be one of the names in `activated.events`. The SDK fires the URL activation
  gave for that name, at most once per instance. It never fires a URL that a later message
  carries.
- `became_visible` / `became_hidden` may repeat. Only the first visibility of an instance can
  produce `form_open`.
- `submitting` is followed by `submitted` or `submit_failed`. While submitting, the app should
  not close the form on its own. Each `submitted` or `submit_failed` answers one unanswered
  `submitting`, so a retry starts with a new `submitting` (`ValidateBridgeSequence` checks this).
- `submit_failed.errorCode` is the code the submissions request answered: every error route 3
  can answer (see "Requests") is in its enum, so every submission the page announced can end.
- `back` carries no payload: the app never names a stage, and the page owns navigation. The page
  answers it with the previous stage (answers kept; Review → Contact information), or with
  `request_close` on the first stage and on Confirmation, never with nothing, except while
  submitting, when it is ignored.
- The SDK consumes the system back press only while the form is visible (`became_visible` sent
  and not followed by `became_hidden`); otherwise the press belongs to the app.

## Message order of one instance

Happy path first, then the branches:

1. runtime → app `bridge_ready` {runtimeVersion, bridgeVersion}
2. app → runtime `initialize` {preparationToken, presentation}
3. runtime → app `prepared` {preparedVersionId} (or `prepare_failed` → app `retry_prepare` → back to 3)
4. app → runtime `activate` (on the viewer's tap, after the app fired the creative click)
5. runtime → app `activated` {formVersionId, requestedAttributeKeys, events} (or `prepare_failed`; a retryable failure → app `activate` again; the same pinned version comes back)
6. app → runtime `prefill` {values} (only requested keys; may be empty)
7. runtime → app `prefill_applied`
8. app → runtime `became_visible` (actual visibility) → runtime → app `event` {form_open}
9. any time after 8: `became_hidden` / `became_visible`, `event` {form_start}, `request_external_url` {privacy_policy}, `request_close`
   - `back` (app → runtime) → the page shows the previous stage (answers kept), or sends `request_close` on the first stage and on Confirmation. While submitting (step 10) it is ignored.
10. runtime → app `submitting` → `submitted` {leadId, submittedAt} or `submit_failed` {errorCode, retryable} (form keeps answers; a retry goes back to 10)
11. after `submitted`: `request_external_url` {website_cta}, `event` {website_cta_click}, `request_close`
12. app → runtime `dispose` (last message; also from any earlier step)

Any time after 1: `fatal_error` {errorCode} ends the instance on the app side; `request_close` asks the app to close.

Two bounds live in `bridge-messages.json` next to `maxMessageBytes`. `maxHiddenPreparedForms` (2) is the number of prepared forms an app process keeps hidden at once: a third prepare waits until a hidden one is opened or disposed, and opening a waiting controller prepares it then. `prefillLookupTimeoutMs` (1500) bounds the app's local lookup of prefill values: when it expires the SDK sends `prefill` with the values it has, and fields without a value stay empty. The SDK validates a prefill value only by its length bound and the gender options; the page is the one format validator, using `validation-manifest.json`, and leaves an invalid value empty. The handshake deadlines sit next to them (rule 8 of "Handshake and transport").

## Requests

All four routes live on the tenant's API host and are served by the decision engine. Credentials
travel only in `Authorization: Bearer <token>`; nothing is ever put in a URL, and no route reads a
cookie. Requests use `credentials: "omit"`, `cache: "no-store"` and, on POST,
`Content-Type: application/json`. Errors use the established envelope with the codes of
`error-codes.json`. The engine sets no CORS headers on any route: the hosted page is same-origin
(served at `/v1/interactive-experiences/form`), native SDK calls are not subject to CORS, and a
cross-origin browser call fails.

Answers common to every route: `404 form_not_available` (gate off, key missing, route not mounted
yet), `429 rate_limited` with `Retry-After: 1` (the per-pod concurrency cap), `503
temporary_failure` (timeout or panic) and `401 unauthorized` (the credential is invalid;
existence is never revealed).

| # | Request | Credential | Body | Success | Other answers |
| - | ------- | ---------- | ---- | ------- | ------------- |
| 1 | `GET /v1/interactive-experiences/bootstrap` | preparation token | none | 200, `bootstrap-response.json` envelope | common; `410 expired` (preparation credential older than 15 minutes); `404 form_not_available` (form not ready; owner not live: paused, inactive, archived or deleted; owner mismatch) |
| 2 | `POST /v1/interactive-experiences/activate` | preparation token | `{}` (ignored) | 200, `activation-response.json`; a retry returns the same instance, the same pinned version, the same deadlines and byte-identical credentials; when the instance is already consumed (a lead was accepted) it also carries the original `receipt` (`activation-response-consumed.json`) | common; `410 expired` (preparation credential older than 15 minutes); `404 form_not_available` (form not ready; owner not live: paused, inactive, archived or deleted; owner mismatch; a serve event base the engine cannot open); `410 revoked` (instance revoked or deleted) |
| 3 | `POST /v1/interactive-experiences/submissions` | submission token | exactly `submission-request.json` (`formInstanceId`, `answers`) | 200, `submission-success-response.json`; the same answers again return the original receipt | `400 invalid_request` (unknown key, trailing data, repeated `fieldId`); `400 invalid_field_value` (`errors[].details {fieldId, reason}`, never the value); `401 unauthorized` (also when `formInstanceId` is not the credential's instance); `409 conflicting_accepted_payload` (different answers after a lead was accepted); `410 expired` (at or after the submission deadline, 60 min); `410 revoked` |
| 4 | `GET /v1/interactive-experiences/submission-status` | recovery token | none | 200, `submission-status-accepted.json` or `submission-status-pending.json` | `410 revoked`; `410 expired` (at or after the recovery deadline, 24 h; also a pending session at or after its submission deadline); `401 unauthorized` (an unknown session included) |

`pending` means no lead is stored. Acceptance is one synchronous transaction: nothing is ever "in
progress".

### When a submission's response is lost

A network error, a timeout, a `429` or a `503` leaves the page not knowing whether the lead was
stored. It does this, in order:

1. `GET submission-status`.
2. `accepted`: show the confirmation screen with the original receipt (no second lead).
3. `pending`: re-POST the same body (an identical retry is safe and returns the receipt).
4. A `409` on the re-POST: `GET submission-status`; it is `accepted`, so show the original receipt.
5. `expired`: show the expired screen. `revoked`: show the not-available screen.

There is no "ask again shortly" state.

The request fixtures in `fixtures/runtime/` describe each request (method, path, the
`Authorization` header with a placeholder token, and the body or its absence); the three
`invalid/submission-request-*` fixtures (unknown key, repeated `fieldId`, data after the object;
the last is `.txt` because it is not one JSON document) are what the form service refuses with
`invalid_request`. This package has no whole-request validator: its tests only document those
refusals, and the answer rules stay in `NormalizeAnswer`.

## Readers

- **Go:** `github.com/admoai/adhub/shared/interactiveexperience/contract` embeds every file
  (`Fixtures` exposes `fixtures/` to consumers' tests). Its tests accept every fixture, refuse
  every fixture under an `invalid/` folder and require canonical JSON (two-space indent, key
  order kept, trailing newline).
  `EvaluatePrefill(payload)` judges a `prefill` payload entry by entry (applied entries, dropped entries with a reason, `Reply`).
  `NormalizePrefillKeys(declared)` keeps the allowed prefill keys, each once, in catalog order (never nil).
- **TypeScript:** `ui/platform/lib/lead-forms/contract.ts`, over a generated copy
  (`contract.data.ts`, `bun run sync:lead-form-contract`) that `contract.test.ts` holds to these
  files.
- **SDK suites:** read the JSON directly from this folder.

## Notes on five rules

- **`activated.events`** is required: a list of `{name, url}` with the tracking URL of each form
  event the SDK reports for this form instance (`form_open`, `form_start`, `website_cta_click`;
  each at most once; `url` is an https URL). When the form later sends an `event` message, which
  stays name-only, the SDK fires the URL listed for that name, once per form instance, through
  its own tracking transport. It never fires a URL the page sends later. `form_submit` is never
  listed: the form service reports it itself.

- **`initialize.presentation`** is required and is exactly `"inline"` or `"full_screen"`. The SDK
  sends how the app shows the form; the form shows its own close button only on `full_screen`,
  and on `inline` closing is left to the publisher's own card.
- **`webhookUrl`** declares syntax only: scheme `https`, port 443 (a URL with no explicit port
  counts as 443; any other port is refused with "Use the standard HTTPS port (443)"), a host, and
  at most 2048 characters (code points). No space or control character is allowed anywhere, and
  the scheme must be followed by `//` and a host, so an address a browser would silently repair
  (`https:host`, `https:///host`, a trailing newline, a backslash in the host, a `%` not followed
  by two hex digits outside the query, a port above 65535) is refused on every platform. It never
  resolves DNS or judges IP ranges: that belongs to the delivery worker, not to this pack.
  `ValidateWebhookURL` (Go) and `isValidWebhookUrl` (TypeScript) apply it.
- **Strict reading.** Every receiver refuses a JSON value of `null` where the catalog names a
  type, and a bridge message or webhook payload in which an object repeats a key: parsers
  disagree on which copy of a repeated key wins. Property names match exactly, never
  case-insensitively, and the decision request's `interactiveExperience` is one object with
  nothing after it. A refusal names a property only when the pack defines it (an envelope or
  payload property, an allowed prefill key, a webhook key); a name the sender chose (an unknown
  property, an unknown prefill key) is never repeated in an error. Two keys that differ only in
  lone surrogates are one key, because Go decodes every lone surrogate to U+FFFD.
- **Outside whitespace** of an answer is every Unicode White_Space character plus U+FEFF (byte
  order mark). Each platform trims exactly this set (`TrimAnswer` in Go, `trimAnswer` in
  TypeScript), because the built-in trims disagree on U+0085 and U+FEFF.
