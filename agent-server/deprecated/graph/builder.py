"""Compile the LangGraph state machine with conditional fallback edges."""
from __future__ import annotations

from typing import Any

from graph.nodes import (
    compose_narrative,
    fallback,
    guard_output,
    plan_chart,
    route_intent,
    validate_request,
)
from graph.state import AgentState
from langgraph.graph import END, StateGraph


def _has_error(state: AgentState) -> bool:
    return state.get("error_code", "0") != "0"


def _after_validate(state: AgentState) -> str:
    return "fallback" if _has_error(state) else "route"


def _after_compose(state: AgentState) -> str:
    return "fallback" if _has_error(state) else "guard"


def _after_guard(state: AgentState) -> str:
    return "fallback" if _has_error(state) else "finish"


def build_graph():
    workflow = StateGraph(AgentState)
    workflow.add_node("validate_request", validate_request)
    workflow.add_node("route_intent", route_intent)
    workflow.add_node("plan_chart", plan_chart)
    workflow.add_node("compose_narrative", compose_narrative)
    workflow.add_node("guard_output", guard_output)
    workflow.add_node("fallback", fallback)

    workflow.set_entry_point("validate_request")
    workflow.add_conditional_edges(
        "validate_request", _after_validate, {"route": "route_intent", "fallback": "fallback"}
    )
    workflow.add_edge("route_intent", "plan_chart")
    workflow.add_edge("plan_chart", "compose_narrative")
    workflow.add_conditional_edges(
        "compose_narrative", _after_compose, {"guard": "guard_output", "fallback": "fallback"}
    )
    workflow.add_conditional_edges(
        "guard_output", _after_guard, {"finish": END, "fallback": "fallback"}
    )
    workflow.add_edge("fallback", END)
    return workflow.compile()


GRAPH = build_graph()


def run_graph(payload: dict[str, Any], llm: Any = None) -> dict[str, Any]:
    state: dict[str, Any] = dict(payload)
    if llm is not None:
        state["llm"] = llm
    return GRAPH.invoke(state)
