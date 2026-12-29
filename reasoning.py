"""NewsLens AI reasoning module.

This is the heart of the project. Every step the team must explain is here:
  1. clean_text / split_sentences  -> numbered article sentences S1..Sn
  2. split_claims                  -> one summary sentence = one claim
  3. check_claim                   -> similarity search + NLI check
  4. trust_score                   -> 0-100 score with written reasons
  5. find_missing_info             -> important facts left out of the summary

Each function is short and commented in plain English.
"""

import re

import numpy as np

import config
import models

# Short forms that end with a dot but do NOT end a sentence.
ABBREVIATIONS = [
    "mr", "mrs", "ms", "dr", "prof", "sr", "jr", "st", "vs", "etc",
    "inc", "ltd", "co", "corp", "gov", "no", "fig", "approx",
    "jan", "feb", "mar", "apr", "jun", "jul", "aug", "sep", "sept", "oct", "nov", "dec",
    "u.s", "u.k", "e.g", "i.e",
]

# Words that can start a sentence. A capital word here is not a name.
SENTENCE_STARTERS = {
    "the", "a", "an", "this", "that", "these", "those", "it", "its", "he", "she",
    "they", "we", "you", "i", "in", "on", "at", "by", "for", "from", "with", "as",
    "after", "before", "but", "and", "or", "so", "if", "when", "while", "however",
    "meanwhile", "also", "there", "their", "his", "her", "our", "new", "more",
    "many", "some", "most", "all", "one", "two", "three", "several", "officials",
    "police", "government", "reporters", "experts", "researchers", "according",
}

# Months and days help us spot dates.
DATE_WORDS = [
    "january", "february", "march", "april", "may", "june", "july", "august",
    "september", "october", "november", "december",
    "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
]

_ABBR_RE = re.compile(
    r"\b(" + "|".join(re.escape(a) for a in ABBREVIATIONS) + r")\.", re.IGNORECASE
)
_SENTENCE_END_RE = re.compile(r'(?<=[.!?])\s+(?=[A-Z0-9"\'(])')


def clean_text(text: str) -> str:
    """Remove web junk and extra spaces, so the splitter sees plain sentences."""
    text = text.replace("\u00a0", " ")          # non-breaking spaces
    text = re.sub(r"<[^>]+>", " ", text)        # HTML tags
    text = re.sub(r"https?://\S+", " ", text)   # links
    text = re.sub(r"\[\d+\]", " ", text)        # citation marks like [3]
    text = re.sub(r"\s+", " ", text)            # runs of spaces / newlines
    return text.strip()


def _split_plain(text: str) -> list[str]:
    """Split text into sentences. Caller has already cleaned the text."""
    # Hide dots inside abbreviations and decimals, so they are not sentence ends.
    hidden = _ABBR_RE.sub(lambda m: m.group(1) + "\x00", text)
    hidden = re.sub(r"(\d)\.(\d)", lambda m: m.group(1) + "\x00" + m.group(2), hidden)
    parts = _SENTENCE_END_RE.split(hidden)
    # Put the dots back.
    return [p.replace("\x00", ".").strip() for p in parts]


def split_sentences(text: str) -> list[dict]:
    """Split the article into numbered sentences: S1, S2, ... Sn.

    The number is the position in the article. The same number is used on the
    page, so a reader can find the sentence in the original article.
    """
    sentences = []
    offset = 0
    for part in _split_plain(clean_text(text)):
        # Skip tiny fragments that are not real sentences.
        if len(part) < 15:
            offset += len(part)
            continue
        number = len(sentences) + 1
        sentences.append(
            {
                "id": f"S{number}",
                "index": number,
                "text": part,
                "offset": offset,
            }
        )
        offset += len(part) + 1
    return sentences


def split_claims(summary: str) -> list[dict]:
    """Split the summary into claims. One summary sentence = one claim."""
    claims = []
    for part in _split_plain(clean_text(summary)):
        if len(part) < 10:
            continue
        claims.append({"id": f"C{len(claims) + 1}", "text": part})
    return claims


def _cosine(a, b) -> float:
    """Cosine similarity of two normalized vectors. Range -1 to 1."""
    return float(np.dot(a, b))


def check_claim(claim: dict, sentences: list[dict]) -> dict:
    """Check one claim against the article.

    Step 1: embed the claim and every article sentence.
    Step 2: keep the TOP_K most similar sentences as candidates.
    Step 3: ask the NLI model if each candidate supports, contradicts
            or says nothing about the claim.
    Step 4: supported sentences become the evidence.
    """
    texts = [s["text"] for s in sentences]
    vectors = models.embed_texts([claim["text"]] + texts)
    claim_vec, sentence_vecs = vectors[0], vectors[1:]

    # Rank all article sentences by similarity to the claim (highest first).
    similarity = [_cosine(claim_vec, vec) for vec in sentence_vecs]
    order = np.argsort(similarity)[::-1][: config.TOP_K]

    candidates = []
    for index in order:
        candidates.append(
            {
                "sentence": sentences[index],
                "similarity": round(similarity[index], 3),
            }
        )

    # NLI check: premise is the article sentence, hypothesis is the claim.
    pairs = [(c["sentence"]["text"], claim["text"]) for c in candidates]
    scores = models.nli_scores(pairs)

    supported, contradicted, neutral = [], [], []
    for candidate, score in zip(candidates, scores):
        # Pick the strongest label. accept the label only if the model is sure.
        label = max(score, key=score.get)
        confidence = score[label]
        row = {
            "sentence_id": candidate["sentence"]["id"],
            "text": candidate["sentence"]["text"],
            "similarity": candidate["similarity"],
            "nli_label": label,
            "nli_confidence": round(confidence, 3),
        }
        if confidence < config.NLI_MIN_CONFIDENCE:
            row["nli_label"] = "neutral"
            neutral.append(row)
        elif label == "supported":
            supported.append(row)
        elif label == "contradicted":
            contradicted.append(row)
        else:
            neutral.append(row)

    # Verdict rule:
    #   supported      -> at least one sentence supports the claim
    #   contradicted   -> no support, and a sentence contradicts the claim
    #   unsupported    -> no sentence supports the claim
    if supported:
        verdict = "supported"
    elif contradicted:
        verdict = "contradicted"
    else:
        verdict = "unsupported"

    # Rank the evidence: strongest model confidence first, then similarity.
    # Near-duplicate sentences are dropped, so the reader sees different
    # evidence and not the same point twice.
    supported = _rank_unique(supported)
    contradicted = _rank_unique(contradicted)

    return {
        "id": claim["id"],
        "text": claim["text"],
        "verdict": verdict,
        "evidence": supported,          # only supported sentences are evidence
        "contradicted": contradicted,   # shown separately and clearly
        "neutral": neutral,
    }


def _rank_unique(rows: list[dict]) -> list[dict]:
    """Sort by confidence and drop sentences that repeat another sentence."""
    if len(rows) < 2:
        return rows
    ordered = sorted(
        rows, key=lambda row: (row["nli_confidence"], row["similarity"]), reverse=True
    )
    vectors = models.embed_texts([row["text"] for row in ordered])
    kept: list[int] = []
    for index in range(len(ordered)):
        if any(
            float(np.dot(vectors[index], vectors[other])) >= 0.94
            for other in kept
        ):
            continue
        kept.append(index)
    return [ordered[index] for index in kept]


def trust_score(claim_results: list[dict]) -> dict:
    """Build a 0-100 Trust Score from the claim checks, with reasons.

    Formula:
      +70 * (supported claims / all claims)      <- main part of the score
      +30 * (claims with any evidence / all)     <- reward when evidence exists
      -15 points for each claim with the verdict "contradicted"
      result is clamped to 0..100.

    A claim is only counted as contradicted when nothing supports it and a
    source sentence contradicts it. A supported claim that also has one
    contradicting sentence is shown on the page, but it keeps its points.
    """
    total = len(claim_results)
    if total == 0:
        return {"score": 0, "reasons": ["No claims were found in the summary."]}

    supported = sum(1 for c in claim_results if c["verdict"] == "supported")
    contradicted = sum(1 for c in claim_results if c["verdict"] == "contradicted")
    with_evidence = sum(1 for c in claim_results if c["evidence"])

    # Guard against a summary where every claim is a fixed fact.
    share_supported = supported / total
    share_evidence = with_evidence / total

    points_supported = round(70 * share_supported)
    points_evidence = round(30 * share_evidence)
    penalty = 15 * min(contradicted, 6)  # capped so one summary cannot go far below 0

    score = points_supported + points_evidence - penalty
    score = max(0, min(100, score))

    reasons = [
        f"{supported} of {total} claims are supported by the article (+{points_supported}).",
        f"{with_evidence} of {total} claims have at least one matching source sentence (+{points_evidence})."
        if with_evidence
        else f"0 of {total} claims have a matching source sentence (+0).",
    ]
    if contradicted:
        reasons.append(
            f"{contradicted} claim(s) are contradicted by the article (-{penalty}). "
            "The article says the opposite of the summary."
        )
    also_contradicted = sum(
        1 for c in claim_results if c["verdict"] == "supported" and c["contradicted"]
    )
    if also_contradicted:
        reasons.append(
            f"{also_contradicted} supported claim(s) also matched a contradicting sentence. "
            "Read that source sentence too."
        )
    unsupported = total - supported
    if unsupported:
        reasons.append(
            f"{unsupported} claim(s) are not supported. Check them yourself before you trust the summary."
        )
    if not contradicted and supported == total:
        reasons.append("No contradiction was found.")

    return {"score": score, "reasons": reasons}


def important_facts(sentence: str) -> list[str]:
    """Pick out facts that matter: numbers, years, money, dates and names."""
    facts = []

    # Numbers, money, percentages.
    for match in re.findall(r"[$₹€£]?\d[\d,.]*%?", sentence):
        if match not in facts:
            facts.append(match)

    # Month names, e.g. "March".
    for word in re.findall(r"[A-Za-z]+", sentence):
        if word.lower() in DATE_WORDS and word not in facts:
            facts.append(word)

    # Capitalised words that are not the first word of the sentence: names.
    words = sentence.split()
    for word in words[1:]:
        cleaned = word.strip(".,;:()\"'")
        if (
            len(cleaned) >= 3
            and cleaned[0].isupper()
            and cleaned[1:].islower()
            and cleaned.lower() not in SENTENCE_STARTERS
            and cleaned not in facts
        ):
            facts.append(cleaned)

    return facts


def find_missing_info(sentences: list[dict], claims: list[dict]) -> list[dict]:
    """Find article sentences with important facts that the summary leaves out.

    A sentence is flagged when (a) it holds a fact (number, date, name) and
    (b) it is far from every summary sentence. We compare with each summary
    sentence and keep the closest match, so a sentence that the summary does
    use is not flagged by mistake.
    """
    if not sentences or not claims:
        return []

    claim_texts = [claim["text"] for claim in claims]
    vectors = models.embed_texts(claim_texts + [s["text"] for s in sentences])
    claim_vecs, sentence_vecs = vectors[: len(claim_texts)], vectors[len(claim_texts):]

    missing = []
    for sentence, vec in zip(sentences, sentence_vecs):
        facts = important_facts(sentence["text"])
        if not facts:
            continue
        # Closest summary sentence to this article sentence.
        similarity = max(_cosine(claim_vec, vec) for claim_vec in claim_vecs)
        if similarity < config.MISSING_INFO_MAX_SIMILARITY:
            missing.append(
                {
                    "sentence_id": sentence["id"],
                    "text": sentence["text"],
                    "facts": facts,
                    "similarity": round(similarity, 3),
                }
            )

    # Show the least similar (most likely left out) first.
    missing.sort(key=lambda item: item["similarity"])
    return missing[: config.MISSING_INFO_LIMIT]
