from fastapi import APIRouter, Depends
from sqlmodel import Session

from app.agents.workflows import build_portfolio_plan
from app.db.models import ResearchSession
from app.db.session import get_session
from app.graph.stock_graph import build_stock_graph
from app.schemas import ResearchRequest, ResearchResponse, RuntimeInfo
from app.services.execution_trace import make_trace_step, trace_now
from app.services.knowledge_memory import persist_research_memory
from app.services.reporting import build_research_response

router = APIRouter()
graph = build_stock_graph()


@router.post("/research", response_model=ResearchResponse)
def create_research(
    payload: ResearchRequest,
    session: Session = Depends(get_session),
) -> ResearchResponse:
    execution_trace = []
    graph_started_at = trace_now()
    graph_result = graph.invoke(
        {
            "query": payload.query,
            "symbol": payload.symbol,
            "industry_hint": payload.industry_hint,
            "risk_profile": payload.risk_profile,
            "include_trade_plan": payload.include_trade_plan,
            "execution_trace": execution_trace,
        }
    )
    execution_trace = [
        make_trace_step(
            step_id="graph_invoke",
            label="LangGraph 执行研究工作流",
            layer="langgraph",
            status="completed",
            started_at=graph_started_at,
            detail={
                "query": payload.query,
                "include_trade_plan": payload.include_trade_plan,
            },
        ),
        *graph_result.get("execution_trace", []),
    ]

    research_payload = graph_result.get("research_payload", {})
    planner = None
    planner_runtime = RuntimeInfo(
        market_source="not_used",
        news_source="not_used",
        knowledge_source="not_used",
        llm_provider="not_used",
        llm_status="not_used",
    )
    if payload.include_trade_plan:
        planner_started_at = trace_now()
        _, _, planner, planner_runtime = build_portfolio_plan(session, risk_profile=payload.risk_profile, symbol=payload.symbol)
        execution_trace.append(
            make_trace_step(
                step_id="portfolio_plan",
                label="生成持仓/交易规划辅助",
                layer="service",
                status="completed",
                started_at=planner_started_at,
                detail={
                    "risk_profile": payload.risk_profile,
                    "market_source": planner_runtime.market_source,
                },
            )
        )

    analysis_runtime = research_payload.get("runtime") or RuntimeInfo()
    search_runtime = graph_result.get("runtime", {})
    runtime = RuntimeInfo(
        market_source=search_runtime.get("market_source") or planner_runtime.market_source,
        news_source=search_runtime.get("news_source"),
        knowledge_source=getattr(analysis_runtime, "knowledge_source", None),
        llm_provider=getattr(analysis_runtime, "llm_provider", None),
        llm_status=getattr(analysis_runtime, "llm_status", None),
        degraded=bool(search_runtime.get("degraded")) or getattr(analysis_runtime, "degraded", False) or planner_runtime.degraded,
        warnings=[
            *list(search_runtime.get("warnings") or []),
            *getattr(analysis_runtime, "warnings", []),
            *planner_runtime.warnings,
        ],
    )

    response = build_research_response(
        task_mode=graph_result["task_mode"],
        summary=research_payload.get(
            "summary",
            "系统已完成研究链路汇总，建议优先核验最新公告与价格数据后再形成执行判断。",
        ),
        facts=research_payload.get("facts", []),
        analysis=research_payload.get("analysis", []),
        conclusion=research_payload.get("conclusion", []),
        risks=research_payload.get("risks", []),
        routing=graph_result.get("routing", []),
        sources=[*graph_result.get("sources", []), *research_payload.get("references", [])],
        quote=graph_result.get("quote"),
        planner=planner,
        runtime=runtime,
        execution_trace=execution_trace,
    )

    session.add(
        ResearchSession(
            query=payload.query,
            task_mode=response.task_mode,
            summary=response.summary,
            symbol=payload.symbol,
        )
    )
    session.commit()

    memory_started_at = trace_now()
    memory_update = persist_research_memory(
        query=payload.query,
        industry=graph_result.get("industry", "general"),
        symbol=graph_result.get("symbol"),
        response=response,
    )
    response.execution_trace.append(
        make_trace_step(
            step_id="rag_memory_write",
            label="增量写回 RAG 运行时知识",
            layer="rag",
            status="completed" if memory_update.inserted_documents > 0 else "skipped",
            started_at=memory_started_at,
            detail={
                "status": memory_update.status,
                "inserted_documents": memory_update.inserted_documents,
                "attempted_documents": memory_update.attempted_documents,
                "skipped_documents": memory_update.skipped_documents,
            },
        )
    )
    response.runtime.knowledge_update_status = memory_update.status
    response.runtime.knowledge_documents_added = memory_update.inserted_documents
    if memory_update.inserted_documents > 0:
        response.runtime.warnings.append(
            f"本次研究已低成本增量写入 {memory_update.inserted_documents} 条知识片段。"
        )
    elif memory_update.reasons:
        response.runtime.warnings.append(memory_update.reasons[0])
    return response
