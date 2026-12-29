"""Connect the model calls and the reasoning steps into one pipeline."""

import json
import time
from pathlib import Path

import config
import models
import reasoning

SAMPLES_PATH = Path(__file__).parent / "data" / "samples.json"


def load_samples() -> list[dict]:
    """Read the sample articles that ship with the project."""
    with open(SAMPLES_PATH, encoding="utf-8") as file:
        return json.load(file)


def reading_time(text: str) -> dict:
    """Estimate reading time. Average reader reads WORDS_PER_MINUTE words."""
    words = len(text.split())
    minutes = words / config.WORDS_PER_MINUTE
    seconds = round(minutes * 60)
    if seconds < 60:
        label = f"{seconds} sec" if seconds > 0 else "< 5 sec"
    else:
        label = f"{round(minutes, 1)} min"
    return {"words": words, "seconds": seconds, "label": label}


def analyze(article_text: str, source_name: str = "") -> dict:
    """Run the full pipeline and return everything the page needs.

    1. clean + split the article     -> S1..Sn
    2. summarize with BART           -> summary text
    3. split the summary             -> claims C1..Cn
    4. similarity + NLI per claim    -> verdict, evidence, contradiction
    5. trust score with reasons
    6. missing important facts
    7. reading time for article and summary
    """
    sentences = reasoning.split_sentences(article_text)
    if len(sentences) < 2:
        raise ValueError("Please paste a longer article (at least two sentences).")

    summary = models.summarize(article_text)
    claims = reasoning.split_claims(summary)

    claim_results = [reasoning.check_claim(claim, sentences) for claim in claims]
    trust = reasoning.trust_score(claim_results)
    missing = reasoning.find_missing_info(sentences, claims)

    return {
        "source_name": source_name,
        "generated_at": int(time.time()),
        "summary": summary,
        "claims": claim_results,
        "trust": trust,
        "missing_info": missing,
        "sentences": sentences,
        "reading_time": {
            "article": reading_time(article_text),
            "summary": reading_time(summary),
        },
        "models": {
            "summarizer": config.SUMMARIZER_MODEL,
            "embedding": config.EMBEDDING_MODEL,
            "nli": config.NLI_MODEL,
        },
    }
