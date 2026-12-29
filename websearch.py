"""Find external evidence on the web for one claim.

Providers, in order of use:

1. Tavily      - if TAVILY_API_KEY is set. News results with dates and text.
2. Brave       - if BRAVE_SEARCH_API_KEY is set. News results with dates.
3. DuckDuckGo  - built in and free. Real result links and short text.
4. Google News - built in and free. Real headlines, outlets and dates.
5. Wikipedia   - built in and free. Reference text and a clean page link.

The free providers need no key, so the second verification stage works out of
the box. Every result carries the real URL that the provider returned. This
module never makes up a source, a date or a quotation.

If every provider fails, `search` raises SearchUnavailable, and the caller
shows "search unavailable" instead of a result.
"""

import gzip
import html
import json
import re
import time
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET
from dataclasses import dataclass, field
from datetime import datetime
from html.parser import HTMLParser

import config

USER_AGENT = "NewsLensFactCheck/3.0 (capstone project; contact: student project)"


class SearchUnavailable(Exception):
    """No search provider answered. The caller must not invent evidence."""


@dataclass
class SearchResult:
    title: str
    url: str
    publisher: str = ""
    published_at: str | None = None
    snippet: str = ""
    provider: str = ""
    text: str = field(default="")  # full text when the provider sends it


def available_providers() -> list[str]:
    """Providers that are ready now, in the order they are used."""
    names: list[str] = []
    if config.TAVILY_API_KEY:
        names.append("tavily")
    if config.BRAVE_SEARCH_API_KEY:
        names.append("brave")
    if config.FACT_SEARCH_USE_FREE:
        names.extend(["duckduckgo", "google_news", "wikipedia"])
    return names


def _open(url: str, timeout: float, headers: dict | None = None, data: bytes | None = None):
    request = urllib.request.Request(url)
    request.add_header("User-Agent", USER_AGENT)
    request.add_header("Accept-Encoding", "identity")
    for key, value in (headers or {}).items():
        request.add_header(key, value)
    if data is not None:
        request.data = data
        request.add_header("Content-Type", "application/json")
    return urllib.request.urlopen(request, timeout=timeout)


def _read(response) -> str:
    raw = response.read()
    if response.headers.get("Content-Encoding") == "gzip":
        raw = gzip.decompress(raw)
    return raw.decode("utf-8", "replace")


def _iso_date(value: str | None) -> str | None:
    """Turn a provider date into YYYY-MM-DD. Unknown dates stay empty."""
    if not value:
        return None
    text = value.strip()
    # RFC 2822, used by RSS: "Thu, 27 Aug 2026 07:00:00 GMT"
    for pattern in ("%a, %d %b %Y %H:%M:%S %Z", "%a, %d %b %Y %H:%M:%S %z"):
        try:
            return datetime.strptime(text, pattern).date().isoformat()
        except ValueError:
            continue
    # ISO 8601, used by Tavily and Brave: "2026-08-27" or "2026-08-27T07:00:00Z"
    match = re.match(r"(\d{4})-(\d{2})-(\d{2})", text)
    if match:
        return match.group(0)
    return None


def _clean(text: str, limit: int = 400) -> str:
    text = re.sub(r"<[^>]+>", " ", text or "")
    text = html.unescape(text)
    text = re.sub(r"\s+", " ", text).strip()
    return text[:limit]


def _domain(url: str) -> str:
    host = (urllib.parse.urlparse(url).hostname or "").lower()
    return host[4:] if host.startswith("www.") else host


# ---------------------------------------------------------------- DuckDuckGo

_DDG_RESULT_RE = re.compile(
    r'class="result__a"\s+href="([^"]+)"[^>]*>(.*?)</a>', re.S
)
_DDG_SNIPPET_RE = re.compile(r'class="result__snippet"[^>]*>(.*?)</a>', re.S)


def _duckduckgo(query: str, limit: int) -> list[SearchResult]:
    url = "https://html.duckduckgo.com/html/?q=" + urllib.parse.quote_plus(query)
    with _open(url, config.SEARCH_TIMEOUT_SECONDS) as response:
        page = _read(response)

    links = _DDG_RESULT_RE.findall(page)
    snippets = _DDG_SNIPPET_RE.findall(page)
    results: list[SearchResult] = []
    for index, (href, title_html) in enumerate(links[:limit]):
        parsed = urllib.parse.urlparse(html.unescape(href))
        params = urllib.parse.parse_qs(parsed.query)
        real_url = params.get("uddg", [""])[0] or html.unescape(href)
        if not real_url.startswith("http"):
            continue
        snippet = _clean(snippets[index]) if index < len(snippets) else ""
        results.append(
            SearchResult(
                title=_clean(title_html, 200),
                url=real_url,
                publisher=_domain(real_url),
                snippet=snippet,
                provider="duckduckgo",
            )
        )
    return results


# ------------------------------------------------------------------ Tavily

def _tavily(query: str, limit: int) -> list[SearchResult]:
    body = json.dumps(
        {
            "api_key": config.TAVILY_API_KEY,
            "query": query,
            "topic": "news",
            "search_depth": "basic",
            "max_results": limit,
            "include_answer": False,
            "include_raw_content": False,
        }
    ).encode()
    with _open("https://api.tavily.com/search", config.SEARCH_TIMEOUT_SECONDS, data=body) as response:
        data = json.loads(_read(response))

    results = []
    for item in data.get("results", [])[:limit]:
        results.append(
            SearchResult(
                title=_clean(item.get("title", ""), 200),
                url=item.get("url", ""),
                publisher=_domain(item.get("url", "")),
                published_at=_iso_date(item.get("published_date")),
                snippet=_clean(item.get("content", "")),
                provider="tavily",
            )
        )
    return results


# ------------------------------------------------------------------- Brave

def _brave(query: str, limit: int) -> list[SearchResult]:
    url = (
        "https://api.search.brave.com/res/v1/news/search?q="
        + urllib.parse.quote_plus(query)
        + f"&count={limit}&freshness=py"
    )
    headers = {
        "Accept": "application/json",
        "X-Subscription-Token": config.BRAVE_SEARCH_API_KEY,
    }
    with _open(url, config.SEARCH_TIMEOUT_SECONDS, headers=headers) as response:
        data = json.loads(_read(response))

    results = []
    for item in data.get("results", [])[:limit]:
        results.append(
            SearchResult(
                title=_clean(item.get("title", ""), 200),
                url=item.get("url", ""),
                publisher=_clean(item.get("meta_url", {}).get("hostname", ""), 80)
                or _domain(item.get("url", "")),
                published_at=_iso_date(item.get("page_age") or item.get("age")),
                snippet=_clean(item.get("description", "")),
                provider="brave",
            )
        )
    return results


# -------------------------------------------------------------- Google News

def _google_news(query: str, limit: int) -> list[SearchResult]:
    url = (
        "https://news.google.com/rss/search?q="
        + urllib.parse.quote_plus(query)
        + "&hl=en-IN&gl=IN&ceid=IN:en"
    )
    with _open(url, config.SEARCH_TIMEOUT_SECONDS) as response:
        root = ET.fromstring(_read(response))

    results = []
    for item in root.findall(".//item")[:limit]:
        title = item.findtext("title") or ""
        source = item.find("source")
        publisher = (source.text if source is not None else "") or ""
        # The feed puts the outlet name at the end of the title.
        if " - " in title and publisher and title.endswith(publisher):
            title = title[: -(len(publisher) + 3)]
        published = _iso_date(item.findtext("pubDate"))
        results.append(
            SearchResult(
                title=_clean(title, 200),
                url=item.findtext("link") or "",
                publisher=_clean(publisher, 80),
                published_at=published,
                snippet="",
                provider="google_news",
            )
        )
    return results


# ---------------------------------------------------------------- Wikipedia

def _wikipedia(query: str, limit: int) -> list[SearchResult]:
    params = {
        "action": "query",
        "format": "json",
        "generator": "search",
        "gsrsearch": query,
        "gsrlimit": str(limit),
        "prop": "extracts|info",
        "explaintext": "1",
        "exchars": "3500",
        "inprop": "url",
        "redirects": "1",
    }
    url = "https://en.wikipedia.org/w/api.php?" + urllib.parse.urlencode(params)
    with _open(url, config.SEARCH_TIMEOUT_SECONDS) as response:
        data = json.loads(_read(response))

    pages = (data.get("query") or {}).get("pages") or {}
    results = []
    for page in sorted(pages.values(), key=lambda item: item.get("index", 99)):
        extract = (page.get("extract") or "").strip()
        if not extract:
            continue
        results.append(
            SearchResult(
                title=page.get("title", ""),
                url=page.get("fullurl") or "",
                publisher="Wikipedia",
                snippet=extract[:400],
                provider="wikipedia",
                text=extract,
            )
        )
    return results


def wikipedia_page(title: str) -> SearchResult | None:
    """Read the Wikipedia page for one exact title. This is strong evidence
    for the main subject of an article, because it is a single known page."""
    if not title.strip():
        return None
    params = {
        "action": "query",
        "format": "json",
        "titles": title.strip(),
        "redirects": "1",
        "prop": "extracts|info",
        "explaintext": "1",
        "exchars": "3500",
        "inprop": "url",
    }
    url = "https://en.wikipedia.org/w/api.php?" + urllib.parse.urlencode(params)
    try:
        with _open(url, config.SEARCH_TIMEOUT_SECONDS) as response:
            data = json.loads(_read(response))
    except Exception:
        return None
    pages = (data.get("query") or {}).get("pages") or {}
    for page in pages.values():
        extract = (page.get("extract") or "").strip()
        if not extract:
            return None
        return SearchResult(
            title=page.get("title", title),
            url=page.get("fullurl") or "",
            publisher="Wikipedia",
            snippet=extract[:400],
            provider="wikipedia",
            text=extract,
        )
    return None


# ------------------------------------------------------------ Page reading

class _TextParser(HTMLParser):
    """Collect the visible paragraphs of a page, with no tags or scripts."""

    SKIP = {"script", "style", "noscript", "nav", "footer", "header", "form", "svg"}

    def __init__(self):
        super().__init__()
        self.parts: list[str] = []
        self.skip_depth = 0
        self.current: list[str] = []

    def handle_starttag(self, tag, attrs):
        if tag in self.SKIP:
            self.skip_depth += 1
        if tag in {"p", "li", "h1", "h2", "h3", "br"}:
            self._flush()

    def handle_endtag(self, tag):
        if tag in self.SKIP and self.skip_depth:
            self.skip_depth -= 1
        if tag in {"p", "li", "h1", "h2", "h3"}:
            self._flush()

    def handle_data(self, data):
        if not self.skip_depth:
            self.current.append(data)

    def _flush(self):
        text = re.sub(r"\s+", " ", " ".join(self.current)).strip()
        self.current = []
        if len(text) >= 40:
            self.parts.append(text)

    def text(self) -> str:
        self._flush()
        return "\n".join(self.parts)


def fetch_text(url: str, max_chars: int | None = None) -> str:
    """Read the visible text of one page. Empty string when the read fails."""
    if not url.startswith("http"):
        return ""
    try:
        with _open(url, config.PAGE_FETCH_TIMEOUT_SECONDS) as response:
            page = _read(response)
    except Exception:
        return ""
    parser = _TextParser()
    try:
        parser.feed(page)
    except Exception:
        return ""
    return parser.text()[: max_chars or config.MAX_PAGE_TEXT_CHARS]


# ------------------------------------------------------------------- Search

_PROVIDERS = {
    "tavily": _tavily,
    "brave": _brave,
    "duckduckgo": _duckduckgo,
    "google_news": _google_news,
    "wikipedia": _wikipedia,
}


def search(query: str, limit: int | None = None) -> tuple[list[SearchResult], list[str]]:
    """Search every enabled provider for one query.

    Returns the results and a list of provider errors. Raises SearchUnavailable
    only when no provider answered at all.
    """
    limit = limit or config.SEARCH_RESULTS_PER_QUERY
    names = available_providers()
    if not names:
        raise SearchUnavailable("No search provider is enabled.")

    results: list[SearchResult] = []
    errors: list[str] = []
    answered = 0

    for name in names:
        provider = _PROVIDERS[name]
        try:
            found = provider(query, limit)
            answered += 1
            results.extend(found)
        except urllib.error.HTTPError as error:
            errors.append(f"{name}: HTTP {error.code}")
        except urllib.error.URLError as error:
            errors.append(f"{name}: no connection ({error.reason})")
        except Exception as error:  # bad JSON, bad XML, timeout, ...
            errors.append(f"{name}: {type(error).__name__}")
        # DuckDuckGo and Google News often return the same headlines. When the
        # first free provider already found enough, skip the second.
        if name == "duckduckgo" and len(results) >= limit:
            break

    if not answered:
        raise SearchUnavailable("; ".join(errors) or "The search services did not answer.")

    # Drop exact duplicate links and keep the order.
    seen: set[str] = set()
    unique: list[SearchResult] = []
    for item in results:
        key = item.url.split("?")[0]
        if not item.url.startswith("http") or key in seen:
            continue
        seen.add(key)
        unique.append(item)
    return unique, errors


def to_dict(item: SearchResult) -> dict:
    return {
        "title": item.title,
        "url": item.url,
        "publisher": item.publisher,
        "domain": _domain(item.url),
        "published_at": item.published_at,
        "snippet": item.snippet,
        "provider": item.provider,
        "text": item.text,
    }


def now_seconds() -> int:
    return int(time.time())
