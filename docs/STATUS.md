# Status and roadmap

## Current state (January 2, 2027): editable prompt recipe

- On PR #61: `Recipe` and `RecipeRewriter` (free keyless Kilo, LLM7, OVHcloud, BlockRun), Android screen "How prompts are built". Audited by GLEE; findings fixed. From the build container Kilo and BlockRun answered a trivial chat keyless; LLM7 and OVHcloud were rate limited. No real rewrite or device run.
- Not linked: guest chats and Google AI Mode (need a browser view); AI Horde is images only.

## Previous state: orb dialog ink and fill

- [PR #60](https://github.com/HereLiesAz/infinite-prompts/pull/60) is merged (`9189b90`); the APK publish it triggers has not been checked.
- [PR #61](https://github.com/HereLiesAz/infinite-prompts/pull/61) (draft, code at `b1425c4`): the orb dialog's untinted icons drew black; the orb fill is now transparent. Android `testDebugUnitTest` passed locally; CI not yet read; no device.
- Next: Az says whether to merge #61, and tries it on a device.

## Previous state (January 1, 2027): Android orb and send

- Branch `claude/magical-curie-iww0sj`, on top of `d45d4d1`.
- Fixed: no send could leave the Android app (its gate required `authorized && confirmEnabled`, which are mutually exclusive). The orb shows the app mark at rest, text-edit over a text box, photo over an image. Dropping on a text box offers the sign-in check, or after confirmation re-targets the composer through the probe.
- Evidence: Android `testDebugUnitTest` (94, `SendFlowTest` included), `npm test` (75 Node, 24 Python). No device or live provider; GeckoView `hover`/`retargetComposer` have no automated coverage.
- Open: the composer identity includes the page address, so a provider that changes it after the first send will refuse the next one and relock. Loosening that needs Az's decision.
- Next: Az tries it on a device.

## Previous state (December 25, 2026)

- An audit of this repository and HereLiesAz/otherwise produced 130 findings. Fixes for this repository are at `ef453cf` on [PR #52](https://github.com/HereLiesAz/infinite-prompts/pull/52) (draft), documentation following.
- Evidence: `npm test` 72 Node and 24 Python; shared `jvmTest` and Wasm compile; desktop tests (10); Android `testDebugUnitTest` (39, LaunchTest included); creativity JVM tests and 9/9 browser tests. CI on the PR not yet read. No device, live provider, release assemble, installer packaging or GLEE pass over the fixes.
- Licensing and shipped data were left unchanged at Az's instruction, including the audit findings about them.
- **Merging to `main` publishes an APK** ([releasing](RELEASE.md)); the central trigger needs changing.
- **For Az, rule conflicts:** AGENTS.md requires a locked, not hidden, prompt panel at launch; the Android orb-only direction (2026-12-08) offers no locked controls. AGENTS.md forbids releases before a device walkthrough; 18 prereleases exist.
- **For Az, to check:** the new tension bridges in `creativity/data/app-concepts.tsv` were assigned by judgment (all 191 vehicles now reachable, 817 eligible pairs).
- Next: read CI on PR #52; change the release trigger in HereLiesAz/workflows; launch on a device.

Older entries below are history. Baseline [db8e5b5](https://github.com/HereLiesAz/infinite-prompts/commit/db8e5b58305dd0a739eb03c55e40476023b73d66); first checked December 4, 2026.

| Capability | Evidence and status |
| --- | --- |
| Procedural generator | Implemented; structural tests passed at baseline |
| Editable prompts, independent favorites, reversible positive/negative ratings and export | Production handlers present; real-browser verification pending |
| Exact style suffix | Implemented and tested at baseline |
| Interactive graph | Read-only graph explorer and exact local evidence inspection implemented; browser acceptance pending |
| Semantic embeddings | Real MiniLM encoder and compiled cosine integration passed [CI](https://github.com/HereLiesAz/infinite-prompts/actions/runs/47325453138); live LFM inference remains unverified |
| Structural creativity | **2026-12-15:** `shared` (so Android and desktop) depends on `otherwise` v0.6.0 from JitPack instead of compiling `creativity/` in (now pinned at v0.7.5, 2026-12-27; `shared` and `desktop` moved to Kotlin 2.5.0, which that release requires); `rankAssociationRows` was added to otherwise for this (otherwise #90). `creativity/` remains for the PWA's JS/Wasm build, so the two copies can drift until otherwise is on npm. Written, not compiled until CI runs. Earlier: KMP graph and PWA synthesis integration; JVM tests, Wasm compilation and compiled JS tests passed in PR #4; actual LFM creativity evaluation outstanding |
| Preference learning | Grammar candidate scoring and explicit rated examples in all LFM modes; artistic improvement requires empirical evaluation |
| Local model worker and adaptive context | Implemented; context/filter tests passed; live inference unverified |
| Model integrity routines | Implemented; small-fixture tampering tests passed |
| Actual model vendoring | Pinned assets and manifest committed at [375798a](https://github.com/HereLiesAz/infinite-prompts/commit/375798a943382a73ee468d32aa94c67699332544) |
| npm runtime install and full site build | Pages build and deploy, including the size guard, succeeded (latest checked run 49555133133, 2026-12-15). Still no lockfile |
| Embedded WASM browser | Runtime build passed CI; guest execution requires verification |
| Mandatory provider overlay | Browser-first entry point and login/composer gate implemented; real provider rendering and submission require live acceptance |
| External tabs and desktop bridge | Retired; no app route |
| Android UI rebuild (convey, conveyance, ideaz) | **On `main` and green in CI** at `bb99687` (release 0.1.6.1). Draft #36 now carries Az's orb-only direction (2026-12-08): no sheets (`Places.kt` deleted), favorites = the linked image generators, downloads and study as orb actions, unusable actions hidden, Back and Refresh, app icon as the orb's face (convey `8e463b6`, an unreleased commit pinned by SHA; replace with a release tag once cut). Written, not compiled locally. CI on #36 was green at `2d20aec` (all eight jobs; an earlier `android-test` failure was `AppIcon` throwing under Robolectric, fixed); `dd188f1` is pushed and not yet run: saved image generators are a bookmark carrying the provider's initial, and Keep is the star. Not seen on a device. Open: the study runs with defaults and version `unspecified` (Az to confirm); "Keep this prompt" survives only as an action since favorites no longer means prompts, and the kept-prompt export is unreachable. Not done: conveyance `Act`s and Gate/escort. Next: read CI on `dd188f1`; merge convey #71, tag it, replace the SHA pin. **Merged 2026-12-08:** #36 (`e2e72e4`) and convey #71 (`2b51d97`); CI was green at `44cf3f8`. First device screenshots show the orb, bookmark favorites and provider pages rendering; ChatGPT's passkey prompt cannot be answered in a WebView (documented in ANDROID.md). Draft #37 (`9905fcf`) fixes the WebView layer (http redirects upgraded, file picker, cookie flush); CI pending. A clipped provider page at 3:42 is unexplained. **Gecko (2026-12-08):** #37 merged as `57a2554` (squash; CI green at `eb9839e`, all eight jobs): page host is GeckoView with a built-in composer extension and WebView fallback. Never run on a device. Codex found a startup bug in it (delegates attached before initialization, so no Ready event on first load) and a download-overwrite bug on API 26-28; draft #38 (`3dcf51d`) fixes both, CI pending. Orb round two (draft #42, branch `ccr-c20ff36d-kewvdh-orb2`, with convey #75 `4afbab3`; #38 merged `3013413`): dialog slot with a new premise on every open, generation buttons while the text area has focus, star menu with the generators plus saved pages, no Close/Check-class clutter, guidance caption, double-tap fix; also a hero caption (the check reads "I'm signed in") and an editable style suffix, stored per dispatch. Written, not compiled. CI: #42's Android jobs failed only because JitPack had not built the pinned convey commit (re-run once it has; check-in set for 09:13 UTC); convey #75's `build` fails only `ConveyDemoRenderTest` (no Pillow on the runner), red on convey `main` too. #42 merged `e26efc4`, convey #75 and #76 (Pillow) merged. **2026-12-11:** convey released 0.8.6 (contains the orb dialog work and the Pillow CI fix); the app now depends on `convey:0.8.6` instead of a SHA pin. 0.8.7 adds the track-less `ConveySlider` (convey #77); the app depends on `convey:0.8.7` and does not use the slider yet. **State 2026-12-12:** #44 (`d881525`) merged with all eight CI checks green; `main` builds against `convey:0.8.7`. Draft #45 (hold a suffix chip to delete it) is open, CI pending. Nothing from the Gecko host, orb dialog, suffix chips or the new slider has run on a device. #45 merged (`4906b14`). The app depended on `convey:0.8.12` (#46, merged `30ac014`, CI green) and now moves to `convey:0.8.13` (masked entry in `ConveyField`; draft PR pending CI); the orb package is unchanged since 0.8.7. Next: CI on the bump; Az to install the build and report what breaks. Next: CI on that change; Az to install and try sign-in, passkeys, composer on a device. |
| Android app | **0.1.2 prerelease launched to a pure black window on a real phone (Az, 2026-12-07); it is not a working app.** Cause unconfirmed. [PR #28](https://github.com/HereLiesAz/infinite-prompts/pull/28) (merged): plain startup screen and visible startup failure, provider opens at launch, prompt panel as a detent sheet with a draggable orb (after ideaz) on screen from launch and locked until sign-in is confirmed, ORT telemetry provider and forced dark removed, R8 off, `LaunchTest` (Robolectric) in `android-test`. Compiled and run only in CI; never run on a device or emulator. [PR #30](https://github.com/HereLiesAz/infinite-prompts/pull/30) (merged 2026-12-07) added graph modes and the study screen; at its then head 06f63ef all jobs green except `android-test`, which failed twice on a Maven Central 429 for `nativeruntime-dist-compat` (infrastructure, not a test failure; re-run pending). Not on Android yet: concept explorer. No release until launch is verified on a device. See [Android app](ANDROID.md) |
| Kotlin Multiplatform rewrite | Direction and migration table in [KMP.md](KMP.md). Merged: shared module, manifest, grammar and feedback, download evidence, evaluation study, workspace state machine, prompt controller, Compose Android UI ([PR #21](https://github.com/HereLiesAz/infinite-prompts/pull/21)). Local model merged ([PR #22](https://github.com/HereLiesAz/infinite-prompts/pull/22), 2026-12-06). Not started: graph modes on the JVM, web target (decision pending), Wasm publish |
| Creativity datasets | Redesign merged to main (PRs #15 to #19): library, definitions, lexicon, norms, idioms, SWOW remoteness (weight 0, scores unchanged) and explorer association chains; SWOW is CC BY-NC-ND and IdiomKB unlicensed, recorded in DATASETS.md. Skill rebuild from the module merged in PR #20 (2026-12-05; rank.test.mjs and builder tests pass locally, skill vectors from an ONNX export, not the pinned weights). Open: first CI run of the regenerated embeddings catalog, enabling remoteness weight 0.25, VerbNet license |
| Target CI | [Initial run succeeded](https://github.com/HereLiesAz/infinite-prompts/actions/runs/47061989875) |
| Central workflow | [Request #242](https://github.com/HereLiesAz/workflows/issues/242); [PR #247](https://github.com/HereLiesAz/workflows/pull/247) merged, admits [.github/workflows/pages.yml](../.github/workflows/pages.yml); vendoring completed |
| Pages deployment and offline acceptance | Deployments succeeded through 2026-12-15 ([example](https://github.com/HereLiesAz/infinite-prompts/actions/runs/49555133133)); offline acceptance remains unverified |
| Independent GLEE audit | Performed 2026-12-25 over the whole repository; fixes in PR #52 not yet re-audited |
| Artistic quality | Blind study source, local review and optional embedding measurement implemented; real image study not yet run |
| Download-based preference | Guest completion observation and explicit attribution source implemented; real guest/provider test outstanding |

## Remaining work

- Verify upstream license and redistribution terms; validate the committed model during the full build.
- Lock runtime dependencies.
- Verify the deployed URL and same-origin asset delivery in a browser.
- Execute inference and offline tests on supported browsers, including realistic mobile hardware.
- Evaluate visual variation and emotional coherence; refine grammar and model context using accepted/rejected prompts.
- Verify the WASM guest runtime build, trusted Wisp relay, browser compatibility, overlay and authenticated dispatch. The desktop extension route is retired. No live embedded provider behavior is confirmed.

No task is complete merely because a source file or planned workflow exists. Update this document with run/commit evidence as each verification is obtained.

## Desktop app (PR 24, merged 2026-12-07)

- State: `desktop/` (Compose Desktop, embedded Chromium via KCEF) and `shared/` `ProviderSession` + `ComposerScript` are on branch `claude/project-thread-j7pbko`, head c8024e2 (code at 83f8f91). CI on 83f8f91: desktop-test, desktop-package-smoke (.deb), shared-test, android-test, android-release-smoke, wasm-build, test, creativity-build all green. Sandbox: shared 12 + 5 tests, desktop AppFilesTest 6.
- Not verified: any launch on any OS; .msi and .dmg builds; sign-in, probe and send in the embedded browser; floating panel behaviour; security review (outstanding). Installers unsigned. Model not on desktop yet.
- Release: staged only, HereLiesAz/workflows#263 (`release-requests/pending/infinite-prompts-desktop-release.json`). Nothing tagged or published.
- Next: Az launches it (`./android/gradlew -p desktop run`) and gives the go-ahead; then fill target_sha and registry fields and move the profile live. Follow-ups: Android `ProviderHost` adopts `ProviderSession`; move `ModelStore`/`OrtDecoder` to `shared/` for the desktop model.

## Android WebView fixes (PR 33, merged 2026-12-07)

- State: pop-ups, blank-page recovery and floating overlay implemented on claude/project-thread-409u4t at 1b55af5. CI green on that head except android-release-smoke and desktop-package-smoke, still running when written; earlier failures were Kotlin compile errors, fixed.
- Unverified: any device behaviour (blank-page cause is a hypothesis; pop-up sign-in; layout).
- Next: Az tries a build on a device.

- Native orb image-review follow-up (2026-12-15): source implements a stable non-overlapping help strip, direct image drop targeting, signed prompt/image reviews, and persisted one-step undo. Full Android/Convey compilation, live-provider acceptance, model-quality evaluation and release remain unverified.

The Android app now pins `convey:0.10.1` and `conveyance-core:0.7.0`, and its Kotlin Compose compiler plugin is aligned to 2.5.0. The orb uses keyed custom provider/bookmark icons, a live provider-favicon backdrop with liquid morphs on identity changes, and independently tuned fill opacity. Provider entry, sign-in confirmation and both prompt dispatch paths are Conveyance Acts; dispatch/confirmation require the `provider.page` Gate and escort to its resolver when stale. The existing `PromptController.send` path remains the only dispatch path. CI and device acceptance for this upgrade are pending.
- **2026-12-31, Convey 0.10.1 userflow integration (in progress):** the app already consumed the latest release, so this is a usage upgrade rather than a dependency bump. The Android orb now restores placement with `rememberOrbState()`, liquid-morphs keyed arbitrary icons across provider/editor/feedback/image-review contexts, and exposes a long-press premise-only preview while preserving the normal explicit send action and the existing `PromptController.send`/composer-Gate boundary. CI and device acceptance pending.
