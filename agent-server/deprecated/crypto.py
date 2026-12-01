"""Envelope encryption for per-user LLM keys. Plaintext never touches storage."""
from __future__ import annotations

import base64
import os
from dataclasses import dataclass

from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives.ciphers.aead import AESGCM


class CryptoError(Exception):
    """Raised when ciphertext cannot be authenticated or the KEK is missing."""


@dataclass(frozen=True)
class EncryptedEnvelope:
    dek_encrypted: bytes
    dek_nonce: bytes
    key_encrypted: bytes
    key_nonce: bytes


def _kek(master_key: bytes) -> bytes:
    if len(master_key) != 32:
        raise CryptoError("APP_MASTER_KEY must be 32 bytes")
    return master_key


def _aad(user_id: str) -> bytes:
    return user_id.encode("utf-8")


def mask_key(plain_key: str) -> str:
    """Return a non-reversible display mask with at most the last four chars."""
    value = plain_key.strip()
    if len(value) <= 4:
        return "****"
    return "****" + value[-4:]


def seal_user_key(user_id: str, plain_key: str, master_key: bytes,
                  dek: bytes | None = None) -> tuple[EncryptedEnvelope, bytes]:
    """Encrypt a key with a fresh DEK, then wrap the DEK with the KEK.

    Returns the envelope and the generated DEK (in memory only) so callers may
    reuse it for the same request without another decrypt operation.
    """
    key_bytes = _kek(master_key)
    if not user_id or not plain_key:
        raise CryptoError("user_id and plain_key are required")
    renew_dek = dek if dek is not None else os.urandom(32)
    if len(renew_dek) != 32:
        raise CryptoError("DEK must be 32 bytes")
    dek_nonce = os.urandom(12)
    key_nonce = os.urandom(12)
    wrapped = AESGCM(key_bytes).encrypt(dek_nonce, renew_dek, _aad(user_id))
    encrypted = AESGCM(renew_dek).encrypt(key_nonce, plain_key.encode("utf-8"), _aad(user_id))
    return EncryptedEnvelope(wrapped, dek_nonce, encrypted, key_nonce), renew_dek


def unwrap_dek(user_id: str, dek_encrypted: bytes, dek_nonce: bytes,
               master_key: bytes) -> bytes:
    try:
        dek = AESGCM(_kek(master_key)).decrypt(dek_nonce, dek_encrypted, _aad(user_id))
    except InvalidTag as exc:
        raise CryptoError("cannot unwrap DEK") from exc
    if len(dek) != 32:
        raise CryptoError("invalid DEK length")
    return dek


def open_user_key(user_id: str, key_encrypted: bytes, key_nonce: bytes, dek: bytes) -> str:
    try:
        return AESGCM(dek).decrypt(key_nonce, key_encrypted, _aad(user_id)).decode("utf-8")
    except InvalidTag as exc:
        raise CryptoError("cannot decrypt API key") from exc
    except UnicodeDecodeError as exc:
        raise CryptoError("invalid decrypted key") from exc


def rotate_dek(user_id: str, key_encrypted: bytes, key_nonce: bytes, old_dek: bytes,
               master_key: bytes) -> EncryptedEnvelope:
    """Re-wrap the same plaintext key under a fresh DEK without exposing it."""
    plain = open_user_key(user_id, key_encrypted, key_nonce, old_dek)
    envelope, _ = seal_user_key(user_id, plain, master_key)
    return envelope


def encode_master_key_for_env(raw: bytes) -> str:
    """Helper for generating an APP_MASTER_KEY value (never logged by default)."""
    return base64.b64encode(raw).decode("ascii")
