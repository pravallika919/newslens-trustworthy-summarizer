"""Summary history in a local SQLite database.

One row holds one finished analysis. Rows belong to an anonymous client id
that the browser or the Android app makes once and keeps. No account, no
email, no name is stored. Queries use parameters, never string joins.
"""

import json
import sqlite3
import time
import uuid
from contextlib import contextmanager
from pathlib import Path

import config

DB_PATH = Path(config.DB_PATH)
if not DB_PATH.is_absolute():
    DB_PATH = Path(__file__).parent / DB_PATH
DB_PATH.parent.mkdir(parents=True, exist_ok=True)

_SCHEMA = """
CREATE TABLE IF NOT EXISTS summaries (
    id          TEXT PRIMARY KEY,
    client_id   TEXT NOT NULL,
    created_at  INTEGER NOT NULL,
    source_name TEXT NOT NULL DEFAULT '',
    title       TEXT NOT NULL DEFAULT '',
    trust_score INTEGER NOT NULL DEFAULT 0,
    claim_count INTEGER NOT NULL DEFAULT 0,
    payload     TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_summaries_client
    ON summaries (client_id, created_at DESC);
"""


@contextmanager
def _connect():
    connection = sqlite3.connect(DB_PATH, timeout=10)
    connection.row_factory = sqlite3.Row
    try:
        yield connection
        connection.commit()
    finally:
        connection.close()


def init() -> None:
    with _connect() as connection:
        connection.executescript(_SCHEMA)


init()


def save(client_id: str, source_name: str, result: dict) -> str:
    """Store one analysis and return its id. Keeps the newest rows only."""
    record_id = uuid.uuid4().hex[:16]
    created = int(time.time())
    payload = json.dumps(result, ensure_ascii=False)
    with _connect() as connection:
        connection.execute(
            "INSERT INTO summaries (id, client_id, created_at, source_name,"
            " title, trust_score, claim_count, payload) VALUES (?,?,?,?,?,?,?,?)",
            (
                record_id,
                client_id,
                created,
                source_name[:200],
                result.get("summary", "")[:120],
                int(result.get("trust", {}).get("score", 0)),
                len(result.get("claims", [])),
                payload,
            ),
        )
        # Drop old rows for this client, so the database stays small.
        connection.execute(
            "DELETE FROM summaries WHERE client_id = ? AND id NOT IN ("
            " SELECT id FROM summaries WHERE client_id = ?"
            " ORDER BY created_at DESC LIMIT ?)",
            (client_id, client_id, config.HISTORY_LIMIT_PER_CLIENT),
        )
    return record_id


def list_for(client_id: str, limit: int = 50) -> list[dict]:
    limit = max(1, min(limit, config.HISTORY_LIMIT_PER_CLIENT))
    with _connect() as connection:
        rows = connection.execute(
            "SELECT id, created_at, source_name, title, trust_score, claim_count"
            " FROM summaries WHERE client_id = ? ORDER BY created_at DESC LIMIT ?",
            (client_id, limit),
        ).fetchall()
    return [dict(row) for row in rows]


def attach_factcheck(client_id: str, record_id: str, fact_check: dict) -> bool:
    """Add the external fact check to an already saved analysis."""
    with _connect() as connection:
        row = connection.execute(
            "SELECT payload FROM summaries WHERE client_id = ? AND id = ?",
            (client_id, record_id),
        ).fetchone()
        if row is None:
            return False
        payload = json.loads(row["payload"])
        payload["fact_check"] = fact_check
        connection.execute(
            "UPDATE summaries SET payload = ? WHERE client_id = ? AND id = ?",
            (json.dumps(payload, ensure_ascii=False), client_id, record_id),
        )
    return True


def get(client_id: str, record_id: str) -> dict | None:
    with _connect() as connection:
        row = connection.execute(
            "SELECT payload FROM summaries WHERE client_id = ? AND id = ?",
            (client_id, record_id),
        ).fetchone()
    return json.loads(row["payload"]) if row else None


def delete(client_id: str, record_id: str) -> bool:
    with _connect() as connection:
        cursor = connection.execute(
            "DELETE FROM summaries WHERE client_id = ? AND id = ?",
            (client_id, record_id),
        )
    return cursor.rowcount > 0


def clear(client_id: str) -> int:
    with _connect() as connection:
        cursor = connection.execute(
            "DELETE FROM summaries WHERE client_id = ?", (client_id,)
        )
    return cursor.rowcount
