"""NewsLens AI backend.

Serves the web page, reads uploaded documents, runs the analysis pipeline and
keeps a small per-device summary history in SQLite.

Run:  python -m uvicorn app:app --host 0.0.0.0 --port 8000
"""

import re
import threading
import time
from pathlib import Path

from fastapi import FastAPI, File, HTTPException, Query, Request, UploadFile
from fastapi.responses import FileResponse, JSONResponse
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel, Field

import config
import database
import extract
import factcheck
import pipeline
import websearch

BASE_DIR = Path(__file__).parent
STATIC_DIR = BASE_DIR / "static"

app = FastAPI(title="NewsLens AI", version="3.0.0")

# One analysis at a time. The models use about 2 GB of memory, so two
# analyses in parallel would make a small server slow or unstable.
_ANALYZE_LOCK = threading.Lock()

_CLIENT_ID_RE = re.compile(r"^[A-Za-z0-9_-]{16,64}$")


class AnalyzeRequest(BaseModel):
    article: str = Field(min_length=1)
    source_name: str = Field(default="", max_length=200)
    client_id: str = Field(default="", max_length=64)
    save: bool = True


class FactCheckRequest(BaseModel):
    """The second stage: check the article against outside sources."""

    article: str = Field(min_length=1)
    client_id: str = Field(default="", max_length=64)
    history_id: str = Field(default="", max_length=32)
    max_claims: int = Field(default=6, ge=1, le=config.MAX_FACT_CLAIMS)


def _check_client_id(client_id: str) -> str:
    """A client id is an anonymous random string. Reject anything else."""
    if not _CLIENT_ID_RE.match(client_id or ""):
        raise HTTPException(status_code=400, detail="Missing or invalid device id.")
    return client_id


@app.get("/")
def home():
    """Send the web page."""
    return FileResponse(STATIC_DIR / "index.html")


@app.get("/manifest.webmanifest")
def manifest():
    """Send the web app manifest, so the page installs as an app."""
    return FileResponse(
        STATIC_DIR / "manifest.webmanifest",
        media_type="application/manifest+json",
    )


@app.get("/api/health")
def health():
    """Small check used by the Android app before it sends work."""
    providers = websearch.available_providers()
    return {
        "status": "ok",
        "app": "NewsLens AI",
        "version": app.version,
        "models": {
            "summarizer": config.SUMMARIZER_MODEL,
            "embedding": config.EMBEDDING_MODEL,
            "nli": config.NLI_MODEL,
        },
        "fact_check": {
            "available": bool(providers),
            "providers": providers,
            "premium_key": bool(config.TAVILY_API_KEY or config.BRAVE_SEARCH_API_KEY),
        },
    }


@app.get("/api/samples")
def samples():
    """Send the offline sample articles for the picker."""
    return [
        {"title": item["title"], "text": item["text"]}
        for item in pipeline.load_samples()
    ]


@app.post("/api/extract")
async def extract_document(file: UploadFile = File(...)):
    """Read the text from one PDF, DOCX or TXT file.

    The file is held in memory and is not saved, so no document copy stays
    on the server.
    """
    try:
        data = await file.read(config.MAX_UPLOAD_BYTES + 1)
    except Exception:
        raise HTTPException(status_code=400, detail="The upload failed. Try again.")
    if len(data) > config.MAX_UPLOAD_BYTES:
        limit = config.MAX_UPLOAD_BYTES // (1024 * 1024)
        raise HTTPException(
            status_code=413, detail=f"The file is larger than {limit} MB."
        )
    try:
        return extract.extract(file.filename or "", data)
    except extract.ExtractError as error:
        raise HTTPException(status_code=400, detail=str(error))


@app.post("/api/analyze")
def analyze(request: AnalyzeRequest):
    """Run the full pipeline on one article and save the result to history."""
    article = (request.article or "").strip()
    if len(article) < config.MIN_ARTICLE_CHARS:
        raise HTTPException(
            status_code=400,
            detail=f"The article is too short. Use at least "
            f"{config.MIN_ARTICLE_CHARS} characters.",
        )
    if len(article.split()) > config.MAX_ARTICLE_WORDS:
        raise HTTPException(
            status_code=400,
            detail=f"The article has more than {config.MAX_ARTICLE_WORDS} words. "
            "Split it and try again.",
        )

    with _ANALYZE_LOCK:
        try:
            result = pipeline.analyze(article, source_name=request.source_name.strip())
        except ValueError as error:
            raise HTTPException(status_code=400, detail=str(error))

    result["id"] = None
    if request.save and _CLIENT_ID_RE.match(request.client_id or ""):
        try:
            result["id"] = database.save(
                request.client_id, request.source_name.strip(), result
            )
        except Exception:
            # History is a convenience. A database problem must not lose the
            # analysis that already ran.
            result["history_error"] = "The result could not be saved to history."
    return result


@app.post("/api/factcheck")
def fact_check(request: FactCheckRequest):
    """Check the factual claims of the article against independent sources.

    This is separate from /api/analyze. It never changes the summary trust
    score, and it uses only evidence that was really retrieved.
    """
    article = (request.article or "").strip()
    if len(article) < config.MIN_ARTICLE_CHARS:
        raise HTTPException(
            status_code=400,
            detail=f"The article is too short. Use at least "
            f"{config.MIN_ARTICLE_CHARS} characters.",
        )
    if len(article.split()) > config.MAX_ARTICLE_WORDS:
        raise HTTPException(
            status_code=400,
            detail=f"The article has more than {config.MAX_ARTICLE_WORDS} words. "
            "Split it and try again.",
        )

    with _ANALYZE_LOCK:
        result = factcheck.verify(article, max_claims=request.max_claims)

    if (
        request.history_id
        and re.match(r"^[a-f0-9]{16}$", request.history_id)
        and _CLIENT_ID_RE.match(request.client_id or "")
    ):
        try:
            database.attach_factcheck(
                request.client_id, request.history_id, result
            )
        except Exception:
            result["history_error"] = "The fact check could not be saved."
    return result


@app.get("/api/history")
def history(
    client_id: str = Query(..., max_length=64),
    limit: int = Query(50, ge=1, le=100),
):
    """List this device's saved analyses, newest first."""
    return database.list_for(_check_client_id(client_id), limit)


@app.get("/api/history/{record_id}")
def history_item(record_id: str, client_id: str = Query(..., max_length=64)):
    """Send one saved analysis, with evidence, to show it again."""
    if not re.match(r"^[a-f0-9]{16}$", record_id):
        raise HTTPException(status_code=400, detail="Invalid history id.")
    result = database.get(_check_client_id(client_id), record_id)
    if result is None:
        raise HTTPException(status_code=404, detail="This saved summary was not found.")
    return result


@app.delete("/api/history/{record_id}")
def history_delete(record_id: str, client_id: str = Query(..., max_length=64)):
    if not re.match(r"^[a-f0-9]{16}$", record_id):
        raise HTTPException(status_code=400, detail="Invalid history id.")
    if not database.delete(_check_client_id(client_id), record_id):
        raise HTTPException(status_code=404, detail="This saved summary was not found.")
    return {"deleted": True}


@app.delete("/api/history")
def history_clear(client_id: str = Query(..., max_length=64)):
    count = database.clear(_check_client_id(client_id))
    return {"deleted": count}


@app.exception_handler(Exception)
async def unexpected_error(request: Request, error: Exception):
    """Never send a stack trace to the user."""
    return JSONResponse(
        status_code=500,
        content={
            "detail": "The server hit an unexpected problem. Please try again.",
            "time": int(time.time()),
        },
    )


# Serve CSS, JS and icons next to index.html.
app.mount("/static", StaticFiles(directory=STATIC_DIR), name="static")
