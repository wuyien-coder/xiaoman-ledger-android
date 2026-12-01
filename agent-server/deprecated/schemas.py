"""Strict Pydantic v2 models: any detail field is rejected outright."""
from __future__ import annotations

import re
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field, ValidationError, model_validator

from config import (
    ALLOWED_CHART_KEYS,
    ALLOWED_SLOT_KEYS,
    FORBIDDEN_FIELDS,
    SUPPORTED_INTENTS,
)


class WhitelistViolation(ValueError):
    """Raised when a request carries a field outside the frozen whitelist."""


class StrictModel(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True)


def _reject_details(value: object, path: str = "") -> None:
    """Recursively reject any forbidden key, even inside an unexpected object."""
    if isinstance(value, dict):
        for key, child in value.items():
            name = str(key).lower()
            if name in FORBIDDEN_FIELDS:
                raise WhitelistViolation(f"forbidden field: {path}{key}")
            _reject_details(child, f"{path}{key}.")
    elif isinstance(value, list):
        for child in value:
            _reject_details(child, path)


class Slots(StrictModel):
    period: str = "THIS_MONTH"
    type: str = "expense"
    category: str = "ALL"
    metric: str = "TOTAL"
    chart_type: str = "line"
    dimension: str = "month"
    aggregation: str = "sum"
    locale: str = "zh-CN"

    @model_validator(mode="after")
    def validate_enums(self) -> "Slots":
        allowed = {
            "period": {"THIS_MONTH", "LAST_MONTH", "LAST_3M", "LAST_6M", "THIS_YEAR", "ALL"},
            "type": {"expense", "income", "ALL"},
            "metric": {"TREND", "SHARE", "TOTAL", "AVERAGE"},
            "chart_type": {"line", "bar", "pie"},
            "dimension": {"month", "day", "category"},
            "aggregation": {"sum", "avg"},
            "locale": {"zh-CN"},
        }
        for field, values in allowed.items():
            if getattr(self, field) not in values:
                raise ValueError(f"invalid {field}")
        if not self.category or len(self.category) > 16:
            raise ValueError("invalid category")
        return self


class InferRequest(StrictModel):
    schema_version: Literal[1] = 1
    request_id: str = Field(min_length=1, max_length=128)
    client_version: str = Field(min_length=1, max_length=32)
    locale: str = "zh-CN"
    intent: str = Field(min_length=1, max_length=32)
    slots: Slots

    @model_validator(mode="before")
    @classmethod
    def check_whitelist(cls, value: object) -> object:
        _reject_details(value)
        if isinstance(value, dict):
            for key in value:
                if str(key) not in ALLOWED_SLOT_KEYS and str(key) not in {
                    "schema_version", "request_id", "client_version", "locale", "intent", "slots"
                }:
                    raise WhitelistViolation(f"forbidden field: {key}")
        return value

    @model_validator(mode="after")
    def validate_intent(self) -> "InferRequest":
        # Unknown intents are mapped to 40002 by the graph, not rejected here.
        return self


class ChartConfig(StrictModel):
    type: str
    dimension: str
    aggregation: str
    metric: str
    period: str
    title_key: str
    limit: int = Field(default=6, ge=1, le=31)

    @model_validator(mode="before")
    @classmethod
    def check_no_measurements(cls, value: object) -> object:
        if isinstance(value, dict):
            for key in value:
                if key not in ALLOWED_CHART_KEYS:
                    raise WhitelistViolation(f"illegal chart field: {key}")
        return value


class InferData(StrictModel):
    intent: str
    narrative: str
    metrics: list[str]
    advice: list[str]
    chart_config: ChartConfig | None = None


class InferResponse(StrictModel):
    schema_version: Literal[1] = 1
    request_id: str
    error_code: str
    message: str
    data: InferData | None = None


DIGIT_PATTERN = re.compile(r"\d")
