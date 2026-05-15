from __future__ import annotations

from dataclasses import dataclass
from difflib import SequenceMatcher
import json
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Iterable

from app.schemas import QuoteData, ResearchResponse, SourceItem
from app.services.rag import KNOWLEDGE_DIR, RAGService, KnowledgeDocument, make_doc_id


RUNTIME_DIR = KNOWLEDGE_DIR / "runtime"


@dataclass
class KnowledgeMemoryUpdate:
    status: str
    inserted_documents: int
    attempted_documents: int
    skipped_documents: int
    reasons: list[str]


def _write_runtime_snapshot(documents: list[KnowledgeDocument], *, industry: str, symbol: str | None) -> None:
    _write_runtime_snapshot_to_dir(RUNTIME_DIR, documents, industry=industry, symbol=symbol)


def _write_runtime_snapshot_to_dir(
    runtime_dir: Path,
    documents: list[KnowledgeDocument],
    *,
    industry: str,
    symbol: str | None,
) -> None:
    runtime_dir.mkdir(parents=True, exist_ok=True)
    target_name = symbol or industry or "general"
    file_path = runtime_dir / f"{target_name}.jsonl"
    with file_path.open("a", encoding="utf-8") as handle:
        for doc in documents:
            handle.write(
                json.dumps(
                    {
                        "doc_id": doc.doc_id,
                        "title": doc.title,
                        "content": doc.content,
                        "industry": doc.industry,
                        "symbol": doc.symbol,
                        "doc_type": doc.doc_type,
                        "source": doc.source,
                        "timestamp": doc.timestamp,
                        "url": doc.url,
                        "tags": doc.tags,
                    },
                    ensure_ascii=False,
                )
                + "\n"
            )


def _build_source_documents(
    *,
    industry: str,
    symbol: str | None,
    sources: Iterable[SourceItem],
) -> list[KnowledgeDocument]:
    documents: list[KnowledgeDocument] = []
    for source in sources:
        text = source.summary.strip()
        if len(text) < 20:
            continue
        doc_id = make_doc_id(
            "source",
            symbol or industry,
            source.title,
            source.timestamp,
            source.source_type,
        )
        documents.append(
            KnowledgeDocument(
                doc_id=doc_id,
                title=source.title,
                content=text,
                industry=industry,
                symbol=symbol,
                doc_type=f"source_{source.source_type}",
                source=source.source_type,
                timestamp=source.timestamp,
                url=source.url,
                tags=[industry, *( [symbol] if symbol else [] ), source.source_type, "runtime_source"],
            )
        )
    return documents


def _build_summary_document(
    *,
    query: str,
    industry: str,
    symbol: str | None,
    response: ResearchResponse,
) -> KnowledgeDocument:
    content_lines = [
        f"用户问题：{query}",
        f"研究摘要：{response.summary}",
        "事实要点：",
        *response.facts.items[:5],
        "分析逻辑：",
        *response.analysis.items[:5],
        "观点结论：",
        *response.conclusion.items[:4],
        "风险提示：",
        *response.risks.items[:4],
    ]
    if response.quote:
        content_lines.extend(
            [
                "行情快照：",
                f"{response.quote.name} 最新价 {response.quote.price:.2f}，涨跌幅 {response.quote.change_pct:.2f}%，成交量 {response.quote.volume}。",
            ]
        )
    title = f"{symbol or industry} 查询沉淀 {datetime.now(timezone.utc).date().isoformat()}"
    doc_id = make_doc_id("summary", symbol or industry, query, response.summary)
    return KnowledgeDocument(
        doc_id=doc_id,
        title=title,
        content="\n".join(content_lines),
        industry=industry,
        symbol=symbol,
        doc_type="query_insight",
        source="runtime_memory",
        timestamp=datetime.now(timezone.utc).isoformat(),
        url=None,
        tags=[industry, *( [symbol] if symbol else [] ), "query_insight"],
    )


def _build_quote_document(*, industry: str, symbol: str, quote: QuoteData | None) -> KnowledgeDocument | None:
    if not quote:
        return None
    doc_id = make_doc_id("quote", symbol, f"{quote.price}", f"{quote.change_pct}")
    return KnowledgeDocument(
        doc_id=doc_id,
        title=f"{quote.name} 行情快照",
        content=(
            f"{quote.name}({quote.symbol}) 当前价格 {quote.price:.2f}，涨跌幅 {quote.change_pct:.2f}%，"
            f"成交量 {quote.volume}，市值 {quote.market_cap:.2f} 亿元。"
        ),
        industry=industry,
        symbol=symbol,
        doc_type="quote_snapshot",
        source="market_provider",
        timestamp=datetime.now(timezone.utc).isoformat(),
        url=None,
        tags=[industry, symbol, "quote_snapshot"],
    )


def _parse_timestamp(value: str | None) -> datetime | None:
    if not value:
        return None
    normalized = value.replace("Z", "+00:00")
    try:
        parsed = datetime.fromisoformat(normalized)
        if parsed.tzinfo is None:
            return parsed.replace(tzinfo=timezone.utc)
        return parsed
    except ValueError:
        return None


def _normalized_text(text: str) -> str:
    return " ".join(text.lower().split())


def _similarity(left: str, right: str) -> float:
    return SequenceMatcher(None, _normalized_text(left), _normalized_text(right)).ratio()


def _is_recent(doc: KnowledgeDocument, *, within: timedelta) -> bool:
    doc_time = _parse_timestamp(doc.timestamp)
    if doc_time is None:
        return False
    return datetime.now(timezone.utc) - doc_time <= within


def _should_skip_source_document(doc: KnowledgeDocument, recent_docs: list[KnowledgeDocument]) -> bool:
    for existing in recent_docs:
        if existing.doc_type != doc.doc_type:
            continue
        if doc.url and existing.url and doc.url == existing.url:
            return True
        if existing.title == doc.title and existing.source == doc.source and _similarity(existing.content, doc.content) >= 0.92:
            return True
    return False


def _should_skip_summary_document(doc: KnowledgeDocument, recent_docs: list[KnowledgeDocument]) -> bool:
    for existing in recent_docs:
        if existing.doc_type != "query_insight":
            continue
        if not _is_recent(existing, within=timedelta(hours=12)):
            continue
        if _similarity(existing.content, doc.content) >= 0.9:
            return True
    return False


def _should_skip_quote_document(doc: KnowledgeDocument, recent_docs: list[KnowledgeDocument]) -> bool:
    for existing in recent_docs:
        if existing.doc_type != "quote_snapshot":
            continue
        if not _is_recent(existing, within=timedelta(hours=2)):
            continue
        return True
    return False


def _select_incremental_documents(
    *,
    rag: RAGService,
    industry: str,
    symbol: str | None,
    query: str,
    documents: list[KnowledgeDocument],
) -> tuple[list[KnowledgeDocument], list[str]]:
    recent_docs = rag.get_recent_documents(industry=industry, symbol=symbol, limit=30)
    retrieved_docs = rag.retrieve(query=query, industry=industry, symbol=symbol, top_k=6)
    chosen: list[KnowledgeDocument] = []
    reasons: list[str] = []

    for doc in documents:
        should_skip = False
        if doc.doc_type == "query_insight":
            has_thin_context = len(retrieved_docs) < 3
            if not has_thin_context and _should_skip_summary_document(doc, recent_docs):
                should_skip = True
                reasons.append("近期已存在相似研究摘要，跳过重复 query_insight。")
        elif doc.doc_type == "quote_snapshot":
            if _should_skip_quote_document(doc, recent_docs):
                should_skip = True
                reasons.append("同标的近 2 小时内已写入行情快照，跳过重复 quote_snapshot。")
        elif doc.doc_type.startswith("source_"):
            if _should_skip_source_document(doc, recent_docs):
                should_skip = True
                reasons.append(f"来源 `{doc.title}` 与最近知识片段高度重复，跳过重复 source 文档。")

        if not should_skip:
            chosen.append(doc)
    return chosen, list(dict.fromkeys(reasons))


def persist_research_memory(
    *,
    query: str,
    industry: str,
    symbol: str | None,
    response: ResearchResponse,
    rag: RAGService | None = None,
    runtime_dir: Path | None = None,
) -> KnowledgeMemoryUpdate:
    rag = rag or RAGService()
    documents: list[KnowledgeDocument] = [
        _build_summary_document(query=query, industry=industry, symbol=symbol, response=response)
    ]
    source_documents = _build_source_documents(industry=industry, symbol=symbol, sources=response.sources)
    documents.extend(source_documents[:8])
    if symbol:
        quote_doc = _build_quote_document(industry=industry, symbol=symbol, quote=response.quote)
        if quote_doc:
            documents.append(quote_doc)

    selected_documents, reasons = _select_incremental_documents(
        rag=rag,
        industry=industry,
        symbol=symbol,
        query=query,
        documents=documents,
    )
    new_documents = rag.filter_new_documents(selected_documents)
    inserted = rag.append_documents(new_documents)
    if inserted:
        _write_runtime_snapshot_to_dir(runtime_dir or RUNTIME_DIR, new_documents, industry=industry, symbol=symbol)
        return KnowledgeMemoryUpdate(
            status="updated",
            inserted_documents=inserted,
            attempted_documents=len(documents),
            skipped_documents=max(len(documents) - len(new_documents), 0),
            reasons=reasons,
        )
    return KnowledgeMemoryUpdate(
        status="skipped",
        inserted_documents=0,
        attempted_documents=len(documents),
        skipped_documents=len(documents),
        reasons=reasons or ["本次研究没有发现足够新的知识片段，已跳过重复写入。"],
    )
