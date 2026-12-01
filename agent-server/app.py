"""Archived FastAPI health stub of the retired 3.x agent gateway.

The 4.0.0 Android app talks directly to the model endpoint and never calls
this service. Only ``GET /health`` remains for historical local demos; all
inference, auth and account routes were removed in 4.0.0.
"""
from __future__ import annotations

from fastapi import FastAPI

SCHEMA_VERSION = 1
VERSION = "archived"

app = FastAPI(title="Xiaoman Ledger (archived)", version=VERSION)


@app.get("/health")
async def health() -> dict[str, object]:
    """Minimal liveness endpoint; it has no request body and no secrets."""
    return {"status": "ok", "schema_version": SCHEMA_VERSION, "version": VERSION}
