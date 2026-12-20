# Free provider checks

Checked 21 December 2026 (IST). Use an account with billing off and a free model. A key alone does not tell .muk whether the provider has billing enabled. Do not add a key from a paid project. The app does not upgrade an account or purchase credits.

| Provider | Verified information | Behaviour in .muk |
| --- | --- | --- |
| [Groq limits](https://console.groq.com/docs/rate-limits) | The free table for Qwen 3.8 27B and GPT OSS 20B/120B lists 10 RPM, 100 RPD, 8,000 TPM and 200,000 tokens/day. It also lists two Prompt Guard models, a safeguard model, two Whisper variants and two Orpheus speech models. Those specialist endpoints are not the planner. Limits are organisation-wide. | Qwen in non-thinking mode first for text. [Vision](https://console.groq.com/docs/vision) is supported too. The older 30 RPM and 1,000–14,400 RPD figures are not used. The public [changelog](https://console.groq.com/docs/changelog) did not independently establish the reported 14 December date of the reduction. |
| [Gemini pricing](https://ai.google.dev/gemini-api/docs/pricing) | Gemini 3.5 Flash-Lite lists free input and output and supports images. Google directs users to [AI Studio](https://aistudio.google.com/rate-limit) for the actual caps. [Limits](https://ai.google.dev/gemini-api/docs/rate-limits) apply per project across keys. RPD resets at midnight Pacific time. | Optional vision route. 5 RPM and 20 RPD are conservative **local budgets**, not verified entitlements. The quoted 10/500 for Lite and 20/day for full Flash are not universal. Full Flash is not selected automatically. |
| [OpenRouter limits](https://openrouter.ai/docs/api-reference/limits) | Free variants have 20 RPM and 50 RPD for an account with no purchases. | Only [openrouter/free](https://openrouter.ai/openrouter/free) or a model ID ending in `:free`. The request also caps price at zero and requests providers that decline data collection. This can leave no available host. |
| Custom | No universal quota, price or privacy policy. | An HTTPS chat completions base URL and a user-verified free model. Verify the endpoint, limits, privacy terms and account settings yourself. Changing hosts requires a new key. |

[Groq’s acceptable use policy](https://console.groq.com/docs/legal/ai-policy) prohibits coordinating multiple accounts or organisations to exceed limits. Use your own key. .muk switches providers when a host is capped and never rotates other people’s Groq keys.

The free Groq and Google keys both returned valid streamed actions on the M56. A short request with no screen data produced first-token/total times of 421/428 ms on Groq and 3,666/3,669 ms on Gemini. These are single samples, not task latency estimates.

## Counting and fallback

The client uses the providers' [Groq](https://console.groq.com/docs/openai), [Google](https://ai.google.dev/gemini-api/docs/openai) and [OpenRouter](https://openrouter.ai/docs/api-reference/overview) chat completions interfaces. There is no .muk proxy. All model calls, including tests and rejected attempts, reserve a local slot before the socket request. Per-host counters survive changing keys, reinstalling with the same signature via update, and switching models. Different hosts are tried in order. A received 429 puts the host on cooldown and immediately tries the next eligible host, unless an action already ran.

“Requests today” counts this installation's attempts, using the Pacific date for Gemini and the phone's date for others. Admission uses a rolling 60-second window and a conservative rolling day outside Gemini. Groq's default also uses a token estimate, updated when stream usage is available. Other clients and organisation members may consume quota. The UI makes no remaining-balance claim. Anonymous connection warm-ups are not inference requests.

## Privacy

* [Groq's trust center](https://trust.groq.com/faq) says it does not use customer data to train its own models. The [retention policy](https://console.groq.com/docs/your-data) allows temporary logging for troubleshooting and abuse investigations, typically up to 30 days, longer when legally required. Usage metadata is retained. [Data controls](https://console.groq.com/settings/data-controls) include opt-outs.
* [Google's terms](https://ai.google.dev/gemini-api/terms) restrict the API to adult developers building for professional or business purposes, in supported regions. Unpaid requests may improve models and be reviewed by humans. Keep all personal, confidential and sensitive information out. Free API clients are not an option for the EEA, UK or Switzerland. Use another eligible free provider if these restrictions apply.
* [OpenRouter](https://openrouter.ai/docs/guides/privacy/data-collection) routes to other providers. Their terms vary. Data collection restrictions reduce eligible hosts but cannot remove abuse screening or legal exceptions. Flagged material may go to human review. Review [routing options](https://openrouter.ai/docs/guides/routing/provider-selection).
* Avoid private screens with every provider. Use the app's local shortcuts for personal actions when available. No redaction heuristic catches every private message, image or number.
