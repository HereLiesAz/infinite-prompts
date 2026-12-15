# Testing and maintenance

## Automated checks

```sh
npm test
node --check app/app.mjs
node --check app/model-worker.mjs
node --check app/android-workspace.mjs
node --check app/sw.js
node --check extension/background.mjs
```

Android shell (JDK 17 or 21, Android SDK 36): `cd android && ./gradlew :app:testDebugUnitTest :app:assembleDebug`. The Android JVM tests cover the composer script, the model store (verified install and resume) and path safety; provider host matching and the model manifest are tested in the shared module (next paragraph); tests/android-shell.test.mjs fails if the native provider URLs or the model revision, weight size and digest drift from the web ones (provider hosts are checked only by the JVM tests, which `npm test` and CI do not run). On-device behavior is covered only by the checklist in [ANDROID.md](ANDROID.md).

Shared module (JDK 17 or 21): `gradle -p shared jvmTest compileKotlinWasmJs` (CI runs it with the Android wrapper: `android/gradlew -p shared --no-daemon jvmTest compileKotlinWasmJs`). `ProvidersCommonTest` covers navigation rules, exact host matching and the prompt rule; `ProvidersDriftTest` fails if `app/providers.mjs`, `extension/providers.mjs` or the composer adapter hosts differ from the shared table. The former Android `ProvidersTest` and `ModelManifestTest` moved here; `ModelManifestTest` parses the committed `vendor/lfm3/manifest.json` and rejects wrong revision, file set, weights, chunk names and malformed input with `IllegalArgumentException`.

`FeedbackTest` and `GrammarTest` port `feedback.test.mjs` and `grammar.test.mjs`; `GrammarParityTest` replays the seeded runs and scores committed in [tests/fixtures/grammar-golden.json](../tests/fixtures/grammar-golden.json) and requires identical premises, families and bit-identical scores. [grammar-golden.test.mjs](../tests/grammar-golden.test.mjs) fails if the fixture no longer matches the JavaScript; regenerate deliberately with `UPDATE_GOLDEN=1 node --test tests/grammar-golden.test.mjs` and review the diff.

The target [CI workflow](../.github/workflows/ci.yml) uses Node 22 and Python 3.12 and runs these commands with no model download. The original source baseline contains eight Node tests and two Python tests, counted from the four test files.

| Test file | Coverage |
| --- | --- |
| [grammar.test.mjs](../tests/grammar.test.mjs) | Exact suffix, all families, structural validity and sample diversity, exclusions, unknown family, routing |
| [model.test.mjs](../tests/model.test.mjs) | Explicit examples in all modes, larger adaptive context, bookmark separation, candidate filtering and suffix removal |
| [creativity.test.mjs](../tests/creativity.test.mjs) | Pair provenance, novelty-tier priority, vote influence and adapter contract |
| [creativity/tests/browser.test.mjs](../creativity/tests/browser.test.mjs) | Real Kotlin/JS export and production selection |
| [feedback.test.mjs](../tests/feedback.test.mjs) | Vote reversal/clearing, legacy migration, lexical generalization, exploration and changed grammar distribution |
| [feedback-ui.test.mjs](../tests/feedback-ui.test.mjs) | Actual application handlers, persistence, independent bookmarks and selection after editing/restoring/reload |
| [bridge.test.mjs](../tests/bridge.test.mjs) | Retired extension rejects dispatch and has no website permissions |
| [browser-workspace.test.mjs](../tests/browser-workspace.test.mjs) | Relay and frame validation, source checks, mandatory overlay visibility, login acknowledgment, composer probe, single submit request, stale session rejection and no alternative entry point |
| [android-workspace.test.mjs](../tests/android-workspace.test.mjs) | Android overlay contract through a fake native bridge: locked until ready plus probe, stale provider events, single send, rejection locking, close and leave invalidation, download filtering, formatted-length limit |
| [android-workspace-regression.test.mjs](../tests/android-workspace-regression.test.mjs) | Android overlay edge cases: 75 s request and probe timeouts, malformed and replayed native events, stale session numbers after relock, reopen/close races, panel toggle and re-expand on lock, download-unavailable, bridge detection, blob-to-share-sheet interception |
| [branding.test.mjs](../tests/branding.test.mjs) | Public title, installed name, unchanged manifest ID, extension and package names; added with branding correction |
| [test_model.py](../tests/test_model.py) | Chunk reconstruction, tampering, preservation of previous output, wrong weight manifest |

The initial [GitHub CI run](https://github.com/HereLiesAz/infinite-prompts/actions/runs/47061989875) completed successfully. These tests do not exercise actual browser inference, service worker caching, the full vendoring/build pipeline or authenticated provider DOM interactions.

## Manual acceptance

Record device, browser, model revision, deployment commit and actual results. Verify installation, a locked browser-first surface, actual provider loading, manual guest login, composer confirmation, overlay above the still-visible site, editable core, export, favoriting/unfavoriting/restoring, independent plus/minus toggles, reversing/clearing votes, persistence after reload, and grammar generation without loading LFM assets while the provider is connected. Verify a fresh local-model download from the same origin, all three inference modes, fallback on unsupported WebGPU, successful repeated inference, and offline inference after reload with network disabled. Observe network requests, browser storage, memory and errors. Verify the full site artifact size rather than assuming the weight-file size is the whole site.

Test provider switching, closing, failed relay, failed composer probes, and stale generation invalidation. Test the read-only probe before an explicitly requested fill-and-submit, checking destination and exact text. On Android, position the orb over the prompt field and confirm; test an unrecognized text composer, a miss, a nonempty field, a changed target, and ambiguous submit controls. Check the original orb center and caption alignment at both horizontal edges and the panel/dialog below the orb at the top edge. `tests/composer-target.test.mjs` exercises the fixed adapter with a simulated DOM; it does not establish live provider or device behavior. Do not run paid or prohibited provider actions just to obtain a green test. Verify that nonempty drafts and unexpected destinations stop the bridge; report a click as unconfirmed until the provider confirms acceptance.

Evaluate artistic variety separately using independent image samples and the same suffix/settings. A passing structural test does not establish visual entropy or emotional coherence.

## Maintenance

Inspect the current code before documenting behavior or adding functions. Search existing implementations and callers before introducing new ones. Keep documentation and invariants synchronized. Use independent expected values in tests. Before marking a task complete, verify a production caller outside tests. Keep one feature per thread and durable state in the repository. Run a cold independent GLEE audit before substantial pushes; verify findings against code. When unavailable, disclose the missing audit rather than recording a false pass. Report changed paths from the actual Git worktree or commit diff.

The wasm-build CI job builds the real pinned frame without model weights. Manual acceptance must additionally verify VM boot, network relay, provider navigation, guest login, overlay visibility, composer filling and an explicitly requested submit; automated tests do not establish these outcomes.

The creativity-build CI job verifies common JVM tests, Wasm compilation and the real compiled JS adapter independently of LFM weights. Graph tests check explicit bridge constraints, observed reuse, real vector distance, corpus ingestion, export and synthesis contracts; aesthetic merit is outside these checks.

The creativity build also verifies real encoder inference against related/unrelated sentences. Compiled JS tests independently check orthogonal/identical vector distances, actual vector normalization and coverage, and the production adapter; pure JS tests verify that absent vector catalogs fail rather than silently degrading semantic evidence.

Graph explorer tests exercise the production projection, exact-core matching, and controller interaction; manual acceptance should inspect long labels, keyboard navigation, selection, and the mobile scrollable overlay. Its scores come from the compiled ranking, not a second graph algorithm.

Build-script tests cover supported JDK selection, bounded retry of transient Gradle dependency HTTP errors, and immediate propagation of compiler failures.

Study tests check balanced arms, identical local-model mode, frozen feedback, failure accounting, blind packet separation and review hash binding. Download tests cover CDP completion/cancellation, exact frame identity, deduplication, manual attribution and explicit-vote precedence. Actual guest-browser observation and real image study remain manual acceptance tasks. See [artistic evaluation](ART_EVALUATION.md).

Android bookmark/chunk controls: open Places, verify provider and saved-page icons persist across menu opens and refresh on a successful reload. Check fallback for an unavailable icon. Long-press a suffix chip, verify all delete buttons and the check appear, drag in both directions and across a scroll boundary, delete a chip, and finish. Verify order survives restart, normal taps still toggle inclusion, + reuses the premise box, check saves a valid chunk or cancels blank input, invalid duplicates stay editable, and the original premise and suffix are not overwritten. `BookmarkIconsTest`, `SuffixChunksTest`, `PromptControllerTest` and `OrbActionsTest` cover origin restrictions, list persistence and the no-send entry mode; real touch and live favicon behavior require device testing.

Android feedback acceptance: confirm a composer, then drag the orb onto a loaded generated image, an icon, a covered image, and blank space. Check that only the image opens the anchored review pill and +/−, including at screen edges; identify its original dispatch, save a reason, reload, target the same resource, reverse or clear the vote, and undo after restart. Check history editing, review-only actions, no send on review submission, unchanged provider viewport across sign-in, and stale page replies. `tests/composer-image.test.mjs` covers normalized hit testing and changed resources with synthetic DOM fixtures; `DownloadEvidenceTest`, `FeedbackTest`, `PromptControllerTest`, `OrbActionsTest`, `LaunchTest`, and Convey's `OrbShellDesktopTest` cover the evidence and UI contracts. Real provider/device behavior still needs device acceptance.
