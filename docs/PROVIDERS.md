# Provider integration

[app/providers.mjs](../app/providers.mjs) defines the destinations; [extension/providers.mjs](../extension/providers.mjs) contains a separate matching copy.

| Provider | Destination | Prompt |
| --- | --- | --- |
| Midjourney | https://www.midjourney.com/imagine | Full prompt |
| ChatGPT | https://chatgpt.com/ | Generate an image: followed by full prompt |
| Gemini | https://gemini.google.com/app | Generate an image: followed by full prompt |
| FLUX | https://dashboard.bfl.ai/ | Full prompt |

## Embedded mode (default)

See [embedded WASM browser](BROWSER_VM.md). Provider buttons open or operate the guest Chromium browser inside Infinite Prompts. Opening or changing providers does not submit. Subsequent explicit actions fill or optionally submit using the shared composer adapters. This mode requires a trusted relay and a built browser runtime.

## Manual mode (external-tabs checkbox)

Click a provider to open its website in a separate tab and copy the formatted prompt. Paste and submit there. The app does not verify popup success, account sign-in, credit availability or provider acceptance. Clipboard failures are reported. Generate & send creates a new procedural premise and opens/sends it on the same click. Local model modes use Generate (then send), requiring a subsequent provider click because inference is asynchronous.

## Experimental desktop bridge

Install extension/ using Load unpacked on the desktop Chromium extensions page (chrome://extensions or edge://extensions). Copy the extension ID into the local app's Desktop bridge settings; use Check connection. The page must be served at http://127.0.0.1:8765. The manifest permits loopback messaging, and the background listener further checks the exact origin. The hosted Pages site is deliberately not accepted. Clear the extension ID to return to manual mode. Auto-submit defaults to enabled once the bridge is configured; turn it off for fill-only behavior.

The extension accepts ping and validated dispatch requests with fixed provider IDs and a nonempty prompt of at most 8,000 characters. It opens a fresh provider tab, polls for a recognized visible composer for up to approximately 18 seconds, and refuses to overwrite an existing draft. After filling it checks the trimmed text. It attempts one recognized submit-button click if requested; it never automatically retries a dispatched click. Selectors are provider-specific and may become obsolete. An observed click does not establish provider acceptance, completed image generation or absence of billing.

The extension route is not an iframe, login proxy or API integration. The separate embedded mode instead renders a guest Chromium VM. Ordinary PWAs cannot control arbitrary third-party frames. Standard Android Chrome cannot load the desktop extension; use manual dispatch there. The extension never handles provider login credentials. Signed-in accounts, subscriptions and provider charges remain outside the app. Midjourney prohibits automated interactions; private use does not remove account risk. Live authenticated dispatch has not been tested.

## References

- [Midjourney terms](https://docs.midjourney.com/hc/en-us/articles/32083055291277-Terms-of-Service)
- [Midjourney web creation](https://docs.midjourney.com/hc/en-us/articles/33390732264589-Creating-on-Web)
- [FLUX playground transition](https://bfl.ai/playground-transition-faq)
- [Gemini image generation](https://support.google.com/gemini/answer/14286560)
- [Same-origin policy](https://developer.mozilla.org/en-US/docs/Web/Security/Defenses/Same-origin_policy)
- [Chromium extension messaging](https://developer.chrome.com/docs/extensions/develop/concepts/messaging)
