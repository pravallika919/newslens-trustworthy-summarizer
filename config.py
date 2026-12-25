"""All model names and tuning values for NewsLens AI live here.

Change a value in this file and restart the server. No other file needs edits.
"""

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
