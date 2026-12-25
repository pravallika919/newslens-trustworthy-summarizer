"""NewsLens AI backend: serves the phone web page and the analyze API."""

from pathlib import Path

from fastapi import FastAPI, HTTPException
from fastapi.responses import FileResponse
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel

import pipeline

BASE_DIR = Path(__file__).parent
STATIC_DIR = BASE_DIR / "static"

app = FastAPI(title="NewsLens AI")


class AnalyzeRequest(BaseModel):
    article: str


@app.get("/")
def home():
    """Send the single phone web page."""
    return FileResponse(STATIC_DIR / "index.html")


@app.get("/api/samples")
def samples():
    """Send the offline sample articles for the picker."""
    return [
        {"title": item["title"], "text": item["text"]}
        for item in pipeline.load_samples()
    ]


@app.post("/api/analyze")
def analyze(request: AnalyzeRequest):
    """Run the full pipeline on one article."""
    if not request.article or len(request.article.strip()) < 60:
        raise HTTPException(status_code=400, detail="The article is too short.")
    try:
        return pipeline.analyze(request.article.strip())
    except ValueError as error:
        raise HTTPException(status_code=400, detail=str(error))


# Serve CSS and JS files next to index.html.
app.mount("/static", StaticFiles(directory=STATIC_DIR), name="static")
