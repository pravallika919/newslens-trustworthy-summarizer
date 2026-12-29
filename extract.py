"""Read text from an uploaded article document.

Supported formats: PDF, DOCX and TXT. The file is read from memory only.
Nothing is written to disk, so an uploaded document leaves no copy behind.
"""

import io
import zipfile

import config

PDF = "pdf"
DOCX = "docx"
TXT = "txt"


class ExtractError(ValueError):
    """A file we cannot read, with a message that the user can understand."""


def _check_size(data: bytes, filename: str) -> None:
    if not data:
        raise ExtractError("The file is empty. Choose a file that has text.")
    if len(data) > config.MAX_UPLOAD_BYTES:
        limit = config.MAX_UPLOAD_BYTES // (1024 * 1024)
        raise ExtractError(f"The file is larger than {limit} MB. Choose a smaller file.")


def detect_kind(filename: str, data: bytes) -> str:
    """Find the real file type from the name and the first bytes.

    The name alone is not trusted: a PDF renamed to .txt must still fail.
    """
    name = (filename or "").lower()
    if data[:4] == b"%PDF":
        return PDF
    if data[:2] == b"PK" and name.endswith(".docx"):
        return DOCX
    if name.endswith(".pdf"):
        raise ExtractError("This file is named .pdf, but it is not a PDF file.")
    if name.endswith(".docx"):
        raise ExtractError("This file is named .docx, but it is not a Word file.")
    if name.endswith(".txt") or name.endswith(".text") or name.endswith(".md"):
        return TXT
    raise ExtractError("Unsupported file type. Use PDF, DOCX or TXT.")

def _read_pdf(data: bytes) -> tuple[str, int]:
    from pypdf import PdfReader
    from pypdf.errors import PdfReadError

    try:
        reader = PdfReader(io.BytesIO(data))
        if reader.is_encrypted:
            try:
                if reader.decrypt("") == 0:
                    raise ExtractError(
                        "This PDF is password protected. Remove the password and try again."
                    )
            except ExtractError:
                raise
            except Exception:
                raise ExtractError(
                    "This PDF is password protected. Remove the password and try again."
                )
        pages = reader.pages[: config.MAX_PDF_PAGES]
        text = "\n".join((page.extract_text() or "") for page in pages)
        return text, len(reader.pages)
    except ExtractError:
        raise
    except (PdfReadError, ValueError, KeyError, TypeError):
        raise ExtractError("This PDF is damaged or unreadable. Try another file.")


def _read_docx(data: bytes) -> str:
    import docx

    try:
        document = docx.Document(io.BytesIO(data))
    except (zipfile.BadZipFile, KeyError, ValueError):
        raise ExtractError("This Word file is damaged or unreadable. Try another file.")
    parts = [paragraph.text for paragraph in document.paragraphs]
    # Tables often hold article text too, so keep their cells.
    for table in document.tables:
        for row in table.rows:
            for cell in row.cells:
                parts.append(cell.text)
    return "\n".join(parts)


def _read_txt(data: bytes) -> str:
    for encoding in ("utf-8", "utf-16", "cp1252", "latin-1"):
        try:
            return data.decode(encoding)
        except UnicodeDecodeError:
            continue
    raise ExtractError("This text file uses an unknown character set. Save it as UTF-8.")


def extract(filename: str, data: bytes) -> dict:
    """Return the article text and simple file facts for the page."""
    _check_size(data, filename)
    kind = detect_kind(filename, data)

    if kind == PDF:
        text, pages = _read_pdf(data)
    elif kind == DOCX:
        text = _read_docx(data)
        pages = 0
    else:
        text = _read_txt(data)
        pages = 0

    # Normalise line breaks and drop control characters.
    text = text.replace("\r\n", "\n").replace("\r", "\n")
    text = "".join(ch for ch in text if ch == "\n" or ch == "\t" or ch.isprintable())
    text = "\n".join(line.strip() for line in text.split("\n"))
    text = "\n".join(line for line in text.split("\n") if line)
    text = text.strip()

    if len(text) < config.MIN_ARTICLE_CHARS:
        if kind == PDF:
            raise ExtractError(
                "No text was found in this PDF. It may be a scan (image only). "
                "Use a PDF with selectable text."
            )
        raise ExtractError("No usable text was found in this file. Try another file.")

    words = len(text.split())
    if words > config.MAX_ARTICLE_WORDS:
        raise ExtractError(
            f"The document has {words} words. The limit is {config.MAX_ARTICLE_WORDS}. "
            "Split it and try again."
        )

    return {
        "filename": filename or f"article.{kind}",
        "kind": kind,
        "bytes": len(data),
        "pages": pages,
        "words": words,
        "text": text,
        "truncated": pages > config.MAX_PDF_PAGES,
    }
