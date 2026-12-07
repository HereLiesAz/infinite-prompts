# Lessons

- 0.1.2 shipped a first screen that was a bar over an empty WebView with the prompt panel hidden until sign-in. "Builds and unit tests pass" is not "launches into the specified app". Any user-facing surface needs a launch test that asserts what the user sees (WebView present, panel present), and a first-launch walk-through against the spec before calling it releasable.
