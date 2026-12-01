"""Strict Pydantic models for account and key endpoints (extra=forbid)."""
from __future__ import annotations

from typing import Literal

from pydantic import BaseModel, ConfigDict, EmailStr, Field, field_validator

from responses import ApiError


class StrictAccountModel(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True)


def _normalise_email(value: str) -> str:
    email = value.strip().lower()
    if not email or "@" not in email:
        raise ApiError(ERR_INVALID_EMAIL, "invalid email")
    return email


class RegisterRequest(StrictAccountModel):
    email: EmailStr
    password: str = Field(min_length=10, max_length=128)

    @field_validator("email")
    @classmethod
    def normalise_email(cls, value: str) -> str:
        return _normalise_email(value)

    @field_validator("password")
    @classmethod
    def strong_password(cls, value: str) -> str:
        if len(value) < 10:
            raise ApiError(ERR_WEAK_PASSWORD, "password must have at least 10 characters")
        return value


class LoginRequest(StrictAccountModel):
    email: EmailStr
    password: str = Field(min_length=1, max_length=128)

    @field_validator("email")
    @classmethod
    def normalise_email(cls, value: str) -> str:
        return _normalise_email(value)


class RefreshRequest(StrictAccountModel):
    refresh_token: str = Field(min_length=1, max_length=512)


class LogoutRequest(StrictAccountModel):
    refresh_token: str = Field(min_length=1, max_length=512)


class KeyConfigRequest(StrictAccountModel):
    api_key: str = Field(min_length=1, max_length=1024)
    provider: str = Field(default="openai-compatible", min_length=1, max_length=32)


class PrefsUpdateRequest(StrictAccountModel):
    gateway_enabled: bool = False
    model: str = Field(default="", max_length=64)


class DeleteAccountRequest(StrictAccountModel):
    password: str = Field(min_length=1, max_length=128)


class TokenData(StrictAccountModel):
    access_token: str
    refresh_token: str
    token_type: Literal["Bearer"] = "Bearer"
    expires_in: int
    user_id: str
    email: str


class RefreshData(StrictAccountModel):
    access_token: str
    refresh_token: str
    token_type: Literal["Bearer"] = "Bearer"
    expires_in: int


class UserData(StrictAccountModel):
    user_id: str
    email: str
    is_active: bool


class KeyStatusData(StrictAccountModel):
    configured: bool
    llm_key_mask: str = "****"
    provider: str = ""
    updated_at: str = ""


class PrefsData(StrictAccountModel):
    gateway_enabled: bool
    model: str
