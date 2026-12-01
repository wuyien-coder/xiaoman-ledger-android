"""SQLAlchemy engine and session factory. Schema creation belongs to Alembic only."""
from __future__ import annotations

import os
from pathlib import Path
from typing import Iterator

from sqlalchemy import create_engine, event
from sqlalchemy.engine import Engine
from sqlalchemy.orm import Session, sessionmaker

from config import get_settings

SERVER_ROOT = Path(__file__).resolve().parent


def _normalise_database_url(url: str) -> str:
    """Resolve a relative SQLite path against the server directory."""
    prefix = "sqlite:///"
    if not url.startswith(prefix) or url == "sqlite:///:memory:":
        return url
    raw = url[len(prefix):]
    if raw.startswith(":memory:"):
        return url
    if os.path.isabs(raw):
        path = Path(raw)
    else:
        path = (SERVER_ROOT / raw).resolve()
    path.parent.mkdir(parents=True, exist_ok=True)
    return prefix + str(path).replace("\\", "/")


_ENGINE: Engine | None = None
_SESSION_FACTORY: sessionmaker[Session] | None = None


def get_engine() -> Engine:
    """Lazily build the engine so tests can override DATABASE_URL before use."""
    global _ENGINE, _SESSION_FACTORY
    if _ENGINE is None:
        url = _normalise_database_url(get_settings().database_url)
        if url.startswith("sqlite:"):
            _ENGINE = create_engine(url, connect_args={"check_same_thread": False}, future=True)

            @event.listens_for(_ENGINE, "connect")
            def _enable_sqlite_foreign_keys(dbapi_connection, _connection_record) -> None:
                cursor = dbapi_connection.cursor()
                cursor.execute("PRAGMA foreign_keys=ON")
                cursor.close()
        else:
            _ENGINE = create_engine(url, future=True)
        _SESSION_FACTORY = sessionmaker(bind=_ENGINE, autoflush=False, expire_on_commit=False, future=True)
    return _ENGINE


def get_session_factory() -> sessionmaker[Session]:
    if _SESSION_FACTORY is None:
        get_engine()
    assert _SESSION_FACTORY is not None
    return _SESSION_FACTORY


def SessionLocal() -> Session:  # noqa: N802 - keeps the familiar factory name
    return get_session_factory()()


def get_db() -> Iterator[Session]:
    session = SessionLocal()
    try:
        yield session
    finally:
        session.close()


def reset_engine() -> None:
    """Testing helper: drop cached engine/session factory (never creates schema)."""
    global _ENGINE, _SESSION_FACTORY
    if _ENGINE is not None:
        _ENGINE.dispose()
    _ENGINE = None
    _SESSION_FACTORY = None
