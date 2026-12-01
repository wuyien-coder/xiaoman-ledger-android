"""LangGraph nodes for the frozen infer contract."""
from __future__ import annotations

import re
from typing import Any

from config import (
    ALLOWED_CHART_KEYS,
    ALLOWED_SLOT_KEYS,
    ERR_INVALID_REQUEST,
    ERR_LLM_ERROR,
    ERR_OK,
    ERR_TIMEOUT,
    ERR_UNSUPPORTED_INTENT,
    ERR_WHITELIST_VIOLATION,
    FORBIDDEN_FIELDS,
    REGISTERED_PLACEHOLDERS,
    SUPPORTED_INTENTS,
)
from graph.state import AgentState
from llm import LLMError, LLMTimeout, LLM

TOKEN_PATTERN = re.compile(r"\{\{\s*([A-Za-z0-9_]+)\s*}}")
DIGIT_PATTERN = re.compile(r"\d")


def _with_error(state: AgentState, code: str, message: str) -> dict[str, Any]:
    return {"error_code": code, "message": message, "fallback": True}


def validate_request(state: AgentState) -> dict[str, Any]:
    """Second line of defence: reject any detail field or unknown slot."""
    slots = state.get("slots") or {}
    if not isinstance(slots, dict):
        return _with_error(state, ERR_INVALID_REQUEST, "invalid slots")
    for key in slots:
        if str(key).lower() in FORBIDDEN_FIELDS or key not in ALLOWED_SLOT_KEYS:
            return _with_error(state, ERR_WHITELIST_VIOLATION, "whitelist violation")
    if not state.get("request_id"):
        return _with_error(state, ERR_INVALID_REQUEST, "missing request_id")
    return {"error_code": ERR_OK, "message": "ok"}


def route_intent(state: AgentState) -> dict[str, Any]:
    """Unsupported intents are explicitly mapped to 40002."""
    if state.get("error_code", ERR_OK) != ERR_OK:
        return {}
    if state.get("intent") not in SUPPORTED_INTENTS:
        return _with_error(state, ERR_UNSUPPORTED_INTENT, "unsupported intent")
    return {}


def plan_chart(state: AgentState) -> dict[str, Any]:
    """Chart config is protocol-only: enums and limit, never measurements."""
    if state.get("error_code", ERR_OK) != ERR_OK:
        return {}
    slots = state.get("slots") or {}
    if state.get("intent") not in {"CHART", "ANALYSIS"}:
        return {"chart_config": None}
    return {
        "chart_config": {
            "type": slots.get("chart_type", "line"),
            "dimension": slots.get("dimension", "month"),
            "aggregation": slots.get("aggregation", "sum"),
            "metric": slots.get("type", "expense"),
            "period": slots.get("period", "THIS_MONTH"),
            "title_key": "trend_" + slots.get("period", "THIS_MONTH").lower(),
            "limit": 6,
        }
    }


def compose_narrative(state: AgentState) -> dict[str, Any]:
    """Ask the LLM for placeholder-only prose; failures go to fallback."""
    if state.get("error_code", ERR_OK) != ERR_OK:
        return {}
    llm = state.get("llm") or LLM()
    prompt = (
        f"intent={state.get('intent')}\nslots={state.get('slots')}\n"
        "请给出中文解读和建议，所有数字用占位符表达。"
    )
    try:
        payload = llm.generate(prompt)
    except LLMTimeout as exc:
        return _with_error(state, ERR_TIMEOUT, exc.error_code)
    except LLMError as exc:
        return _with_error(state, exc.error_code, "model unavailable")
    except Exception:  # noqa: BLE001
        return _with_error(state, ERR_LLM_ERROR, "model unavailable")

    narrative = payload.get("narrative", "")
    advice = payload.get("advice", [])
    metrics = payload.get("metrics", [])
    if not isinstance(narrative, str) or not isinstance(advice, list) or not isinstance(metrics, list):
        return _with_error(state, ERR_WHITELIST_VIOLATION, "invalid model payload")
    advice = [str(item) for item in advice]
    metrics = [str(item) for item in metrics]
    remote_chart = payload.get("chart_config")
    chart_config = state.get("chart_config")
    return {
        "narrative": narrative,
        "advice": advice,
        "metrics": metrics,
        "chart_config": remote_chart if isinstance(remote_chart, dict) else chart_config,
    }


def guard_output(state: AgentState) -> dict[str, Any]:
    """Reject digits, unknown placeholders and measurement fields."""
    if state.get("error_code", ERR_OK) != ERR_OK:
        return {}
    narrative = state.get("narrative", "")
    advice = state.get("advice", [])
    metrics = set(state.get("metrics", []))
    combined = narrative + " " + " ".join(advice)
    if DIGIT_PATTERN.search(combined):
        return _with_error(state, ERR_WHITELIST_VIOLATION, "digits in narrative")
    if not metrics.issubset(REGISTERED_PLACEHOLDERS):
        return _with_error(state, ERR_WHITELIST_VIOLATION, "unknown placeholder")
    for token in TOKEN_PATTERN.findall(combined):
        if token not in metrics or token not in REGISTERED_PLACEHOLDERS:
            return _with_error(state, ERR_WHITELIST_VIOLATION, "unregistered token")
    chart = state.get("chart_config")
    if chart is not None:
        if not isinstance(chart, dict) or not set(chart).issubset(ALLOWED_CHART_KEYS):
            return _with_error(state, ERR_WHITELIST_VIOLATION, "illegal chart config")
        for key, value in chart.items():
            if key != "limit" and isinstance(value, (int, float)):
                return _with_error(state, ERR_WHITELIST_VIOLATION, "numeric chart field")
    return {"error_code": ERR_OK, "message": "ok", "fallback": False}


def fallback(state: AgentState) -> dict[str, Any]:
    """Safe, digit-free placeholder narrative used on every failure path."""
    return {
        "narrative": "近半年支出{{trend_direction}}，最大类别为{{top_category}}。",
        "advice": [],
        "metrics": ["trend_direction", "top_category"],
        "chart_config": None,
        "fallback": True,
    }
