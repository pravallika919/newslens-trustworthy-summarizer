"""API tests for NewsLens AI.

Run from the project folder with the virtual environment active:
    python -m pytest tests -q            (or)     python tests/test_app.py

The analysis test loads the real models, so it is slow on the first run.
Document tests build a real PDF, DOCX and TXT file and read them back.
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

    article_sentences = {s["text"] for s in body["sentences"]}
    for claim in body["claims"]:
        assert claim["verdict"] in {"supported", "contradicted", "unsupported"}
        if claim["verdict"] == "supported":
            assert claim["evidence"], "a supported claim must show evidence"
        # Every evidence sentence must be a real article sentence.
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
