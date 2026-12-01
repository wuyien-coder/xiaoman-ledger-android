"""Unified response envelope and typed API errors."""
from __future__ import annotations

import uuid
from typing import Any

from fastapi.responses import JSONResponse

from config import ERROR_HTTP_STATUS, ERR_INVALID_REQUEST, ERR_OK, ERR_WHITELIST_VIOLATION, SCHEMA_VERSION


class ApiError(Exception):
    """Application error mapped to a stable error_code envelope."""

    def __init__(self, error_code: str, message: str = "", status_code: int | None = None) -> None:
        super().__init__(message or error_code)
        self.error_code = error_code
        self.message = message
        self.status_code = status_code or ERROR_HTTP_STATUS.get(error_code, 400)


def new_request_id() -> str:
    return str(uuid.uuid4())


def envelope(data: Any = None, error_code: str = ERR_OK,
             message: str = "", request_id: str | None = None) -> dict[str, Any]:
    return {
        "schema_version": SCHEMA_VERSION,
        "request_id": request_id or new_request_id(),
        "error_code": error_code,
        "message": message or ("ok" if error_code == ERR_OK else error_code),
        "data": data,
    }


def ok(data: Any, request_id: str | None = None) -> dict[str, Any]:
    return envelope(data=data, error_code=ERR_OK, message="ok", request_id=request_id)


def error_response(error_code: str, message: str = "", request_id: str | None = None,
                   status_code: int | None = None) -> JSONResponse:
    """Build an error envelope; infer callers override status_code to 200."""
    return JSONResponse(
        status_code=status_code if status_code is not None else ERROR_HTTP_STATUS.get(error_code, 400),
        content=envelope(data=None, error_code=error_code, message=message, request_id=request_id),
    )


def validation_error_code(message: str) -> str:
    if "forbidden" in message.lower():
        return ERR_WHITELIST_VIOLATION
    return ERR_INVALID_REQUEST
