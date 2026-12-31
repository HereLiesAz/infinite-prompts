# Lessons

- 0.1.2 shipped a first screen that was a bar over an empty WebView with the prompt panel hidden until sign-in. "Builds and unit tests pass" is not "launches into the specified app". Any user-facing surface needs a launch test that asserts what the user sees (WebView present, panel present), and a first-launch walk-through against the spec before calling it releasable.

- 0.1.3 was judged by builds and a launch test, not by a person's device: blank WebViews, no pop-up support and a bottom-sheet UI reached Az. The ideaz overlay is the stated UI model; copy its pattern (small floating card over the real site) before inventing a layout. Never `loadUrl("about:blank")` and reuse a WebView; a blank page needs a visible, actionable state, not silence.

- 0.1.4 "lifted" the ideaz overlay by drawing its outline (a card that hides to an orb) in stock Material 3 with text-labelled buttons and `enabled = false`, and used neither convey nor conveyance, both of which Az named. When told which libraries and which app to build from: add the dependencies first, read the source app's actual components (orb, actions, theme, adapter), and reuse them; a lookalike in a different toolkit is the failure. Grep the diff for the named libraries before calling the UI done.

## Licensing is the owner's

- Do not change NOTICE files, licence or attribution wording, rights records, or which licensed data ships, in this repository or otherwise, even when an audit calls it a finding.

- 2026-12-31: Keep the JVM runtime at least as new as the bytecode of pinned dependencies. Android source/target compatibility can remain Java 17 while CI executes on JDK 21; `UnsupportedClassVersionError` during Robolectric startup can make every UI assertion fail secondarily.
- 2026-12-31: When a Compose value is derived from `mutableStateOf` workflow flags, declare it after those state variables in the composable. Kotlin declaration order is lexical; a visually nearby icon declaration can otherwise reference state that has not been declared yet. Keep workflow-state selection in a pure helper and test its precedence.
- 2026-12-31: Choose orb actions from the active surface's lifecycle state (for example, the editor being open), not only from transient input focus. A dialog can be open before Compose reports focus; falling back to the page-level action in that interval can turn a send-current intent into generate-and-send. Test both pre-focus and focused states, and assert the concrete action ID as well as its label/weight.
- 2026-12-31: Keep the editor and its authored content alive through a send-current dispatch when the user intends to reuse the prompt. While dispatch is in flight, replace send actions with a progress-only state so the same prompt cannot be submitted twice concurrently; after completion, restore the explicit send action.

- 2026-12-31: A semantic browser automation click is not evidence that a site accepted the action or downloaded a file. Keep native download completion as the only success signal; never silently fall back to direct URL fetching when the site's own UI flow cannot be replayed. Capture only trusted, bounded semantic interaction metadata, never form values, page text, credentials, URLs or coordinates. Keep automation on a separate, native-initiated channel rather than widening the composer result bridge.
- 2026-12-31: Desktop mode requires both a desktop user-agent and a desktop viewport. A user-agent-only toggle leaves mobile layout behavior in place. Every mode change reloads the same provider URL and invalidates composer authorization so the normal confirmation probe runs again.
- 2026-12-31: User-selected save destinations should use the Storage Access Framework and persist only the granted tree URI. Do not request broad media or all-files access merely to write files into a folder the user selected.
