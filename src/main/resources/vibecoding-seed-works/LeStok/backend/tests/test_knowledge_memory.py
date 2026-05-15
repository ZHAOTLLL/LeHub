from __future__ import annotations

from datetime import datetime, timezone
from pathlib import Path
import sys

BACKEND_ROOT = Path(__file__).resolve().parents[1]
if str(BACKEND_ROOT) not in sys.path:
    sys.path.insert(0, str(BACKEND_ROOT))

from app.schemas import EvidenceSection, QuoteData, ResearchResponse, RuntimeInfo
from app.services.knowledge_memory import persist_research_memory
from app.services.rag import RAGService


def _build_response() -> ResearchResponse:
    return ResearchResponse(
        task_mode="research",
        summary="宁德时代短期仍需跟踪行业景气、估值承受力和订单兑现情况。",
        facts=EvidenceSection(title="事实", items=["宁德时代最新价 210.50。", "近两日新能源板块活跃。"]),
        analysis=EvidenceSection(title="分析", items=["行业景气延续，但估值敏感。"]),
        conclusion=EvidenceSection(title="结论", items=["更适合等待量价确认后再决定是否加仓。"]),
        risks=EvidenceSection(title="风险", items=["公告和财报变化可能快速改变短线判断。"]),
        sources=[],
        routing=["supervisor:research", "search", "industry_analysis"],
        quote=QuoteData(
            symbol="300750.SZ",
            name="宁德时代",
            price=210.5,
            change_pct=1.8,
            volume=123456,
            market_cap=9250.0,
            pe=23.4,
            pb=4.2,
            roe=18.5,
            revenue_growth=26.3,
            profit_growth=19.8,
            price_series=[204.0, 206.2, 208.4, 209.8, 210.5],
        ),
        planner=None,
        runtime=RuntimeInfo(),
        generated_at=datetime.now(timezone.utc),
        disclaimer="test",
    )


def test_persist_research_memory_skips_duplicate_runtime_docs(tmp_path: Path) -> None:
    index_file = tmp_path / "documents.jsonl"
    runtime_dir = tmp_path / "runtime"
    rag = RAGService(index_file=index_file)
    response = _build_response()

    first = persist_research_memory(
        query="帮我分析宁德时代短期计划",
        industry="new_energy",
        symbol="300750.SZ",
        response=response,
        rag=rag,
        runtime_dir=runtime_dir,
    )
    second = persist_research_memory(
        query="帮我分析宁德时代短期计划",
        industry="new_energy",
        symbol="300750.SZ",
        response=response,
        rag=rag,
        runtime_dir=runtime_dir,
    )

    assert first.inserted_documents >= 1
    assert first.status == "updated"
    assert second.inserted_documents == 0
    assert second.status == "skipped"
    assert runtime_dir.joinpath("300750.SZ.jsonl").exists()
