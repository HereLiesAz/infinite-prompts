# Status and roadmap

Baseline [db8e5b5](https://github.com/HereLiesAz/infinite-prompts/commit/db8e5b58305dd0a739eb03c55e40476023b73d66); checked December 4, 2026.

| Capability | Evidence and status |
| --- | --- |
| Procedural generator | Implemented; structural tests passed at baseline |
| Editable prompts, independent favorites, reversible positive/negative ratings and export | Production handlers present; real-browser verification pending |
| Exact style suffix | Implemented and tested at baseline |
| Interactive graph | Read-only graph explorer and exact local evidence inspection implemented; browser acceptance pending |
| Semantic embeddings | Real MiniLM encoder and compiled cosine integration passed [CI](https://github.com/HereLiesAz/infinite-prompts/actions/runs/47325453138); live LFM inference remains unverified |
| Structural creativity | KMP graph and PWA synthesis integration; JVM tests, Wasm compilation and compiled JS tests passed in PR #4; actual LFM creativity evaluation outstanding |
| Preference learning | Grammar candidate scoring and explicit rated examples in all LFM modes; artistic improvement requires empirical evaluation |
| Local model worker and adaptive context | Implemented; context/filter tests passed; live inference unverified |
| Model integrity routines | Implemented; small-fixture tampering tests passed |
| Actual model vendoring | Pinned assets and manifest committed at [375798a](https://github.com/HereLiesAz/infinite-prompts/commit/375798a943382a73ee468d32aa94c67699332544) |
| npm runtime install and full site build | Outstanding; no lockfile or verified deployment size |
| Embedded WASM browser | Runtime build passed CI; guest execution requires verification |
| Mandatory provider overlay | Browser-first entry point and login/composer gate implemented; real provider rendering and submission require live acceptance |
| External tabs and desktop bridge | Retired; no app route |
| Android UI rebuild (convey, conveyance, ideaz) | **Merged (#34, `92aacf7`) but the merge carried a red `android-release-smoke`; fix `1c432ed` is in draft #35.** Written, not compiled or run locally. Az (2026-12-08) rejected the 0.1.4 UI. Now: `FloatingOverlay.kt` and the stock-Material `PromptScreen.kt` are deleted; the screen is the live page plus convey 0.7.0's orb (`compose.conveyance.orb`, extracted from IDEaz) offering only pertinent icon actions (`OrbActions.kt`, tested), with premise/source/favorites/downloads/study/provider as `ConveySheet` places and the IDEaz palette under one `ConveySystem`. `android/` is on AGP 9.5.3, Kotlin 2.4.21, Gradle 9.9.3, compileSdk 37. Not done: conveyance `Act`s and the Gate/escort for the locked state (the lock is currently the action table withholding Generate/Prompt/Send, not an escort); no Android SDK in the authoring container, so nothing compiled or tested; `shared/` is still Kotlin 2.2.20 under Gradle 9.9.3 (unverified); not seen on a device. CI on #34's head: android-release-smoke failed (AGP 9 rejects a Provider in the SourceSet API); android-test, shared-test and others had not reported. No test counts yet. Next: read CI on #35 and fix what it reports. |
| Android app | **0.1.2 prerelease launched to a pure black window on a real phone (Az, 2026-12-07); it is not a working app.** Cause unconfirmed. [PR #28](https://github.com/HereLiesAz/infinite-prompts/pull/28) (merged): plain startup screen and visible startup failure, provider opens at launch, prompt panel as a detent sheet with a draggable orb (after ideaz) on screen from launch and locked until sign-in is confirmed, ORT telemetry provider and forced dark removed, R8 off, `LaunchTest` (Robolectric) in `android-test`. Compiled and run only in CI; never run on a device or emulator. [PR #30](https://github.com/HereLiesAz/infinite-prompts/pull/30) (draft, head 06f63ef) adds graph modes and the study screen; all jobs green except `android-test`, which failed twice on a Maven Central 429 for `nativeruntime-dist-compat` (infrastructure, not a test failure; re-run pending). Not on Android yet: concept explorer. No release until launch is verified on a device. See [Android app](ANDROID.md) |
| Kotlin Multiplatform rewrite | Direction and migration table in [KMP.md](KMP.md). Merged: shared module, manifest, grammar and feedback, download evidence, evaluation study, workspace state machine, prompt controller, Compose Android UI ([PR #21](https://github.com/HereLiesAz/infinite-prompts/pull/21)). In review: [PR #22](https://github.com/HereLiesAz/infinite-prompts/pull/22) local model. Not started: graph modes on the JVM, web target (decision pending), Wasm publish |
| Creativity datasets | Redesign merged to main (PRs #15 to #19): library, definitions, lexicon, norms, idioms, SWOW remoteness (weight 0, scores unchanged) and explorer association chains; SWOW is CC BY-NC-ND and IdiomKB unlicensed, recorded in DATASETS.md. Skill rebuild from the module in PR #20 (draft; rank.test.mjs and builder tests pass locally, skill vectors from an ONNX export, not the pinned weights). Open: first CI run of the regenerated embeddings catalog, enabling remoteness weight 0.25, VerbNet license |
| Target CI | [Initial run succeeded](https://github.com/HereLiesAz/infinite-prompts/actions/runs/47061989875) |
| Central workflow | [Request #242](https://github.com/HereLiesAz/workflows/issues/242); [PR #247](https://github.com/HereLiesAz/workflows/pull/247) merged, admits [.github/workflows/pages.yml](../.github/workflows/pages.yml); vendoring completed |
| Pages deployment and offline acceptance | [Initial deployment succeeded](https://github.com/HereLiesAz/infinite-prompts/actions/runs/47308080140); [first graph deployment failed](https://github.com/HereLiesAz/infinite-prompts/actions/runs/47321739490) due to Java 25; [corrected graph-enabled deployment succeeded](https://github.com/HereLiesAz/infinite-prompts/actions/runs/47325784476); offline acceptance remains unverified |
| Independent GLEE audit | Not performed; unavailable in the previous development environment |
| Artistic quality | Blind study source, local review and optional embedding measurement implemented; real image study not yet run |
| Download-based preference | Guest completion observation and explicit attribution source implemented; real guest/provider test outstanding |

## Remaining work

- Verify target workflow classification and Pages deployment following merged central admission.
- Verify upstream license and redistribution terms; validate the committed model during the full build.
- Install and lock runtime dependencies; verify the full build fits the explicit publication limit.
- Pages Actions source enabled by the user; central admission merged. Deploy only to the intended visibility; verify actual URL and same-origin asset delivery.
- Execute inference and offline tests on supported browsers, including realistic mobile hardware.
- Evaluate visual variation and emotional coherence; refine grammar and model context using accepted/rejected prompts.
- Verify the WASM guest runtime build, trusted Wisp relay, browser compatibility, overlay and authenticated dispatch. The desktop extension route is retired. No live embedded provider behavior is confirmed.

No task is complete merely because a source file or planned workflow exists. Update this document with run/commit evidence as each verification is obtained.

## Desktop app (PR 24, draft, 2026-12-07)

- State: `desktop/` (Compose Desktop, embedded Chromium via KCEF) and `shared/` `ProviderSession` + `ComposerScript` are on branch `claude/project-thread-j7pbko`, head c8024e2 (code at 83f8f91). CI on 83f8f91: desktop-test, desktop-package-smoke (.deb), shared-test, android-test, android-release-smoke, wasm-build, test, creativity-build all green. Sandbox: shared 12 + 5 tests, desktop AppFilesTest 6.
- Not verified: any launch on any OS; .msi and .dmg builds; sign-in, probe and send in the embedded browser; floating panel behaviour; security review (outstanding). Installers unsigned. Model not on desktop yet.
- Release: staged only, HereLiesAz/workflows#263 (`release-requests/pending/infinite-prompts-desktop-release.json`). Nothing tagged or published.
- Next: Az launches it (`./android/gradlew -p desktop run`) and gives the go-ahead; then fill target_sha and registry fields and move the profile live. Follow-ups: Android `ProviderHost` adopts `ProviderSession`; move `ModelStore`/`OrtDecoder` to `shared/` for the desktop model.

## Android WebView fixes (PR 33, draft)

- State: pop-ups, blank-page recovery and floating overlay implemented on claude/project-thread-409u4t at 1b55af5. CI green on that head except android-release-smoke and desktop-package-smoke, still running when written; earlier failures were Kotlin compile errors, fixed.
- Unverified: any device behaviour (blank-page cause is a hypothesis; pop-up sign-in; layout).
- Next: Az tries the build on a device; do not merge without Az (merge triggers a release).
