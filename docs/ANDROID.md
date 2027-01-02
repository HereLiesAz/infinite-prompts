# Android app

A native Kotlin shell (`android/`, application ID `com.hereliesaz.infiniteprompts`) that keeps the product invariant: the app is a prompt overlay on a visible, live image-provider browser. There is no relay and no separate control page. The provider site loads in GeckoView (the device WebView is the fallback), you sign in normally, and a floating orb is the whole prompt interface. (The WASM Chromium guest and Wisp relay are a PWA-only workaround for a web page's inability to embed another site.)

## Layout

~~~text
+-----------------------------+
| guidance strip              |  what to do now; a stable height, never covering the page
+-----------------------------+
| provider page               |  the real site; persistent sign-in; results come back over a message-only channel
|                      (orb)  |  the orb: actions and the premise dialog; draggable
+-----------------------------+
~~~

There is no provider bar, bottom sheet or panel: locked or unusable actions are not offered (see the conflict with AGENTS.md recorded in [status](STATUS.md)). No web client is bundled and no page gets a native object with any capability. Before a send or a generate-and-send, the keyboard is dismissed and the viewport left to settle, because the composer target is a fraction of the page's viewport.

## Library versions and orb capabilities

The Android shell pins **convey 0.10.1** and **conveyance-core 0.7.0** from JitPack, and aligns its Kotlin Compose compiler plugin to **2.5.0**, the metadata baseline used by both artifacts. The former supplies the orb renderer; the latter supplies the semantic `Act` and `Gate` model. These exact versions are also the versions used together by convey 0.10.1 itself.

The orb uses the full 0.10.1 icon pipeline: `rememberOrbState()` restores its dropped position, and its center is an `OrbIcon.Vector`: the app mark (`res/drawable/ic_orb.xml`, the launcher foreground as a one-colour icon) at rest; a text-edit icon over a text box (once the page can be, or has been, confirmed); a photo icon over an image (once confirmed); a task icon while the premise editor, feedback or image review is open. The library liquid-morphs between them. What is under the orb comes from a read-only hit test (`underOrb` in `extension/composer.mjs`) that answers only `text`, `image` or `none`. The provider page declares the active icon with `Modifier.orbBackdrop`, and the orb fill is transparent (the rim, icon and action buttons are not). The orb also inherits Convey's keyboard and assistive-technology movement, Escape/back dismissal, and stable icon identity. The ready-state Generate & send hero has a long-press alternative, Generate a premise only, which opens a preview without dispatch; its ordinary press remains the explicit send action. Provider entry, sign-in confirmation, Generate & send, and Send current are declared as Conveyance Acts. Dispatch and confirmation carry a `provider.page` Gate; a stale or missing composer target is refused and escorted to that resolver instead of silently sending.

## What runs where

| Piece | Responsibility |
| --- | --- |
| [shared/](../shared/) `Workspace`, `WorkspaceTransport`, `WorkspaceEvent` | The one state machine: lock, confirm, send, 75 s timeout, session invalidation. First ported from a JavaScript Android overlay that has since been deleted; the web client has its own machine in `app/browser-workspace.mjs` |
| [shared/](../shared/) `PromptController` | Everything the panel does: generation, favorites, reversible votes, download attribution, the single dispatch path; persists under the PWA's `otherwise.*` keys |
| [shared/](../shared/) `DownloadEvidence`, `EvaluationStudy`, `Grammar`, `Feedback` | Ported pure logic with golden parity against the JavaScript |
| `PromptScreen.kt` | The Compose UI over `PromptController.state`; the sole dispatch path remains `PromptController.send`. The page and convey 0.10.1 orb (`compose.conveyance.orb`, lifted from IDEaz): the orb is a menu and a dialog and is the whole interface; `rememberOrbState()` restores placement, its center is the app mark, or the icon of what it is over or doing. The dialog (`OrbDialogContent.kt`, convey's `OrbDialog`) holds a premise text area, which opens on a freshly generated premise (never sent). As soon as the editor opens, the orb's Hero becomes **Send prompt** and sends exactly the premise currently in the editor; it does not generate a replacement. The editor stays open after sending, leaving that premise available to send again or edit. While a send is in flight, the Hero shows **Sending** and no second send action is offered. **Another premise** remains a separate secondary action. This state applies before the text field receives focus, so the background **Generate and send** action cannot accidentally replace the edited premise. Under the premise field are chips of saved suffix chunks (tap one to put it in the suffix or take it out; the standard suffix is pre-split into four; press + beside the chips to temporarily reuse the premise field for a new chunk; the check saves it (blank cancels), restoring the untouched premise; hold a chip to enter management, then use each x to delete or drag horizontally to reorder, and press the check to finish; saved chip order persists separately from the authored suffix) above a suffix text area (the style suffix added to every premise, persisted; blank means the standard `Grammar.SUFFIX`; each dispatch keeps the suffix it was sent with, so download evidence still ties an image to its exact prompt). A caption (`guidance`) says what to do when the page is blank, loading, waiting on sign-in, or reviewing images. It occupies a stable measured strip above the provider viewport rather than covering website controls; changing sign-in state does not resize the viewport used by the composer target |
| `OrbActions.kt` | The pertinent-actions table: `orbActions(OrbContext)` returns only what applies now, Hero first. Anything unusable at the moment is not offered (Back with no history, Send current without a premise, model actions without a model, Run study when locked). The star opens the places: one button per linked image generator (its cached favicon, falling back to a monogram), then the user's saved pages (`Bookmarks`, https only, browse-only: no composer, nothing is ever sent to them), then Save this page. There is no Close button; tapping the orb closes the menu. Long-pressing the ready-state Generate & send hero invokes its separate Generate a premise only action; it opens the editor with a preview and never calls dispatch. While the premise editor is open the orb offers `generationActions`: Send prompt as the Hero, Another premise as a secondary action, then Keep/Like/Dislike, source, mechanism, model, downloads, and study. Downloads are Link (newest download to newest sent prompt) and Remove; the study is Run (defaults, current provider, version `unspecified`) and two exports. Unit-tested without a screen |
| `Theme.kt` | The IDEaz palette and the one `ConveySystem` |
| `GeckoProviderHost.kt`, `ProviderHost.kt` | The page host (GeckoView by default, WebView as fallback) and the `WorkspaceTransport`: navigation policy (HTTPS only), sign-in pop-ups, blank-page and load-failure detection, composer probe, send, downloads through `ImageSaver` |
| `MainActivity.kt` | Wires host, controller and screen; back navigation; the share sheet for exports |
| `ComposerScript.kt` | Builds the page script from `extension/composer.mjs` (bundled as `composer.js`); the prompt is a quoted literal |
| [shared/](../shared/) `Providers` | Fixed provider ids, URLs, hosts and prompt rule. Native code owns destinations; the UI names only an id |
| `LocalModelHost.kt`, `OrtDecoder.kt` | Install and load lifecycle; ONNX Runtime session and per-layer state (`OrtEngine`) |
| `ModelStore.kt`; [shared/](../shared/) `ModelManifest` | Pinned LFM3 download, per-chunk and whole-file SHA-256 verification, resume |

## Flow

1. The app opens the selected provider at launch. The page loads with the orb on it; locked, the orb offers only what can be done now, such as Open provider, I'm signed in and Places. Sign in there.
2. Drag the orb inside the provider's empty prompt input after signing in, tap the orb, then **I'm signed in**. The read-only probe uses the circle's center (not the check button or menu) to hit-test the live browser viewport, including a user-selected editable text field when the fixed provider selectors no longer match. The HTTPS host and an empty, visible, writable field are still required; no other field is substituted. Only then does the orb offer Generate, Prompt and Send. The selected point and the probe's page/element identity are rechecked before a send; if the composer moves away or changes, drop the orb on the box again. Before confirmation, dropping on a text box opens the orb at the check. After confirmation, dropping the orb on an empty text box re-runs the probe there and, if it passes, makes it the send target (providers move the composer once a conversation starts); a failed probe keeps the previous target.
3. Outside the editor, the orb's **Generate and send** is one user action. Opening the premise editor immediately changes the Hero to **Send prompt**, which dispatches the current edited premise without regenerating it; the editor stays open after sending so the same premise can be reused. While sending, only the **Sending** progress action is offered. **Another premise** is a distinct secondary action. Long-pressing Generate and send outside the editor instead opens a premise-only preview and never dispatches. A normal press on either send Hero is still one explicit user action: native code re-checks the host, inserts the prompt, requires the composer to retain it (compared trimmed), and attempts one recognized submit click in the selected field's own container. If that control cannot be identified unambiguously, the text is left for manual submission and the overlay relocks. There is no retry. A click is not evidence of an accepted generation.
4. Changing provider, a probe or send failure, or the page leaving the provider's site locks the overlay and discards the session. After leaving the site, loading a page back on it offers sign-in confirmation again.

Page-to-native results arrive, on the default GeckoView host, through the built-in extension's native messaging (`infiniteHost`), and on the WebView fallback through `WebViewCompat.addWebMessageListener` (`__infiniteHost`); both are restricted to the four provider origins, main frame only, and matched to the request in flight. Neither channel has any capability beyond carrying a result. The composer logic runs with the page, so its answers are self-reported, and a hostile page could mislead the overlay about that site only. A security review of both boundaries is still owed (see AGENTS.md).


## Image downloads and browser display mode

The existing single-image downloader remains the source of truth: downloads are initiated through the provider's own visible controls and accepted only when the browser reports an HTTPS image response. The saved response is validated and copied either to Android Downloads (default) or to a folder the user explicitly selects with the Storage Access Framework. The folder grant is persisted by URI. No media-read permission or `MANAGE_EXTERNAL_STORAGE` permission is requested; the app does not scan the user's gallery.

The provider action menu can switch the current provider between mobile and desktop presentation. GeckoView changes both its user-agent mode and viewport mode (desktop viewport is 980 CSS px); the WebView fallback changes its user-agent and wide-viewport settings. The preference is stored per provider. Switching reloads the current URL, preserves the engine's cookie store, and invalidates composer authorization, so the user must confirm sign-in and pass the normal read-only composer probe again.

### Site downloader learning status

The Android downloader uses a separate GeckoView WebExtension native-messaging channel named `infiniteAutomation`; the existing `infiniteHost` composer channel and its message contract are unchanged. The user first opens the image listing, enters **Learn this site's downloader** from the orb, then performs two ordinary downloads and returns to that same listing after each. Navigation before selecting the first image is rejected so both samples begin from the same stable state. The observer captures only trusted clicks on eligible interactive elements, bounded semantic attributes and ancestry, coarse page-state booleans (including focused single-image and menu-visible states), and native-confirmed download completion. It does not capture typed values, credentials, form contents, page text, URLs, CSS selectors, or coordinates. Capture and inferred workflows are memory-only, provider-origin scoped, bounded, cancellable, and discarded on backgrounding, provider departure, timeout, or session replacement.

The two traces are compared by a pure inference model. It requires one replaceable image target, one user action tied to the native download event, matching page-state transitions, two completed downloads, and the observed return from the image-focused view. A labeled or unlabeled close control is accepted only after its click is followed by the original coarse listing state; browser Back is also confirmed against that state, with history-length changes ignored. Clearly labeled navigation/menu actions are represented as separate typed steps; one otherwise-unlabeled control may be inferred as the download action only when it is the unique control between image selection and the native download completion. Any ambiguity fails closed.

After learning, the orb is the page-targeting tool. Drop it onto a third image to obtain a unique semantic descriptor and run calibration. The extension hit-tests the orb's one-shot viewport point and returns a bounded semantic target with up to four semantic ancestors. The point is discarded and never enters the workflow. The third-image run activates only the typed learned steps, verifies the focused/listing page states, and is considered successful only after a non-empty image has been saved through the native browser download callback.

After calibration, choose **Select images for batch**, then drop the orb onto each image to add it. The app rejects ambiguous targets, duplicates, and the original learning-sample target. Batch execution is sequential: open the selected image, replay the observed navigation/menu steps, activate the learned download control, wait for the native image save, return to the listing, and verify the listing state before advancing. A failed item pauses with retry, skip, or cancel; it never silently advances. Trusted page interaction or browser Back during replay also pauses the run to prevent unrelated downloads from being attributed to the current item. The site downloader remains the only download path. Synthetic DOM activation is not proof of a download, and there is no direct-URL fallback. Sites requiring trusted user activation or a stable semantic locator may be unsupported.

This is GeckoView-only. The WebView fallback does not expose the automation channel; existing single-image downloads continue to work in both hosts. The initial threat model is in [ANDROID_DOWNLOAD_AUTOMATION_THREAT_MODEL.md](ANDROID_DOWNLOAD_AUTOMATION_THREAT_MODEL.md). PR #58 carries this implementation as a draft pending CI and device verification.

The WebView fallback does not expose this automation channel, so downloader learning is currently GeckoView-only. Existing single-image downloads work in both hosts. The separate automation protocol is documented in [the Android download automation threat model](ANDROID_DOWNLOAD_AUTOMATION_THREAT_MODEL.md).

## Local model

Source "Patterns" (grammar) needs nothing. Source "On-device model" generates a premise with the pinned LFM3 q4f16 checkpoint on native ONNX Runtime (pinned 1.30.0). The user installs the model explicitly (about 900 MB, per-chunk and whole-file SHA-256, resumable; mind mobile data), then `LocalModelHost` loads it off the main thread behind the shared `InferenceEngine`. Install and Load are offered in every source mode, and model and study progress and failures are shown as toasts. Without an installed model the on-device source fails visibly; it never falls back to patterns or a remote service. `OrtDecoder.kt` carries the per-layer conv and KV state between steps (fp16 in and out). Graph-guided modes return later and need the creativity engine on the JVM. ARM execution, speed and memory are unverified: only the x86 spike has run this graph.

## Build

Requirements: JDK 17 or 21, Android SDK platform 36, network access. No Node or Python is needed for the app.

~~~sh
cd android
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleRelease :app:bundleRelease   # unsigned unless the release workflow injects the key
~~~

The web assets packaged are `extension/composer.mjs` (as `composer.js`, and inside the Gecko extension); the concept catalog from `creativity/data/graph` is packaged too. Versions come from the repository's `version.properties` (`a.b.c.d`); the central release workflows pass `-PversionCodeOverride` and `-PversionNameOverride`, and signing is injected through `KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`. When `KEYSTORE_FILE` is set, `assembleRelease` and `bundleRelease` first run the unit tests, `LaunchTest` included. The repository root carries a `gradlew` shim that delegates to `android/gradlew`: the central workflows run `chmod +x gradlew` at the root before the profile's own `cd android && ./gradlew ...` build, and the first release run (workflows run 47769368757) failed there for want of that file.

## Pop-ups and blank pages

- On the WebView fallback the page may open windows (`setSupportMultipleWindows`, third-party cookies on). `onCreateWindow` hosts the pop-up in a second WebView above the page ("Sign in", with Close); `window.close()` or Back closes it. The pop-up is HTTPS-only, has the page's cookies, and has no native listener. One pop-up at a time.
- A plain-http redirect (common in sign-in chains) is reloaded as https, not dropped; other non-https schemes are refused. The page's file picker (`onShowFileChooser`) opens the system chooser, and cookies are flushed after every page so sign-in survives the process.
- The workspace's status and failures reach the user as a system toast (the orb has no text area); the orb-only rewrite had left them invisible. `X-Requested-With` is suppressed (empty allow-list) so Google sign-in is less likely to refuse the embedded view; unverified on a device.
- Page host: `GeckoProviderHost` (GeckoView, Firefox's engine) is the default; `ProviderHost` (system WebView) is the fallback if the engine fails to start. Both implement `PageHost`. If the built-in composer extension fails to install, the site still loads, locked, and Retry installs it again.
- Composer in Gecko: a built-in WebExtension (`android/app/gecko-ext`, assembled with `extension/composer.mjs` by `syncGecko`) runs the adapters as a content script on the provider origins and talks to the host over native messaging (`infiniteHost`). `GeckoExtensionTest` pins the manifest to `Providers.allOrigins`.
- Size: the APK ships arm64-v8a and x86_64 only; GeckoView adds roughly 100 MB per ABI.
- Not verified: nothing here has run on a device. WebView limits: WebAuthn is off and PWA install, standalone display and web push are unavailable.
- The user agent drops the `; wv` and `Version/x.x` markers, which Google sign-in and bot checks use to refuse or blank embedded WebViews.
- A page is reported blank when the main frame fails to load, the renderer dies, the composer extension is still unconnected 30 s after the load starts (Gecko), or the page has no visible content (WebView). The workspace locks and offers Retry.

## Limits

- Unverified on a device or emulator: no Android runtime was available when this was written. Run the checks below before relying on it.
- Google sign-in refuses embedded WebViews, which can block Gemini. Other providers' sign-in flows are unverified.
- Provider DOMs change; the composer adapters fail closed rather than falling back to a generator. Midjourney prohibits automated interaction; this does not bypass login, CAPTCHAs or limits.
- Only HTTPS images are saved, during a confirmed session: the name needs an image extension, and any stated type must be an image (`DownloadRules`, shared with desktop). Both hosts save through `ImageSaver` to Downloads (app-private Downloads below API 29); a failed copy is removed, and each redirect gets only its own cookies. There is no `DownloadManager` notification. `blob:` downloads are refused and reported as unobservable.
- Prompts are limited to 8000 characters after provider formatting; refusals are reported at once rather than timing out.
- A 900 MB model on low-memory devices remains a hazard once native inference lands.
- Release automation follows `.github/WORKFLOW_POLICY.md`. **A push to `main` that touches the app currently publishes a signed APK prerelease automatically** (see [releasing](RELEASE.md)).

## Device acceptance checklist

1. Install, open each provider, sign in, drag the orb into the empty prompt input, and confirm. Rotate/recreate the activity and verify the dropped orb position is restored. Verify the center shows the app mark at rest and morphs to text-edit over the prompt box, photo over an image, and the task icon in editor, feedback and image review. Long-press Generate and send and verify a premise appears in the editor without a provider submission; normal press must still follow the composer gate and send once. Check that a drop outside the input, a nonempty draft, or a changed field does not unlock/send. Check both left and top edges: the hint, actions, and editor must reverse into available room without moving the orb. Scroll the editor when the available side is short.
2. Send once from each provider; confirm no second submission occurs on failure.
3. Navigate the provider to another site after confirming; confirm the overlay locks.
4. Choose "On-device model", install the model, enable airplane mode, generate. Record load time, tokens per second and peak memory; this is the unverified ARM run.
5. Export favorites; confirm the share sheet opens.


## Launch test

`LaunchTest` (Robolectric, API 34, part of `:app:testDebugUnitTest` in CI) starts the real `MainActivity` with the WebView host substituted, because GeckoView's native libraries do not load there. It checks that the page area and orb are present with exactly one WebView, the provider URL is loaded without a tap, nothing sendable is offered while locked, the guidance strip does not cover the page, and Places lists the other providers. `DefaultHostLaunchTest` launches with the shipped host factory and checks the page area and guidance exist. Neither shows that GeckoView renders a site; that needs a device.

## Startup

`MainActivity` draws a plain View screen ("Starting…") before anything else, then starts the page host, the controller and the Compose UI after the first frame, and then the update check against this repository's GitHub releases (`AzUpdateChecker`), which cannot block or crash startup. If that startup throws, the screen shows the exception instead of going black. ONNX Runtime's `TelemetryInitializer` provider is removed in the manifest (it loaded the native library and started a telemetry HTTP client at process start); the app's own theme opts out of forced dark. R8 is off until a release build has been launched on a device.

0.1.2 showed a fully black window (pixels exactly 0,0,0, not the app's #191919). The cause was never confirmed; these are the removals of every suspect that could be removed without a device.

### Bookmark icons

`BookmarkIcons` caches decoded raster icons by HTTPS origin in private app cache storage. Opening Places loads missing entries once; a successful main-page load refreshes that origin, including a reload. WebView may supply its decoded favicon; Gecko uses anonymous same-origin `/favicon.ico` or a declared public root-page icon. Invalid or unsupported icons retain the previous icon, or the monogram. No new extension permission, browser cookies, third-party service, or composer message path is introduced.

### Reversible image and prompt feedback

After confirming the provider composer, drag the orb onto a generated image in the live page. On completed drag the same normalized viewport point is hit-tested read-only. A loaded visible substantial `img` opens the orb's anchored text pill and +/− actions; a miss retains normal orb behavior. Pick a sentiment and optionally type a review. The first time a resource is rated, explicitly select its originating dispatch from that provider's recorded prompts. Existing linked ratings restore their sentiment and review when the same resource is targeted. The pill's submit and +/− persist the current signed review locally, never dispatch a prompt. Closing abandons unsaved draft text. The Review feedback action also lets users revise/clear historical photo votes and written reviews, and rate or explain the current and historical premises. Undo last feedback change restores the previous record even after restart. The browser bridge returns only a SHA-256 fingerprint of provider origin plus resource URL (not image bytes or the raw URL); changed resource URLs may appear as a different image. CSS backgrounds, canvas-rendered images, covered images and images outside the recognized main-frame provider are not supported by this hit test. No picker, download, new browser permission or broad media permission is required. A photo without known originating dispatch cannot enter the preference ledger. Explicit premise votes override photo-majority votes; a tie is neutral. Prompt explanations and image reviews condition future local-model inference separately; the pixels do not enter the model, and grammar mode still uses the signed lexical preference evidence. Clearing or undoing feedback removes its corresponding future influence. The PWA controls are unchanged.
