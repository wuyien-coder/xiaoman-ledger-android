"""Server configuration and frozen privacy whitelists."""
from __future__ import annotations

import base64
import binascii
import os
from dataclasses import dataclass

try:
    from dotenv import load_dotenv

    load_dotenv()
except ImportError:  # python-dotenv is optional at runtime
    pass

SCHEMA_VERSION = 1
API_PATH = "/v1/agent/infer"

SUPPORTED_INTENTS = frozenset(
    {"QUERY", "ADD", "ANALYSIS", "CHART", "CORRECT_CATEGORY", "CHAT"}
)
ALLOWED_SLOT_KEYS = frozenset(
    {
        "intent", "period", "type", "category", "metric",
        "chart_type", "dimension", "aggregation", "locale",
    }
)
# These fields must never enter a gateway request, at either end.
FORBIDDEN_FIELDS = frozenset(
    {
        "amount", "merchant", "note", "timestamp", "exact_date",
        "source_key", "account", "raw_text", "free_text", "bill", "transactions",
    }
)
REGISTERED_PLACEHOLDERS = frozenset(
    {
        "trend_direction", "top_category", "top_category_pct",
        "top_category_share", "dominant_category", "peak_month",
    }
)
ALLOWED_CHART_KEYS = frozenset(
    {"type", "dimension", "aggregation", "metric", "period", "title_key", "limit"}
)

# Protocol errors (HTTP 200 + error_code != 0 for the infer endpoint).
ERR_OK = "0"
ERR_INVALID_REQUEST = "40001"
ERR_UNSUPPORTED_INTENT = "40002"
ERR_WHITELIST_VIOLATION = "40003"
ERR_RATE_LIMITED = "42901"
ERR_LLM_ERROR = "50001"
ERR_TIMEOUT = "50002"
ERR_DISABLED = "50301"
# Account / key errors (real HTTP status codes on auth endpoints).
ERR_UNAUTHORIZED = "40101"
ERR_TOKEN_EXPIRED = "40102"
ERR_INVALID_CREDENTIALS = "40103"
ERR_FORBIDDEN = "40301"
ERR_NOT_FOUND = "40401"
ERR_EMAIL_EXISTS = "40901"
ERR_INVALID_EMAIL = "42201"
ERR_WEAK_PASSWORD = "42202"
ERR_AUTH_RATE_LIMITED = "42902"
ERR_KEY_NOT_CONFIGURED = "50302"

ERROR_MESSAGES = {
    ERR_OK: "ok",
    ERR_INVALID_REQUEST: "invalid request",
    ERR_UNSUPPORTED_INTENT: "unsupported intent",
    ERR_WHITELIST_VIOLATION: "whitelist violation",
    ERR_RATE_LIMITED: "rate limited",
    ERR_LLM_ERROR: "internal error",
    ERR_TIMEOUT: "timeout",
    ERR_DISABLED: "disabled",
    ERR_UNAUTHORIZED: "unauthorized",
    ERR_TOKEN_EXPIRED: "token expired",
    ERR_INVALID_CREDENTIALS: "invalid credentials",
    ERR_FORBIDDEN: "forbidden",
    ERR_NOT_FOUND: "not found",
    ERR_EMAIL_EXISTS: "email already registered",
    ERR_INVALID_EMAIL: "invalid email",
    ERR_WEAK_PASSWORD: "password too weak",
    ERR_AUTH_RATE_LIMITED: "too many attempts",
    ERR_KEY_NOT_CONFIGURED: "api key not configured",
}

# HTTP status used by account endpoints for each error code.
ERROR_HTTP_STATUS = {
    ERR_UNAUTHORIZED: 401,
    ERR_TOKEN_EXPIRED: 401,
    ERR_INVALID_CREDENTIALS: 401,
    ERR_FORBIDDEN: 403,
    ERR_NOT_FOUND: 404,
    ERR_INVALID_REQUEST: 400,
    ERR_EMAIL_EXISTS: 409,
    ERR_INVALID_EMAIL: 422,
    ERR_WEAK_PASSWORD: 422,
    ERR_AUTH_RATE_LIMITED: 429,
    ERR_RATE_LIMITED: 429,
    ERR_DISABLED: 503,
    ERR_KEY_NOT_CONFIGURED: 503,
    ERR_LLM_ERROR: 500,
    ERR_TIMEOUT: 504,
}

DEFAULT_DATABASE_URL = "sqlite:///./data/xiaoman.db"


def _read_bool(name: str, default: bool = False) -> bool:
    return os.getenv(name, str(default).lower()).strip().lower() in {"1", "true", "yes", "on"}


def _read_positive_int(name: str, default: int) -> int:
    try:
        value = int(os.getenv(name, str(default)))
    except (TypeError, ValueError):
        return default
    return value if value > 0 else default


def _read_master_key(raw: str) -> bytes:
    """Decode the base64 KEK; enforce exactly 32 bytes when supplied."""
    value = raw.strip()
    if not value:
        return b""
    try:
        key = base64.b64decode(value, validate=True)
    except (binascii.Error, ValueError) as exc:
        raise ValueError("APP_MASTER_KEY must be base64 encoded") from exc
    if len(key) != 32:
        raise ValueError("APP_MASTER_KEY must decode to exactly 32 bytes")
    return key


@dataclass(frozen=True)
class Settings:
    """Values read from environment; secrets are never logged or echoed."""

    llm_base_url: str = "https://api.openai.com/v1"
    llm_model: str = "gpt-4o-mini"
    llm_api_key: str = ""  # Deprecated: per-user keys are stored encrypted instead.
    connect_timeout_seconds: int = 8
    request_timeout_seconds: int = 15
    max_retries: int = 1
    host: str = "127.0.0.1"
    port: int = 8000
    require_https: bool = False
    jwt_secret: str = ""
    app_master_key: bytes = b""
    database_url: str = DEFAULT_DATABASE_URL
    access_ttl: int = 3600
    refresh_ttl: int = 2592000

    def public_dict(self) -> dict[str, object]:
        """Safe for health/debug output: no key, secret or token is included."""
        return {
            "llm_base_url": self.llm_base_url,
            "llm_model": self.llm_model,
            "llm_api_key_configured": bool(self.llm_api_key),
            "jwt_secret_configured": bool(self.jwt_secret),
            "app_master_key_configured": bool(self.app_master_key),
            "database_configured": bool(self.database_url),
            "access_ttl": self.access_ttl,
            "refresh_ttl": self.refresh_ttl,
            "require_https": self.require_https,
        }


def get_settings() -> Settings:
    """Build settings from env, validating secrets and TTLs."""
    jwt_secret = os.getenv("JWT_SECRET", "").strip()
    master_key = _read_master_key(os.getenv("APP_MASTER_KEY", ""))
    database_url = os.getenv("DATABASE_URL", DEFAULT_DATABASE_URL).strip()
    if not database_url:
        raise ValueError("DATABASE_URL must not be empty")
    return Settings(
        llm_base_url=os.getenv("LLM_BASE_URL", "https://api.openai.com/v1").strip(),
        llm_model=os.getenv("LLM_MODEL", "gpt-4o-mini").strip(),
        llm_api_key=os.getenv("LLM_API_KEY", "").strip(),
        connect_timeout_seconds=_read_positive_int("LLM_CONNECT_TIMEOUT", 8),
        request_timeout_seconds=_read_positive_int("LLM_REQUEST_TIMEOUT", 15),
        max_retries=_read_positive_int("LLM_MAX_RETRIES", 1),
        host=os.getenv("AGENT_HOST", "127.0.0.1").strip(),
        port=_read_positive_int("AGENT_PORT", 8000),
        require_https=_read_bool("AGENT_REQUIRE_HTTPS", False),
        jwt_secret=jwt_secret,
        app_master_key=master_key,
        database_url=database_url,
        access_ttl=_read_positive_int("ACCESS_TTL", 3600),
        refresh_ttl=_read_positive_int("REFRESH_TTL", 2592000),
    )


def require_production_secrets(settings: Settings) -> None:
    """Fail fast in production when the KEK or JWT secret is missing."""
    if not settings.app_master_key:
        raise RuntimeError("APP_MASTER_KEY is required in production")
    if not settings.jwt_secret:
        raise RuntimeError("JWT_SECRET is required in production")
