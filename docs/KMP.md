# Kotlin Multiplatform rewrite

Direction (Az, 2026-12-05): the PWA and Android are both written in Kotlin Multiplatform with Compose Multiplatform UI on both targets. Everything lands on `main` in small pull requests with CI green. Android local inference uses native ONNX Runtime (pinned 1.30.0) on the same pinned, vocabulary-trimmed LFM3-1.7B q4f16 model (900,061,184-byte weights); the model does not change. `extension/composer.mjs` stays JavaScript because it runs inside the provider page.

## Corrected design (Az, 2026-12-06)

No relay. The product is the Android app: a full-screen provider WebView (the live site, normal sign-in) with the prompt panel floating over it as a Compose sheet that can be hidden and shown. Compose and the WebView are siblings in one window, so touches outside the panel reach the site. `extension/composer.mjs` runs inside the provider page; the message-only `__infiniteHost` listener, probe-before-send, no automatic send and session invalidation are unchanged.

The Wisp relay and WASM Chromium guest exist only because a web page cannot embed or overlay another site. They are a PWA workaround, not part of the Android flow, and nothing on Android depends on them. The web target's future (grammar-only page pointing to the app, versus keeping the guest) is pending Az's decision; no Compose-for-web work starts until then.

## Rules

- A JavaScript module is deleted only after its Kotlin port passes the same cases. Ports move the tests first; both implementations run against the same expectations while they coexist.
- The existing Kotlin and JavaScript tests remain guards. AGENTS.md invariants hold for every port: fixed style suffix, no automatic send, probe before any send, session invalidation, reversible votes, preserved browser data and app identity.
- New workflow implementations go to HereLiesAz/workflows first (see `.github/WORKFLOW_POLICY.md`). Extending `ci.yml` stays within the CI exception.

## Layout

~~~text
shared/        Kotlin Multiplatform (jvm for Android, wasmJs for the web)
creativity/    existing Kotlin Multiplatform graph and synthesis library (to be absorbed)
android/       Android app, consumes shared/ through a Gradle composite build
desktop/       Compose Desktop app (Windows, macOS, Linux), consumes shared/ the same way; see DESKTOP.md
app/           web client (JavaScript), retired module by module
~~~

## Order and status

| Step | State |
| --- | --- |
| Android shell on main | done (#10) |
| `shared/` module with provider table, prompt rule, navigation and host rules; Android consumes it | done (#12) |
| Model pins and manifest parsing in `shared/` (`ModelManifest`, kotlinx-serialization-json) | done (#13); per-chunk hashing and install stay in Android `ModelStore` until a common SHA-256 is chosen |
| Grammar and feedback in `shared/` (`Grammar`, `GrammarData`, `Feedback`) | this change; `app/grammar.mjs` and `app/feedback.mjs` stay until the web client moves over, guarded by golden parity (`tests/grammar-golden.test.mjs`, `GrammarParityTest`) |
| Download evidence, evaluation study | pending |
| One workspace state machine behind a transport interface (`Workspace`, `WorkspaceTransport`, `WorkspaceEvent`) | this change; 15 `WorkspaceTest` cases port the JS Android workspace tests; `app/*-workspace.mjs` stay until the web client moves over (web target pending Az's decision) |
| Compose Multiplatform UI on web (Wasm) and Android | pending |
| Android native ONNX Runtime inference behind an `InferenceEngine` interface | `Lfm3Tokenizer`, `LocalPrompt`, `Sampler`, `LocalGenerator` in shared/ with golden parity (HF tokenizers, the pinned Jinja template, the JS prompt context); `OrtDecoder` and `LocalModelHost` on Android. Compile and ARM behavior unverified until CI and a device |
| Desktop app (Compose Desktop, embedded Chromium) with `ProviderSession` and `ComposerScript` moved into `shared/` | this change; see [DESKTOP.md](DESKTOP.md). Android's `ProviderHost` still carries its own copy of the probe/send rules and should adopt `ProviderSession` once its build can be verified. Model on desktop pending |
| Retire `app/*.mjs` UI and publish the Wasm bundle through `pages.yml` | pending |

Until the web client moves onto `shared/`, `app/providers.mjs` and `extension/providers.mjs` remain as copies, and `ProvidersDriftTest` fails on any difference.
