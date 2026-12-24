# OCR trial (task 4.16)

Tried 2026-12-24. Status: **not finished. No page was read, so there is no go or stop.**

## Verdict

- There are no accuracy, missing-figure or reading-time results. Nothing here says whether OCR
  works, with NVIDIA or otherwise.
- Do not start 4.17 on this evidence.

## What was tried
The owner approved sending a few pages of public company reports to NVIDIA. This differs from
[RFC 0006](../rfcs/0006-ai-filing-reader.md), which has OCR running on the laptop with no AI API
and lists AI reading figures as a non-goal. Using a hosted model for scanned pages would need the
RFC changed first. Tesseract, the RFC's candidate, is not installed and was not tried: its
licence, memory use and accuracy are still unchecked.

Model chosen: `nvidia/nemotron-3.5-super-vl-120b-a12b`, NVIDIA's own image-reading model in the
service's list. The model chosen in 4.11 is for text. The image model's licence, limits and page
on build.nvidia.com were **not checked**.

## Requests
Five attempts, of a limit of ten. Four reached NVIDIA.

| # | Request | Result |
|---|---|---|
| 1 | list models | failed on this machine at the certificate check; nothing sent |
| 2 | list models | 200 |
| 3 | one page image (Reliance standalone, page 14) | 503 |
| 4 | the same, about 4 minutes later | 503 |
| 5 | the same, about 9 minutes later | 503 |

The message each time was `content safety screening is temporarily unavailable`, after 1.1 to
1.5 seconds. The trial stopped there. No other model was tried, so as not to step around the
screening. One page image was sent, three times. It held figures and line labels only.

## What was prepared
Six statement pages as imitation scans, each in a good version (150 dpi, 0.6 degrees of tilt,
light blur and noise) and a poor one (100 dpi, 1.6 degrees, more blur, noise and compression).
Each was cut above the signature and name blocks. The answer key is the PDF's own text for every
printed figure, and XBRL for the items it has.

| Page | Figures in the key |
|---|---|
| Reliance standalone 13, balance sheet (assets) | 34 |
| Reliance standalone 14, balance sheet (equity and liabilities) | 40 |
| Reliance standalone 15, profit and loss | 52 |
| ICICI Bank 3, standalone balance sheet | 42 |
| ICICI Bank 11, consolidated profit and loss | 147 |
| ICICI Bank 12, consolidated balance sheet | 51 |

The comparison was checked by scoring the PDF text against itself. The page images and scripts
are temporary files outside the repository.

The ICICI file is the April 2026 results filing, not an annual report
([report layouts](report-layouts.md)). The TCS file is protected and was not used. These are
imitations made from clean pages, not real scans, and two companies, not the three scanned
reports the task asks for.

## Surprises
- **Screening can block every request.** The service screens what is sent before the model sees
  it, and when the screening is down the call fails. This adds to the 4.11 finding that NVIDIA
  may review content (trial terms, section 2.7).
- **Antivirus inspects the connection.** Norton Web/Mail Shield re-signs HTTPS on this machine,
  so it can see what is sent, including the key. A client that does not use the Windows
  certificate store fails to connect. The application's Java client may fail the same way; this
  was not tried.
- **The key line in `.env` starts with a stray `/`.** The trial script allowed for it. The
  application will most likely treat the key as not set until the `/` is removed.
- The model list gives names only: it does not say which models accept images.
- Terms were not read again. Those for Reliance's own site, on sending its report text, were not
  checked in this trial.

## To finish
1. Try again when the screening is working: one page first, then the rest, good before poor.
2. Or try Tesseract on the same images, if the owner agrees to install it. This keeps to the RFC
   and sends nothing.
