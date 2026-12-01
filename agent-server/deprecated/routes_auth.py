"""Authentication endpoints with real HTTP status codes."""
from __future__ import annotations

from fastapi import APIRouter, Depends, Request
from pydantic import ValidationError
from sqlalchemy.orm import Session

from database import get_db
from responses import ApiError, new_request_id, ok, validation_error_code
from schemas_account import (
    LoginRequest,
    LogoutRequest,
    RefreshData,
    RefreshRequest,
    RegisterRequest,
    TokenData,
)
from services import AuthService

router = APIRouter(tags=["auth"])


def _client_ip(request: Request) -> str:
    return request.client.host if request.client else ""


def _validation_error(exc: ValidationError) -> ApiError:
    message = str(exc)
    for detail in exc.errors():
        location = ".".join(str(part) for part in detail.get("loc", ()))
        ctx_error = detail.get("ctx", {}).get("error")
        if isinstance(ctx_error, ApiError):
            return ctx_error
        if "password" in location and detail.get("type") in {"string_too_short", "value_error"}:
            return ApiError("42202", "password must have at least 10 characters")
        if "email" in location:
            return ApiError("42201", "invalid email")
    return ApiError(validation_error_code(message), "invalid request")


@router.post("/v1/auth/register")
def register(payload: RegisterRequest, request: Request, db: Session = Depends(get_db)) -> dict:
    try:
        payload = RegisterRequest.model_validate(payload.model_dump())
    except ValidationError as exc:
        raise _validation_error(exc) from exc
    tokens = AuthService(db).register(
        payload.email, payload.password, _client_ip(request),
        request.headers.get("X-Device-Label", "")[:128],
    )
    return ok(TokenData(
        access_token=tokens.access_token,
        refresh_token=tokens.refresh_token,
        expires_in=tokens.expires_in,
        user_id=tokens.user_id,
        email=tokens.email,
    ).model_dump(), new_request_id())


@router.post("/v1/auth/login")
def login(payload: LoginRequest, request: Request, db: Session = Depends(get_db)) -> dict:
    tokens = AuthService(db).login(
        payload.email, payload.password, _client_ip(request),
        request.headers.get("X-Device-Label", "")[:128],
    )
    return ok(TokenData(
        access_token=tokens.access_token,
        refresh_token=tokens.refresh_token,
        expires_in=tokens.expires_in,
        user_id=tokens.user_id,
        email=tokens.email,
    ).model_dump(), new_request_id())


@router.post("/v1/auth/refresh")
def refresh(payload: RefreshRequest, request: Request, db: Session = Depends(get_db)) -> dict:
    tokens = AuthService(db).refresh(
        payload.refresh_token, request.headers.get("X-Device-Label", "")[:128]
    )
    return ok(RefreshData(
        access_token=tokens.access_token,
        refresh_token=tokens.refresh_token,
        expires_in=tokens.expires_in,
    ).model_dump(), new_request_id())


@router.post("/v1/auth/logout")
def logout(payload: LogoutRequest, db: Session = Depends(get_db)) -> dict:
    AuthService(db).logout(payload.refresh_token)
    return ok({"logged_out": True}, new_request_id())
