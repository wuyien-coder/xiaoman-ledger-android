"""Account and key services: all database writes and secret handling live here."""
from __future__ import annotations

import threading
import time
import uuid
from collections import defaultdict, deque
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone

from sqlalchemy import select
from sqlalchemy.orm import Session

from config import (
    ERR_AUTH_RATE_LIMITED,
    ERR_EMAIL_EXISTS,
    ERR_FORBIDDEN,
    ERR_INVALID_CREDENTIALS,
    ERR_KEY_NOT_CONFIGURED,
    ERR_UNAUTHORIZED,
    Settings,
    get_settings,
)
from crypto import CryptoError, mask_key, open_user_key, seal_user_key, unwrap_dek
from models import AccountPref, RefreshToken, User, UserKey
from responses import ApiError
from security import (
    AuthError,
    RefreshContext,
    create_access_token,
    hash_password,
    hash_refresh_token,
    new_refresh_token,
    verify_password,
    verify_refresh_context,
)


class AuthRateLimiter:
    """Thread-safe in-memory counter keyed by (client ip, normalised email)."""

    def __init__(self, limit: int = 5, window_seconds: int = 60) -> None:
        self.limit = limit
        self.window_seconds = window_seconds
        self._hits: dict[tuple[str, str], deque[float]] = defaultdict(deque)
        self._lock = threading.Lock()

    def check(self, ip: str, email: str) -> None:
        now = time.monotonic()
        key = (ip or "unknown", email.strip().lower())
        with self._lock:
            hits = self._hits[key]
            while hits and now - hits[0] >= self.window_seconds:
                hits.popleft()
            if len(hits) >= self.limit:
                raise ApiError(ERR_AUTH_RATE_LIMITED, "too many attempts, try again later")
            hits.append(now)

    def clear(self) -> None:
        with self._lock:
            self._hits.clear()


AUTH_RATE_LIMITER = AuthRateLimiter()


@dataclass(frozen=True)
class IssuedTokens:
    access_token: str
    refresh_token: str
    expires_in: int
    user_id: str
    email: str


class AuthService:
    """Registration, login, refresh rotation, logout and account deletion."""

    def __init__(self, db: Session, settings: Settings | None = None,
                 rate_limiter: AuthRateLimiter | None = None) -> None:
        self.db = db
        self.settings = settings or get_settings()
        self.rate_limiter = rate_limiter or AUTH_RATE_LIMITER

    def _issue(self, user: User, device_label: str = "") -> IssuedTokens:
        access, _ = create_access_token(user.id, self.settings.jwt_secret, self.settings.access_ttl)
        refresh = new_refresh_token()
        row = RefreshToken(
            id=str(uuid.uuid4()),
            user_id=user.id,
            token_hash=hash_refresh_token(refresh),
            family_id=str(uuid.uuid4()),
            expires_at=datetime.now(timezone.utc).replace(tzinfo=None)
            + timedelta(seconds=self.settings.refresh_ttl),
            revoked_at=None,
            device_label=device_label[:128],
        )
        self.db.add(row)
        self.db.commit()
        return IssuedTokens(
            access_token=access,
            refresh_token=refresh,
            expires_in=self.settings.access_ttl,
            user_id=user.id,
            email=user.email,
        )

    def register(self, email: str, password: str, ip: str = "",
                 device_label: str = "") -> IssuedTokens:
        self.rate_limiter.check(ip, email)
        normalised = email.strip().lower()
        exists = self.db.scalar(select(User).where(User.email == normalised))
        if exists is not None:
            raise ApiError(ERR_EMAIL_EXISTS, "email already registered")
        user = User(
            id=str(uuid.uuid4()),
            email=normalised,
            password_hash=hash_password(password),
            is_active=True,
        )
        self.db.add(user)
        self.db.flush()
        self.db.add(AccountPref(user_id=user.id, gateway_enabled=False, model=""))
        self.db.commit()
        self.db.refresh(user)
        return self._issue(user, device_label)

    def login(self, email: str, password: str, ip: str = "",
              device_label: str = "") -> IssuedTokens:
        self.rate_limiter.check(ip, email)
        normalised = email.strip().lower()
        user = self.db.scalar(select(User).where(User.email == normalised))
        if user is None or not user.is_active or not verify_password(user.password_hash, password):
            raise ApiError(ERR_INVALID_CREDENTIALS, "email or password incorrect")
        return self._issue(user, device_label)

    def _find_refresh(self, token: str) -> RefreshToken | None:
        digest = hash_refresh_token(token)
        return self.db.scalar(select(RefreshToken).where(RefreshToken.token_hash == digest))

    def _context(self, row: RefreshToken) -> RefreshContext:
        return RefreshContext(
            user_id=row.user_id,
            family_id=row.family_id,
            token_hash=row.token_hash,
            expires_at=row.expires_at,
            revoked_at=row.revoked_at,
            device_label=row.device_label,
        )

    def _revoke_family(self, family_id: str) -> None:
        rows = self.db.scalars(
            select(RefreshToken).where(RefreshToken.family_id == family_id)
        ).all()
        now = datetime.now(timezone.utc).replace(tzinfo=None)
        for row in rows:
            if row.revoked_at is None:
                row.revoked_at = now
        self.db.commit()

    def refresh(self, refresh_token: str, device_label: str = "") -> IssuedTokens:
        """Rotate the presented token; any reuse revokes the whole family."""
        row = self._find_refresh(refresh_token)
        if row is None:
            raise ApiError(ERR_UNAUTHORIZED, "unknown refresh token")
        if row.revoked_at is not None:
            self._revoke_family(row.family_id)
            raise ApiError(ERR_UNAUTHORIZED, "refresh token reuse detected")
        try:
            verify_refresh_context(self._context(row))
        except AuthError as exc:
            if exc.error_code == "40102":
                self._revoke_family(row.family_id)
            raise ApiError(exc.error_code, "refresh token expired") from exc

        user = self.db.get(User, row.user_id)
        if user is None or not user.is_active:
            raise ApiError(ERR_UNAUTHORIZED, "account unavailable")

        now = datetime.now(timezone.utc).replace(tzinfo=None)
        row.revoked_at = now
        new_token = new_refresh_token()
        self.db.add(
            RefreshToken(
                id=str(uuid.uuid4()),
                user_id=user.id,
                token_hash=hash_refresh_token(new_token),
                family_id=row.family_id,
                expires_at=now + timedelta(seconds=self.settings.refresh_ttl),
                revoked_at=None,
                device_label=(device_label or row.device_label)[:128],
            )
        )
        access, _ = create_access_token(user.id, self.settings.jwt_secret, self.settings.access_ttl)
        self.db.commit()
        return IssuedTokens(
            access_token=access,
            refresh_token=new_token,
            expires_in=self.settings.access_ttl,
            user_id=user.id,
            email=user.email,
        )

    def logout(self, refresh_token: str) -> None:
        row = self._find_refresh(refresh_token)
        if row is None:
            return
        self._revoke_family(row.family_id)

    def delete_account(self, user: User, password: str) -> None:
        if not verify_password(user.password_hash, password):
            raise ApiError(ERR_FORBIDDEN, "password incorrect")
        # FK cascades remove tokens, encrypted keys and preferences. Local
        # SQLite ledger data on the device is deliberately untouched.
        self.db.delete(user)
        self.db.commit()


class KeyService:
    """Envelope-encrypted per-user LLM keys and non-sensitive preferences."""

    def __init__(self, db: Session, settings: Settings | None = None) -> None:
        self.db = db
        self.settings = settings or get_settings()

    def _row(self, user_id: str) -> UserKey | None:
        return self.db.get(UserKey, user_id)

    def configure_key(self, user_id: str, plain_key: str, provider: str) -> dict[str, object]:
        existing = self._row(user_id)
        envelope, _ = seal_user_key(user_id, plain_key, self.settings.app_master_key)
        if existing is None:
            existing = UserKey(user_id=user_id)
            self.db.add(existing)
        existing.dek_encrypted = envelope.dek_encrypted
        existing.dek_nonce = envelope.dek_nonce
        existing.llm_key_encrypted = envelope.key_encrypted
        existing.llm_key_nonce = envelope.key_nonce
        existing.llm_key_mask = mask_key(plain_key)
        existing.provider = provider
        existing.updated_at = datetime.now(timezone.utc).replace(tzinfo=None)
        self.db.commit()
        return self.status(user_id)

    def status(self, user_id: str) -> dict[str, object]:
        row = self._row(user_id)
        if row is None:
            return {"configured": False, "llm_key_mask": "****", "provider": "", "updated_at": ""}
        return {
            "configured": True,
            "llm_key_mask": row.llm_key_mask,
            "provider": row.provider,
            "updated_at": row.updated_at.isoformat() + "Z" if row.updated_at else "",
        }

    def delete_key(self, user_id: str) -> None:
        row = self._row(user_id)
        if row is not None:
            self.db.delete(row)
            self.db.commit()

    def decrypt_key(self, user_id: str | None = None) -> str:
        if not user_id:
            raise ApiError(ERR_KEY_NOT_CONFIGURED, "account required")
        row = self._row(user_id)
        if row is None:
            raise ApiError(ERR_KEY_NOT_CONFIGURED, "api key not configured")
        try:
            dek = unwrap_dek(user_id, row.dek_encrypted, row.dek_nonce, self.settings.app_master_key)
            return open_user_key(user_id, row.llm_key_encrypted, row.llm_key_nonce, dek)
        except CryptoError as exc:
            raise ApiError(ERR_KEY_NOT_CONFIGURED, "stored key is unreadable") from exc

    def effective_model(self, user_id: str) -> str:
        pref = self.db.get(AccountPref, user_id)
        return (pref.model if pref is not None and pref.model else self.settings.llm_model)

    def get_prefs(self, user_id: str) -> dict[str, object]:
        pref = self.db.get(AccountPref, user_id)
        if pref is None:
            pref = AccountPref(user_id=user_id, gateway_enabled=False, model="")
            self.db.add(pref)
            self.db.commit()
        return {"gateway_enabled": bool(pref.gateway_enabled), "model": pref.model}

    def update_prefs(self, user_id: str, gateway_enabled: bool, model: str) -> dict[str, object]:
        pref = self.db.get(AccountPref, user_id)
        if pref is None:
            pref = AccountPref(user_id=user_id)
            self.db.add(pref)
        pref.gateway_enabled = bool(gateway_enabled)
        pref.model = model.strip()[:64]
        self.db.commit()
        return {"gateway_enabled": pref.gateway_enabled, "model": pref.model}

    def is_gateway_enabled(self, user_id: str) -> bool:
        pref = self.db.get(AccountPref, user_id)
        return bool(pref is not None and pref.gateway_enabled)

    def purge_user(self, user_id: str) -> None:
        """Remove a user's encrypted key material (used before account deletion)."""
        row = self._row(user_id)
        if row is not None:
            self.db.delete(row)
            self.db.commit()
