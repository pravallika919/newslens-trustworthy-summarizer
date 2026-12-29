"""Independent news fact verification.

Task: are the factual claims in the ORIGINAL article supported by outside,
independent evidence?

This is not the summary check. The summary check asks: does the summary
agree with the article? This module asks: do independent sources agree with
the article?

Steps for each article claim:
  1. extract_claims()       pick the article's factual claims (claim_extract)
  2. search()               find real web results (websearch)
  3. cluster_results()      group copies of one report (independence)
  4. gather evidence text   read the pages, keep the sentences close to the claim
  5. NLI compare            does the evidence support or contradict the claim?
  6. verdict                verified / contradicted / insufficient / conflicting

Rules kept in code:
  - No evidence found is NEVER "contradicted". It is "insufficient".
  - A verdict needs a credible, independent source.
  - Duplicate reports do not add independent support.
  - A search failure gives "search unavailable", not a verdict.
"""

import time
from concurrent.futures import ThreadPoolExecutor
from datetime import date

import numpy as np

import claim_extract
import config
import independence
import models
import reasoning
import websearch

STATUS_LABELS = {
    "verified": "Verified / Corroborated",
    "contradicted": "Contradicted",
    "insufficient": "Insufficient Evidence",
    "conflicting": "Conflicting Reports",
}

METHOD_NOTE = (
    "Each claim is compared with the sentences of the retrieved pages by an NLI "
    "model. A source counts only when its sentences pass the support or "
    "contradict threshold. Copies of one report are grouped and counted once. "
    "The percentages are not a probability that the claim is true."
)


def _recency(published_at: str | None) -> float:
    """How current a source is, for ranking only."""
    if not published_at:
        return 0.5
    try:
        then = date.fromisoformat(published_at[:10])
    except ValueError:
        return 0.5
    days = (date.today() - then).days
    if days < 0:
        return 0.5
    if days <= 90:
        return 1.0
    if days <= 365:
        return 0.8
    return 0.6


def _mentions(text: str, terms: list[str]) -> bool:
    """True when the text names the claim's subject, person, place or number.

    This keeps evidence on the same story. Without it, a sentence about another
    tall building could look like evidence about this one.
    """
    lowered = (text or "").lower()
    return any(term.lower() in lowered for term in terms if term)


def _score_text(source: dict, claim: dict, terms: list[str]) -> list[dict]:
    """Return the sentences of one source that are close to the claim.

    A sentence can leave out the subject ("The tower is 330 metres tall").
    When the whole page is about the claim's subject, those sentences are
    allowed too. Otherwise the sentence must name the subject or the numbers.
    """
    text = source.get("text") or ""
    kind = "page"
    if not text and source.get("snippet"):
        text = source["snippet"]
        kind = "snippet"
    if not text and source.get("title"):
        text = source["title"]
        kind = "title"
    if not text:
        return []

    parts = [part["text"] for part in reasoning.split_sentences(text)]
    if not parts:
        parts = [part.strip() for part in text.split(". ") if len(part.strip()) >= 20]
    if not parts:
        return []

    page_subject = claim.get("subject") or ""
    page_is_about_subject = bool(page_subject) and _mentions(
        (source.get("title") or "") + " " + text[:800], [page_subject]
    )

    vectors = models.embed_texts([claim["check_text"]] + parts)
    claim_vec, part_vecs = vectors[0], vectors[1:]
    similarity = [float(np.dot(claim_vec, vec)) for vec in part_vecs]

    order = np.argsort(similarity)[::-1]
    keep = [
        (parts[index], similarity[index])
        for index in order
        if similarity[index] >= config.EVIDENCE_MIN_SIMILARITY
        # The sentence must name the same subject, person, place or number,
        # or come from a page that is clearly about that subject.
        and (_mentions(parts[index], terms) or page_is_about_subject)
    ][: config.MAX_EVIDENCE_PER_SOURCE]

    rows = []
    for sentence, score in keep:
        rows.append({"excerpt": sentence, "similarity": round(score, 3), "text_source": kind})
    return rows


def _dedupe_sentences(rows: list[dict]) -> list[dict]:
    """Remove evidence sentences that say the same thing as a better one."""
    if len(rows) < 2:
        return rows
    vectors = models.embed_texts([row["excerpt"] for row in rows])
    kept: list[int] = []
    for index in range(len(rows)):
        duplicate = False
        for other in kept:
            if float(np.dot(vectors[index], vectors[other])) >= 0.94:
                duplicate = True
                break
        if not duplicate:
            kept.append(index)
    return [rows[index] for index in kept]


def _search_claim(claim: dict) -> dict:
    """Search for one claim. Network only, safe to run in a worker thread."""
    try:
        results, errors = websearch.search(claim["query"])
        return {
            "claim_id": claim["id"],
            "results": [websearch.to_dict(item) for item in results],
            "errors": errors,
            "unavailable": False,
        }
    except websearch.SearchUnavailable as error:
        return {
            "claim_id": claim["id"],
            "results": [],
            "errors": [str(error)],
            "unavailable": True,
        }
    except Exception as error:
        return {
            "claim_id": claim["id"],
            "results": [],
            "errors": [f"{type(error).__name__}: {error}"],
            "unavailable": True,
        }


def _read_pages(results: list[dict]) -> None:
    """Fill `text` for the best independent results that need a page read."""
    need = []
    for item in results:
        if item.get("text") or not item["independent"]:
            continue
        if item["provider"] == "google_news":
            # Google News links are redirect pages, not the article itself.
            continue
        need.append(item)
        if len(need) >= config.MAX_PAGE_FETCHES_PER_CLAIM:
            break

    def read(item: dict) -> tuple[str, str]:
        return item["url"], websearch.fetch_text(item["url"])

    if not need:
        return
    with ThreadPoolExecutor(max_workers=config.MAX_PAGE_FETCHES_PER_CLAIM) as pool:
        for url, text in pool.map(read, need):
            for item in need:
                if item["url"] == url:
                    item["text"] = text


def _unavailable_result(claims: list[dict], errors: list[str], providers: list[str]) -> dict:
    """Search failed. Say so, and give no verdicts."""
    message = (
        "External search is not available now, so article facts could not be "
        "checked. No result was made up. Try again later."
    )
    rows = []
    for claim in claims:
        rows.append(
            {
                "id": claim["id"],
                "sentence_id": claim["sentence_id"],
                "text": claim["text"],
                "entities": claim["entities"],
                "numbers": claim["numbers"],
                "query": claim["query"],
                "status": "insufficient",
                "status_label": STATUS_LABELS["insufficient"],
                "reason": "Search unavailable. This claim was not checked against "
                          "outside sources.",
                "searched": False,
                "independent_source_count": 0,
                "sources_checked": 0,
                "evidence": [],
                "duplicates": [],
            }
        )
    return {
        "available": False,
        "search_unavailable": True,
        "message": message,
        "generated_at": int(time.time()),
        "search": {
            "providers": providers,
            "queries": 0,
            "results_found": 0,
            "errors": errors[:10],
        },
        "claims": rows,
        "summary": {
            "total": len(rows),
            "verified": 0,
            "contradicted": 0,
            "insufficient": len(rows),
            "conflicting": 0,
        },
        "corroboration": None,
        "method": METHOD_NOTE,
    }


def _verdict(claim: dict, evidence: list[dict]) -> tuple[str, str, int]:
    """Pick one of the four statuses and write the reason in plain words."""
    supports = [item for item in evidence if item["relation"] == "supports"]
    contradicts = [item for item in evidence if item["relation"] == "contradicts"]

    support_sources = {item["source_id"] for item in supports if item["independent"]}
    contra_sources = {item["source_id"] for item in contradicts if item["independent"]}
    strong_support = [
        item for item in supports
        if item["credibility"]["score"] >= 0.5 or item["independent"]
    ]
    strong_contra = [
        item for item in contradicts
        if item["credibility"]["label"] != "Low"
    ]

    independent_sources = len({item["source_id"] for item in evidence if item["independent"]})

    if strong_support and strong_contra:
        if support_sources and contra_sources:
            return (
                "conflicting",
                f"{len(support_sources)} independent source(s) support this claim and "
                f"{len(contra_sources)} independent source(s) contradict it. Read both "
                "sides before you decide.",
                independent_sources,
            )
        if strong_support:
            return (
                "verified",
                f"{len(strong_support)} retrieved passage(s) from credible sources "
                "support this claim. A contradicting passage was found only in a "
                "source that does not count as independent or credible enough.",
                independent_sources,
            )
        return (
            "contradicted",
            f"{len(strong_contra)} credible source(s) say the opposite of this claim. "
            "No independent source supported it.",
            independent_sources,
        )

    if strong_contra:
        return (
            "contradicted",
            f"{len(strong_contra)} credible source(s) say the opposite of this claim. "
            "No credible source supported it.",
            independent_sources,
        )

    if strong_support:
        return (
            "verified",
            f"{len(strong_support)} passage(s) from "
            f"{len({item['source_id'] for item in strong_support})} independent "
            "source(s) support this claim.",
            independent_sources,
        )

    if evidence:
        return (
            "insufficient",
            "Outside sources were found, but none of their sentences clearly "
            "supports or contradicts this claim. The evidence is not strong "
            "enough for a verdict. This does not mean the claim is false.",
            independent_sources,
        )

    return (
        "insufficient",
        "No relevant external evidence was found for this claim. This does not "
        "mean the claim is false.",
        0,
    )


def verify(
    article_text: str,
    sentences: list[dict] | None = None,
    max_claims: int | None = None,
) -> dict:
    """Run the independent fact check on the original article."""
    providers = websearch.available_providers()
    sentences = sentences or reasoning.split_sentences(article_text)
    claims = claim_extract.extract_claims(sentences, limit=max_claims)

    # Give a short claim its subject back for the check, for example
    # "Eiffel Tower: the tower is 500 metres tall". The claim text that the
    # user sees is not changed; check_text is shown next to it.
    subject = claim_extract.find_subject(sentences)
    for claim in claims:
        if subject and subject.lower() not in claim["text"].lower():
            claim["check_text"] = f"{subject}: {claim['text']}"
            claim["query"] = f"{subject} {claim['query']}"
        else:
            claim["check_text"] = claim["text"]
        claim["subject"] = subject
        claim["terms"] = [term for term in [subject, *claim["entities"]] if term]

    if not claims:
        return _unavailable_result(
            [],
            ["No factual claim could be taken from this text."],
            providers,
        ) | {"available": True, "search_unavailable": False,
             "message": "No clear factual claims were found in this text."}

    if not providers:
        return _unavailable_result(
            claims, ["No search provider is enabled."], providers
        )

    # 1. Search for every claim. Network work runs in a small worker pool.
    with ThreadPoolExecutor(max_workers=3) as pool:
        search_rows = list(pool.map(_search_claim, claims))
    by_claim = {row["claim_id"]: row for row in search_rows}

    all_errors: list[str] = []
    for row in search_rows:
        all_errors.extend(row["errors"])

    if all(row["unavailable"] for row in search_rows):
        return _unavailable_result(claims, all_errors, providers)

    # 2. Add the reference page of the article's main subject, when it exists.
    reference = websearch.wikipedia_page(subject) if subject else None
    if reference is not None:
        reference_row = websearch.to_dict(reference)
        for claim in claims:
            row = by_claim[claim["id"]]
            row["results"].insert(0, dict(reference_row))

    # 3. Mark copies and independent sources for each claim.
    for claim in claims:
        row = by_claim[claim["id"]]
        for item in row["results"]:
            item["credibility"] = independence.credibility(
                item["url"], item["publisher"], item["provider"]
            )
        row["results"] = independence.cluster_results(row["results"])

    # 4. Read pages for independent results that have no text yet.
    with ThreadPoolExecutor(max_workers=3) as pool:
        list(
            pool.map(
                _read_pages,
                [
                    [item for item in by_claim[claim["id"]]["results"] if item["independent"]]
                    for claim in claims
                ],
            )
        )

    # 5. Candidate evidence sentences, with similarity to the claim.
    candidates: dict[str, list[dict]] = {}
    for claim in claims:
        row = by_claim[claim["id"]]
        found: list[dict] = []
        for source in row["results"]:
            if not source["independent"]:
                continue
            for part in _score_text(source, claim, claim["terms"]):
                found.append(
                    {
                        "source": source,
                        "excerpt": part["excerpt"],
                        "similarity": part["similarity"],
                        "text_source": part["text_source"],
                    }
                )
        candidates[claim["id"]] = found

    # 6. One batched NLI pass over every (evidence sentence, claim) pair.
    pairs: list[tuple[str, str]] = []
    owners: list[tuple[str, int]] = []
    for claim in claims:
        for index, item in enumerate(candidates[claim["id"]]):
            pairs.append((item["excerpt"], claim["check_text"]))
            owners.append((claim["id"], index))

    scores = models.nli_scores(pairs) if pairs else []
    for (claim_id, index), score in zip(owners, scores):
        item = candidates[claim_id][index]
        label = max(score, key=score.get)
        confidence = round(float(score[label]), 3)
        if confidence < min(config.EXTERNAL_SUPPORT_THRESHOLD, config.EXTERNAL_CONTRADICT_THRESHOLD):
            relation = "neutral"
        elif label == "supported" and confidence >= config.EXTERNAL_SUPPORT_THRESHOLD:
            relation = "supports"
        elif label == "contradicted" and confidence >= config.EXTERNAL_CONTRADICT_THRESHOLD:
            relation = "contradicts"
        else:
            relation = "neutral"
        item["relation"] = relation
        item["nli_label"] = label
        item["confidence"] = confidence
        source = item["source"]
        item["rank"] = round(
            0.65 * item["similarity"]
            + 0.20 * float(source["credibility"]["score"])
            + 0.15 * _recency(source.get("published_at")),
            3,
        )

    # 7. Build the result for each claim.
    claim_rows: list[dict] = []
    evidence_counter = 0
    counts = {"verified": 0, "contradicted": 0, "insufficient": 0, "conflicting": 0}

    for claim in claims:
        row = by_claim[claim["id"]]
        items = candidates[claim["id"]]
        items.sort(key=lambda item: item["rank"], reverse=True)
        items = _dedupe_sentences(items)[: config.MAX_EVIDENCE_PER_CLAIM]

        evidence: list[dict] = []
        for item in items:
            evidence_counter += 1
            source = item["source"]
            evidence.append(
                {
                    "source_id": f"E{evidence_counter}",
                    "title": source["title"],
                    "url": source["url"],
                    "publisher": source["publisher"] or source["domain"],
                    "domain": source["domain"],
                    "published_at": source.get("published_at"),
                    "provider": source["provider"],
                    "excerpt": item["excerpt"],
                    "text_source": item["text_source"],
                    "similarity": item["similarity"],
                    "rank": item["rank"],
                    "nli_label": item["nli_label"],
                    "confidence": item["confidence"],
                    "relation": item["relation"],
                    "independent": True,
                    "credibility": source["credibility"],
                }
            )

        duplicates = [
            {
                "title": item["title"],
                "url": item["url"],
                "publisher": item["publisher"] or item["domain"],
                "duplicate_of": item.get("duplicate_of"),
                "reason": item.get("independence_reason", ""),
                "credibility": item["credibility"]["label"],
            }
            for item in row["results"]
            if not item["independent"]
        ]

        status, reason, independent_count = _verdict(claim, evidence)
        counts[status] += 1

        claim_rows.append(
            {
                "id": claim["id"],
                "sentence_id": claim["sentence_id"],
                "text": claim["text"],
                "check_text": claim["check_text"],
                "subject": claim["subject"],
                "entities": claim["entities"],
                "numbers": claim["numbers"],
                "query": claim["query"],
                "status": status,
                "status_label": STATUS_LABELS[status],
                "reason": reason,
                "searched": True,
                "independent_source_count": independent_count,
                "sources_checked": len(row["results"]),
                "evidence": evidence,
                "duplicates": duplicates,
                "provider_errors": row["errors"],
            }
        )

    total = len(claim_rows)
    with_evidence = sum(1 for row in claim_rows if row["evidence"])
    corroborated = counts["verified"]
    percent = None
    if total and with_evidence:
        percent = round(100 * corroborated / total)

    unique_urls = {
        item["url"] for claims_row in claim_rows for item in claims_row["evidence"]
    }

    return {
        "available": True,
        "search_unavailable": False,
        "message": "",
        "generated_at": int(time.time()),
        "search": {
            "providers": providers,
            "queries": sum(1 for row in search_rows if not row["unavailable"]),
            "results_found": sum(len(row["results"]) for row in search_rows),
            "evidence_sources": len(unique_urls),
            "errors": all_errors[:10],
        },
        "claims": claim_rows,
        "summary": {"total": total, **counts},
        "corroboration": {
            "percent": percent,
            "covered_claims": with_evidence,
            "method": (
                "corroboration = verified claims / all extracted claims. "
                "It is shown only when at least one claim had usable evidence. "
                "It is not a truth guarantee and is separate from the summary "
                "trust score."
            ),
        }
        if percent is not None
        else None,
        "method": METHOD_NOTE,
        "model": config.NLI_MODEL,
    }
