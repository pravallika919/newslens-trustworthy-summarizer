# NewsLens AI

**Trustworthy News Summarization System with Source Sentence Evidence**

Capstone project, Department of Computer Science and Systems Engineering,
GITAM School of CSE, Bengaluru.

- Team: S. Pravallika (2023006944, lead), P. Nishanth (2023004358), V. Sampath (2023006389), Batch 27
- Guide: Mr. Gunti Spandan, Assistant Professor

## What it does

Most news summarizers give you a short text and ask you to trust it. NewsLens AI
gives you a short text and shows its work.

1. You paste a news article.
2. The app makes a short summary with a BART model.
3. It splits the summary into separate claims, one sentence each.
4. For every claim it finds the most similar source sentences in the article.
5. A second model (NLI) checks each of those sentences: does it support the
   claim, contradict it, or say nothing about it?
6. The app shows the claim with its verdict and the source sentences (S1, S2 ...).
7. It builds a Trust Score from 0 to 100 and shows the reasons under the number.
8. It warns you about important facts in the article (numbers, dates, names)
   that the summary left out.
9. It shows reading time for the article and for the summary.

The user interface is a phone page. The heavy models run on the laptop. The
phone only shows the page, so the same app works on a phone and on a laptop.

## Files

| File | What is in it |
| --- | --- |
| `app.py` | FastAPI backend. Serves the page and two JSON endpoints. |
| `pipeline.py` | Runs the steps in order and returns one result object. |
| `reasoning.py` | The core logic: sentence split, claim split, evidence check, Trust Score, missing facts. |
| `models.py` | Loads the three models once and keeps them in memory. |
| `config.py` | All model names and numbers you can tune. |
| `static/` | The phone page (`index.html`, `style.css`, `app.js`). No build step. |
| `data/samples.json` | Four sample articles that work offline. |
| `test_pipeline.py` | Runs all samples and prints a results table for the report. |

## Models

| Job | Model |
| --- | --- |
| Summary | `sshleifer/distilbart-cnn-12-6` (BART) |
| Sentence similarity | `sentence-transformers/all-MiniLM-L6-v2` |
| Claim check (NLI) | `cross-encoder/nli-deberta-v3-small` |

To use the larger summarizer instead, set `SUMMARIZER_MODEL =
"facebook/bart-large-cnn"` in `config.py`. It gives a better summary and takes
much longer on a CPU.

The first run downloads about 1.8 GB of model files. The page says the models
are loading while this happens. Later runs start fast.

## Run it on a Windows laptop

Open PowerShell in the project folder:

```
python -m venv .venv
.venv\Scripts\activate
pip install -r requirements.txt
python -m uvicorn app:app --host 0.0.0.0 --port 8000
```

Open `http://localhost:8000` in the browser. Pick a sample article or paste your
own, then press **Check this article**.

## Open the same page on a phone

1. Keep the server running on the laptop.
2. Find the laptop IP address: run `ipconfig` and read **IPv4 Address** under
   your wifi adapter (for example `192.168.1.7`).
3. Connect the phone to the same wifi network.
4. On the phone, open `http://192.168.1.7:8000`.
5. If the page does not open, allow Python in the Windows firewall for private
   networks, and check that both devices are on the same network.

## How it works, step by step

### Step 1: Clean and split the article

`reasoning.clean_text` removes HTML tags, links, citation marks and extra
spaces. `reasoning.split_sentences` splits the text into sentences and numbers
them S1, S2 ... Two traps are handled: dots inside short forms (`Dr.`, `U.S.`)
and dots inside decimals (`3.5`) do not end a sentence.

### Step 2: Summarize

`models.summarize` sends the article to BART with beam search (`num_beams=4`)
and no random sampling, so the same article gives the same summary. BART reads
at most 1024 tokens, so a very long article is cut at that limit.

### Step 3: Split the summary into claims

One summary sentence is one claim (C1, C2 ...). A claim is the smallest unit we
can check against the article.

### Step 4: Find candidate source sentences

For each claim, `reasoning.check_claim` compares the claim with every article
sentence using MiniLM embeddings and cosine similarity, and keeps the top 3.
Similar text is a good first guess, but it is not proof.

### Step 5: Check each candidate with the NLI model

The NLI model reads a pair: the article sentence (premise) and the claim
(hypothesis). It answers with three scores: entailment, contradiction, neutral.
If the best score is below `NLI_MIN_CONFIDENCE` (0.50), we treat the sentence as
neutral. This step is why the project is not just a similarity search: a
sentence can look similar and still fail to support the claim.

### Step 6: Give the claim a verdict

- `supported`: at least one source sentence supports the claim.
- `contradicted`: nothing supports it, and a source sentence contradicts it.
- `unsupported`: no source sentence supports the claim.

All supported sentences are shown as evidence, so one claim can have two or
three source sentences.

### Step 7: Trust Score

```
score = 70 * (supported claims / all claims)
      + 30 * (claims with at least one source sentence / all claims)
      - 15 * number of contradicted claims
score = max(0, min(100, score))
```

The page always shows the reasons under the number, for example
"4 of 5 claims are supported by the article (+56)". A contradiction costs
points because it is worse than missing evidence. The penalty is capped at six
claims, so a badly generated summary does not go far below 0.

### Step 8: Missing important information

`reasoning.important_facts` picks facts that matter: numbers, money,
percentages, month names and capitalised names. Each such sentence is compared
with every summary sentence. If the closest similarity is below
`MISSING_INFO_MAX_SIMILARITY` (0.45), the sentence is flagged. The warning is
separate from the Trust Score: a summary can be correct and still leave out an
important date.

### Step 9: Reading time

Words divided by 200 words per minute, for the article and for the summary.

## Settings in `config.py`

| Setting | Value | Meaning |
| --- | --- | --- |
| `SUMMARIZER_MODEL` | distilbart-cnn-12-6 | The summary model |
| `TOP_K` | 3 | How many candidate sentences the NLI model checks per claim |
| `NLI_MIN_CONFIDENCE` | 0.50 | Below this, the NLI label is ignored |
| `MISSING_INFO_MAX_SIMILARITY` | 0.45 | Below this, a sentence counts as left out |
| `MISSING_INFO_LIMIT` | 5 | Most warnings shown |
| `SUMMARY_MAX_TOKENS` | 130 | Longest summary |
| `WORDS_PER_MINUTE` | 200 | Reading speed |

Change a value, restart the server, and the change is live. These numbers are
starting points chosen with the team. They can be tuned and defended in the
viva, and every one of them is in one file on purpose.

## API

| Method | Path | What it does |
| --- | --- | --- |
| GET | `/` | The phone page |
| GET | `/api/samples` | The sample articles for the picker |
| POST | `/api/analyze` | Body `{"article": "..."}`. Returns summary, claims, trust, missing info, reading time |

## Results table for the report

```
python test_pipeline.py
```

This runs all four sample articles and prints, for each one, the summary, the
Trust Score with reasons, every claim with its verdict and confidence, the
evidence sentence numbers, and the missing-fact warnings. Every number in that
output comes from the real models.

## How to show the project works (evaluation)

The Trust Score is a feature, not a metric. To show the parts work, use these
checks and put the numbers in the report:

1. **Summary quality: ROUGE.** Compare the summary with the reference summary
   of the article using `rouge-score` (ROUGE-1, ROUGE-2, ROUGE-L).
2. **Evidence selection: precision and recall.** Take 50 claims, label the
   source sentences that really support each one by hand, then report how many
   of the sentences the app picked are correct (precision) and how many of the
   correct ones it found (recall). Also report top-1 and top-3 accuracy.
3. **Claim check: accuracy, precision, recall, F1.** Take 50 to 100
   (claim, sentence) pairs, label each as supported, contradicted or neutral
   by hand, and compare with the app's labels. This tests our own code most
   directly, so report it per class.
4. **Missing facts: precision and recall.** Mark the important facts in 20
   articles by hand and check how many the app flags.
5. **Threshold check.** Decide `NLI_MIN_CONFIDENCE` and
   `MISSING_INFO_MAX_SIMILARITY` with a small labelled set: try a few values
   and keep the one with the best F1. Then say why you chose it.
6. **Small user check.** Ask 5 to 10 classmates if the source sentences help
them judge the summary. Report the answers.

## Limits (state these in the report)

- The summarizer can add a fact that is not in the article. The NLI check
  catches some of these, not all.
- A single sentence pair is a hard input for an NLI model. A fact split over
  two sentences can be labelled neutral, which makes a claim unsupported.
- The missing-info check uses cosine similarity. It can miss a fact that is
  worded very differently from the summary.
- Long articles are cut at the BART input limit.
- The Trust Score is a project formula, not a published standard. It guides
  the reader and it is not a scientific measure.
- The small NLI model gives an occasional wrong label. That is why the
  contradicting sentence is always shown: the reader can judge it.
