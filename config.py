"""All model names and tuning values for NewsLens AI live here.

Change a value in this file and restart the server. No other file needs edits.
"""

import os

# 1. Summarizer: fast on CPU by default. Switch to "facebook/bart-large-cnn"
#    for a better summary if the laptop can wait longer.
SUMMARIZER_MODEL = "sshleifer/distilbart-cnn-12-6"

# 2. Sentence embedding model, used to find candidate evidence sentences.
EMBEDDING_MODEL = "sentence-transformers/all-MiniLM-L6-v2"

# 3. Natural Language Inference model, used to check a candidate sentence.
NLI_MODEL = "cross-encoder/nli-deberta-v3-small"

# How many similar article sentences we check with the NLI model per claim.
TOP_K = 3

# Summary length limits, in tokens, for the BART model.
SUMMARY_MAX_TOKENS = 130
SUMMARY_MIN_TOKENS = 30

# An NLI label counts only if the model is at least this sure (0 to 1).
NLI_MIN_CONFIDENCE = 0.50

# A sentence counts as "missing information" if its similarity to the closest
# summary sentence is below this value. 0.45 is a safe starting point for
# MiniLM embeddings.
MISSING_INFO_MAX_SIMILARITY = 0.45

# We flag at most this many missing-information sentences.
MISSING_INFO_LIMIT = 5

# Reading speed used for the reading-time estimate.
WORDS_PER_MINUTE = 200

# ---- Upload limits (documents) ------------------------------------------
# Largest file we accept, in bytes. 10 MB is enough for a long article.
MAX_UPLOAD_BYTES = 10 * 1024 * 1024

# Largest article we summarize, in words. Longer input is refused with a
# message, so the server never builds a huge request.
MAX_ARTICLE_WORDS = 6000

# Shortest article we accept, in characters.
MIN_ARTICLE_CHARS = 120

# PDF pages read at most. Later pages of a very long PDF are skipped.
MAX_PDF_PAGES = 40

# ---- External news fact verification ------------------------------------
# Optional premium search keys. The app also works without them, with the
# free providers (DuckDuckGo, Google News and Wikipedia).
TAVILY_API_KEY = os.environ.get("TAVILY_API_KEY", "").strip()
BRAVE_SEARCH_API_KEY = os.environ.get("BRAVE_SEARCH_API_KEY", "").strip()

# Set to 0 to turn off the free providers (used by the offline tests).
FACT_SEARCH_USE_FREE = os.environ.get("NEWSLENS_FREE_SEARCH", "1").strip() != "0"

# How many article claims we verify. More claims means more searches.
MAX_FACT_CLAIMS = 8

# A sentence needs at least this score to count as a checkable claim.
MIN_FACT_CLAIM_SCORE = 1.0
MIN_FACT_CLAIM_WORDS = 6

# Search and page limits.
SEARCH_RESULTS_PER_QUERY = 4
SEARCH_TIMEOUT_SECONDS = 8
PAGE_FETCH_TIMEOUT_SECONDS = 6
MAX_PAGE_TEXT_CHARS = 6000
MAX_PAGE_FETCHES_PER_CLAIM = 3

# Evidence per claim, after ranking and removing near-duplicates.
MAX_EVIDENCE_PER_CLAIM = 4
MAX_EVIDENCE_PER_SOURCE = 2
EVIDENCE_MIN_SIMILARITY = 0.25

# NLI limits for the external check. A label counts only above this value.
EXTERNAL_SUPPORT_THRESHOLD = 0.65
# A contradiction must be very sure. A smaller NLI model can read a correct
# sentence about a related fact as a contradiction, so the bar is high.
EXTERNAL_CONTRADICT_THRESHOLD = 0.85

# Two reports count as the same story above these values.
DUPLICATE_TITLE_SIMILARITY = 0.85
DUPLICATE_TEXT_SIMILARITY = 0.60

# ---- Long articles ------------------------------------------------------
# Articles longer than this many words are summarized in parts.
LONG_ARTICLE_WORDS = 700
# Words per part for the first summarization pass.
CHUNK_WORDS = 450

# ---- Summary history ----------------------------------------------------
# SQLite file. Override with the NEWSLENS_DB environment variable.
DB_PATH = os.environ.get("NEWSLENS_DB", "data/newslens.db")

# Newest rows kept per device. Older rows are removed automatically.
HISTORY_LIMIT_PER_CLIENT = 100
