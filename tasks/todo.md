# Android UI rebuild: convey, conveyance, ideaz

> The original 2026-12-08 sections below record the baseline and the earlier port. Current follow-up status is at the end of this file.

Az's instruction (previous session, not followed): build the UI with **convey** and **conveyance**, and lift it from **ideaz**.

## Historical baseline (2026-12-08): what shipped instead

- No convey, no conveyance. `android/app/build.gradle.kts` has neither dependency; `android/settings.gradle.kts` resolves only google() and mavenCentral().
- `PromptScreen.kt` and `FloatingOverlay.kt` are stock Material 3: `Button`, `OutlinedButton`, `TextButton`, `OutlinedTextField`, `DropdownMenu`, all with text labels ("Hide", "More", "Less", "Retry", "Generate & send").
- Locked controls use `enabled = false`. Convey has no disabled controls: a blocked action escorts the person to what's blocking it.
- One 262-line scroll holds the composer, mechanism, model, favorites, downloads and the study form.
- Palette is a private Ink/Paper pair, not ideaz's.
- Only the outline of ideaz was copied (a draggable card that hides to an orb). The orb itself, its Hero/Primary/Secondary hierarchy, icon-only actions, "only what is pertinent now" and fade were not.

## What ideaz does (the pattern to lift)

- `convey` 0.6.0 and `conveyance-core` 4a02b42 from JitPack (`gradle/libs.versions.toml`).
- Actions are declared once as conveyance `Act`s; `ConveyAdapter.kt` maps `ActState` to `ConveyOfferPhase`; convey renders (`ConveyOffer`, `ConveySystem`, `LocalConveyGrammar`).
- `Orb.kt` / `OrbActions.kt` / `OrbPlacement.kt`: draggable orb, panel of pertinent actions only, one Heroic (amber fill), Primary white outline, Secondary grey outline, icon-only with descriptions, prompt input grows out of the orb, fade on touch beneath.
- `ui/theme`: Black, DarkGrey, MediumGrey, LightGrey, White; amber Hero.

## Plan

Az (2026-12-08): nothing currently in the Android UI may survive into the next release. `FloatingOverlay.kt`, the `PromptScreen.kt` composables and `InfinitePromptsTheme` are deleted and rewritten from the ideaz, convey and conveyance sources, not adapted. Logic (`PromptController`, `Workspace`, `ProviderHost`, models) is not UI and stays.

- [x] 1. Wire dependencies: JitPack repository (content-filtered to `com.github.HereLiesAz`) in `android/settings.gradle.kts`; `convey:0.6.0` and `conveyance-core:4a02b42` in `android/app/build.gradle.kts`.
- [x] 2. Theme: replace Ink/Paper with the ideaz palette; `ConveySystem` at the root in `MainActivity`/`PromptScreen`.
- [x] 3. Acts: Open provider, Confirm sign-in, Generate & send, and Send current prompt are declared as Conveyance Acts. Confirm and dispatch use the `provider.page` Gate and the Convey escort registry; dispatch still calls the existing `PromptController.send` path. `ConveyOfferPhase` is not used for orb buttons: `OrbShell` owns its own icon/action lifecycle.
- [x] 4. Orb: delete `FloatingOverlay.kt`; port the ideaz orb (`Orb.kt`, `OrbActions.kt`, `OrbPlacement.kt`) and the pertinent-actions table below.
- [x] 5. Move favorites, downloads, mechanism, model and study out of the one scroll into places reached from the orb.
- [ ] 6. Tests: `LaunchTest` already covers the live WebView/orb and no-send-before-probe contract. Added tests for Act gate blocking, core-to-Convey gate identity, and stable custom-icon identity. Still needed: a UI-level escort test on the Android provider host.
- [x] 7. Docs: `docs/ANDROID.md` layout and file table, `docs/STATUS.md`, `tasks/lessons.md`.
- [ ] 8. Verify: this container has no Android SDK, so compile and tests run only in CI. Draft PR, read CI, report what ran. Not seen on a device until Az sees it.

Pertinent actions (proposal):

| Context | Actions (Hero first) |
| --- | --- |
| Provider not open | Open provider (hero) |
| Page blank | Retry (hero) |
| Signed out | I have signed in (hero), Provider, Close |
| Ready | Generate & send (hero), Send current, Places |
| Sending | the hero yields in place (convey Progress), nothing else spawns |
| Places | Mechanism, Model, Favorites, Downloads, Study, Provider |

## Open

- Scope: Android only assumed (Az named no other client); desktop and PWA untouched unless Az says otherwise.

## Review (2026-12-08)

Steps 1, 2, 4-7 written; 3 (conveyance Acts, Gate/escort) is NOT done: the lock is the action table, not an escort. Step 8: nothing compiled or run here (no Android SDK; Maven Central 429 earlier). CI is the first build. Not seen on a device.

## Audit remediation (2026-12-25)

130 findings across this repository and HereLiesAz/otherwise. Fixes land on `claude/magical-brahmagupta-rra0el` in both.

- [x] Web client and extension composer (with tests)
- [x] Android, shared, desktop (with tests)
- [x] creativity/, build scripts, model pipeline
- [x] Documentation and STATUS
- [ ] otherwise: engines (Python, JS, Kotlin)
- [ ] otherwise: data, release, docs (licensing excluded by Az)
- [ ] Items needing the owner: central workflow triggers, registry credentials, branch protection, device verification


## Release upgrade and orb capability integration (2026-12-30)

- [x] Pin `com.github.HereLiesAz.convey:convey:0.10.1`.
- [x] Pin `com.github.HereLiesAz.Conveyance:conveyance-core:0.7.0`.
- [x] Align the Android Compose compiler plugin to Kotlin 2.5.0, matching the libraries and the shared/desktop projects.
- [x] Verify the combination against the published sources: convey 0.10.1 itself compiles against conveyance-core 0.7.0.
- [x] Use the active provider favicon as the orb backdrop; keyed identity morphs when the provider changes or its cached favicon arrives.
- [x] Give provider/bookmark custom icons stable `OrbIcon.Draw.keyed` identities so recomposition does not restart the morph.
- [x] Register the live provider page as an orb backdrop and tune fill opacity independently of the rim.
- [x] Model provider entry, sign-in confirmation, Generate & send, and Send current as Conveyance Acts. The composer Gate points to `provider.page`; blocked attempts escort there and never invoke the send operation.
- [x] Add regression coverage for gate blocking/resolution, Convey's Gate bridge, and custom icon identity.
- [ ] Run Android unit tests, assemble Debug/Release, inspect CI, and perform device acceptance. No local Android SDK/device build has been run in this session.

## Android CI failure (2026-12-31)

- [x] Trace the seven `:app:testDebugUnitTest` failures to the common `UnsupportedClassVersionError`: the Android test runner used JDK 17 while pinned Conveyance 0.7.0 bytecode requires a newer JVM. The six Robolectric launch assertions were secondary failures after app startup aborted.
- [x] Change every JDK setup in the CI workflow to 21 (all six jobs); retain Java 17 source/target compatibility.
- [ ] Verify the Android unit-test and release-smoke jobs on GitHub CI.

## Convey 0.10.1 orb userflow integration (2026-12-31)

Audit basis: current `main` at `2484b2b`, Convey release `0.10.1` (published 2026-12-30), current app dependency already pinned to `0.10.1` with `conveyance-core:0.7.0`. This is a capability integration, not a dependency bump.

- [x] Read `tasks/lessons.md`, `AGENTS.md`, app architecture/design/status docs, current orb/action/screen implementation, and the 0.10.1 release notes/source.
- [x] Use `rememberOrbState()` so the user's orb placement survives recreation and process restoration.
- [x] Use the new arbitrary-icon/liquid-morph path for app-specific workflow state while preserving the provider favicon backdrop and launcher face.
- [x] Add a deliberate long-press on the ready-state Hero: generate a premise for preview without dispatching it. A normal press remains the only Generate & send action.
- [x] Keep every dispatch behind the existing Conveyance Gate, composer probe, and sole `PromptController.send` path; do not add retries or implicit submission.
- [x] Add independent regression tests for long-press mapping, morph identity/state selection, and restored orb placement where the API permits.
- [x] Update Android flow documentation and status to describe the new interaction.
- [ ] Run Android unit tests, Debug/Release packaging, inspect the resulting GitHub checks, and report device-only acceptance separately.
- [x] Review the final diff against `main`; ensure no unrelated files or release automation are changed.

## Scope and invariants

- Android only. The PWA and desktop userflows remain unchanged.
- Do not change dependency versions: `0.10.1` is the latest published Convey release as of this audit, and the app already consumes it.
- The normal Hero press continues to be an explicit Generate & send action. Long-press is a distinct, non-dispatching preview action.
- Preserve the provider-origin/main-frame message boundary, empty-composer probe, selected composer identity revalidation, one recognized submit control, and no automatic retry.
- Do not modify licensing, attribution, model assets, provider data, or release triggers.

## Results review

- Implementation is on draft [PR #57](https://github.com/HereLiesAz/infinite-prompts/pull/57), based directly on current `main` (`2484b2b`; branch is 10 commits ahead, 0 behind at the latest comparison).
- Changed files are limited to `OrbActions.kt`, `PromptScreen.kt`, `OrbActionsTest.kt`, `docs/ANDROID.md`, `docs/STATUS.md`, `tasks/lessons.md`, and this plan. No dependency, workflow, release, model, provider, or dispatch implementation was changed.
- Regression coverage now checks the long-press action mapping, workflow icon precedence, and `OrbState.Saver` placement round-trip.
- GitHub CI was admitted for the PR; the latest observed check state was queued/in progress on the preceding code head. Android test/package results are not yet verified. No local Android SDK is available in the recorded environment. The repository has no GLEE runner and no connected GLEE tool was available, so that cold audit remains unrun. Device acceptance remains outstanding.

## Prompt editor action semantics (2026-12-31)

- [x] Make the open premise editor select its own action state immediately, not only after a text field receives focus.
- [x] Promote **Send prompt** to the Hero action while the editor is open; it calls the existing `PromptController.send(generateNew = false)` path and preserves the edited premise.
- [x] Keep **Another premise** available only as a secondary, explicitly regenerating action.
- [x] Add action-matrix regression tests for editor-open-before-focus and focused editor states; assert no Generate-and-send action leaks into the editor.
- [x] Update Android flow documentation to make the distinction explicit.
- [ ] Verify CI and inspect the final PR diff.

### Results review

- The root cause was the action table keying editor actions off text-field focus. Between opening the dialog and the first focus event, the page-level `Generate and send` action remained available. Pressing it correctly regenerated by design, but contradicted the user's intent to send the edited text.
- The action table now switches to editor actions as soon as `dialogOpen` becomes true (after the feedback/chunk submodes). `Send prompt` is the Hero and maps to existing `SendCurrent` -> `sendThroughAct(generateNew = false)`; `Another premise` is secondary and only regenerates into the editor. Removed the obsolete text-field focus flag and callback entirely, so the action table has no focus-timing dependency.
- Regression tests assert the editor action ID/order/label/weight, ensure `Generate` is absent, and verify the in-flight editor offers only `Sending`. The obsolete text-field focus state/callback was removed.
- Android docs and composable KDoc now describe the explicit distinction. No dispatch implementation or authorization checks were changed.
- CI verification is pending; no local Android build is claimed.

- Existing `PromptControllerTest` coverage verifies `send(generateNew = false)` dispatches the authored premise and suffix, while `generateNew = true` is a separate generate-and-send path.


## Android native-site image batch workflow and desktop mode (approved 2026-12-31)

### Scope and invariants

Implement Android-only batch downloading that reuses each provider site's own visible download UI. The user performs two ordinary single-image downloads; the app passively captures only the interaction/state evidence needed to infer a repeatable semantic workflow. There is no record button. No coordinate-based replay, automatic sign-in, CAPTCHA handling, hidden downloads, arbitrary script execution surface, or provider-page capability bridge. Preserve the existing result-only composer channel and the sole PromptController.send dispatch path. Do not request MANAGE_EXTERNAL_STORAGE or broad media permissions; use Storage Access Framework folder selection for a user-chosen destination where the native download capture pipeline can support it. Preserve existing individual downloads and their validation/evidence behavior.

Desktop/mobile mode is an Android page-host preference, not a provider switch. It must preserve cookies/session, reload deliberately, and invalidate composer authorization on reload so the normal read-only probe is required again. UA override alone is not sufficient; account for viewport/layout behavior and fail visibly when an engine cannot provide a reliable mode switch.

### Plan and verification

- [x] 1. Map current download interception, redirect/cookie handling, page lifecycle, Gecko/WebView scripting and user-agent APIs. GeckoView's separate built-in WebExtension channel is the supported page-interaction mechanism; the existing composer port remains isolated.
- [x] 2. Define the bounded passive interaction model and pure inference. Unit tests cover same-origin/two-sample agreement, replaceable image targets, explicit download controls, page-state mismatches, return navigation, unsafe origins, incomplete downloads and trace bounds.
- [ ] 3. Capture infrastructure is implemented through the separate native-initiated `infiniteAutomation` WebExtension port with provider-origin/top-frame checks, capture IDs, bounded sequence validation, fixed commands and no arbitrary code. Remaining: complete replay commands, review the threat model, and add host-level security tests. The existing composer port is unchanged.
- [ ] 4. Two-user-download capture and inference are wired to the orb, including return from a focused image page and same-origin full-page reconnect. Remaining: image candidate gallery, third-image calibration, semantic replay, per-image completion correlation, retry/skip/cancel and safe recovery.
- [x] 5. Add SAF destination selection and persist only the granted tree URI. Existing Downloads remains the default; selected-folder copies clean up partial files. Add revoked-grant and duplicate-name verification.
- [x] 6. Add per-provider desktop/mobile preference to PageHost, GeckoView and WebView. GeckoView changes UA and viewport modes; WebView changes UA and wide viewport. Both reload the same page and invalidate composer authorization. Add engine tests for mode application and state invalidation.
- [ ] 7. Focused inference and extension tests plus docs are added. Remaining: host-level tests, update lessons after verification, run Android unit tests and debug/release packaging on JDK 21, inspect CI, and state device-only acceptance gaps.

### Acceptance criteria

- No record button; capture begins only during an explicitly entered, visibly indicated setup window and ends after two successful user-performed downloads or user cancellation/timeout.
- Capture contains no typed values, credentials, form contents, raw page text dumps, image pixels or persistent browsing history. It is origin-scoped, bounded, memory-only until inference succeeds, and discarded on provider change, navigation outside the provider, app background timeout, or cancellation.
- A reusable workflow is generated only when two samples agree on semantic actions and state transitions; otherwise explain that the site workflow could not be inferred.
- Batch runs the site's visible native download control for each selected image, never substitutes direct URL fetching as the site's download mechanism, and never advances blindly after an unexpected state.
- Existing individual image download behavior and attribution remain intact.
- Folder access is user-granted via SAF; no all-files/media permission is added without a separately proven need.
- Desktop/mobile switching is explicit, per-provider, session-preserving, and forces a fresh composer confirmation after reload.
- No changes to PWA, desktop client, provider registry, composer dispatch protocol, or PR merge/readiness state.


### Architecture gate result (2026-12-31)

- [x] 1. Inspected both page hosts, the existing download handlers, the Gecko built-in extension and its native messaging protocol.
- [ ] 3. **Blocked pending an explicit architecture/security decision.** The default GeckoView host has no supported embedder API for evaluating scripts or observing semantic DOM interactions directly. Mozilla documents the built-in WebExtension as the supported page-access mechanism: https://gecko-docs.mozilla.org.s3.amazonaws.com/mobile/android/geckoview/contributor/junit.html. The existing extension port is deliberately restricted to health/image/composer results; its content script explicitly does not navigate, click or fill by itself. Making passive capture and semantic replay work on GeckoView would therefore require a new native-controlled automation protocol in the extension (or a privileged accessibility mechanism). Either changes the current security boundary and requires a dedicated threat model and review. The WebView fallback's evaluateJavascript does not solve the default GeckoView path and would create engine-dependent behavior. No bridge or permission was widened.
- The batch feature is not implemented. Do not mark steps 2–7 complete or claim batch support until the architecture gate is resolved. Existing single-image downloads remain unchanged.
- Desktop/mobile switching and SAF destination selection are also deferred rather than shipping partial UI that cannot be validated alongside the approved end-to-end workflow.

**Authorization received (2026-12-31):** Az approved a separate, narrowly typed, native-initiated WebExtension automation channel and its security review. Proceed with a second native-messaging application name and separate delegate/port, provider-origin and active-session binding, strict message schemas, fixed semantic operations only, no arbitrary script payloads, no form-value access, and fail-closed behavior. Keep the existing composer port and message schema unchanged. Treat synthetic DOM activation as a compatibility risk: calibration must prove the site's actual download action completes, and the executor must stop rather than fall back to direct URL fetching or pretend a click succeeded.


### Results review (2026-12-31, implementation in progress)

- Added `DownloadWorkflow.kt` and focused tests. The inference model accepts two bounded, completed traces from the same HTTPS origin, isolates exactly one image selection, requires a stable explicitly named download control, checks matching coarse page state, and requires the return/back transition after download completion.
- Added `android/app/gecko-ext/automation.js`, registered it in the built-in extension, and updated `syncGecko` to package it. It connects through the separate `infiniteAutomation` native-messaging app name. The original `infiniteHost` composer port and its request/result schema are unchanged.
- `GeckoProviderHost` now validates the separate port's main-frame provider origin, bounds and sanitizes observations, keeps capture in memory, handles user back/close transitions, waits for native-confirmed image download completion, and resumes observation after same-origin full-document navigation. The orb exposes **Learn this site's downloader** and **Cancel downloader learning**. This is passive learning, not a manual record button.
- Added per-provider desktop/mobile settings. GeckoView sets both `USER_AGENT_MODE_*` and `VIEWPORT_MODE_*`; WebView sets a desktop Chrome UA and wide viewport. Switching reloads the current URL and emits a lock event so the composer must be confirmed again.
- Added SAF folder selection and persisted tree URI support in `ImageSaver`; no media or all-files permission was added. Existing single-image download flow remains in place.
- Still not complete: gallery candidate selection, third-image calibration, semantic macro replay, per-image progress/retry/skip, complete threat-model review, host-level tests, and CI/device verification. Do not describe this branch as having a working batch downloader yet.
- The observer currently depends on accessible semantic labels for controls; sites with unlabeled controls or download flows requiring trusted user activation will fail closed. Synthetic DOM activation is never accepted as proof of download completion.


## Continue Android native-site batch downloader (2027-01-01)

The approved implementation remains Android-only and continues from the squash-merged PR #57. Keep the Convey/Conveyance orb as the only interaction surface for app actions. Refine the batch workflow so the orb itself is the semantic page-element targeting tool: dragging and dropping the orb onto an image or site control asks the isolated extension to identify that visible element semantically. Coordinates are transient hit-test input only; they are never stored in the workflow or replayed.

### Remaining work

- [x] 0. Re-read repository instructions, lessons, design/architecture/testing/status docs, and the merged implementation on main; branch continuation from the merge commit.
- [x] 1. Write and review the threat model for the separate native-initiated automation port, including hostile DOM, spoofed labels, native-message validation, session/origin binding, capture limits, replay side effects, and download completion correlation.
- [x] 2. Add orb-drop semantic target inspection on the automation port. Return only bounded semantic descriptors (role, tag, accessible label, stable test ID, image alt, bounded semantic ancestry); never return selectors, URLs, page text, form values, pixels, or persist coordinates.
- [x] 3. Let the orb target and select image elements for calibration and batch. Reject targets that cannot be uniquely re-resolved semantically. Provide clear selection count, duplicate prevention, toggle-to-remove/clear, and cancellation through orb actions.
- [x] 4. Implement the typed, native-controlled replay state machine: activate selected image, wait for expected page state, replay learned menu/navigation controls, activate the observed download control, wait for native-confirmed image download completion, return using the observed close/back action or browser history, and verify the listing state before advancing.
- [x] 5. Require a third-image calibration run before enabling multi-image batch. Only a non-empty native image download advances. No direct URL fallback. On ambiguity, mismatch, timeout, or download failure, pause and offer retry/skip/cancel without blind advancement.
- [ ] 6. Test coverage is partial: added pure trust-boundary policy tests for session/epoch/provider/origin/top-frame binding, monotonic bounded sequences and stale request IDs; inference/planner tests for ambiguous targets and return flow; Orb action tests; static extension guardrails. Still needed: host-level per-item completion/recovery tests and executable extension tests for the real GeckoView port lifecycle.
- [x] 7. Reviewed SAF save behavior for revoked grants, duplicate names, partial-file cleanup and native download compatibility. SAF now checks folder names before creating files, deletes partial/empty files, and releases replaced persisted grants. Desktop/mobile mode remains per-provider and re-probes after reload.
- [ ] 8. Android docs and plan updated. CI and JDK 21 Android unit/debug/release packaging are pending; GLEE was not available in the installed tool set. Device-only GeckoView acceptance remains outstanding.

### Orb targeting interaction

- During calibration and batch selection, dragging the orb onto a visible page image identifies that image by DOM hit-testing and stores only its semantic locator in memory.
- Dragging onto a site control may be used to disambiguate an inferred download/return control, but native replay remains limited to the learned control roles and explicit allowlisted operations.
- The orb action panel shows the number of selected images and offers the next valid action. It never exposes a generic run-arbitrary-click action.
- If a semantic locator is not unique when replayed, stop and ask the user to retarget; never use the old screen coordinate as a fallback.

### Scope invariants

Preserve the existing composer result-only channel and all probe/authorization/dispatch rules. Keep the automation port separate. No arbitrary JS, CSS selectors, URL navigation, form access, or direct URL downloads. Capture and batch state remain memory-only and are discarded on provider change, page departure, background, timeout, or cancellation. No PWA, desktop client, provider registry, model, licensing, or release workflow changes.


### Results review (2027-01-01, Orb targeting and protocol hardening)

- [x] Wrote and reviewed the first threat model in docs/ANDROID_DOWNLOAD_AUTOMATION_THREAT_MODEL.md. It covers the untrusted provider DOM, isolated extension/native port, strict message schemas, provider/session binding, data minimization, replay side effects, and the download-correlation release gate.
- [x] Added a one-shot Orb drop hit test over the separate automation port. The extension resolves the visible point to a unique image or interactive element and returns only a bounded semantic descriptor with up to four semantic ancestors. Coordinates are never retained or replayed.
- [x] Bound automation messages to the current GeckoSession, provider ID, HTTPS origin, host allowlist, and epoch. Added strict field allowlists, typed result checks, monotonic bounded observation sequences, pending target request invalidation, and main-frame-only download response handling.
- [x] Added regression tests for semantic target ancestry/classification and static guardrails against reading form values, page text, resource URLs or executing dynamic code.
- [x] Updated Android docs to describe Orb targeting and link the threat model.
- [ ] Still incomplete: multi-image target selection, third-image calibration, semantic replay state machine, native download correlation for each batch item, retry/skip/cancel, host-level protocol tests, and device verification. No batch downloader is claimed.
- GLEE was not available in the installed tool set. No local Android SDK build was run. CI has not yet been triggered for this continuation branch; create/keep a draft PR for CI feedback, then fix any failures before marking verification complete.


### Results review (2027-01-01, calibration and sequential batch implementation)

- [x] The two learning samples must begin on the same image-listing page. Pre-image navigation is rejected; both sample image locators are retained so neither learning image can be reused for calibration or batch.
- [x] Added bounded, deduplicated post-click page-state sampling. The state model distinguishes a focused single-large-image view from the listing without recording URLs, text, selectors, or coordinates.
- [x] Added typed replay for learned image selection, allowlisted navigation/menu controls, the one inferred download control, and the observed return control or browser history. Full-page same-origin navigation reconnects the extension and resumes only after the expected page state is verified.
- [x] Added third-image calibration and sequential batch execution. Each item requires a successfully posted semantic download action and a non-empty native image save within the bounded activation window; only then does the runner return to the listing and advance.
- [x] Added pause/retry/skip/cancel behavior, selected-image toggle removal and clear-all, and explicit WebView fallback gating (macro learning is GeckoView-only).
- [x] Hardened SAF duplicate-name handling, empty-file rejection, partial-file cleanup, and replacement of persisted folder grants.
- [x] Added policy, inference, planner, Orb-action and static protocol/storage regression tests.
- [ ] Verification remains incomplete: latest CI must pass; Android unit tests and debug/release packaging must be confirmed on JDK 21; real provider workflows require device testing. No claim of device acceptance is made.
