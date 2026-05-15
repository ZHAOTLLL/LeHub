from __future__ import annotations

from datetime import datetime
from typing import Any, Literal

from pydantic import BaseModel, Field


RiskProfile = Literal["conservative", "balanced", "aggressive", "ultra_short"]
TaskMode = Literal["research", "planner", "screener"]


class SourceItem(BaseModel):
    title: str
    source_type: str
    summary: str
    timestamp: str
    url: str | None = None


class EvidenceSection(BaseModel):
    title: str
    items: list[str]


class QuoteData(BaseModel):
    symbol: str
    name: str
    price: float
    change_pct: float
    volume: int
    market_cap: float
    pe: float | None = None
    pb: float | None = None
    roe: float | None = None
    revenue_growth: float | None = None
    profit_growth: float | None = None
    price_series: list[float] = Field(default_factory=list)


class ResearchRequest(BaseModel):
    query: str = Field(min_length=3)
    symbol: str | None = None
    industry_hint: str | None = None
    risk_profile: RiskProfile = "balanced"
    include_trade_plan: bool = True


class PlannerSection(BaseModel):
    holdings_overview: list[str]
    current_view: list[str]
    short_term_plan: list[str]
    key_levels: list[str]
    position_advice: list[str]
    risks: list[str]


class RuntimeInfo(BaseModel):
    market_source: str | None = None
    news_source: str | None = None
    knowledge_source: str | None = None
    llm_provider: str | None = None
    llm_status: str | None = None
    knowledge_update_status: str | None = None
    knowledge_documents_added: int | None = None
    degraded: bool = False
    warnings: list[str] = Field(default_factory=list)


TraceStatus = Literal["completed", "fallback", "skipped", "error", "running"]


class ExecutionTraceStep(BaseModel):
    step_id: str
    label: str
    layer: str
    status: TraceStatus
    started_at: datetime
    ended_at: datetime
    duration_ms: int
    detail: dict[str, Any] = Field(default_factory=dict)


class ResearchResponse(BaseModel):
    task_mode: TaskMode
    summary: str
    facts: EvidenceSection
    analysis: EvidenceSection
    conclusion: EvidenceSection
    risks: EvidenceSection
    sources: list[SourceItem]
    routing: list[str]
    quote: QuoteData | None = None
    planner: PlannerSection | None = None
    runtime: RuntimeInfo = Field(default_factory=RuntimeInfo)
    execution_trace: list[ExecutionTraceStep] = Field(default_factory=list)
    generated_at: datetime
    disclaimer: str


class HoldingCreate(BaseModel):
    symbol: str
    name: str
    cost_price: float
    quantity: int
    weight_pct: float
    note: str | None = None


class HoldingRead(HoldingCreate):
    id: int
    created_at: datetime


class WatchlistEntry(BaseModel):
    symbol: str
    name: str
    industry: str | None = None
    price: float | None = None
    change_pct: float | None = None
    market_source: str | None = None


class PortfolioResponse(BaseModel):
    holdings: list[HoldingRead]
    watchlist: list[WatchlistEntry]
    planner_preview: PlannerSection
    runtime: RuntimeInfo = Field(default_factory=RuntimeInfo)
    disclaimer: str


class ScreenerRequest(BaseModel):
    query: str | None = None
    min_roe: float | None = None
    max_pe: float | None = None
    min_revenue_growth: float | None = None
    min_market_cap: float | None = None
    industries: list[str] = Field(default_factory=list)
    limit: int = Field(default=50, ge=1, le=200)


class ScreenerResult(BaseModel):
    symbol: str
    name: str
    industry: str
    score: float
    rationale: list[str]
    quote: QuoteData


class ScreenerResponse(BaseModel):
    summary: str
    optimized_query: str | None = None
    results: list[ScreenerResult]
    runtime: RuntimeInfo = Field(default_factory=RuntimeInfo)
    execution_trace: list[ExecutionTraceStep] = Field(default_factory=list)
    disclaimer: str


class StockQueryResult(BaseModel):
    symbol: str
    name: str
    industry: str
    match_reason: str
    quote: QuoteData


class StockQueryResponse(BaseModel):
    results: list[StockQueryResult]
    total: int
    disclaimer: str


class StockDetailResponse(BaseModel):
    symbol: str
    name: str
    industry: str
    quote: QuoteData
    recent_news: list[SourceItem]
    runtime: RuntimeInfo = Field(default_factory=RuntimeInfo)
    disclaimer: str


class SystemStatusResponse(BaseModel):
    demo_mode: bool
    llm_provider: str
    market_provider: str
    news_provider: str
    vector_store_provider: str
    runtime_mode: str
    knowledge_base_status: list[dict[str, Any]]
    supported_industries: list[str]
    warnings: list[str] = Field(default_factory=list)
    disclaimer: str
