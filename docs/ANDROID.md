# Android app

A native Kotlin shell (`android/`, application ID `com.hereliesaz.infiniteprompts`) that keeps the product invariant: the app is a prompt overlay on a visible, live image-provider browser. There is no relay and no separate control page: the provider site loads in the device's own WebView, you sign in normally, and the prompt panel floats over it. (The WASM Chromium guest and Wisp relay are a PWA-only workaround for a web page's inability to embed another site.)

## Layout

The provider page fills the window under a slim provider bar, and the prompt panel floats over it:

~~~text
+-----------------------------+
| provider bar (Compose)      |  provider picker, Open/Close, "I have signed in", Hide/Show prompts, status
+-----------------------------+
| provider WebView            |  the real site, full height; persistent sign-in; only a message-only result listener
|                             |
|  +-----------------------+  |
|  | prompt panel          |  |  Compose bottom sheet floating over the page, after the console sheet and orb of HereLiesAz/ideaz (`PanelSheet.kt`): half height from launch, handle taps or drags between peek, half and full, hide leaves a draggable orb that restores it; send controls disabled until sign-in is confirmed
|  | (Compose)             |  |  and the composer probe passes; "Hide prompts" removes it and exposes the whole site
|  +-----------------------+  |
+-----------------------------+
~~~

Compose and the WebView are siblings in one window, so touches outside the panel reach the site. There is no second WebView, no bundled web client and no native bridge object for any page.

## What runs where

| Piece | Responsibility |
| --- | --- |
| [shared/](../shared/) `Workspace`, `WorkspaceTransport`, `WorkspaceEvent` | The one state machine: lock, confirm, send, 75 s timeout, session invalidation. Ported from `app/android-workspace.mjs` (still guarding the web client until it moves) |
| [shared/](../shared/) `PromptController` | Everything the panel does: generation, favorites, reversible votes, download attribution, the single dispatch path; persists under the PWA's `otherwise.*` keys |
| [shared/](../shared/) `DownloadEvidence`, `EvaluationStudy`, `Grammar`, `Feedback` | Ported pure logic with golden parity against the JavaScript |
| `PromptScreen.kt` | The Compose UI over `PromptController.state`; no logic of its own. The page and convey's orb (`compose.conveyance.orb`, lifted from IDEaz): the orb is a menu and a dialog and is the whole interface; its face is the app icon. The dialog (`OrbDialogContent.kt`, convey's `OrbDialog`) holds a premise text area, which opens on a freshly generated premise (never sent), and, under it, chips of saved suffix chunks (tap one to put it in the suffix or take it out; the standard suffix is pre-split into four; press + beside the chips to temporarily reuse the premise field for a new chunk; the check saves it (blank cancels), restoring the untouched premise; hold a chip to enter management, then use each x to delete or drag horizontally to reorder, and press the check to finish; saved chip order persists separately from the authored suffix) above a suffix text area (the style suffix added to every premise, persisted; blank means the standard `Grammar.SUFFIX`; each dispatch keeps the suffix it was sent with, so download evidence still ties an image to its exact prompt); tapping the text area swaps the orb's buttons for prompt generation. A caption (`guidance`) says what to do when the page is blank, loading, waiting on sign-in, or reviewing images. It occupies a stable measured strip above the provider viewport rather than covering website controls; changing sign-in state does not resize the viewport used by the composer target |
| `OrbActions.kt` | The pertinent-actions table: `orbActions(OrbContext)` returns only what applies now, Hero first. Anything unusable at the moment is not offered (Back with no history, Send current without a premise, model actions without a model, Run study when locked). The star opens the places: one button per linked image generator (its cached favicon, falling back to a monogram), then the user's saved pages (`Bookmarks`, https only, browse-only: no composer, nothing is ever sent to them), then Save this page. There is no Close button; tapping the orb closes the menu. While the text area has focus the orb offers `generationActions`: Another premise, Send current, Keep/Like/Dislike, source, mechanism, model, downloads, study. Downloads are Link (newest download to newest sent prompt) and Remove; the study is Run (defaults, current provider, version `unspecified`) and two exports. Unit-tested without a screen |
| `Theme.kt` | The IDEaz palette and the one `ConveySystem` |
| `ProviderHost.kt` | The provider WebView and the `WorkspaceTransport`: navigation policy (HTTPS only), sign-in pop-up windows, blank-page detection, composer probe loop, send, download observation |
| `MainActivity.kt` | Wires host, controller and screen; back navigation; the share sheet for exports |
| `ComposerScript.kt` | Builds the page script from `extension/composer.mjs` (bundled as `composer.js`); the prompt is a quoted literal |
| [shared/](../shared/) `Providers` | Fixed provider ids, URLs, hosts and prompt rule. Native code owns destinations; the UI names only an id |
| `LocalModelHost.kt`, `OrtDecoder.kt` | Install and load lifecycle; ONNX Runtime session and per-layer state (`OrtEngine`) |
| `ModelStore.kt`; [shared/](../shared/) `ModelManifest` | Pinned LFM3 download, per-chunk and whole-file SHA-256 verification, resume |

## Flow

1. The app opens the selected provider at launch (**Open provider** reopens it after Close or a provider change). The real site loads full-screen under the provider bar, with the orb already on it; locked, it offers only Open provider, I have signed in and Places. Sign in there.
2. Drag the orb inside the provider's empty prompt input after signing in, tap the orb, then **I'm signed in**. The read-only probe uses the circle's center (not the check button or menu) to hit-test the live browser viewport, including a user-selected editable text field when the fixed provider selectors no longer match. The HTTPS host and an empty, visible, writable field are still required; no other field is substituted. Only then does the orb offer Generate, Prompt and Send. The selected point and the probe's page/element identity are rechecked before a send; if the composer moves away or changes, reposition the orb and confirm again.
3. The orb's **Generate and send** or **Send current prompt** is one user action: native code re-checks the host, inserts the prompt, requires the composer to retain it (compared trimmed), and attempts one recognized submit click in the selected field's own container. If that control cannot be identified unambiguously, the text is left for manual submission and the overlay relocks. There is no retry. A click is not evidence of an accepted generation.
4. Closing the browser, changing provider, a probe or send failure, or the page leaving the provider's site locks the overlay and discards the session.

Page-to-native results arrive through `WebViewCompat.addWebMessageListener`, restricted to the four provider origins, main frame only, and matched to the request in flight. The listener is the one object injected into provider pages. It has no capabilities, but the page can see it and the request id, so a hostile page could forge a probe or send result; the composer logic also runs in the page, so its answers are self-reported (as in the retired WASM guest). Forgery can mislead the overlay about that site only; it grants nothing else. A security review of this boundary is still owed (see AGENTS.md).

## Local model

Source "Patterns" (grammar) needs nothing. Source "On-device model" generates a premise with the pinned LFM3 q4f16 checkpoint on native ONNX Runtime (pinned 1.30.0). The user installs the model explicitly (about 900 MB, per-chunk and whole-file SHA-256, resumable; mind mobile data), then `LocalModelHost` loads it off the main thread behind the shared `InferenceEngine`. Without an installed model the on-device source fails visibly; it never falls back to patterns or a remote service. `OrtDecoder.kt` carries the per-layer conv and KV state between steps (fp16 in and out). Graph-guided modes return later and need the creativity engine on the JVM. ARM execution, speed and memory are unverified: only the x86 spike has run this graph.

## Build

Requirements: JDK 17 or 21, Android SDK platform 36, network access. No Node or Python is needed for the app.

~~~sh
cd android
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleRelease :app:bundleRelease   # unsigned unless the release workflow injects the key
~~~

The only web asset packaged is `extension/composer.mjs` as `composer.js`. Versions come from the repository's `version.properties` (`a.b.c.d`); the central release workflows pass `-PversionCodeOverride` and `-PversionNameOverride`, and signing is injected through `KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`. The repository root carries a `gradlew` shim that delegates to `android/gradlew`: the central workflows run `chmod +x gradlew` at the root before the profile's own `cd android && ./gradlew ...` build, and the first release run (workflows run 47769368757) failed there for want of that file.

## Pop-ups and blank pages

- The page may open windows (`setSupportMultipleWindows`, `javaScriptCanOpenWindowsAutomatically`, third-party cookies on). `onCreateWindow` hosts the pop-up in a second WebView above the page ("Sign in", with Close); `window.close()` (`onCloseWindow`) or Back closes it. The pop-up is HTTPS-only, has the page's cookies, and has no native listener, so it can message nothing. One pop-up at a time.
- A plain-http redirect (common in sign-in chains) is reloaded as https, not dropped; other non-https schemes are refused. The page's file picker (`onShowFileChooser`) opens the system chooser, and cookies are flushed after every page so sign-in survives the process.
- The workspace's status and failures reach the user as a system toast (the orb has no text area); the orb-only rewrite had left them invisible. `X-Requested-With` is suppressed (empty allow-list) so Google sign-in is less likely to refuse the embedded view; unverified on a device.
- Page host: `GeckoProviderHost` (GeckoView, Firefox's engine) is the default; `ProviderHost` (system WebView) is the fallback if the engine fails to start and the host under test. Both implement `PageHost`. Gecko gives passkeys (needs Google Play Services), Google sign-in, pop-ups, redirects and service workers.
- Composer in Gecko: a built-in WebExtension (`android/app/gecko-ext`, assembled with `extension/composer.mjs` by `syncGecko`) runs the adapters as a content script on the provider origins and talks to the host over native messaging (`infiniteHost`). `GeckoExtensionTest` pins the manifest to `Providers.allOrigins`.
- Size: the APK ships arm64-v8a and x86_64 only; GeckoView adds roughly 100 MB per ABI.
- Not verified: nothing here has run on a device. WebView limits: WebAuthn is off and PWA install, standalone display and web push are unavailable.
- The user agent drops the `; wv` and `Version/x.x` markers, which Google sign-in and bot checks use to refuse or blank embedded WebViews.
- A page is reported blank when the main frame errors, the renderer dies, or (12 s and 30 s after load starts) it has no visible text and almost no elements. The workspace locks and says: "The page is blank. Close the app completely, then open it again. Or try Retry." Retry opens the provider again in a fresh WebView. Close also builds a fresh WebView (reusing one after `about:blank` is the suspected cause of the blank page on reopen; unconfirmed on a device).

## Limits

- Unverified on a device or emulator: no Android runtime was available when this was written. Run the checks below before relying on it.
- Google sign-in refuses embedded WebViews, which can block Gemini. Other providers' sign-in flows are unverified.
- Provider DOMs change; the composer adapters fail closed rather than falling back to a generator. Midjourney prohibits automated interaction; this does not bypass login, CAPTCHAs or limits.
- Only image downloads from HTTPS URLs during a confirmed session are saved (Android's DownloadManager, public Downloads folder, with the page's cookies); everything else, including `blob:` downloads, is refused and reported as unobservable. Third-party cookies are enabled in the provider view because sign-in redirects need them.
- Prompts are limited to 8000 characters after provider formatting; refusals are reported at once rather than timing out.
- A 900 MB model on low-memory devices remains a hazard once native inference lands.
- Release automation must follow `.github/WORKFLOW_POLICY.md`: the release workflows live in HereLiesAz/workflows and are requested in `.github/workflow-request.yml`; nothing is published without Az's go-ahead.

## Device acceptance checklist

1. Install, open each provider, sign in, drag the orb into the empty prompt input, and confirm. Check that a drop outside the input, a nonempty draft, or a changed field does not unlock/send. Check both left and top edges: the hint, actions, and editor must reverse into available room without moving the orb. Scroll the editor when the available side is short.
2. Send once from each provider; confirm no second submission occurs on failure.
3. Navigate the provider to another site after confirming; confirm the overlay locks.
4. Choose "On-device model", install the model, enable airplane mode, generate. Record load time, tokens per second and peak memory; this is the unverified ARM run.
5. Export favorites; confirm the share sheet opens.


## Launch test

`LaunchTest` (Robolectric, API 34, part of `:app:testDebugUnitTest` in CI) starts the real `MainActivity` and fails on a blank launch: one WebView in the window, the provider bar and the prompt panel present, the provider opened without a tap, send controls disabled while locked, and the panel shrinking to a peek, hiding to the orb and coming back. It cannot prove that a site renders or that sign-in works; that needs a device.

## Startup

`MainActivity` draws a plain View screen ("Starting…") before anything else, then starts the WebView, the controller and the Compose UI after the first frame. If that startup throws, the screen shows the exception instead of going black. ONNX Runtime's `TelemetryInitializer` provider is removed in the manifest (it loaded the native library and started a telemetry HTTP client at process start); the app's own theme opts out of forced dark. R8 is off until a release build has been launched on a device.

0.1.2 showed a fully black window (pixels exactly 0,0,0, not the app's #191919). The cause was never confirmed; these are the removals of every suspect that could be removed without a device.

### Bookmark icons

`BookmarkIcons` caches decoded raster icons by HTTPS origin in private app cache storage. Opening Places loads missing entries once; a successful main-page load refreshes that origin, including a reload. WebView may supply its decoded favicon; Gecko uses anonymous same-origin `/favicon.ico` or a declared public root-page icon. Invalid or unsupported icons retain the previous icon, or the monogram. No new extension permission, browser cookies, third-party service, or composer message path is introduced.

### Reversible image and prompt feedback

After confirming the provider composer, drag the orb onto a generated image in the live page. On completed drag the same normalized viewport point is hit-tested read-only. A loaded visible substantial `img` opens the orb's anchored text pill and +/− actions; a miss retains normal orb behavior. Pick a sentiment and optionally type a review. The first time a resource is rated, explicitly select its originating dispatch from that provider's recorded prompts. Existing linked ratings restore their sentiment and review when the same resource is targeted. The pill's submit and +/− persist the current signed review locally, never dispatch a prompt. Closing abandons unsaved draft text. The Review feedback action also lets users revise/clear historical photo votes and written reviews, and rate or explain the current and historical premises. Undo last feedback change restores the previous record even after restart. The browser bridge returns only a SHA-256 fingerprint of provider origin plus resource URL (not image bytes or the raw URL); changed resource URLs may appear as a different image. CSS backgrounds, canvas-rendered images, covered images and images outside the recognized main-frame provider are not supported by this hit test. No picker, download, new browser permission or broad media permission is required. A photo without known originating dispatch cannot enter the preference ledger. Explicit premise votes override photo-majority votes; a tie is neutral. Prompt explanations and image reviews condition future local-model inference separately; the pixels do not enter the model, and grammar mode still uses the signed lexical preference evidence. Clearing or undoing feedback removes its corresponding future influence. The PWA controls are unchanged.
