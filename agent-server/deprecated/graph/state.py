"""Graph state container (no transaction details ever enter this state)."""
from __future__ import annotations

from typing import Any, TypedDict


class AgentState(TypedDict, total=False):
    request_id: str
    client_version: str
    locale: str
    intent: str
    slots: dict[str, str]
    error_code: str
    message: str
    narrative: str
    advice: list[str]
    metrics: list[str]
    chart_config: dict[str, Any] | None
    fallback: bool
    llm: Any
