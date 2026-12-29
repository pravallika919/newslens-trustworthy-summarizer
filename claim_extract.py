"""Take the factual claims out of the original article.

The summary check works on the summary. This module works on the article
itself, so the second verification stage can test the news, not the summary.

One article sentence can hold more than one fact. A long sentence is split at
a safe place, and every claim keeps the exact words of the article. The app
never rewrites a claim to make it easier to check.
"""

import re

import config

# Verbs that usually carry a factual statement.
FACT_VERBS = {
    "said", "says", "announced", "approved", "approved", "launched", "opened",
    "reported", "confirmed", "denied", "plans", "planned", "will", "would",
    "set", "cost", "costs", "won", "found", "showed", "removed", "increased",
    "decreased", "signed", "met", "elected", "banned", "filed", "arrested",
    "died", "killed", "built", "completed", "started", "began", "sold",
    "bought", "received", "reached", "produced", "generated", "created",
    "cut", "raised", "holds", "held", "covers", "covered", "serves", "has",
    "have", "is", "are", "was", "were",
}

# Words that mark an opinion or a guess, not a fact that a source can check.
OPINION_MARKERS = (
    "i think", "i believe", "in my opinion", "i hope", "i feel", "seems",
    "probably", "maybe", "perhaps", "beautiful", "amazing", "wonderful",
    "lovely", "should", "could be", "might be", "i wish",
)

MONTHS = {
    "january", "february", "march", "april", "may", "june", "july", "august",
    "september", "october", "november", "december",
    "jan", "feb", "mar", "apr", "jun", "jul", "aug", "sep", "sept", "oct",
    "nov", "dec",
}

STOPWORDS = {
    "the", "a", "an", "and", "or", "but", "of", "to", "in", "on", "at", "by",
    "for", "from", "with", "as", "is", "are", "was", "were", "be", "been",
    "being", "it", "its", "this", "that", "these", "those", "he", "she",
    "they", "them", "his", "her", "their", "we", "our", "you", "your", "i",
    "my", "me", "will", "would", "can", "could", "should", "has", "have",
    "had", "do", "does", "did", "not", "no", "so", "if", "then", "than",
    "there", "here", "who", "which", "what", "when", "where", "why", "how",
    "also", "said", "says", "more", "most", "some", "any", "all", "each",
    "about", "after", "before", "during", "over", "under", "into", "out",
    "up", "down", "one", "two", "three", "first", "last", "next", "new",
    "now", "today", "yesterday", "tomorrow", "very", "just", "only", "own",
}

_NUMBER_RE = re.compile(r"[$\u20b9\u20ac\u00a3]?\d[\d,.]*\s?(?:%|percent|crore|lakh|million|billion)?")
_PROPER_RE = re.compile(r"\b([A-Z][a-z]{2,}(?:\s+[A-Z][a-z]{2,})*)\b")
_QUOTED_RE = re.compile(r'"([^"]{3,80})"')
_CLAUSE_SPLIT_RE = re.compile(r";\s+|,\s+(?:and|but|while|which)\s+", re.IGNORECASE)


def _is_opinion(text: str) -> bool:
    lowered = text.lower()
    return any(marker in lowered for marker in OPINION_MARKERS)


def _proper_nouns(text: str) -> list[str]:
    """Names of people, places and organisations in the sentence."""
    names = []
    for match in _PROPER_RE.finditer(text):
        name = match.group(1)
        # A word at the start of the sentence is often just a capital letter.
        if match.start() == 0:
            continue
        if name.lower() in MONTHS or name.lower() in STOPWORDS:
            continue
        if name not in names:
            names.append(name)
    return names


def _numbers(text: str) -> list[str]:
    values = []
    for match in _NUMBER_RE.findall(text):
        # A full stop after a number is usually the end of the sentence.
        value = match.strip().rstrip(".,;:")
        if any(ch.isdigit() for ch in value) and value not in values:
            values.append(value)
    return values


def _fact_score(text: str, names: list[str], numbers: list[str]) -> float:
    """How strongly this sentence looks like a checkable factual claim."""
    words = text.split()
    score = 0.0
    score += 2.0 * min(len(numbers), 3)
    score += 1.2 * min(len(names), 3)
    lowered = {word.strip(".,;:()\"'").lower() for word in words}
    score += 1.0 if lowered & FACT_VERBS else 0.0
    score += 0.4 if lowered & MONTHS else 0.0
    if _QUOTED_RE.search(text):
        score += 0.3
    if len(words) < 6:
        score -= 1.5
    if _is_opinion(text):
        score -= 3.0
    return score


def _split_long_sentence(text: str) -> list[str]:
    """Break a very long sentence into clauses. The words stay unchanged."""
    if len(text.split()) <= 34:
        return [text]
    parts = [part.strip() for part in _CLAUSE_SPLIT_RE.split(text) if part.strip()]
    # Only use the split when every part is a full clause and nothing is lost.
    if len(parts) > 1 and all(len(part.split()) >= 7 for part in parts):
        return [part if part.endswith((".", "!", "?")) else part + "." for part in parts]
    return [text]


def _query(text: str, names: list[str], numbers: list[str]) -> str:
    """Build a short search query from the claim, keeping the key facts."""
    key_terms: list[str] = []
    for item in names + numbers:
        if item.lower() not in [term.lower() for term in key_terms]:
            key_terms.append(item)
    for word in re.findall(r"[A-Za-z][A-Za-z'-]{3,}", text):
        if word.lower() in STOPWORDS:
            continue
        if word.lower() in [term.lower() for term in key_terms]:
            continue
        key_terms.append(word)
        if len(key_terms) >= 12:
            break
    return " ".join(key_terms[:12]).strip() or text[:120]


def find_subject(sentences: list[dict]) -> str:
    """Find the person, place or thing that the article is mainly about.

    This is used to give a short claim its subject again, for example
    "The tower is 500 metres tall" becomes "Eiffel Tower: the tower is 500
    metres tall". The claim text itself is never changed.
    """
    counts: dict[str, int] = {}
    display: dict[str, str] = {}
    starters = {word.lower() for word in STOPWORDS}

    for sentence in sentences:
        for match in _PROPER_RE.finditer(sentence["text"]):
            name = match.group(1).strip()
            words = name.split()
            # Drop a capitalised ordinary word at the start of a sentence.
            while words and words[0].lower() in starters:
                words = words[1:]
            if not words:
                continue
            name = " ".join(words)
            if name.lower() in MONTHS:
                continue
            key = name.lower()
            counts[key] = counts.get(key, 0) + 1
            display.setdefault(key, name)

    if not counts:
        return ""
    best = max(counts, key=lambda key: (counts[key], len(key.split())))
    if counts[best] < 2 and len(best.split()) < 2:
        return ""
    return display[best]


def extract_claims(sentences: list[dict], limit: int | None = None) -> list[dict]:
    """Return the most checkable claims of the article, in text order.

    Each claim keeps the article sentence id (S3), the exact words, and a
    search query made from its names and numbers.
    """
    limit = limit or config.MAX_FACT_CLAIMS
    subject = find_subject(sentences)
    scored: list[dict] = []

    for sentence in sentences:
        for part in _split_long_sentence(sentence["text"]):
            names = _proper_nouns(part)
            numbers = _numbers(part)
            score = _fact_score(part, names, numbers)
            if score < config.MIN_FACT_CLAIM_SCORE:
                continue
            if len(part.split()) < config.MIN_FACT_CLAIM_WORDS:
                continue
            scored.append(
                {
                    "sentence_id": sentence["id"],
                    "text": part,
                    "entities": names,
                    "numbers": numbers,
                    "score": round(score, 2),
                    "query": _query(part, names, numbers),
                }
            )

    # Keep the strongest claims. When the article is short, keep the text order.
    if len(scored) > limit:
        strongest = sorted(scored, key=lambda item: item["score"], reverse=True)[:limit]
        keep = {id(item) for item in strongest}
        scored = [item for item in scored if id(item) in keep]

    for index, item in enumerate(scored, start=1):
        item["id"] = f"A{index}"
        item.pop("score", None)
        item["subject"] = subject
    return scored
