"""Decide which external sources are independent, and how much to trust them.

Two sources that print the same wire report are not two sources. This module
groups near-identical reports into one cluster, keeps the strongest member as
the independent one, and marks the rest as copies.

The credibility values are a project rule, not a published standard. They are
shown as a word ("High", "Medium", "Low") next to the source, together with
the reason, so the user can judge the source.
"""

import re
from urllib.parse import urlparse

import config

# Official, government and primary-reference sites.
OFFICIAL_DOMAINS = {
    "gov.in", "nic.in", "gov.uk", "usa.gov", "gov.au", "europa.eu", "un.org",
    "who.int", "worldbank.org", "imf.org", "rbi.org.in", "isro.gov.in",
    "pib.gov.in", "wikipedia.org", "nature.com", "science.org", "nih.gov",
}

# Large news organisations that usually report with their own staff.
MAJOR_NEWS_DOMAINS = {
    "reuters.com", "apnews.com", "bbc.com", "bbc.co.uk", "thehindu.com",
    "indianexpress.com", "timesofindia.indiatimes.com", "ndtv.com",
    "theguardian.com", "nytimes.com", "washingtonpost.com", "aljazeera.com",
    "economist.com", "ft.com", "bloomberg.com", "cnn.com", "abcnews.go.com",
    "npr.org", "dw.com", "france24.com", "scmp.com", "theprint.in",
    "scroll.in", "livemint.com", "business-standard.com", "deccanherald.com",
    "telegraphindia.com", "hindustantimes.com", "news18.com", "wionews.com",
}

# Services that sell the same report to many outlets.
WIRE_SERVICES = {
    "reuters.com", "apnews.com", "afp.com", "ptinews.com", "aninews.in",
    "ians.in", "bloomberg.com", "associated press", "reuters", "pti", "ani",
    "afp", "ians",
}

# Outlets that mostly republish other outlets' reports.
LOW_ORIGINALITY_PUBLISHERS = {
    "yahoo news", "msn", "flipboard", "newsbreak", "inshorts", "dailyhunt",
    "lokmat times", "the wire", "oneindia", "india.com",
}

_TITLE_NOISE_RE = re.compile(r"\s*[-|:]\s*[^-|:]{2,40}$")
_WORD_RE = re.compile(r"[a-z0-9]+")


def domain_of(url: str) -> str:
    try:
        host = (urlparse(url).hostname or "").lower()
    except ValueError:
        return ""
    return host[4:] if host.startswith("www.") else host


def _site_matches(domain: str, sites: set[str]) -> bool:
    for site in sites:
        if "." not in site:
            continue
        if domain == site or domain.endswith("." + site):
            return True
    return False


def credibility(url: str, publisher: str, provider: str = "") -> dict:
    """Give one source a coarse credibility label and the reason for it."""
    domain = domain_of(url)
    name = (publisher or "").strip().lower()

    if provider == "wikipedia":
        return {
            "score": 0.85,
            "label": "High",
            "kind": "reference",
            "reason": "Encyclopedic reference with cited sources. Good for "
                      "background facts, not for breaking news.",
        }
    if _site_matches(domain, OFFICIAL_DOMAINS) or "government" in name:
        return {
            "score": 1.0,
            "label": "High",
            "kind": "official",
            "reason": "Official or primary source.",
        }
    if _site_matches(domain, MAJOR_NEWS_DOMAINS):
        return {
            "score": 0.9,
            "label": "High",
            "kind": "news",
            "reason": "Large news organisation with its own reporting staff.",
        }
    if name in LOW_ORIGINALITY_PUBLISHERS:
        return {
            "score": 0.35,
            "label": "Low",
            "kind": "aggregator",
            "reason": "Often republishes other outlets' reports.",
        }
    if domain:
        return {
            "score": 0.55,
            "label": "Medium",
            "kind": "unknown",
            "reason": "The outlet is not in this project's list of known "
                      "sources. Read it with care.",
        }
    return {
        "score": 0.4,
        "label": "Low",
        "kind": "unknown",
        "reason": "The outlet could not be identified.",
    }


def normalize_title(title: str) -> str:
    text = (title or "").lower()
    text = _TITLE_NOISE_RE.sub("", text)
    return " ".join(_WORD_RE.findall(text))


def _tokens(text: str) -> set[str]:
    return {word for word in _WORD_RE.findall((text or "").lower()) if len(word) > 2}


def title_similarity(first: str, second: str) -> float:
    a, b = _tokens(normalize_title(first)), _tokens(normalize_title(second))
    if not a or not b:
        return 0.0
    return len(a & b) / len(a | b)


def _shingles(text: str, size: int = 5) -> set[str]:
    words = _WORD_RE.findall((text or "").lower())
    if len(words) < size:
        return {" ".join(words)} if words else set()
    return {" ".join(words[i:i + size]) for i in range(len(words) - size + 1)}


def text_similarity(first: str, second: str) -> float:
    a, b = _shingles(first), _shingles(second)
    if not a or not b:
        return 0.0
    return len(a & b) / len(a | b)


def identity_key(item: dict) -> str:
    """The publisher behind a result. Google News links hide the real URL."""
    domain = domain_of(item.get("url", ""))
    if domain and "news.google.com" not in domain:
        return domain
    publisher = (item.get("publisher") or "").strip().lower()
    return publisher or domain or item.get("url", "")


def is_wire(item: dict) -> bool:
    name = (item.get("publisher") or "").strip().lower()
    return (
        _site_matches(domain_of(item.get("url", "")), WIRE_SERVICES)
        or name in WIRE_SERVICES
    )


def cluster_results(results: list[dict]) -> list[dict]:
    """Group duplicate reports and mark which source is the independent one.

    Results are grouped when they share a publisher, or when their titles and
    text are almost the same. The first member of a group (best credibility)
    stays independent. Later members point to it with `duplicate_of`.
    """
    ordered = sorted(
        results,
        key=lambda item: (
            -float(item.get("credibility", {}).get("score", 0)),
            item.get("published_at") or "9999",
        ),
    )

    clusters: list[dict] = []
    for item in ordered:
        placed = False
        for cluster in clusters:
            same_publisher = identity_key(item) == cluster["key"]
            same_title = (
                title_similarity(item.get("title", ""), cluster["head"]["title"])
                >= config.DUPLICATE_TITLE_SIMILARITY
            )
            same_text = text_similarity(
                item.get("snippet", "") or item.get("text", ""),
                cluster["head"].get("snippet", "") or cluster["head"].get("text", ""),
            ) >= config.DUPLICATE_TEXT_SIMILARITY
            if same_publisher or same_title or same_text:
                item = dict(item)
                item["independent"] = False
                item["duplicate_of"] = cluster["head"].get("url")
                item["cluster_id"] = cluster["id"]
                reason = (
                    "same publisher" if same_publisher
                    else "same headline" if same_title
                    else "same text (syndicated report)"
                )
                item["independence_reason"] = reason
                cluster["members"].append(item)
                placed = True
                break
        if placed:
            continue
        head = dict(item)
        head["independent"] = True
        head["duplicate_of"] = None
        head["cluster_id"] = f"G{len(clusters) + 1}"
        head["independence_reason"] = (
            "wire service" if is_wire(item) else "first report of this story"
        )
        clusters.append(
            {
                "id": head["cluster_id"],
                "key": identity_key(item),
                "head": head,
                "members": [head],
            }
        )

    flattened: list[dict] = []
    for cluster in clusters:
        flattened.extend(cluster["members"])
    return flattened
