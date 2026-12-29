# NewsLens AI — Trustworthy News Summarization System with Source Sentence Evidence

NewsLens reads a news article (PDF, DOCX, TXT or pasted text), writes a short summary, links every summary statement to the article sentences that support or contradict it, and then — as a separate second check — tests the article's own factual claims against independent outside sources.

There are two independent verification stages. They are reported apart on purpose.

| Stage | Question it answers | What it does not do |
| --- | --- | --- |
| 1 · Summary Accuracy Verification | Does the summary correctly represent the supplied article? | It does not check whether the news is true. |
| 2 · Independent News Fact Verification | Are the article's factual claims supported by independent, credible external evidence? | It does not prove the article is true or false. |

---

## 1. Objectives

These are the three project objectives, unchanged:

1. To generate summaries with less unsupported or missing information.
2. To clearly link each summary point with the relevant original source sentence.
3. To check the correctness of the summary using the source sentences and provide a trust score.

Independent news fact verification is an additional enhancement. It strengthens the system. It does not replace the objectives above.

## 2. Research gaps and the implemented answers

| Gap (literature) | What the problem is | What the application does |
| --- | --- | --- |
| PROBE: transparency | One overall verdict hides why a result was given | Every claim shows its status, the evidence passages, the reason and the source pages |
| Evidence ranking | Retrieved evidence is repeated and off-topic | Evidence is scored for relevance to the claim, de-duplicated by story text, ranked, and only the best few are shown |
| Long-document factuality | Long articles lose facts or get one verdict | Articles are split into sentences and summarized in ~450-word chunks; long runs are reported as `hierarchical` with the chunk count |
| Source faithfulness | Summaries drift from the article | Claims keep the exact article words; each summary statement stores the article sentence ids that support or contradict it |
| End-to-end factuality | Similarity is not support | Claim-level comparison with a natural-language-inference model; support and contradiction use separate thresholds; a contradiction needs strong evidence |

The application does not claim to remove every limitation. It makes each result traceable and shows where evidence is missing.

## 3. Summary stage (stage 1)

1. Text extraction from PDF (PyMuPDF), DOCX (python-docx) or TXT, or pasted text.
2. Sentence split with stable ids `S1…Sn` and character offsets.
3. Summarization with `sshleifer/distilbart-cnn-12-6`. Articles longer than about 700 words are summarized in chunks and merged.
4. The summary is split into statements (claims).
5. Each statement is compared with article sentences by an NLI cross-encoder (`cross-encoder/nli-deberta-v3-small`) plus SBERT similarity (`all-MiniLM-L6-v2`). Best supporting and contradicting sentences are kept as evidence.
6. Trust score (0–100) is a fixed rule over measured values, not a model output:
   - 70 points × share of statements with source support
   - 30 points × share of summary statements covered by the article's numbers, dates and names
   - −15 points per statement the article contradicts
7. "Facts left out" lists article sentences with numbers, dates or names that no summary statement covers.

The trust score measures agreement with the supplied article only. It is not a truth score.

## 4. Fact stage (stage 2)

1. **Claim extraction** (`claim_extract.py`): factual sentences are chosen by sentence length, named entities, numbers, dates and factual verbs. Opinions and questions are skipped. Long sentences are split. Each claim keeps the article's exact wording and its sentence id. A short search query is built from the names, numbers and dates.
2. **External search** (`websearch.py`): DuckDuckGo HTML, Google News RSS and Wikipedia by default — no key needed. Brave Search and Tavily are used when keys are set. Every provider has a timeout and rate-limit handling. Provider errors are returned, not hidden.
3. **Evidence retrieval**: result pages are fetched (max size and timeout), the article text is extracted and split into passages.
4. **Independence** (`independence.py`): results with the same headline or near-identical text are grouped. A syndicated copy is marked `independent: false` and never counts as corroboration. Each source gets a credibility label (High / Medium / Low) with a stated reason.
5. **Comparison** (`factcheck.py`): each passage is compared with the claim by the NLI model. Support needs ≥ 0.65, contradiction ≥ 0.85.
6. **Verdict** with one of four statuses:
   - `verified` — independent credible evidence supports the claim
   - `contradicted` — reliable evidence conflicts with the claim
   - `insufficient` — no usable evidence, or evidence that is not decisive
   - `conflicting` — credible sources materially disagree
7. **No evidence invention**: if no search provider answers, the result is `available: false` with a search-unavailable message. No claim gets a verdict.

Rules kept in code: a missing source never makes a claim false; one similarity score never decides a whole article; every verdict points to retrieved pages with URL, publisher, date and excerpt; a corroboration percentage is shown only when usable evidence exists.

## 5. Web application

- Two-step layout: add the article, then run both checks.
- PDF, DOCX and TXT upload with drag-and-drop, file checks and text preview.
- Paste text as an independent input, plus four sample articles.
- Results page shows stage 1 (summary, trust gauge, claim cards with sentence ids and evidence, facts left out) and stage 2 (status counts, claim cards, expandable evidence with clickable sources, credibility, dates, excerpts, duplicates not counted as independent).
- History per browser (anonymous device id), with delete and delete-all.
- About page: purpose, problem, the three objectives, key features, benefits, and a separate collapsible "Technology and methodology" section.

## 6. Android application

Native Compose app (not a WebView) in `android/`. It calls the same backend endpoints and shows both stages, with the same four statuses and evidence links. Server address is set in the app settings.

## 7. API

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/` | Web application |
| GET | `/api/health` | Status, models, fact-check providers |
| GET | `/api/samples` | Sample articles |
| POST | `/api/extract` | Upload PDF/DOCX/TXT, get text |
| POST | `/api/analyze` | Stage 1: summarize and verify the summary |
| POST | `/api/factcheck` | Stage 2: verify the article's claims |
| GET | `/api/history` | Saved analyses of one device |
| GET | `/api/history/{id}` | One saved analysis, with its fact check |
| DELETE | `/api/history/{id}`, `/api/history` | Delete one, or all |

## 8. Setup

```bash
python -m venv .venv
.venv/bin/pip install -r requirements.txt
cp .env.example .env          # optional: add search keys
.venv/bin/uvicorn app:app --host 0.0.0.0 --port 3000
```

Open `http://localhost:3000`. The first analysis downloads the models and is slow.

### Environment variables

| Name | Needed | Where to get it |
| --- | --- | --- |
| `NEWSLENS_DB` | No | Path of the SQLite database (default `data/newslens.db`) |
| `BRAVE_API_KEY` | No | https://api-dashboard.search.brave.com — free plan available |
| `TAVILY_API_KEY` | No | https://app.tavily.com — free monthly credits |
| `NEWSLENS_SEARCH_PROVIDERS` | No | Comma list, e.g. `duckduckgo,google_news,wikipedia,brave` |
| `NEWSLENS_MAX_FACT_CLAIMS` | No | Max article claims checked per run (default 6) |

The app works without keys. Keys only add another search provider. Keys stay in `.env`, which is git-ignored. No key is ever sent to the browser.

`.env.example` lists every variable with a comment. Never commit `.env`.

## 9. Tests

```bash
.venv/bin/python -m pytest tests -q                          # offline tests
NEWSLENS_LIVE_SEARCH=1 .venv/bin/python -m pytest tests -q    # adds the live search test
```

The live test uses real search services and real pages. It checks that sources have real URLs, publishers, dates and credibility labels, and that a false height claim in the sample article is not marked `verified`.

## 10. Limits

- The NLI model is small and can misjudge a passage. Thresholds are set to avoid false contradictions, so some real contradictions land in `insufficient`.
- Key-free search providers give fewer, noisier results than a paid API. Google News RSS sometimes answers HTTP 429; the error is shown.
- `conflicting` needs two credible sources that clearly disagree. It is rare in practice.
- The corpus and tests are small. This is a research prototype, not a fact-checking authority.
- The Android APK was built, but not installed on a physical device.

## 11. Layout

```
app.py                 FastAPI app and endpoints
pipeline.py            stage 1 orchestration, long-article handling
reasoning.py           NLP shared by both stages (sentences, NLI, trust score)
claim_extract.py       article factual claims and search queries
websearch.py           search providers and page fetching
independence.py        duplicate detection and credibility labels
factcheck.py           stage 2 orchestration and verdicts
models.py              model loading and SQLite storage
database.py            schema and queries
config.py              settings and thresholds
static/                web application (index.html, app.js, app-facts.js, style.css)
tests/test_app.py      API and verification tests
android/               native Compose application
```
