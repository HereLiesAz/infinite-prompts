# Provider integration

[shared/](../shared/src/commonMain/kotlin/com/hereliesaz/infiniteprompts/Providers.kt) is the authoritative table; [app/providers.mjs](../app/providers.mjs) is the web client's copy and a jvm test fails if they differ; [extension/providers.mjs](../extension/providers.mjs) contains a separate matching copy.

| Provider | Destination | Prompt |
| --- | --- | --- |
| Midjourney | https://www.midjourney.com/imagine | Full prompt |
| ChatGPT | https://chatgpt.com/ | Generate an image: followed by full prompt |
| Gemini | https://gemini.google.com/app | Generate an image: followed by full prompt |
| FLUX | https://dashboard.bfl.ai/ | Full prompt |

## Mandatory embedded overlay

See [embedded WASM browser](BROWSER_VM.md). There is no alternative application surface. Load the provider inside the guest, sign in yourself, then acknowledge sign-in and pass the live composer probe. The prompt overlay is locked until these steps succeed. Generate & send or Send current prompt inserts the exact formatted prompt and attempts one recognized submit click. Closing or changing provider invalidates authorization. The guest checks the current HTTPS hostname, loaded document, unique visible empty composer, retained prompt and recognized submit control. No login credentials are collected; login acknowledgment is user-attested, not an independently verified account identity.

The old external-tab and desktop-extension routes are retired. The extension's manifest no longer grants scripting or website permissions, and its background rejects dispatch. Previously installed old extension versions must be removed or reloaded separately.

Provider subscriptions, account restrictions and charges still apply. Midjourney prohibits automated interaction. The app does not bypass login, CAPTCHAs or access restrictions. An attempted click is not verified image generation. Live provider compatibility remains untested; if a composer changes, the overlay fails closed rather than silently falling back to a standalone generator.

## References

- [Midjourney terms](https://docs.midjourney.com/hc/en-us/articles/32083055291277-Terms-of-Service)
- [Midjourney web creation](https://docs.midjourney.com/hc/en-us/articles/33390732264589-Creating-on-Web)
- [FLUX playground transition](https://bfl.ai/playground-transition-faq)
- [Gemini image generation](https://support.google.com/gemini/answer/14286560)
- [Same-origin policy](https://developer.mozilla.org/en-US/docs/Web/Security/Defenses/Same-origin_policy)
- [Chromium extension messaging](https://developer.chrome.com/docs/extensions/develop/concepts/messaging)
