# Android UI rebuild: convey, conveyance, ideaz

Az's instruction (previous session, not followed): build the UI with **convey** and **conveyance**, and lift it from **ideaz**.

## What shipped instead

- No convey, no conveyance. `android/app/build.gradle.kts` has neither dependency; `android/settings.gradle.kts` resolves only google() and mavenCentral().
- `PromptScreen.kt` and `FloatingOverlay.kt` are stock Material 3: `Button`, `OutlinedButton`, `TextButton`, `OutlinedTextField`, `DropdownMenu`, all with text labels ("Hide", "More", "Less", "Retry", "Generate & send").
- Locked controls use `enabled = false`. Convey has no disabled controls: a blocked action escorts the person to what blocks it.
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
- [ ] 3. Acts: declare Open provider, Confirm sign-in, Generate & send, Send current prompt as conveyance Acts; port `toOfferPhase()`. Lock = Gate + escort, not `enabled = false`. Acts call the existing `PromptController.send` / `Workspace` paths; nothing new may reach the provider (AGENTS.md invariants).
- [x] 4. Orb: delete `FloatingOverlay.kt`; port the ideaz orb (`Orb.kt`, `OrbActions.kt`, `OrbPlacement.kt`) and the pertinent-actions table below.
- [x] 5. Move favorites, downloads, mechanism, model and study out of the one scroll into places reached from the orb.
- [ ] 6. Tests: extend `LaunchTest` (WebView present, orb present at launch, no send until probe: done). Not done: locked-state escorts (step 3 was never built) and an adapter mapping test.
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
