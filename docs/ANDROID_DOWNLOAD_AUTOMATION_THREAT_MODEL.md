# Android native-site download automation threat model

Status: design review for the Android-only batch downloader. The automation protocol is separate from the existing composer result channel and must remain disabled unless all checks below are enforced.

## Assets and security objectives

- Provider authentication cookies, signed-in browser session, and user-entered prompt/form contents.
- User-selected download files and SAF destination grants.
- Composer authorization and the existing one-request-at-a-time dispatch boundary.
- Integrity of the user-selected image and the site's visible download action.
- The automation capture and batch state, which must remain ephemeral and provider-session scoped.

Objectives: observe only deliberate user interactions needed to infer the native download flow; execute only the inferred, bounded site-native workflow for user-selected images; never expose credentials or form values; never treat a DOM click acknowledgement as a completed download; never widen the composer bridge.

## Trust boundaries

1. **Provider page (untrusted).** It controls its DOM, labels, layout, event handlers, navigation and all values it renders. It may be compromised or intentionally deceptive.
2. **Built-in WebExtension isolated world.** automation.js is packaged with the app and injected only on the fixed HTTPS provider allowlist. The page cannot directly access its native-messaging port. nativeMessagingFromContent is required because the isolated content script initiates the port.
3. **Native automation delegate.** The host accepts messages only from the currently attached automation port, current GeckoSession, top-level frame, active selected provider origin, and current capture/run ID. It validates every field and command.
4. **Native download delegate and storage.** GeckoView's external-response callback supplies the actual downloaded stream. ImageSaver validates and writes it using the existing Downloads path or a user-granted SAF tree URI.
5. **Composer channel.** infiniteHost remains separate and unchanged. Automation must not send composer messages, modify prompt fields, or access dispatch authorization.

## Allowed data

Ephemeral semantic target descriptor only:
- HTML tag and normalized role from a fixed allowlist.
- Bounded accessible name, image alt and stable data-testid values, after length/control-character checks.
- A short bounded semantic ancestry chain containing only the same fields.
- Coarse page-state booleans (ready, dialog present, history available, whether the page presents one large image, and whether a menu/expanded control is present).
- Monotonic sequence number and random capture/run ID.

A normalized orb-drop point may be sent only as a one-shot hit-test input. It must not be included in observations, logs, persisted workflow state, or replay commands.

Never collect or transmit: raw page text or HTML, CSS/XPath selectors, href/src/resource URLs, image pixels, cookies, credentials, typed values, input values, contenteditable contents, arbitrary form state, request headers, or arbitrary script.

## Capture controls

- Start only after explicit user selection of the Orb learn action while the provider session is authorized.
- Observe only trusted user click events (event.isTrusted) on eligible semantic controls; ignore input, textarea, select and contenteditable descendants.
- Cap observations at 80 per sample and capture duration at five minutes.
- Capture two distinct successful user-performed native image downloads; require return to the image listing after each.
- Keep observations and inferred workflow in memory only.
- Discard on cancellation, app background, timeout, provider change, navigation outside the selected provider, session replacement, port disconnect timeout, or malformed/oversized sequence.

## Replay controls

- Commands are a closed enum: inspect a one-shot orb point, start/stop capture, start/stop replay, activate a learned gallery/navigation control, activate a learned menu control, activate a selected image, activate the inferred download control, activate the inferred return control, and wait for one of the captured coarse page states. No command accepts script, CSS, URL, free-form selector, or page-provided action name.
- Each target must be re-resolved against the live DOM and match the entire semantic descriptor/ancestry uniquely. Zero or multiple matches fail closed.
- Image activation accepts only a selected image target. Navigation and menu activation accept only controls whose bounded semantic labels match the fixed safe vocabulary. Download activation accepts only the unique control tied to the native download event. Return activation accepts only the user-activated interactive control whose resulting coarse state confirmed a return to the image listing, or a control explicitly labeled back/close/return. Browser history return is a separate native operation.
- Require a third-image calibration run before multi-image batch is offered.
- Cap each batch at 50 semantic image targets; selection cannot exceed the cap and each item remains sequential.
- A command acknowledgement means only that a unique DOM node was found and activation was attempted. It is never success evidence.
- Advance only after the native Gecko download callback saves a non-empty image and the expected return/listing state is verified. Never fetch the image URL directly or silently substitute another download mechanism.
- Execute one image at a time. On timeout, mismatch, ambiguous target, unexpected navigation or missing native download, pause with retry/skip/cancel. Never advance automatically after uncertainty.

## Threats and mitigations

| Threat | Required mitigation |
| --- | --- |
| Page spoofs labels or IDs | Treat every descriptor as untrusted; strict field allowlists, bounded lengths, current-origin binding, unique live re-resolution, user-visible calibration. |
| Page tries to invoke native actions | The page cannot access the isolated native port; no page-to-native command listener or bridge is added. |
| Stale port or cross-session replay | Bind port to GeckoSession identity, selected provider, exact HTTPS origin, top-level sender, epoch, capture/run ID; invalidate on every navigation/session change. |
| Replay clicks an unintended control | Typed operation, role-specific target checks, full descriptor/ancestry match, uniqueness requirement, expected state checks and stop-on-mismatch. |
| User's typed content is captured | Ignore editable descendants; never read element values, textContent, innerText or form state. |
| Coordinates become a brittle macro | Orb point is a one-shot hit test only; persist/replay semantic descriptors, never coordinates. |
| Malformed message or resource exhaustion | JSON object and exact command schema validation, sequence monotonicity, 80-observation cap, five-minute timeout, bounded pending callbacks. |
| Synthetic activation is blocked or has no effect | Do not retry or claim success; wait for native non-empty image download event and expected page state. |
| Unrelated image download satisfies a pending step | Only one native download step may be pending; correlate within a short bounded activation window and verify the page's expected post-download state. If reliable correlation cannot be established for a provider, disable batch for that provider. |
| Backgrounding or navigation leaves capture active | Cancel and discard on lifecycle/background, provider change, non-provider navigation, session destruction, timeout and failed reconnect. |
| Batch repeats unexpectedly | Sequential state machine, per-image completion gate, explicit cancel, no parallel activations, no automatic retry. |

## Residual risks and release gate

- A provider can deliberately make its UI misleading; the user must choose targets by dropping the Orb and inspect the visible page.
- Some sites require a trusted physical gesture for downloads. Synthetic DOM activation may fail; the feature must report unsupported rather than bypass browser security.
- A native external-response callback may not identify which page control initiated a download. If the host cannot reliably correlate the saved image with the current activation step, batch replay must remain disabled for that provider.
- DOM structures and labels change. Unique resolution and the third-image calibration reduce but do not eliminate this risk.
- SAF permissions can be revoked independently by Android; handle a revoked tree grant as a per-item failure and never fall back to a different folder silently.

Release gate: threat model reviewed; protocol and host tests pass; Android unit tests and debug/release packaging pass on JDK 21; no composer bridge changes; device test on each supported engine. A provider-specific batch workflow is enabled only after successful calibration.
