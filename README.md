# NewsLens AI

**Trustworthy News Summarization System with Source Sentence Evidence**

A GITAM University capstone project.
Team: S. Pravallika (lead), P. Nishanth, V. Sampath.
Guide: Mr. Gunti Spandan.

NewsLens reads a news article, writes a short summary, finds the exact article
sentences that support each summary statement, checks each one with a natural
language inference model, and turns the result into a Trust Score with written
reasons. It also shows important facts that the summary left out.

The project has two clients that use the same backend and database:

1. **Web application** — a responsive page, installable as a home-screen app.
2. **Android application** — a native Kotlin / Jetpack Compose app, built as an
   APK. It is not a WebView.

---

## 1. Problem statement

Automatic summaries can state facts that the article never said, or leave out
the most important number. A reader then has no easy way to check the summary.
NewsLens makes the check visible: every summary statement is shown with the
source sentences that were used to check it, a verdict, and the model's
confidence. The score is calculated, not decorative.

**What the system checks:** whether the summary is consistent with the article
that the user supplied.

**What the system does not check:** whether the article itself is true. If the
article is wrong, a matching summary still scores high. This limit is shown in
the interface and is repeated here.

---

## 2. Objectives

- Accept an article as a PDF, DOCX or TXT document, or as pasted text.
- Extract and clean the article text.
- Generate an abstractive summary with BART.
- Split the summary into claims (one sentence = one claim).
- Retrieve candidate evidence sentences with SBERT (sentence embeddings).
- Classify each claim/sentence pair with an NLI model: supported,
  contradicted, or not supported.
- Show the source sentence for every verdict. No invented evidence.
- Calculate a Trust Score from the actual verdicts, and show the reasons.
- Keep a per-device summary history in a database.
- Offer the same features on the web and on Android.

---

## 3. Features

| Feature | Web | Android |
| --- | --- | --- |
| Upload PDF / DOCX / TXT | Drag-and-drop or file picker | Android document picker |
| Paste text | Yes | Yes |
| Extracted text review | Editable text area | Editable text field |
| Summary with BART | Yes | Yes |
| Source sentence evidence | Highlighted, numbered | Highlighted, numbered |
| Claim verdicts and confidence | Yes | Yes |
| Trust score with reasons | Yes | Yes |
| Facts left out | Yes | Yes |
| Summary history (SQLite) | Yes | Yes |
| Copy summary | Yes | Yes |
| Download summary | `.txt` file | Copy to clipboard |
| Installable app | Home-screen install (PWA manifest) | APK |
| Server address setting | Not needed | Settings dialog |

Input limits, server side: 10 MB per file, 6 000 words per article, 40 PDF
pages, at least 120 characters. These values are in `config.py`.

---

## 4. System architecture

```
                +---------------------------+
   Web browser  |  static/index.html        |
   (desktop /   |  static/style.css         |
    phone)      |  static/app.js            |
                +-------------+-------------+
                              |
                +-------------v-------------+
   Android app  |  FastAPI (app.py)         |
   (Kotlin +    |  /api/extract             |
    Compose) --->  /api/analyze             |
                |  /api/history             |
                |  /api/samples, /api/health|
                +------+------+-------------+
                       |      |
          +------------v--+  +v-------------------+
          | extract.py    |  | pipeline.py         |
          | PDF/DOCX/TXT  |  | reasoning.py        |
          +---------------+  | models.py           |
                             +----------+----------+
                                        |
                     +------------------+------------------+
                     | BART summarizer  | SBERT embeddings  |
                     | distilbart-cnn   | all-MiniLM-L6-v2  |
                     +------------------+------------------+
                                        |
                             +----------v----------+
                             | NLI cross-encoder   |
                             | nli-deberta-v3-small|
                             +---------------------+

                +---------------------------+
                | SQLite: data/newslens.db  |
                | summary history           |
                +---------------------------+
```

The Android app and the web page call the same endpoints. The Android app does
not load the web page, and it does not use a WebView.

---

## 5. Technologies

| Layer | Technology |
| --- | --- |
| Backend | Python 3.12, FastAPI, Uvicorn |
| Summarization | `sshleifer/distilbart-cnn-12-6` (BART, Transformers) |
| Embeddings / evidence retrieval | `sentence-transformers/all-MiniLM-L6-v2` (SBERT) |
| Claim verification | `cross-encoder/nli-deberta-v3-small` (NLI) |
| Document reading | pypdf, python-docx |
| Database | SQLite (Python standard library `sqlite3`) |
| Web client | Plain HTML, CSS, JavaScript, no build step |
| Android client | Kotlin 1.9, Jetpack Compose, Material 3, minSdk 24, targetSdk 34 |
| Android build | Gradle 8.7, Android Gradle Plugin 8.5.2 |

---

## 6. Methodology

### Step 1 — Clean and split the article

`reasoning.clean_text` removes HTML tags, links, citation marks and extra
spaces. `reasoning.split_sentences` protects dots inside short forms (`Dr.`,
`U.S.`, `3.5`) and then splits on `.`, `?` and `!` before a capital letter.
Result: numbered sentences S1 … Sn.

### Step 2 — Summary with BART

`models.summarize` sends the article to distilbart-cnn-12-6 with beam search
(4 beams, 30–130 tokens). The output is abstractive, so it is not copied from
the article. Long articles are truncated at the model's 1024-token input
limit.

### Step 3 — Claims

The summary is split with the same sentence splitter. One summary sentence is
one claim: C1 … Cn.

### Step 4 — Candidate evidence with SBERT

The claim and every article sentence are embedded with all-MiniLM-L6-v2 and
L2-normalised, so the dot product is the cosine similarity. The top 3
sentences by similarity become candidates.

### Step 5 — NLI check

Each pair (article sentence, claim) is scored by nli-deberta-v3-small. The
label names come from the model config. A label is accepted only at or above
`NLI_MIN_CONFIDENCE` (0.50); below that the sentence counts as neutral.

| Model label | Shown as | Meaning |
| --- | --- | --- |
| entailment | Supported | The sentence proves the claim. |
| contradiction | Contradicted | The sentence says the opposite. |
| neutral | Neutral | The sentence does not decide the claim. |

### Step 6 — Verdict per claim

- **Supported** — at least one candidate is labelled supported. All supported
  sentences are shown as evidence.
- **Contradicted** — no support, and a candidate is labelled contradicted.
- **Not supported** — no candidate supports the claim.

### Step 7 — Trust Score

```
score = 70 × (supported claims / all claims)
      + 30 × (claims with at least one evidence sentence / all claims)
      − 15 × (claims with the verdict "contradicted")
clamped to 0 … 100
```

The reasons are always shown with the number. The 70-point part is the main
signal; the 30-point part rewards a summary that is grounded even when a
sentence is labelled neutral; the penalty makes a contradiction count more
than missing evidence. This is a project formula, not a published standard.

### Step 8 — Facts left out

`reasoning.important_facts` finds numbers, money, percentages, month names and
capitalised names. A sentence with a fact is flagged when its closest summary
sentence has a cosine similarity below 0.45. The flag is separate from the
Trust Score: a summary can be correct and still leave out a date.

### Step 9 — Reading time

Words divided by 200 words per minute, for the article and the summary.

All thresholds are in `config.py`.

### Difference from a literal "BART" setup

The project uses **distilbart-cnn-12-6**, a distilled BART model, instead of
`facebook/bart-large-cnn`, because it runs on a CPU laptop. Switch models with
one line in `config.py`. The pipeline itself is the same BART
summarisation → SBERT retrieval → NLI verification chain described in the
project plan.

---

## 7. Installation (backend and web app)

### Step 1 — Python

Install Python 3.12 from <https://www.python.org/downloads/>. On Windows, tick
**Add python.exe to PATH** in the installer.

### Step 2 — Virtual environment

```bash
python -m venv .venv
# Windows:
.venv\Scripts\activate
# macOS / Linux:
source .venv/bin/activate
```

### Step 3 — Packages

```bash
pip install --upgrade pip
pip install -r requirements.txt
```

### Step 4 — Run

```bash
python -m uvicorn app:app --host 0.0.0.0 --port 8000
```

Open <http://localhost:8000>.

The first analysis downloads about 1.8 GB of model weights and then loads
them. Later analyses take seconds.

### Optional settings

| Environment variable | Default | Purpose |
| --- | --- | --- |
| `NEWSLENS_DB` | `data/newslens.db` | Path of the SQLite history file |

Model names and thresholds are in `config.py`, not in environment variables,
because they are not secrets.

---

## 8. Database

SQLite, one table, created automatically on first start:

```sql
CREATE TABLE summaries (
  id TEXT PRIMARY KEY,          -- random 16 hex characters
  client_id TEXT NOT NULL,      -- anonymous device id, 16-64 chars
  created_at INTEGER NOT NULL,  -- unix time
  source_name TEXT,             -- file name or "Pasted text"
  title TEXT,                   -- first 120 characters of the summary
  trust_score INTEGER,
  claim_count INTEGER,
  payload TEXT                  -- full JSON result, for the history view
);
```

The newest 100 rows per device are kept; older rows are deleted when a new
row is added. There is no account, name or email. A device can delete one row
or all its rows from the History page, which calls `DELETE /api/history`.

---

## 9. API

| Method | Path | Body / query | Purpose |
| --- | --- | --- | --- |
| GET | `/` | — | Web page |
| GET | `/manifest.webmanifest` | — | Web app manifest |
| GET | `/api/health` | — | Status and model names |
| GET | `/api/samples` | — | Four sample articles |
| POST | `/api/extract` | multipart `file` | Text from PDF/DOCX/TXT |
| POST | `/api/analyze` | `{article, source_name, client_id, save}` | Full analysis |
| GET | `/api/history` | `client_id`, `limit` | List saved analyses |
| GET | `/api/history/{id}` | `client_id` | One saved analysis |
| DELETE | `/api/history/{id}` | `client_id` | Delete one row |
| DELETE | `/api/history` | `client_id` | Delete all rows for the device |

Interactive API documentation: `/docs`.

---

## 10. Web deployment

The backend needs about 2 GB of memory for the three models. It runs on any
Linux host with Python 3.12:

```bash
python -m venv .venv
.venv/bin/pip install -r requirements.txt
.venv/bin/python -m uvicorn app:app --host 0.0.0.0 --port 8000
```

Put a reverse proxy (for example nginx or Caddy) in front of it and use HTTPS.
Two settings matter:

- Allow request bodies of at least 10 MB (`client_max_body_size 12m;` in
  nginx), so document uploads are not cut by the proxy.
- Use one worker. Each worker loads its own copy of the models. Two workers on
  a 2 GB server will run out of memory.

The web page is plain static files, so it can also be served from the same
FastAPI process. That is how this project runs it.

For a free demonstration URL, a tunnel (for example `cloudflared tunnel`) to
the running server works, but the URL lives only while the process runs. A
permanent URL needs a host, and the models need about 2 GB of memory.

---

## 11. Android application

### What is in `android/`

```
android/
  settings.gradle.kts
  build.gradle.kts
  gradle.properties
  app/build.gradle.kts
  app/src/main/AndroidManifest.xml
  app/src/main/java/com/newslens/ai/
    MainActivity.kt      entry point
    App.kt               Compose screens: Analyze, Result, History, About
    NewsLensApi.kt       HTTP client and JSON parsing
    Theme.kt             colours and type, same identity as the web page
  app/src/main/res/      vector launcher icon, theme, colours, strings
```

The app is native. It reads the selected document with Android's document
picker, sends the bytes to `/api/extract`, shows the extracted text for review,
then sends the text to `/api/analyze`. Results and history are drawn with
Compose.

### Build the APK

Requirements: JDK 17, Android SDK with platform 34 and build-tools 34.0.0,
and Gradle 8.7 (or Android Studio, which brings its own Gradle).

1. Point Gradle at the SDK. Create `android/local.properties`:

   ```
   sdk.dir=/path/to/Android/Sdk
   ```

   In Android Studio this file is created for you.

2. Build with the installed Gradle (or open the `android` folder in Android
   Studio and select Build > Build APK):

   ```bash
   cd android
   gradle assembleDebug
   ```

   The wrapper files are not in the repository. To create them once:
   `gradle wrapper --gradle-version 8.7`, then use `./gradlew`.

3. The APK is at `android/app/build/outputs/apk/debug/app-debug.apk`.

A built debug APK (package `com.newslens.ai`, version 2.0.0, 8.5 MB) is
available with this delivery. It is signed with the Android debug key, so it
installs on any phone for testing. Build a release APK as shown below for
distribution.

### Sign a release APK

The debug APK installs on any phone for testing. For a release build, make a
key and sign:

```bash
keytool -genkeypair -v -keystore newslens-release.jks \
  -alias newslens -keyalg RSA -keysize 2048 -validity 10000

cd android
./gradlew assembleRelease

# align and sign
"$ANDROID_HOME/build-tools/34.0.0/zipalign" -f 4 \
  app/build/outputs/apk/release/app-release-unsigned.apk app-release-aligned.apk
"$ANDROID_HOME/build-tools/34.0.0/apksigner" sign --ks ../newslens-release.jks \
  --out app-release-signed.apk app-release-aligned.apk
```

Keep the keystore and its password out of Git. Do not lose it: Android needs
the same key for every future update of the same app.

### Install on a phone

1. Copy the APK to the phone, or open the download link on the phone.
2. Allow **Install unknown apps** for the browser or file manager when asked.
3. Open the APK and install.
4. Open NewsLens, select the gear icon, and set the server address (for example
   `http://192.168.1.7:8000` on the same wifi, or your public HTTPS URL).
5. Use **Test** in the dialog to check the connection.

`usesCleartextTraffic` is enabled so a local `http://` server works during a
demo. Use HTTPS for a real deployment.

---

## 12. Usage

1. Open the app or the web page.
2. Upload a PDF, DOCX or TXT file, or paste text.
3. Check the extracted text. Remove the file and choose another if it is wrong.
4. Select **Summarize and check**.
5. Read the summary, the Trust Score and its reasons.
6. For each statement, read the source sentences and the verdict.
7. Check the facts left out list.
8. Copy or download the summary, or open History to see earlier runs.

---

## 13. Tests

```bash
pip install -r requirements-dev.txt
python -m pytest tests -q
```

The tests build a real PDF, DOCX and TXT file in memory and read them back.
They check the extract endpoint, the reject cases (wrong file type, empty file,
short text), the analyze output, the evidence rule (every evidence sentence
must be a real article sentence), the history save/open/delete flow, device-id
validation, the trust formula and the missing-information shape. The two
analyze tests use the real models, so they are slow on the first run.

`python test_pipeline.py` runs all four sample articles and prints a table for
the project report.

### Evaluation

The Trust Score says how well one summary matches one article. It does not say
how good the system is. `tools/evaluate.py` measures the system against fixed
references, so the numbers can be compared and repeated:

```bash
pip install -r requirements-dev.txt
python tools/evaluate.py
```

The script writes `docs/evaluation.md` and prints the same tables. The runs
below use the four sample articles and 36 labelled claim pairs. The references
were written by the team. ROUGE is computed by the `rouge-score` package
(Google), not by our own code.

**1. Summary quality — ROUGE against a human reference summary**

| Article | ROUGE-1 F1 | ROUGE-2 F1 | ROUGE-L F1 | SBERT similarity |
| --- | --- | --- | --- | --- |
| City launches free morning buses | 50.4 | 30.1 | 40.0 | 0.587 |
| Students build low-cost water filter | 58.9 | 39.4 | 41.9 | 0.614 |
| State plans new solar park in dry district | 47.3 | 34.1 | 42.7 | 0.895 |
| Museum reopens after two-year repair | 66.1 | 56.6 | 64.3 | 0.880 |
| **Mean** | **55.7** | **40.1** | **47.2** | **0.744** |

ROUGE-L F1 (mean 47.2) is the number to quote in the report. ROUGE-2 is lower
because BART writes its own words. SBERT similarity is the cosine similarity
between the generated summary and the reference, using the embedding model
that the app already loads.

**2. Claim checking — NLI model against 36 labelled pairs**

| Label | Pairs | Precision | Recall | F1 |
| --- | --- | --- | --- | --- |
| Supported | 17 | 100.0 | 100.0 | 100.0 |
| Contradicted | 13 | 91.7 | 84.6 | 88.0 |
| Neutral | 6 | 71.4 | 83.3 | 76.9 |

Accuracy 91.7 % (33 of 36 pairs correct). Macro F1 0.883. The prediction uses
the same code and the same 0.50 confidence limit as the app, so these numbers
apply to the product, not to a separate script.

**3. End-to-end on the four samples**

| Article | Trust Score | Claims | Supported | With evidence | Facts left out |
| --- | --- | --- | --- | --- | --- |
| City launches free morning buses | 100/100 | 3 | 3 | 3 | 5 |
| Students build low-cost water filter | 100/100 | 4 | 4 | 4 | 4 |
| State plans new solar park in dry district | 100/100 | 3 | 3 | 3 | 4 |
| Museum reopens after two-year repair | 100/100 | 4 | 4 | 4 | 3 |

All 14 claims in these four summaries were supported by a real article
sentence. The sample articles are easy, so this is a check that the pipeline
works, not proof of high accuracy on hard news. Read section 16 for the known
failure cases.

**What the 3 wrong pairs were:** all three are on the bus article, where the
line between "says nothing" and "says the opposite" is thin.

| Gold | Model said | Claim |
| --- | --- | --- |
| Contradicted | Neutral | The free bus service will also run on Sundays. |
| Contradicted | Neutral | Private bus operators support the new plan. |
| Neutral | Contradicted | The council will build a new bus station next year. |

The model often reads a stated positive ("will run on weekdays") as no evidence
against a stronger claim, and it reads a new plan as a contradiction. A false
"contradicted" is the worse error, because it lowers the Trust Score. This is
the main reason for the 0.50 confidence limit.

**How to read these numbers:** the set is small (4 articles, 36 pairs). One
wrong pair moves accuracy by about 3 points. Quote the tables together, with
the set size, and do not call them a benchmark.

---

## 14. Security and data handling

- No API keys are used or stored. The models run locally and are downloaded
  from Hugging Face.
- Uploaded files are read in memory and are never written to disk.
- File size (10 MB), type (PDF magic bytes, DOCX zip, TXT text) and length are
  checked before any model runs.
- The history record is tied to a random device id from the browser or the
  app. All SQL uses parameters. A record can be read or deleted only with the
  matching device id.
- Error responses do not include stack traces.
- `usesCleartextTraffic` in the Android app is for local demos only.
- The server has no login. Anyone who knows a device id can read that device's
  history. For a multi-user deployment, add accounts or signed sessions.

---

## 15. Originality and third-party licences

The name **NewsLens AI**, the logo (drawn from simple shapes by
`tools/make_icons.py`), the colour system, the layouts and all source code in
this repository were written for this project. No code, UI, logo or asset was
copied from another product. The interface is a small original design, not a
template.

Third-party components:

| Component | Licence |
| --- | --- |
| rouge-score (evaluation only) | Apache-2.0 |
| FastAPI | MIT |
| Uvicorn | BSD-3-Clause |
| PyTorch | BSD-3-Clause |
| Transformers | Apache-2.0 |
| sentence-transformers | Apache-2.0 |
| pypdf | BSD-3-Clause |
| python-docx | MIT |
| NumPy | BSD-3-Clause |
| Kotlin | Apache-2.0 |
| Jetpack Compose, AndroidX, Material 3 | Apache-2.0 |
| Gradle | Apache-2.0 |
| Model weights: distilbart-cnn-12-6 | Apache-2.0 (per model card) |
| Model weights: all-MiniLM-L6-v2 | Apache-2.0 |
| Model weights: nli-deberta-v3-small | MIT (per model card) |

No copyrighted images, fonts or icons are included. All icons are drawn by the
project script. The web page uses system fonts.

**Note for legal review:** this project implements a published research
pattern (summarise, then check with NLI). It does not copy a patented
implementation, but no guarantee is made that the combination is free of
patent claims. Check the model and library licences again before commercial
use.

---

## 16. Limits

- A fact split over two sentences can be labelled neutral, so a true statement
  can appear unsupported.
- A small NLI model can misread unusual wording, negation or numbers. In the
evaluation, 3 of 36 labelled pairs were wrong; see section 13.
- The missing-facts check uses cosine similarity and can miss a fact worded
  very differently.
- Long articles are cut at the summarizer's input limit.
- The Trust Score is a project formula, not a published standard.
- The system checks the summary against the article. It does not verify the
  article against the world.

---

## 17. Repository layout

```
app.py                 FastAPI routes
pipeline.py            one analysis, step by step
reasoning.py           splitting, evidence choice, trust score, missing facts
models.py              lazy load of the three models
extract.py             PDF / DOCX / TXT text extraction
database.py            SQLite history
config.py              model names, thresholds, limits
data/samples.json      four sample articles
data/eval_set.json     reference summaries and 36 labelled claim pairs
docs/evaluation.md     evaluation results, written by the script
static/                web page, styles, script, manifest, icons
android/               native Android app (Kotlin, Compose)
tests/test_app.py      API and pipeline tests
test_pipeline.py       report table for the four samples
tools/evaluate.py      ROUGE, claim-check and end-to-end numbers
tools/make_icons.py    draws all icons
```
