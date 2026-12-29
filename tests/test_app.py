"""API tests for NewsLens AI.

Run from the project folder with the virtual environment active:
    python -m pytest tests -q            (or)     python tests/test_app.py

The analysis test loads the real models, so it is slow on the first run.
Document tests build a real PDF, DOCX and TXT file and read them back.
Set NEWSLENS_LIVE_SEARCH=1 to also run the live search fact-check test.
"""

import io
import os
import sys
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

ROOT = Path(__file__).parent.parent
sys.path.insert(0, str(ROOT))
os.environ.setdefault("NEWSLENS_DB", str(ROOT / "data" / "test_newslens.db"))

import app as app_module  # noqa: E402
import database  # noqa: E402
import pipeline  # noqa: E402

CLIENT = "a" * 32


@pytest.fixture(scope="session")
def client():
    return TestClient(app_module.app)


@pytest.fixture(scope="session")
def article_text():
    return pipeline.load_samples()[0]["text"]


def make_pdf(text: str) -> bytes:
    """Build a small one-page PDF with real text, by hand (no extra library)."""
    lines = [text[i:i + 80] for i in range(0, len(text), 80)][:40]
    content = "BT /F1 9 Tf 40 800 Td 12 TL\n"
    for line in lines:
        safe = line.replace("\\", r"\\").replace("(", r"\(").replace(")", r"\)")
        content += f"({safe}) Tj T*\n"
    content += "ET"
    stream = content.encode("latin-1", "replace")

    objects = [
        b"<< /Type /Catalog /Pages 2 0 R >>",
        b"<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
        b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] "
        b"/Resources << /Font << /F1 5 0 R >> >> /Contents 4 0 R >>",
        b"<< /Length " + str(len(stream)).encode() + b" >>\nstream\n" + stream + b"\nendstream",
        b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
    ]

    out = io.BytesIO()
    out.write(b"%PDF-1.4\n")
    offsets = []
    for number, body in enumerate(objects, start=1):
        offsets.append(out.tell())
        out.write(f"{number} 0 obj\n".encode() + body + b"\nendobj\n")
    xref = out.tell()
    out.write(f"xref\n0 {len(objects) + 1}\n".encode())
    out.write(b"0000000000 65535 f \n")
    for offset in offsets:
        out.write(f"{offset:010d} 00000 n \n".encode())
    out.write(
        f"trailer\n<< /Size {len(objects) + 1} /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n".encode()
    )
    return out.getvalue()


def make_docx(text: str) -> bytes:
    import docx

    document = docx.Document()
    for paragraph in text.split(". "):
        document.add_paragraph(paragraph)
    buffer = io.BytesIO()
    document.save(buffer)
    return buffer.getvalue()


def post_file(client, name: str, data: bytes, mime: str):
    return client.post("/api/extract", files={"file": (name, data, mime)})


def test_home_and_manifest(client):
    page = client.get("/")
    assert page.status_code == 200
    assert b"NewsLens" in page.content
    manifest = client.get("/manifest.webmanifest")
    assert manifest.status_code == 200
    assert "manifest" in manifest.headers["content-type"]


def test_health(client):
    data = client.get("/api/health").json()
    assert data["status"] == "ok"
    assert "fact_check" in data
    assert isinstance(data["fact_check"]["providers"], list)


def test_sample_count(client):
    assert len(client.get("/api/samples").json()) == 4


def test_extract_txt(client, article_text):
    response = post_file(client, "article.txt", article_text.encode(), "text/plain")
    assert response.status_code == 200, response.text
    body = response.json()
    assert body["kind"] == "txt"
    assert "city council" in body["text"].lower()


def test_extract_pdf(client, article_text):
    response = post_file(client, "article.pdf", make_pdf(article_text), "application/pdf")
    assert response.status_code == 200, response.text
    body = response.json()
    assert body["kind"] == "pdf"
    assert body["pages"] == 1
    assert "council" in body["text"].lower()


def test_extract_docx(client, article_text):
    response = post_file(
        client,
        "article.docx",
        make_docx(article_text),
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    )
    assert response.status_code == 200, response.text
    body = response.json()
    assert body["kind"] == "docx"
    assert "council" in body["text"].lower()


def test_reject_bad_files(client):
    assert post_file(client, "fake.pdf", b"just text", "application/pdf").status_code == 400
    assert post_file(client, "x.exe", b"MZbinary", "application/octet-stream").status_code == 400
    assert post_file(client, "empty.txt", b"", "text/plain").status_code == 400
    assert post_file(client, "short.txt", b"Too short.", "text/plain").status_code == 400


def test_analyze_too_short(client):
    assert client.post("/api/analyze", json={"article": "Short text."}).status_code == 400


def test_analyze_and_history(client, article_text):
    response = client.post(
        "/api/analyze",
        json={
            "article": article_text,
            "source_name": "sample.txt",
            "client_id": CLIENT,
            "save": True,
        },
    )
    assert response.status_code == 200, response.text
    body = response.json()

    assert body["summary"]
    assert body["claims"]
    assert 0 <= body["trust"]["score"] <= 100
    assert body["trust"]["reasons"]
    assert body["id"]

    for claim in body["claims"]:
        assert claim["verdict"] in {"supported", "contradicted", "unsupported"}
        if claim["verdict"] == "supported":
            assert claim["evidence"], "a supported claim must show evidence"
        article_sentences = {s["text"] for s in body["sentences"]}
        for item in claim["evidence"] + claim["contradicted"]:
            assert item["text"] in article_sentences

    listing = client.get(f"/api/history?client_id={CLIENT}").json()
    assert any(item["id"] == body["id"] for item in listing)

    saved = client.get(f"/api/history/{body['id']}?client_id={CLIENT}")
    assert saved.status_code == 200
    assert saved.json()["summary"] == body["summary"]

    assert client.get(f"/api/history/{body['id']}?client_id={'b' * 32}").status_code == 404
    assert client.delete(f"/api/history/{body['id']}?client_id={CLIENT}").status_code == 200
    assert client.get(f"/api/history/{body['id']}?client_id={CLIENT}").status_code == 404


def test_bad_client_id(client):
    assert client.get("/api/history?client_id=short").status_code == 400


def test_trust_score_formula():
    claims = [
        {"verdict": "supported", "evidence": [{"sentence_id": "S1"}], "contradicted": []},
        {"verdict": "supported", "evidence": [{"sentence_id": "S2"}], "contradicted": []},
        {"verdict": "unsupported", "evidence": [], "contradicted": []},
        {"verdict": "contradicted", "evidence": [], "contradicted": [{"sentence_id": "S3"}]},
    ]
    result = app_module.pipeline.reasoning.trust_score(claims)
    # 70 * 2/4 = 35, 30 * 2/4 = 15, one contradiction = -15  -> 35
    assert result["score"] == 35
    assert len(result["reasons"]) >= 3


def test_missing_info_shape(client, article_text):
    body = client.post(
        "/api/analyze",
        json={"article": article_text, "client_id": "", "save": False},
    ).json()
    assert body["id"] is None
    for item in body["missing_info"]:
        assert item["facts"]
        assert item["sentence_id"].startswith("S")


def teardown_module(module):
    database.DB_PATH.unlink(missing_ok=True)


# ---------------- Stage 2: article fact verification ----------------

def test_claims_keep_article_wording():
    import claim_extract
    import reasoning

    sentences = reasoning.split_sentences(
        "The Eiffel Tower is a wrought-iron tower in Paris. "
        "It was completed in 1889 and is 330 metres tall. "
        "I think it is beautiful and I hope to visit."
    )
    claims = claim_extract.extract_claims(sentences)
    assert claims, "the article has checkable facts"
    article_text = " ".join(sentence["text"] for sentence in sentences)
    for claim in claims:
        assert claim["text"] in article_text
        assert claim["sentence_id"].startswith("S")
        assert claim["query"]
    assert all("hope to visit" not in claim["text"] for claim in claims)


def test_duplicate_reports_are_not_independent():
    import independence

    rows = [
        {"title": "Eiffel Tower reopens after repairs", "url": "https://www.reuters.com/a",
         "publisher": "Reuters", "snippet": "The Eiffel Tower reopened on Monday after repairs.",
         "published_at": "2024-01-01"},
        {"title": "Eiffel Tower reopens after repairs", "url": "https://example.com/b",
         "publisher": "Example News", "snippet": "The Eiffel Tower reopened on Monday after repairs.",
         "published_at": "2024-02-01"},
        {"title": "New parking rules in Paris", "url": "https://www.bbc.com/c",
         "publisher": "BBC", "snippet": "Paris changed its parking rules this week.",
         "published_at": "2024-03-01"},
    ]
    marked = independence.cluster_results(rows)
    independent = [item for item in marked if item["independent"]]
    copies = [item for item in marked if not item["independent"]]
    assert len(independent) == 2
    assert len(copies) == 1
    assert copies[0]["duplicate_of"]
    assert copies[0]["independence_reason"] in {"same headline", "same text (syndicated report)"}


def test_factcheck_without_search_is_honest(monkeypatch, client):
    """No search provider must give 'search unavailable', never a verdict."""
    import factcheck
    import websearch

    monkeypatch.setattr(websearch, "available_providers", lambda: [])
    article = (
        "The city council approved a new park on Monday. The park will open in spring "
        "and will have 40 trees and a playground for children from the neighbourhood."
    )
    result = factcheck.verify(article)
    assert result["available"] is False
    assert result["search_unavailable"] is True
    assert result["summary"]["verified"] == 0
    assert result["summary"]["contradicted"] == 0
    for claim in result["claims"]:
        assert claim["status"] == "insufficient"
        assert claim["evidence"] == []


def test_factcheck_endpoint_validates_input(client):
    assert client.post("/api/factcheck", json={"article": "Short."}).status_code == 400


@pytest.mark.skipif(
    os.environ.get("NEWSLENS_LIVE_SEARCH") != "1",
    reason="set NEWSLENS_LIVE_SEARCH=1 to use the real search services",
)
def test_factcheck_live_search_returns_real_sources():
    """Live test: real search, real pages, real links. Needs internet."""
    import factcheck

    article = (
        "The Eiffel Tower is a wrought-iron tower in Paris, France. It was designed by "
        "Gustave Eiffel's engineering company and was completed in 1889. "
        "The tower is 500 metres tall. "
        "It was the tallest man-made structure in the world until 1930."
    )
    result = factcheck.verify(article, max_claims=3)
    assert result["available"] is True
    assert result["claims"]
    statuses = {"verified", "contradicted", "insufficient", "conflicting"}
    evidence_seen = 0
    for claim in result["claims"]:
        assert claim["status"] in statuses
        assert claim["reason"]
        for item in claim["evidence"]:
            evidence_seen += 1
            assert item["url"].startswith("http")
            assert item["publisher"]
            assert item["credibility"]["label"] in {"High", "Medium", "Low"}
            assert item["relation"] in {"supports", "contradicts", "neutral"}
    height = [claim for claim in result["claims"] if "500" in claim["text"]]
    if height and evidence_seen:
        assert height[0]["status"] != "verified"
