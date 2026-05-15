from __future__ import annotations

from datetime import datetime, timezone

from app.schemas import EvidenceSection, ExecutionTraceStep, ResearchResponse, RuntimeInfo, SourceItem


DISCLAIMER = "所有内容仅为数据参考与研究辅助信息，不构成任何投资建议、买卖依据或投资咨询意见。市场有风险，投资需谨慎。"


def build_research_response(
    task_mode: str,
    summary: str,
    facts: list[str],
    analysis: list[str],
    conclusion: list[str],
    risks: list[str],
    routing: list[str],
    sources: list[SourceItem],
    quote=None,
    planner=None,
    runtime: RuntimeInfo | None = None,
    execution_trace: list[ExecutionTraceStep] | None = None,
) -> ResearchResponse:
    return ResearchResponse(
        task_mode=task_mode,  # type: ignore[arg-type]
        summary=summary,
        facts=EvidenceSection(title="事实数据", items=facts),
        analysis=EvidenceSection(title="分析逻辑", items=analysis),
        conclusion=EvidenceSection(title="观点结论", items=conclusion),
        risks=EvidenceSection(title="风险提示", items=risks),
        sources=sources,
        routing=routing,
        quote=quote,
        planner=planner,
        runtime=runtime or RuntimeInfo(),
        execution_trace=execution_trace or [],
        generated_at=datetime.now(timezone.utc),
        disclaimer=DISCLAIMER,
    )
