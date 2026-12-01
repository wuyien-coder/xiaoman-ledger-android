"""OpenAI-compatible chat model wrapper with explicit per-user credentials."""
from __future__ import annotations

import json
from typing import Any

from config import (
    ERR_KEY_NOT_CONFIGURED,
    ERR_LLM_ERROR,
    ERR_RATE_LIMITED,
    ERR_TIMEOUT,
    REGISTERED_PLACEHOLDERS,
    Settings,
    get_settings,
)


class LLMError(Exception):
    error_code = ERR_LLM_ERROR


class LLMTimeout(LLMError):
    error_code = ERR_TIMEOUT


class LLMRateLimited(LLMError):
    error_code = ERR_RATE_LIMITED


class KeyNotConfigured(LLMError):
    error_code = ERR_KEY_NOT_CONFIGURED


SYSTEM_PROMPT = (
    "你是小满记账的中文解读助手。只输出 JSON 对象，字段为 narrative、metrics、advice、chart_config。"
    "narrative 和 advice 中禁止出现任何阿拉伯数字，只能使用占位符："
    + "、".join(sorted(REGISTERED_PLACEHOLDERS))
    + "。metrics 必须是这些占位符的子集。chart_config 只能包含枚举字段，"
    "禁止任何金额、数值或明细。"
)


class LLM:
    """Stateless wrapper: credentials are supplied by the caller, never by env."""

    def __init__(
        self,
        settings: Settings | None = None,
        *,
        api_key: str = "",
        base_url: str = "",
        model: str = "",
    ) -> None:
        self.settings = settings or get_settings()
        self.api_key = api_key or ""
        self.base_url = base_url or self.settings.llm_base_url
        self.model = model or self.settings.llm_model

    def generate(
        self,
        user_prompt: str,
        *,
        api_key: str | None = None,
        base_url: str | None = None,
        model: str | None = None,
    ) -> dict[str, Any]:
        """Return a parsed JSON object or raise LLMError (never leaks the key)."""
        key = api_key if api_key is not None else self.api_key
        endpoint = base_url if base_url is not None else self.base_url
        chosen_model = model if model is not None else self.model
        if not key:
            raise KeyNotConfigured("api key not configured for this account")
        try:
            from langchain_openai import ChatOpenAI
            from langchain_core.messages import HumanMessage, SystemMessage

            chat = ChatOpenAI(
                base_url=endpoint,
                model=chosen_model,
                api_key=key,
                timeout=self.settings.request_timeout_seconds,
                max_retries=self.settings.max_retries,
                model_kwargs={"response_format": {"type": "json_object"}},
            )
            response = chat.invoke(
                [SystemMessage(content=SYSTEM_PROMPT), HumanMessage(content=user_prompt)]
            )
            content = response.content
            if isinstance(content, list):
                content = "".join(
                    part.get("text", "") if isinstance(part, dict) else str(part) for part in content
                )
            payload = json.loads(str(content))
            if not isinstance(payload, dict):
                raise LLMError("model returned non-object JSON")
            return payload
        except LLMError:
            raise
        except Exception as exc:  # noqa: BLE001 - normalise all upstream failures
            name = type(exc).__name__.lower()
            if "timeout" in name or "timedout" in name:
                raise LLMTimeout("model timeout") from exc
            if "rate" in name or "429" in str(exc):
                raise LLMRateLimited("model rate limited") from exc
            raise LLMError(type(exc).__name__) from exc
