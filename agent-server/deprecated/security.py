"""Password hashing, access tokens and rotating opaque refresh tokens."""
from __future__ import annotations

import hashlib
import secrets
import uuid
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone

import jwt
from argon2 import PasswordHasher
from argon2.exceptions import InvalidHashError, VerificationError, VerifyMismatchError

from config import ERR_TOKEN_EXPIRED, ERR_UNAUTHORIZED

_PASSWORD_HASHER = PasswordHasher(time_cost=2, memory_cost=65536, parallelism=2)
_ALGORITHM = "HS256"
_ISSUER = "xiaoman-ledger"


class AuthError(Exception):
    """Authentication failure carrying a stable protocol error code."""

    def __init__(self, error_code: str, message: str = "") -> None:
        super().__init__(message or error_code)
        self.error_code = error_code


def hash_password(password: str) -> str:
    """Return an Argon2id PHC string."""
    return _PASSWORD_HASHER.hash(password)


def verify_password(password_hash: str, password: str) -> bool:
    try:
        return bool(_PASSWORD_HASHER.verify(password_hash, password))
    except (VerifyMismatchError, VerificationError, InvalidHashError):
        return False


def _aware(value: datetime) -> datetime:
    return value if value.tzinfo is not None else value.replace(tzinfo=timezone.utc)


def create_access_token(user_id: str, secret: str, ttl_seconds: int) -> tuple[str, str]:
    """Return (token, jti). JWT is signed with HS256 and carries user id only."""
    if not secret:
        raise AuthError(ERR_UNAUTHORIZED, "jwt secret missing")
    now = datetime.now(timezone.utc)
    jti = str(uuid.uuid4())
    claims = {
        "sub": user_id,
        "jti": jti,
        "iat": now,
        "exp": now + timedelta(seconds=ttl_seconds),
        "iss": _ISSUER,
        "typ": "access",
    }
    return jwt.encode(claims, secret, algorithm=_ALGORITHM), jti


def decode_access_token(token: str, secret: str) -> dict[str, object]:
    """Decode and verify an access token; never include the token in errors."""
    if not secret or not token:
        raise AuthError(ERR_UNAUTHORIZED, "missing bearer token")
    try:
        claims = jwt.decode(
            token,
            secret,
            algorithms=[_ALGORITHM],
            issuer=_ISSUER,
            options={"require": ["sub", "exp", "iat"]},
        )
    except jwt.ExpiredSignatureError as exc:
        raise AuthError(ERR_TOKEN_EXPIRED, "access token expired") from exc
    except jwt.PyJWTError as exc:
        raise AuthError(ERR_UNAUTHORIZED, "invalid access token") from exc
    if claims.get("typ") != "access" or not claims.get("sub"):
        raise AuthError(ERR_UNAUTHORIZED, "invalid access token claims")
    return claims


def new_refresh_token() -> str:
    """Opaque, high-entropy refresh token; only its digest is persisted."""
    return secrets.token_urlsafe(48)


def hash_refresh_token(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


@dataclass(frozen=True)
class RefreshContext:
    user_id: str
    family_id: str
    token_hash: str
    expires_at: datetime
    revoked_at: datetime | None
    device_label: str


def verify_refresh_context(context: RefreshContext | None) -> None:
    """Validate lifetime/revocation; reuse detection is handled by the service."""
    if context is None:
        raise AuthError(ERR_UNAUTHORIZED, "unknown refresh token")
    if context.revoked_at is not None:
        raise AuthError(ERR_UNAUTHORIZED, "refresh token revoked")
    if _aware(context.expires_at) <= datetime.now(timezone.utc):
        raise AuthError(ERR_TOKEN_EXPIRED, "refresh token expired")
