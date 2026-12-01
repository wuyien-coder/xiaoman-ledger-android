"""Alembic environment: reads DATABASE_URL from env and mirrors ORM metadata."""
from __future__ import annotations

import os
import sys
from logging.config import fileConfig
from pathlib import Path

from alembic import context
from sqlalchemy import create_engine, pool

SERVER_ROOT = Path(__file__).resolve().parents[1]
if str(SERVER_ROOT) not in sys.path:
    sys.path.insert(0, str(SERVER_ROOT))

from config import get_settings  # noqa: E402
from models import Base  # noqa: E402

config = context.config
if config.config_file_name and Path(config.config_file_name).exists():
    fileConfig(config.config_file_name)

raw_url = os.getenv("DATABASE_URL", config.get_main_option("sqlalchemy.url"))
url = raw_url.replace("%%", "%")
if url.startswith("sqlite:///") and not url.startswith("sqlite:///:memory:"):
    db_path = Path(url[len("sqlite:///"):])
    if not db_path.is_absolute():
        db_path = (SERVER_ROOT / db_path).resolve()
    db_path.parent.mkdir(parents=True, exist_ok=True)
config.set_main_option("sqlalchemy.url", url)
target_metadata = Base.metadata


def run_migrations_offline() -> None:
    context.configure(
        url=url, target_metadata=target_metadata, literal_binds=True,
        dialect_opts={"paramstyle": "named"}, compare_type=True,
    )
    with context.begin_transaction():
        context.run_migrations()


def run_migrations_online() -> None:
    if url.startswith("sqlite:"):
        connectable = create_engine(url, poolclass=pool.NullPool, future=True)
    else:
        connectable = create_engine(url, poolclass=pool.NullPool, future=True)
    with connectable.connect() as connection:
        context.configure(connection=connection, target_metadata=target_metadata,
                          compare_type=True, render_as_batch=url.startswith("sqlite:"))
        with context.begin_transaction():
            context.run_migrations()
    connectable.dispose()


if context.is_offline_mode():
    run_migrations_offline()
else:
    # Touch settings so an invalid KEK/JWT env fails before any schema change.
    get_settings()
    run_migrations_online()
