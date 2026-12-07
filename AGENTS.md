# Repository instructions

Project: Infinite Prompts.

Read [design](docs/DESIGN.md), [architecture](docs/ARCHITECTURE.md), [model](docs/LOCAL_MODEL.md), [testing](docs/TESTING.md) and [status](docs/STATUS.md) before substantial changes.

## Invariants

- The app is ONLY a prompt overlay on a visible live image-provider browser. The user signs in there and explicitly acknowledges login; the guest must pass a read-only composer probe before exposing generation. Every normal send inserts and submits inside that same guest. No standalone generator, external tab, or extension dispatch route. Closing or changing providers locks the overlay and invalidates in-flight generation. Production: app/index.html, app/browser-workspace.mjs, app/app.mjs, scripts/browser.py.
- Generate premises rather than prescribing a visual manifestation; aesthetic quality requires empirical evaluation. Grammar rules live in app/grammar.mjs; model instructions and mechanical filtering live in app/model.mjs.
- Append the exact user-specified style suffix from app/grammar.mjs. Production assembly is in app/app.mjs.
- Grammar mode requires no model or hosted inference. Local inference is configured for same-origin assets only in app/model-worker.mjs.
- Structural novelty and preference remain separate: choose least-used eligible typed-bridge pairs first; absent embeddings are unknown. Graph ranking lives in creativity/commonMain and the PWA adapter in app/creativity.mjs.
- Download evidence is positive only after explicit attribution to an actual originating prompt; repeated saves do not multiply labels, explicit dislikes override, and absent downloads are unknown. Blind studies isolate history and retain failed slots. Implementation: app/download-evidence.mjs and app/evaluation-study.mjs.
- Explicit votes are reversible and independent of favorites; preference learning must retain unbiased exploration and the fixed style suffix. Implementation lives in app/feedback.mjs, app/grammar.mjs and app/model.mjs.
- Preserve existing browser data and installed app identity when changing branding. Historical persistence identifiers are not product names.
- Preserve the pinned upstream revision, file set, external weight digest, ordered chunk verification and ordinary Git storage in scripts/model.py. Never bypass the build's site-size guard.
- Never send a generated fallback automatically. Provider dispatch requires user action; the bridge does not automatically retry a dispatched click. Report actual provider acceptance only when verified.
- The Android shell (android/, docs/ANDROID.md) is the sanctioned Android form of the same overlay: its guest is the device WebView, native code runs the fixed composer adapters from extension/composer.mjs, and the only native surface the provider page can reach is a message-only listener (`__infiniteHost`, provider origins, main frame) that carries results back; it has no capabilities. Results from the page are self-reported and cannot be verified from outside the page, exactly as with the WASM guest. The explicit security review the next bullet requires is still outstanding for the Android shell. Do not widen that listener, expose the overlay bridge to the provider page, or add a send path that skips the probe.
- The desktop app (desktop/, docs/DESKTOP.md) is the sanctioned desktop form of the same overlay, replacing the retired extension: its guest is an embedded Chromium, `shared/` `ProviderSession` holds the probe-before-send rules, and the only surface the provider page can reach is one message-only query from provider origins, main frame. Same limits as Android: results are self-reported; do not widen the query, expose any bridge, or add a send path that skips the probe. The explicit security review is still outstanding.
- A blank or hollow first screen is forbidden (Az, 2026-12-07; 0.1.2 shipped one). On every client, launch must show the populated app: the live provider page loading, and the prompt panel on screen with its controls (locked, not hidden, until sign-in is confirmed). Android enforces this with LaunchTest (`:app:testDebugUnitTest`); keep it green and extend it with the UI. No release or prerelease of any client until the launch has been walked through against this rule, on a device where one exists.
- The legacy desktop extension is retired. Do not restore its dispatch or expand the guest trust boundary without an explicit decision and security review.
- Follow .github/WORKFLOW_POLICY.md and the central repository's current policy. New workflow implementations belong in HereLiesAz/workflows first. Do not bypass reviewed target-local admission.

## Work discipline

Open code before asserting its behavior. Search for existing behavior by symbol, caller and output before adding a function, class or file. Preserve documentation and rationale. Verify production callers before marking work complete. Test with independently established expectations, not copies of the implementation. Run GLEE cold for substantial changes before pushing; verify findings. Report any unavailable audit or test. End substantial changes with actual changed paths and remaining blockers. Keep scope to the requested feature.
