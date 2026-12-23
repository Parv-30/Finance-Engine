# NVIDIA API: terms and model check (task 4.9)

Checked: 2026-12-24. Method: public pages read without signing in. No account was
created, no terms were accepted, no API call was made and nothing was sent. This is not
legal advice.

Terms are summarised in our own words with section numbers. Only one line is quoted, so
read the cited sections before accepting anything.

## Verdict

**GO, with conditions, for trial and evaluation use only. STOP for anything else.**

- Task 4.10 can be built now; its tests use a local imitation and send nothing to NVIDIA.
- Before the first real request, the owner reads the trial terms, decides the three points
  under "Decisions for the owner" and creates the account and key.
- Model: `nvidia/nemotron-3.5-lightning-30b-a3b`, kept as a setting.
- The go is weak on two points: the terms restrict financial and personal information in
  broad words, and whether routine personal use counts as evaluation is not settled.

## Sources

| Ref | Document | Version | URL |
|---|---|---|---|
| T | API Trial Terms of Service (governs the API) | 2025-09-19 | https://assets.ngc.nvidia.com/products/api-catalog/legal/NVIDIA%20API%20Trial%20Terms%20of%20Service.pdf |
| A | Technology Access Terms of Use (sites and account) | 2024 (file made 2024-03-16) | https://assets.ngc.nvidia.com/products/api-catalog/legal/NVIDIA_Technology_Access_TOU.pdf |
| P | Privacy Policy | effective 2025-09-22 | https://www.nvidia.com/en-us/about-nvidia/privacy-policy/ |
| E | Trustworthy AI terms | changed 2024-06-27 | https://www.nvidia.com/en-us/agreements/trustworthy-ai/terms/ |
| F | NIM FAQ, staff post on the forum | 2024-09-11 | https://forums.developer.nvidia.com/t/nvidia-nim-faq/300317 |
| D | NIM product documentation | undated | https://docs.api.nvidia.com/nim/docs/product |
| L1 | Staff post: credits removed | 2025-06-24 | https://forums.developer.nvidia.com/t/cannot-find-the-amount-of-credits-left-on-nim-api/337051 |
| L2 | Staff posts: limits, trial length | 2025-09-10 and 17 | https://forums.developer.nvidia.com/t/request-more-4-000-credits-option-on-build-nvidia-com/344567 |

T was read as full text. A was read in the parts on content, limits and termination.
P, E, F, D, L1 and L2 were read through a page summariser.

## Allowed use

| Point | What the source says (summary) | Ref |
|---|---|---|
| Purpose | Limited trial only; neither the service nor its output may be used in production | T 1.2 |
| Without a paid subscription | Internal testing and evaluation only | T 1.4 |
| What "production" means | Any use other than development, testing, research or evaluation; it needs a paid licence | F, D |
| Trial length | Staff: not limited by time; "trial" covers prototyping, research, development, testing and learning | L2 |
| Output | You own it as between you and NVIDIA, subject to the model licence; it may not be copied, distributed or made available to others beyond trial use | T 6.3, 4.2 |
| Age | Only an adult may accept | T |

"Personal use" is not mentioned as such. Personal research fits the FAQ and forum wording.
The terms themselves say testing and evaluation, so using the output week after week to
follow one's own investments is a grey area. The FAQ and forum posts are not the contract.

## Retention and training

Treat everything sent as **kept and used for training**. T 3.3(iv) says NVIDIA collects,
without identifying specific users:

> "User Content and Generated Content to improve NVIDIA products and services, including AI models."

| Point | What the terms say (summary) | Ref |
|---|---|---|
| After the session | Not stored or used, unless section 2.4 applies or the service says otherwise | T 2.3 |
| 30 days | For certain services, such as fine tuning or as stated in the catalogue, content is stored 30 days from upload; fine-tuning output 90 days | T 2.4 |
| Security logs | Content may be logged and stored for security and abuse checks; use is logged and shared with service providers. No period is given | T 2.4, 3.3 |
| Review | NVIDIA may monitor, scan or review what is sent and returned | T 2.7 |
| Licence given | Worldwide licence to use, store and modify content to provide the service and as the terms describe | T 2.2 |
| Personal details | Name and email are required after some amount of use and handled under P | T 3.1 |
| Account data | P keeps customer data while the relationship lasts and erases it after more than five years without contact; it says nothing about API content | P |

T 2.3 and T 3.3(iv) do not sit together well. No page read resolves it, and a forum thread
that asked about it got only a pointer back to the terms
(https://forums.developer.nvidia.com/t/clarification-on-trial-api-use/334275, May to June
2025). No option to refuse training was found.

## What may not be sent

| Rule (summary) | Ref | Effect here |
|---|---|---|
| You must own the content or hold the rights and consents to submit it | T 2.2 | Report text from a company that bars copying or extraction is also a breach of NVIDIA's terms |
| No confidential, sensitive or personal data | T 2.6(a) | Annual reports name directors and auditors. Auditor's report pages are signed |
| No personal information about an identifiable person, and no financial, health or government information or other data under privacy or security law, unless the service permits it | T 4.3 | The wording could cover company figures. It reads as aimed at private data, but that is our reading only |
| You indemnify NVIDIA against claims arising from what you send | T 10 | The risk of sending others' text is the owner's |

Portfolio data is already never sent (RFC 0006).

## Quota and rate limit

| Point | Finding | Ref |
|---|---|---|
| Credits | Staff: removed for build.nvidia.com. T 1.4 still allows them, and limits by call count or time | L1, L2, T 1.4 |
| Rate limit | Staff: varies by model and by load, and is **not published**; the account page shows your maximum | L1, L2 |
| 40 requests a minute | Third parties and users report it; not confirmed by any official page read | [1], [2] |
| Daily or monthly quota | None found | |
| Changes | NVIDIA may change, withdraw or cut off the service or a model at any time | T 8, 11.2 |

The RFC defaults (10 a minute, 100 a day) are below the reported figure. Keep them and
handle 429.

[1] https://mvalentsev.github.io/awesome-free-ai-coding/providers/nvidia-nim/
[2] https://freellmapi.co/nvidia-nim-rate-limit

## Models

The need: quote report text exactly, summarise it and explain figures, with input of at
most 60,000 characters (roughly 15,000 tokens, an estimate) and 4,000 output tokens. Every
context size below is far larger.

| Model ID | Context (tokens) | Model licence | Note |
|---|---|---|---|
| `nvidia/nemotron-3.5-lightning-30b-a3b` | 1,048,576 | OpenMDW-1.1 | 30B (3B active); released 2026-08-11 |
| `nvidia/nemotron-3-ultra-550b-a55b` | 1,048,576 (default serving 256k) | OpenMDW-1.1 | 550B; released 2026-06-04 |
| `z-ai/glm-5.3-flash` | 1,048,576 | MIT | 320B (18B active); released 2026-08-25 |
| `openai/gpt-oss-120b` | 131,072 | not checked | Third parties report the free endpoint retired |
| `nvidia/nemotron-3-super-120b-a12b` | up to 1M | Nemotron Open Model License | Third parties report it retired in October 2026; do not use |

Pages: `https://build.nvidia.com/<publisher>/<model>` (the GLM page is
`z-ai/glm-5-3-flash`), and the ID list at
https://docs.api.nvidia.com/nim/reference/llm-apis. That list still names models reported
retired, so it does not prove a model is live.

**Recommendation: `nvidia/nemotron-3.5-lightning-30b-a3b`.** It is NVIDIA's own, recent,
and small enough to answer within the 120 s timeout more reliably than the large models.
This is a judgement, not a measurement: no model was tried. Fall back to
`nvidia/nemotron-3-ultra-550b-a55b` if it often misquotes (the quote check will show this).

For task 4.10: a model can vanish at short notice, so keep the ID in settings and report a
retired model (reported as HTTP 410) clearly. Some of these models reason before
answering; check that this does not use up the 4,000 output tokens.

## Conditions for the go

1. Trial and evaluation only: runs on the owner's machine, not offered to anyone else, no
   production deployment.
2. No model output in the public repository, README, screenshots or demos.
3. No personal data: leave out signature pages and lists of people, or have code strip
   names, and show the exact text before sending (already in the RFC).
4. Send only what may become training data.
5. Off by default, and everything else works without it (already in the RFC).
6. Read the terms again before first use and when the model changes; they can change by
   being published (T 15.7).

## Decisions for the owner

1. **Companies whose terms bar copying or extraction.** RFC 0006 records that the owner
   accepts this risk. T 2.2 and 10 add something: it also breaks the owner's agreement with
   NVIDIA. Recommendation: do not send their report text.
2. **Company figures and T 4.3.** Recommendation: accept the reading that it targets
   private data, or else drop explanations.
3. **Routine personal use.** Recommendation: treat the feature as an evaluation; if it
   becomes something relied on, stop or get a licence.

On accepting the terms, note also the arbitration clause, with a 30-day opt-out (T 14).

## Not verified

- The real rate limit and any quota for a new account (visible only after sign-in)
- That each model has a free endpoint today: the pages read showed no free or retirement
  label, and the one for Nemotron 3 Super did not show its reported retirement either. The
  account or the model list will settle it
- Whether section 2.4's 30 days applies to chat calls, and how long security logs are kept
- Whether India has extra terms or limits
- Speed, quality, exact quoting, structured output and maximum output of any model
- Any terms specific to `integrate.api.nvidia.com` beyond T
- The model licence texts
- Terms shown only during sign-up
