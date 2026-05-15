from __future__ import annotations

from typing import Any, TypedDict

from langgraph.graph import END, StateGraph

from app.agents.workflows import (
    classify_task,
    detect_industry,
    resolve_symbol_from_query,
    run_industry_analysis,
    run_search,
)
from app.services.execution_trace import instant_trace_step


class GraphState(TypedDict, total=False):
    query: str
    symbol: str | None
    industry_hint: str | None
    risk_profile: str
    include_trade_plan: bool
    task_mode: str
    industry: str
    routing: list[str]
    quote: Any
    sources: list[Any]
    runtime: dict[str, Any]
    research_payload: dict[str, list[str]]
    execution_trace: list[Any]


def supervisor_node(state: GraphState) -> GraphState:
    resolved = resolve_symbol_from_query(state["query"], state.get("symbol"))
    resolved_symbol = resolved.get("symbol") if resolved else state.get("symbol")
    task_mode = classify_task(state["query"], state["include_trade_plan"])
    industry = detect_industry(
        query=state["query"],
        symbol=resolved_symbol,
        industry_hint=state.get("industry_hint"),
    )
    if resolved and resolved.get("industry") and state.get("industry_hint") is None:
        industry = resolved["industry"]
    trace = [
        *state.get("execution_trace", []),
        instant_trace_step(
            step_id="supervisor_route",
            label="LangGraph Supervisor 路由",
            layer="langgraph",
            status="completed",
            detail={
                "task_mode": task_mode,
                "resolved_symbol": resolved_symbol or "none",
                "industry": industry,
            },
        ),
    ]
    return {
        **state,
        "symbol": resolved_symbol,
        "task_mode": task_mode,
        "industry": industry,
        "execution_trace": trace,
        "routing": [
            f"supervisor:{task_mode}",
            *( [f"resolved_symbol:{resolved_symbol}"] if resolved_symbol else [] ),
            f"industry:{industry}",
        ],
    }


def search_node(state: GraphState) -> GraphState:
    quote, sources, runtime, trace_steps = run_search(state.get("symbol"))
    routing = state.get("routing", []) + ["search"]
    return {
        **state,
        "quote": quote,
        "sources": sources,
        "runtime": runtime,
        "execution_trace": [*state.get("execution_trace", []), *trace_steps],
        "routing": routing,
    }


def industry_node(state: GraphState) -> GraphState:
    payload = run_industry_analysis(
        industry=state["industry"],
        query=state["query"],
        symbol=state.get("symbol"),
        quote=state.get("quote"),
        sources=state.get("sources", []),
    )
    routing = state.get("routing", []) + ["industry_analysis"]
    runtime = {**state.get("runtime", {}), "analysis": payload.get("runtime")}
    return {
        **state,
        "research_payload": payload,
        "runtime": runtime,
        "execution_trace": [*state.get("execution_trace", []), *payload.get("trace_steps", [])],
        "routing": routing,
    }


def build_stock_graph():
    graph = StateGraph(GraphState)
    graph.add_node("supervisor", supervisor_node)
    graph.add_node("search_agent", search_node)
    graph.add_node("industry_agent", industry_node)

    graph.set_entry_point("supervisor")
    graph.add_edge("supervisor", "search_agent")
    graph.add_edge("search_agent", "industry_agent")
    graph.add_edge("industry_agent", END)
    return graph.compile()
