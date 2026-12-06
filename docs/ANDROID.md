# Android app

A native Kotlin shell (`android/`, application ID `com.hereliesaz.infiniteprompts`) that keeps the product invariant: the app is a prompt overlay on a visible, live image-provider browser. There is no relay and no separate control page: the provider site loads in the device's own WebView, you sign in normally, and the prompt panel floats over it. (The WASM Chromium guest and Wisp relay are a PWA-only workaround for a web page's inability to embed another site.)

## Why the overlay is a sheet

Android cannot pass touches through a WebView to another WebView beneath it, so a floating panel over the provider page would either block the page or be unreachable. The shell stacks two views instead:

~~~text
+-----------------------------+
| provider WebView            |  the real site; persistent sign-in; only a message-only result listener
|                             |
+-----------------------------+
| overlay WebView (bottom     |  the bundled PWA (app/), served from https://appassets.androidplatform.net
| sheet, 55%; "Hide prompts"  |  the only page that receives the native bridge
| collapses it to 148 dp)     |
+-----------------------------+
~~~

## What runs where

| Piece | Responsibility |
| --- | --- |
| [app/android-workspace.mjs](../app/android-workspace.mjs) | Same contract as `createBrowserWorkspace`: lock, confirm, send, session invalidation. Also routes blob "downloads" (favorites, study packets) to the share sheet |
| `MainActivity.kt` | Both views, navigation policy (HTTPS only), the composer probe loop, download observation |
| `ComposerScript.kt` | Builds the page script from the shared `extension/composer.mjs` (bundled as `composer.js`); the prompt is a quoted literal |
| [shared/](../shared/) `Providers` | Fixed provider ids, URLs, hosts and prompt rule, one Kotlin Multiplatform source also meant for the web client. Native code owns destinations; the overlay names only an id |
| `OverlayBridge.kt` | The sole native surface (`InfiniteAndroid`), validated, overlay origin only |
| `LocalContent.kt` | Serves bundled files and the verified model from one secure origin |
| `ModelStore.kt`; [shared/](../shared/) `ModelManifest` | Pinned LFM3 download, per-chunk and whole-file SHA-256 verification, resume |

## Flow

1. Choose a provider, **Open provider**. The real site loads in the upper view. Sign in there.
2. **I have signed in** runs the read-only probe: current HTTPS host must be the provider's, and exactly one visible, writable, empty composer must exist (polled for up to 10 seconds). Only then does the overlay unlock.
3. **Generate & send** or **Send current prompt** is one user action: native code re-checks the host, inserts the prompt, requires the composer to retain it (compared trimmed), and attempts one recognized submit click. There is no retry. A click is not evidence of an accepted generation.
4. Closing the browser, changing provider, a probe or send failure, or the page leaving the provider's site locks the overlay and discards the session.

Page-to-native results arrive through `WebViewCompat.addWebMessageListener`, restricted to the four provider origins, main frame only, and matched to the request in flight. The provider page cannot call the overlay bridge, and the overlay origin cannot navigate away. The listener is the one object injected into provider pages. It has no capabilities, but the page can see it and the request id, so a hostile page could forge a probe or send result; the composer logic also runs in the page, so its answers are self-reported (as in the WASM guest). Forgery can mislead the overlay about that site only; it grants nothing else. A security review of this boundary is still owed (see AGENTS.md).

## Local model

Grammar mode needs nothing. **Install local model** downloads the pinned LFM3 checkpoint (about 900 MB) from the immutable commit that holds `vendor/lfm3`, verifies every chunk and then every file against `scripts/model.py`'s pins, and marks the install complete only after all pass. An interrupted install resumes at the first unfinished chunk. Inference is the existing worker in the overlay WebView, so it needs WebGPU in the device's WebView; if absent, or if the model is not installed, generation falls back, visibly, to the grammar and nothing is sent automatically.

## Build

Requirements: JDK 17 or 21, Android SDK platform 36, Node/npm, Python 3 (for the concept graph), network access.

~~~sh
cd android
./gradlew :app:assembleDebug          # builds the site assets first (npm install, creativity graph)
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug -PskipGraph   # without the compiled concept graph; local modes then fall back to grammar
~~~

The build copies `app/` (without `browser-runtime/` and `sw.js`), `extension/composer.mjs`, the Transformers.js runtime and ONNX Runtime's WebGPU WASM into the APK. `model.py` does not copy `ort-wasm-simd-threaded.jsep.wasm`; the app must, so it does.

## Limits

- Unverified on a device or emulator: no Android runtime was available when this was written. Run the checks below before relying on it.
- Google sign-in refuses embedded WebViews, which can block Gemini. Other providers' sign-in flows are unverified.
- Provider DOMs change; the composer adapters fail closed rather than falling back to a generator. Midjourney prohibits automated interaction; this does not bypass login, CAPTCHAs or limits.
- Only image downloads from HTTPS URLs during a confirmed session are saved (Android's DownloadManager, public Downloads folder, with the page's cookies); everything else, including `blob:` downloads, is refused and reported as unobservable. Third-party cookies are enabled in the provider view because sign-in redirects need them.
- Prompts are limited to 8000 characters after provider formatting; refusals are reported at once rather than timing out.
- A 900 MB model is read into the WebView renderer's memory by Transformers.js; low-memory devices may kill it.
- Release signing and Play publication are not configured, and no workflow was added: automation must follow `.github/WORKFLOW_POLICY.md`.

## Device acceptance checklist

1. Install, open each provider, sign in, confirm, and see the overlay unlock only after the probe.
2. Send once from each provider; confirm no second submission occurs on failure.
3. Navigate the provider to another site after confirming; confirm the overlay locks.
4. Install the model, enable airplane mode, generate in an LFM mode (WebGPU permitting).
5. Export favorites; confirm the share sheet opens.
