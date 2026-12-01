"""Bearer token parsing and authenticated-user dependency."""
from __future__ import annotations

from typing import Annotated

from fastapi import Depends, Header
from sqlalchemy.orm import Session

from config import ERR_UNAUTHORIZED, get_settings
from database import get_db
from models import User
from responses import ApiError
from security import AuthError, decode_access_token


def bearer_token(authorization: str | None) -> str:
    """Extract the token from a Bearer header without echoing it."""
    if not authorization:
        raise ApiError(ERR_UNAUTHORIZED, "missing Authorization header")
    parts = authorization.strip().split(" ", 1)
    if len(parts) != 2 or parts[0].lower() != "bearer" or not parts[1].strip():
        raise ApiError(ERR_UNAUTHORIZED, "invalid Authorization header")
    return parts[1].strip()


def user_id_from_header(authorization: str | None) -> str:
    """Decode an access token and return the subject (used by the infer route)."""
    token = bearer_token(authorization)
    try:
        claims = decode_access_token(token, get_settings().jwt_secret)
    except AuthError as exc:
        raise ApiError(exc.error_code, "access token rejected") from exc
    return str(claims.get("sub", ""))


def get_current_user(
    authorization: Annotated[str | None, Header(alias="Authorization")] = None,
    db: Session = Depends(get_db),
) -> User:
    """FastAPI dependency for account routes (real HTTP status on failure)."""
    user_id = user_id_from_header(authorization)
    user = db.get(User, user_id)
    if user is None or not user.is_active:
        raise ApiError(ERR_UNAUTHORIZED, "account unavailable")
    return user


CurrentUser = Annotated[User, Depends(get_current_user)]
