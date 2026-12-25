# Desktop app

A Compose Desktop app (`desktop/`, JVM 17) for Windows, macOS and Linux that keeps the product invariant: the app is a prompt overlay on a visible, live image-provider browser. There is no relay and no separate control page. The provider site loads in an embedded Chromium (JCEF through [KCEF](https://github.com/DatL4g/KCEF)), you sign in normally, and the prompt panel floats over it. (The WASM Chromium guest and Wisp relay are a PWA-only workaround.)

## Layout

~~~text
+-----------------------------+
| provider bar (Compose)      |  provider picker, Open/Close, "I have signed in", Hide/Show prompts, status
+-----------------------------+
| provider browser (Chromium) |  the real site, full height; persistent sign-in
|                             |
|  +-----------------------+  |
|  | prompt panel          |  |  a second, undecorated window owned by the first (45% of the height), shown from
|  | (Compose)             |  |  launch with sending locked until sign-in and probe pass; "Hide prompts" removes it
|  +-----------------------+  |
+-----------------------------+
~~~

While Chromium is downloading, has failed or needs a restart, the window shows that status above the locked prompt panel (`Startup.kt`); it is never a bare message. A failed main-frame load or a renderer crash locks the workspace.

The browser is a native Chromium surface, so Compose cannot draw over it from inside the same window. The panel is therefore its own owned window that tracks the main window's position and size; "Hide prompts" closes it and returns the whole page to the site. The window is modeless (`DialogModalityType.Modeless`), so the provider page and the provider bar stay usable while it is up, and its sends run in the application's scope, so hiding it cannot cancel a send already dispatched to the page.

## What runs where

| Piece | Responsibility |
| --- | --- |
| [shared/](../shared/) `ProviderSession`, `ProviderPage` | The native side of the workspace for any browser object: HTTPS host checks, the read-only composer probe loop, one send with no retry, 15 s probe and 30 s send timeouts, session invalidation. Tested with a fake page (`ProviderSessionTest`) |
| [shared/](../shared/) `ComposerScript` | Builds the page script from `extension/composer.mjs`; the prompt is a quoted literal. Shared with Android |
| [shared/](../shared/) `Workspace`, `PromptController`, `Providers`, `Grammar`, ... | Unchanged; the same state machine and prompt logic as Android |
| `BrowserHost.kt` | The KCEF browser as a `ProviderPage`; navigation policy (HTTPS for the page; frames may also use `about:`, `data:` and `blob:https:`), sign-in pop-ups as their own windows, load-failure and crash handling, the one message-only query, image-only downloads |
| `PromptUi.kt`, `Main.kt` | Compose UI over `PromptController.state`; first-launch browser setup; the floating panel window; favorites export through a file dialog |
| `AppFiles.kt` | Per-OS data directory, JSON preferences under the PWA's `otherwise.*` keys, download policy |

## Trust boundary

Same as Android: the only channel the provider page has to native code is one message-only query (`cefQuery`, which Chromium's message router registers in every page and frame; native code drops anything not from the main frame of a provider origin, and the composer script reaches it through a `window.__infiniteHost.postMessage` shim that stays on `window` after the first run), accepted only from the main frame of a recognized provider origin, for the request in flight. It has no capabilities. Results are self-reported by the page and cannot be verified from outside it. Downloads are saved only while the workspace is authorized, only over HTTPS, only for images (an image extension in the name and an image type when one is stated), to `~/Downloads` under a non-colliding, path-free name (names of downloads still in progress are reserved). The explicit security review AGENTS.md requires is still outstanding for the desktop app.

## Data

| What | Where |
| --- | --- |
| Preferences | `preferences.json` in the data directory: `%APPDATA%\InfinitePrompts`, `~/Library/Application Support/InfinitePrompts`, or `$XDG_DATA_HOME/infinite-prompts` (default `~/.local/share/infinite-prompts`) |
| Browser profile (cookies, sign-in) | `profile/` there |
| Chromium runtime (about 100 MB, first launch only) | `chromium/` there |

## Not on desktop yet

- The on-device model. `LocalModelHost`, `ModelStore` and `OrtDecoder` are plain JVM but live in `android/`; moving them to `shared/` (ONNX Runtime desktop 1.30.0, the version pinned in [KMP.md](KMP.md)) is the next step. The source is always Patterns until then.
- Graph modes (need the creativity engine on the JVM), as on Android.
- Code signing and notarization. Installers are unsigned: Windows SmartScreen and macOS Gatekeeper will warn.

## Build and test

~~~sh
./android/gradlew -p desktop test            # compile and unit tests (no display needed)
./android/gradlew -p desktop run             # launch (needs a display; downloads Chromium once)
./android/gradlew -p desktop packageDeb      # also packageMsi (Windows), packageDmg (macOS), on their own OS
~~~

The installer version is `MAJOR.MINOR.PATCH` from `version.properties` (MSI and DEB carry three parts; macOS needs MAJOR of at least 1, so `0.y.z` becomes `1.y.z` in the `.dmg` only). The full `a.b.c.d` is the release tag and what the central workflow passes as `-PversionNameOverride`.

## Verified and not

Run in the sandbox: shared `ProviderSessionTest` and `ComposerScriptTest`; `BrowserHost.kt` and `AppFiles.kt` compiled against the real KCEF 2025.03.23 API; `AppFilesTest` (data directories, preferences, download policy, origins).

CI on PR 24 (2026-12-07), first run: `desktop-test` (the whole module compiled, including `Main.kt` and `PromptUi.kt`, and its tests passed), `desktop-package-smoke` (`.deb` built), `android-test` and `android-release-smoke` (Android still builds with `ComposerScript` in `shared/`). The `.msi` and `.dmg` have not been built, and the app has not been launched.

Needs a display and a person: that Chromium starts on each OS, that sign-in works per provider, that the probe and send path work in the embedded browser (including pop-up sign-in and the load-failure and crash handlers, which compile but have not run against Chromium), that the floating panel tracks and stacks correctly, memory use.
