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


def _chunks(sentences: list[dict], words_per_chunk: int) -> list[str]:
    """Group article sentences into blocks of about `words_per_chunk` words."""
    chunks: list[str] = []
    current: list[str] = []
    count = 0
    for sentence in sentences:
        words = len(sentence["text"].split())
        if current and count + words > words_per_chunk:
            chunks.append(" ".join(current))
            current, count = [], 0
        current.append(sentence["text"])
        count += words
    if current:
        chunks.append(" ".join(current))
    return chunks


def summarize_article(article_text: str, sentences: list[dict]) -> tuple[str, dict]:
    """Make the summary. Long articles are summarized in parts.

    A short article goes to BART in one pass. A long article is split into
    blocks; each block gets its own summary, and the block summaries are
    summarized again. This keeps the facts of the later parts of a long
    article, which a single truncated pass would lose.
    """
    words = len(article_text.split())
    if words <= config.LONG_ARTICLE_WORDS:
        return models.summarize(article_text), {
            "mode": "single",
            "chunks": 1,
            "article_words": words,
            "note": "",
        }

    blocks = _chunks(sentences, config.CHUNK_WORDS)
    partials = [models.summarize(block, max_tokens=90) for block in blocks]
    joined = " ".join(part for part in partials if part)

    # The joined block summaries must fit the model input again.
    while len(joined.split()) > config.LONG_ARTICLE_WORDS and len(partials) > 1:
        partials = [
            " ".join(partials[index:index + 2]) for index in range(0, len(partials), 2)
        ]
        joined = " ".join(partials)

    summary = models.summarize(joined) if joined.strip() else ""
    return summary, {
        "mode": "hierarchical",
        "chunks": len(blocks),
        "article_words": words,
        "note": (
            f"This article has {words} words. It was summarized in "
            f"{len(blocks)} parts so no part was skipped."
        ),
    }


def analyze(article_text: str, source_name: str = "") -> dict:
    """Run the full pipeline and return everything the page needs.

    1. clean + split the article     -> S1..Sn (numbering kept in the result)
    2. summarize with BART           -> summary text (in parts when long)
    3. split the summary             -> claims C1..Cn
    4. similarity + NLI per claim    -> verdict, evidence, contradiction
    5. trust score with reasons
    6. missing important facts
    7. reading time for article and summary
    """
    sentences = reasoning.split_sentences(article_text)
    if len(sentences) < 2:
        raise ValueError("Please paste a longer article (at least two sentences).")

    summary, processing = summarize_article(article_text, sentences)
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
        "processing": processing,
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
