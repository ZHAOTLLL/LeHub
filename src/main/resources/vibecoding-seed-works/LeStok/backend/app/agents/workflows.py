from __future__ import annotations

from datetime import datetime, timezone
import re

from langchain.prompts import PromptTemplate
from sqlmodel import Session, select

from app.db.models import Holding, WatchlistItem
from app.providers.llm import build_llm_provider
from app.providers.providers import build_knowledge_provider, build_market_provider, build_news_provider
from app.schemas import ExecutionTraceStep, QuoteData, RuntimeInfo, ScreenerRequest, ScreenerResult, SourceItem, StockQueryResult, WatchlistEntry
from app.services.execution_trace import make_trace_step, trace_now
from app.services.risk import build_trade_plan


SUPPORTED_INDUSTRIES = {
    "consumer": ["消费", "白酒", "家电", "食品", "商超"],
    "new_energy": ["新能源", "光伏", "锂电", "储能", "风电", "电池"],
    "healthcare": ["医药", "医疗", "器械", "创新药", "cro"],
    "technology": ["科技", "半导体", "算力", "芯片", "ai"],
}


market_provider = build_market_provider()
news_provider = build_news_provider()
knowledge_provider = build_knowledge_provider()
llm_provider = build_llm_provider()


def detect_industry(query: str, symbol: str | None = None, industry_hint: str | None = None) -> str:
    haystack = f"{query} {industry_hint or ''} {symbol or ''}".lower()
    for industry, keywords in SUPPORTED_INDUSTRIES.items():
        if any(keyword.lower() in haystack for keyword in keywords):
            return industry
    if symbol == "300750.SZ":
        return "new_energy"
    if symbol == "688981.SH":
        return "technology"
    if symbol == "600519.SH":
        return "consumer"
    return "technology"


def resolve_symbol_from_query(query: str, symbol: str | None = None) -> dict | None:
    if symbol:
        meta = market_provider.get_stock_meta(symbol)
        if meta:
            return meta
    return market_provider.resolve_symbol(query)


def _compact_lines(items: list[str], limit: int, max_len: int = 120) -> list[str]:
    out: list[str] = []
    for item in items:
        text = " ".join(item.split()).strip()
        if not text:
            continue
        out.append(text[:max_len])
        if len(out) >= limit:
            break
    return out


def _extract_threshold(query: str, keywords: list[str], *, prefer: str) -> float | None:
    for keyword in keywords:
        pattern = rf"{keyword}[^\d]{{0,8}}(\d+(?:\.\d+)?)"
        match = re.search(pattern, query, re.I)
        if not match:
            continue
        value = float(match.group(1))
        if prefer == "min":
            return value
        return value
    return None


def _build_research_fallback_answer(
    *,
    query: str,
    industry: str,
    symbol: str | None,
    facts: list[str],
    knowledge: list[str],
    sources: list[str],
) -> dict:
    subject = symbol or industry
    return {
        "summary": f"围绕“{query}”，当前更值得先判断 {subject} 的核心变量是否已经被最新价格、基本面和催化验证。",
        "analysis": [
            *(_compact_lines(facts, 2)),
            *(_compact_lines(knowledge, 2)),
            *([f"近期信息：{sources[0][:100]}"] if sources else []),
        ][:4]
        or ["当前资料有限，建议继续补充公告、财报和资金面信息。"],
        "conclusion": [
            f"针对“{query}”，现阶段更适合先确认 {subject} 的关键假设是否成立，再给出方向判断。",
            "如果问题涉及价格区间、目标价或具体时点，当前资料只能支持条件式结论。",
        ],
        "risks": [
            "当前上下文对未来价格和时间点的解释力有限。",
            "如果缺少最新财报、公告或行业数据，结论可能滞后。",
        ],
    }


def _extract_screener_preferences(query: str) -> dict:
    lowered = query.lower()
    industries = [
        industry
        for industry, keywords in SUPPORTED_INDUSTRIES.items()
        if any(keyword.lower() in lowered for keyword in keywords)
    ]
    min_roe = _extract_threshold(lowered, ["roe", "净资产收益率", "高 roe", "高roe"], prefer="min")
    max_pe = _extract_threshold(lowered, ["pe", "市盈率"], prefer="max")
    min_revenue_growth = _extract_threshold(lowered, ["营收增速", "收入增速", "增长"], prefer="min")
    min_market_cap = _extract_threshold(lowered, ["市值", "总市值"], prefer="min")

    if any(token in lowered for token in ["低估", "便宜", "估值低"]) and max_pe is None:
        max_pe = 25
    if any(token in lowered for token in ["高成长", "成长性", "高增长"]) and min_revenue_growth is None:
        min_revenue_growth = 20
    if any(token in lowered for token in ["高roe", "roe高", "盈利质量"]) and min_roe is None:
        min_roe = 12

    limit = 6
    count_match = re.search(r"(前|top)?\s*(\d{1,2})\s*(只|个)", lowered)
    if count_match:
        limit = max(1, min(int(count_match.group(2)), 10))

    intent_tags = []
    if any(token in lowered for token in ["低估", "便宜", "估值低"]):
        intent_tags.append("value")
    if any(token in lowered for token in ["高成长", "成长性", "高增长"]):
        intent_tags.append("growth")
    if any(token in lowered for token in ["龙头", "核心", "大市值"]):
        intent_tags.append("leader")
    if any(token in lowered for token in ["稳健", "抗跌", "防守"]):
        intent_tags.append("defensive")

    parts = [query.strip()]
    if industries:
        parts.append(f"行业={','.join(industries)}")
    if min_roe is not None:
        parts.append(f"ROE>={min_roe:g}")
    if max_pe is not None:
        parts.append(f"PE<={max_pe:g}")
    if min_revenue_growth is not None:
        parts.append(f"营收增速>={min_revenue_growth:g}%")
    if min_market_cap is not None:
        parts.append(f"市值>={min_market_cap:g}亿")
    if intent_tags:
        parts.append(f"偏好={','.join(intent_tags)}")

    return {
        "query": query.strip(),
        "industries": industries,
        "min_roe": min_roe,
        "max_pe": max_pe,
        "min_revenue_growth": min_revenue_growth,
        "min_market_cap": min_market_cap,
        "intent_tags": intent_tags,
        "limit": limit,
        "optimized_query": "；".join(parts),
    }


def _score_screener_candidate(item: dict, *, intent_tags: list[str]) -> float:
    roe_v = item.get("roe") or 0
    rev_v = item.get("revenue_growth") or 0
    pe_v = item.get("pe")
    market_cap = item.get("market_cap") or 0
    change_pct = item.get("change_pct") or 0
    score = (roe_v * 0.35) + (rev_v * 0.3) + max(0, 35 - (pe_v or 35)) * 0.2
    if "value" in intent_tags:
        score += max(0, 25 - (pe_v or 25)) * 0.5
    if "growth" in intent_tags:
        score += rev_v * 0.35 + (item.get("profit_growth") or 0) * 0.15
    if "leader" in intent_tags:
        score += min(market_cap / 500, 20)
    if "defensive" in intent_tags:
        score += (item.get("roe") or 0) * 0.2 - abs(change_pct) * 0.3
    return round(score, 2)


def _candidate_line(item: dict) -> str:
    return (
        f"{item['name']}({item['symbol']}) 行业={item['industry']} "
        f"PE={item.get('pe') if item.get('pe') is not None else '暂无'} "
        f"ROE={item.get('roe') if item.get('roe') is not None else '暂无'} "
        f"营收增速={item.get('revenue_growth') if item.get('revenue_growth') is not None else '暂无'} "
        f"市值={item.get('market_cap', 0):.2f}亿 涨跌幅={item.get('change_pct', 0):.2f}%"
    )


def build_network_company_context(symbol: str, industry: str, quote: QuoteData | None) -> tuple[list[str], list[SourceItem]]:
    snippets: list[str] = []
    references: list[SourceItem] = []
    meta = market_provider.get_stock_meta(symbol)
    effective_quote = quote or market_provider.get_quote(symbol)

    if meta:
        snippets.append(
            f"[profile] {meta['name']} 属于 {meta.get('industry') or industry}，最新价 {meta.get('price', 0):.2f}，"
            f"涨跌幅 {meta.get('change_pct', 0):.2f}%，总市值约 {meta.get('market_cap', 0):.2f} 亿元。"
        )
        references.append(
            SourceItem(
                title=f"{meta['name']} 实时公司概况",
                source_type="live_profile",
                summary=snippets[-1],
                timestamp=datetime.now(timezone.utc).isoformat(),
            )
        )

    if effective_quote and not any("最新价" in snippet for snippet in snippets):
        snippets.append(
            f"[quote] {effective_quote.name} 当前价格 {effective_quote.price:.2f}，日内涨跌幅 {effective_quote.change_pct:.2f}%，成交量 {effective_quote.volume}。"
        )

    latest_news = news_provider.get_news(symbol)[:4]
    for item in latest_news:
        snippets.append(f"[news] {item.title}: {item.summary[:160]}")
        references.append(item)

    return snippets, references


def classify_task(query: str, include_trade_plan: bool) -> str:
    lower_query = query.lower()
    if any(word in lower_query for word in ["筛选", "选股", "screen", "stock pool"]):
        return "screener"
    if include_trade_plan or any(word in lower_query for word in ["持仓", "加仓", "减仓", "止损", "交易计划"]):
        return "planner"
    return "research"


def run_search(
    symbol: str | None,
) -> tuple[QuoteData | None, list[SourceItem], dict[str, str | list[str] | bool], list[ExecutionTraceStep]]:
    started_at = trace_now()
    quote = market_provider.get_quote(symbol) if symbol else None
    sources = news_provider.get_news(symbol)
    runtime = {
        "market_source": getattr(market_provider, "last_source", "live"),
        "news_source": getattr(news_provider, "last_source", "live" if sources else "unavailable"),
        "degraded": False,
        "warnings": [],
    }
    if symbol and quote is None:
        runtime["warnings"].append("未获取到实时行情，已尽量使用本地快照补全。")
        runtime["degraded"] = True
    if symbol and not sources:
        runtime["warnings"].append("未获取到相关新闻，本次研究将主要依赖行情与知识库。")
        runtime["degraded"] = True
    trace_steps = [
        make_trace_step(
            step_id="search_agent",
            label="Search Agent 检索行情与新闻",
            layer="agent",
            status="completed" if quote or sources else "fallback",
            started_at=started_at,
            detail={
                "symbol": symbol or "none",
                "market_source": runtime["market_source"],
                "news_source": runtime["news_source"],
                "quote_ready": quote is not None,
                "news_count": len(sources),
            },
        )
    ]
    return quote, sources, runtime, trace_steps


def run_industry_analysis(
    industry: str,
    query: str,
    symbol: str | None,
    quote: QuoteData | None,
    sources: list[SourceItem],
) -> dict:
    trace_steps: list[ExecutionTraceStep] = []
    rag_started_at = trace_now()
    knowledge = knowledge_provider.get_knowledge(industry, query=query, symbol=symbol)
    trace_steps.append(
        make_trace_step(
            step_id="rag_retrieve",
            label="RAG 检索知识片段",
            layer="rag",
            status="completed" if knowledge.snippets else "fallback",
            started_at=rag_started_at,
            detail={
                "industry": industry,
                "symbol": symbol or "none",
                "knowledge_source": getattr(knowledge_provider, "last_source", "rag" if knowledge.from_rag else "knowledge_file"),
                "snippet_count": len(knowledge.snippets),
                "reference_count": len(knowledge.references),
                "has_symbol_match": knowledge.has_symbol_match,
            },
        )
    )
    facts = []
    if quote:
        facts.extend(
            [
                f"{quote.name} 最新价格为 {quote.price:.2f}，涨跌幅 {quote.change_pct:.2f}%。",
                f"PE {quote.pe or 0:.1f}，PB {quote.pb or 0:.1f}，ROE {quote.roe or 0:.1f}%。",
                f"营收增速 {quote.revenue_growth or 0:.1f}%，利润增速 {quote.profit_growth or 0:.1f}%。",
            ]
        )
    facts.extend(knowledge.snippets[:2])

    extra_references: list[SourceItem] = []
    if symbol and not knowledge.has_symbol_match:
        fallback_snippets, fallback_references = build_network_company_context(symbol=symbol, industry=industry, quote=quote)
        facts.extend(fallback_snippets[:3])
        extra_references.extend(fallback_references)

    summary_template = PromptTemplate.from_template(
        "你是一名克制的行业研究员。请基于行业 {industry}、标的 {symbol}、"
        "知识摘要 {knowledge} 输出一句偏保守的研究框架描述。"
    )
    fallback_summary = summary_template.format(
        industry=industry,
        symbol=symbol or "未指定",
        knowledge="；".join(knowledge.snippets[:2]) or "暂无知识摘要",
    )
    trace_steps.append(
        make_trace_step(
            step_id="langchain_prompt",
            label="LangChain 构造摘要提示",
            layer="langchain",
            status="completed",
            started_at=trace_now(),
            detail={
                "template": "industry_summary_prompt",
                "knowledge_items": len(knowledge.snippets[:2]),
                "fact_items": len(facts),
            },
        )
    )
    llm_status = "ok"
    warnings: list[str] = []
    llm_started_at = trace_now()
    try:
        answer_payload = llm_provider.generate_research_answer(
            query=query,
            industry=industry,
            symbol=symbol,
            knowledge=_compact_lines(knowledge.snippets, 3),
            facts=_compact_lines(facts, 5),
            sources=_compact_lines([source.summary for source in sources], 3),
        )
    except Exception as exc:
        answer_payload = _build_research_fallback_answer(
            query=query,
            industry=industry,
            symbol=symbol,
            facts=facts,
            knowledge=knowledge.snippets,
            sources=[source.summary for source in sources],
        )
        llm_status = "fallback"
        warnings.append(str(exc))
    trace_steps.append(
        make_trace_step(
            step_id="llm_generate",
            label="大模型生成问题导向回答",
            layer="llm",
            status="completed" if llm_status == "ok" else "fallback",
            started_at=llm_started_at,
            detail={
                "provider": getattr(llm_provider, "provider_name", "demo"),
                "status": llm_status,
                "knowledge_items": len(_compact_lines(knowledge.snippets, 3)),
                "fact_items": len(_compact_lines(facts, 5)),
                "source_items": len(_compact_lines([source.summary for source in sources], 3)),
            },
        )
    )

    framed_summary = str(answer_payload.get("summary") or fallback_summary).strip()
    analysis = _compact_lines([str(item) for item in answer_payload.get("analysis", [])], 4) or [
        f"围绕“{query}”的关键判断已根据当前知识与行情做压缩回答。"
    ]
    conclusion = _compact_lines([str(item) for item in answer_payload.get("conclusion", [])], 3) or [
        "当前资料更适合支持方向性判断，而不是高置信度定价。"
    ]
    risks = _compact_lines([str(item) for item in answer_payload.get("risks", [])], 3) or [
        "结论依赖当前知识库与实时数据返回结果，若公告或财报缺失需要继续补充核验。"
    ]
    return {
        "summary": framed_summary,
        "facts": facts,
        "analysis": analysis,
        "conclusion": conclusion,
        "risks": risks,
        "references": [*knowledge.references, *extra_references],
        "runtime": RuntimeInfo(
            knowledge_source=getattr(knowledge_provider, "last_source", "rag" if knowledge.from_rag else "knowledge_file"),
            llm_provider=getattr(llm_provider, "provider_name", "demo"),
            llm_status=llm_status,
            degraded=llm_status != "ok" or bool(warnings),
            warnings=warnings,
        ),
        "trace_steps": trace_steps,
    }


def run_screener(req: ScreenerRequest) -> dict:
    raw_query = (req.query or "").strip()
    if not raw_query:
        parts = []
        if req.industries:
            parts.append(f"行业={','.join(req.industries)}")
        if req.min_roe is not None:
            parts.append(f"ROE>={req.min_roe:g}")
        if req.max_pe is not None:
            parts.append(f"PE<={req.max_pe:g}")
        if req.min_revenue_growth is not None:
            parts.append(f"营收增速>={req.min_revenue_growth:g}%")
        if req.min_market_cap is not None:
            parts.append(f"市值>={req.min_market_cap:g}亿")
        raw_query = "；".join(parts) or "帮我筛选值得重点跟踪的A股"

    preferences = _extract_screener_preferences(raw_query)
    if req.industries:
        preferences["industries"] = req.industries
    if req.min_roe is not None:
        preferences["min_roe"] = req.min_roe
    if req.max_pe is not None:
        preferences["max_pe"] = req.max_pe
    if req.min_revenue_growth is not None:
        preferences["min_revenue_growth"] = req.min_revenue_growth
    if req.min_market_cap is not None:
        preferences["min_market_cap"] = req.min_market_cap
    preferences["limit"] = req.limit or preferences["limit"]

    trace_steps: list[ExecutionTraceStep] = []
    parse_started_at = trace_now()
    trace_steps.append(
        make_trace_step(
            step_id="screener_query_optimize",
            label="解析自然语言筛选需求",
            layer="service",
            status="completed",
            started_at=parse_started_at,
            detail={
                "query": raw_query,
                "optimized_query": preferences["optimized_query"],
            },
        )
    )

    items = market_provider.screen()
    candidate_started_at = trace_now()
    filtered_items: list[dict] = []
    industry_filters = {value.strip().lower() for value in preferences["industries"] if value.strip()}
    for item in items:
        industry_value = str(item.get("industry") or "").strip().lower()
        if industry_filters and industry_value not in industry_filters:
            continue
        if preferences["min_roe"] is not None and item.get("roe") is not None and item.get("roe") < preferences["min_roe"]:
            continue
        if preferences["max_pe"] is not None and item.get("pe") is not None and item.get("pe") > preferences["max_pe"]:
            continue
        if preferences["min_revenue_growth"] is not None and item.get("revenue_growth") is not None and item.get("revenue_growth") < preferences["min_revenue_growth"]:
            continue
        if preferences["min_market_cap"] is not None and item.get("market_cap") is not None and item.get("market_cap") < preferences["min_market_cap"]:
            continue
        item = dict(item)
        item["_score"] = _score_screener_candidate(item, intent_tags=preferences["intent_tags"])
        filtered_items.append(item)

    filtered_items.sort(key=lambda item: item["_score"], reverse=True)
    candidate_pool = filtered_items[: max(preferences["limit"] * 2, 8)]
    trace_steps.append(
        make_trace_step(
            step_id="screener_candidate_filter",
            label="压缩候选股票池",
            layer="service",
            status="completed" if candidate_pool else "fallback",
            started_at=candidate_started_at,
            detail={
                "market_items": len(items),
                "candidate_pool": len(candidate_pool),
                "limit": preferences["limit"],
            },
        )
    )

    results: list[ScreenerResult] = []
    for item in candidate_pool[: preferences["limit"]]:
        quote = QuoteData(**{k: item[k] for k in QuoteData.model_fields.keys() if k in item})
        rationale = [
            f"综合评分 {item['_score']:.2f}，匹配压缩后的自然语言条件。",
            f"ROE {item.get('roe') if item.get('roe') is not None else '暂无'}，PE {item.get('pe') if item.get('pe') is not None else '暂无'}，营收增速 {item.get('revenue_growth') if item.get('revenue_growth') is not None else '暂无'}。",
        ]
        results.append(
            ScreenerResult(
                symbol=item["symbol"],
                name=item["name"],
                industry=item["industry"],
                score=item["_score"],
                rationale=rationale,
                quote=quote,
            )
        )

    llm_status = "ok"
    screener_summary = "当前没有命中候选，建议放宽条件或换一个更明确的自然语言目标。"
    llm_started_at = trace_now()
    try:
        if results:
            llm_payload = llm_provider.generate_screener_answer(
                query=raw_query,
                optimized_query=preferences["optimized_query"],
                candidates=[_candidate_line(item) for item in candidate_pool[:8]],
            )
            screener_summary = str(llm_payload.get("summary") or screener_summary).strip()
    except Exception as exc:
        llm_status = "fallback"
        if results:
            screener_summary = (
                f"针对“{raw_query}”，当前更优先关注 "
                + "；".join(f"{item.name}({item.symbol})" for item in results[:3])
                + "。它们是在压缩后的候选池里与条件最接近的标的。"
            )
        else:
            screener_summary = f"针对“{raw_query}”，当前候选池里没有足够匹配的股票。"
        warning_text = str(exc)
    else:
        warning_text = ""

    trace_steps.append(
        make_trace_step(
            step_id="screener_llm_answer",
            label="大模型生成筛选结论",
            layer="llm",
            status="completed" if llm_status == "ok" else "fallback",
            started_at=llm_started_at,
            detail={
                "provider": getattr(llm_provider, "provider_name", "demo"),
                "candidate_count": len(candidate_pool[:8]),
                "status": llm_status,
            },
        )
    )

    warnings: list[str] = []
    if not results:
        warnings.append("当前自然语言条件下没有命中结果，可能需要放宽阈值、增加行业范围或改写问题。")
    if warning_text:
        warnings.append(warning_text)

    runtime = RuntimeInfo(
        market_source=getattr(market_provider, "last_source", "snapshot"),
        news_source="not_used",
        knowledge_source="not_used",
        llm_provider=getattr(llm_provider, "provider_name", "demo"),
        llm_status=llm_status,
        degraded=llm_status != "ok" or getattr(market_provider, "last_source", "snapshot") != "live" or not results,
        warnings=warnings,
    )
    return {
        "summary": screener_summary,
        "optimized_query": preferences["optimized_query"],
        "results": results,
        "runtime": runtime,
        "execution_trace": trace_steps,
    }


def query_stocks(
    keyword: str | None = None,
    industry: str | None = None,
    limit: int = 20,
) -> list[StockQueryResult]:
    results: list[StockQueryResult] = []

    for item in market_provider.search(keyword=keyword, industry=industry, limit=limit):
        keyword_text = (keyword or "").strip().lower()
        symbol = item["symbol"]
        name = item["name"]
        match_reason = "全量列表"
        if keyword_text:
            if keyword_text in symbol.lower():
                match_reason = "代码匹配"
            elif keyword_text in name.lower():
                match_reason = "名称匹配"
            elif keyword_text in item["industry"].lower():
                match_reason = "行业匹配"
        quote = QuoteData(**{k: item[k] for k in QuoteData.model_fields.keys() if k in item})
        results.append(
            StockQueryResult(
                symbol=symbol,
                name=name,
                industry=item["industry"],
                match_reason=match_reason,
                quote=quote,
            )
        )

    def sort_key(entry: StockQueryResult) -> tuple[int, float]:
        exact_match = 0
        keyword_text = (keyword or "").strip().lower()
        if keyword_text and (
            entry.symbol.lower() == keyword_text or entry.name.lower() == keyword_text
        ):
            exact_match = 1
        return (exact_match, entry.quote.market_cap)

    ordered = sorted(results, key=sort_key, reverse=True)
    return ordered[: max(1, min(limit, 50))]


def get_stock_detail(symbol: str) -> StockQueryResult | None:
    item = market_provider.get_stock_meta(symbol)
    if item is None:
        return None
    quote = market_provider.get_quote(symbol)
    if quote is None:
        quote = QuoteData(**{k: item[k] for k in QuoteData.model_fields.keys() if k in item})
    return StockQueryResult(
        symbol=item["symbol"],
        name=item["name"],
        industry=item["industry"],
        match_reason="详情查询",
        quote=quote,
    )


def build_portfolio_snapshot(session: Session) -> tuple[list[Holding], list[WatchlistItem], list[str]]:
    holdings = session.exec(select(Holding)).all()
    watchlist = session.exec(select(WatchlistItem)).all()
    holdings_text = [
        f"{holding.name}({holding.symbol}) 成本 {holding.cost_price:.2f}，数量 {holding.quantity}，仓位 {holding.weight_pct:.1f}%"
        for holding in holdings
    ]
    return holdings, watchlist, holdings_text


def build_watchlist_entries(watchlist: list[WatchlistItem]) -> list[WatchlistEntry]:
    entries: list[WatchlistEntry] = []
    for item in watchlist:
        meta = market_provider.get_stock_meta(item.symbol)
        entries.append(
            WatchlistEntry(
                symbol=item.symbol,
                name=str((meta or {}).get("name") or item.symbol),
                industry=(meta or {}).get("industry"),
                price=(meta or {}).get("price"),
                change_pct=(meta or {}).get("change_pct"),
                market_source=(meta or {}).get("_market_source", getattr(market_provider, "last_source", None)),
            )
        )
    return entries


def build_portfolio_plan(
    session: Session,
    risk_profile: str,
    symbol: str | None = None,
) -> tuple[list[str], list[WatchlistEntry], object, RuntimeInfo]:
    holdings, watchlist, holdings_text = build_portfolio_snapshot(session)
    holding_symbols = [item.symbol for item in holdings]
    watchlist_symbols = [item.symbol for item in watchlist]
    effective_symbol = symbol or (holding_symbols[0] if holding_symbols else None) or (watchlist_symbols[0] if watchlist_symbols else None)
    quote = market_provider.get_quote(effective_symbol) if effective_symbol else None
    planner = build_trade_plan(
        symbol=effective_symbol,
        risk_profile=risk_profile,
        holdings_text=holdings_text,
        quote=quote,
    )
    runtime = RuntimeInfo(
        market_source=getattr(market_provider, "last_source", "snapshot" if effective_symbol else "not_used"),
        news_source="not_used",
        knowledge_source="not_used",
        llm_provider="not_used",
        llm_status="not_used",
        degraded=bool(effective_symbol and quote is None),
        warnings=[] if quote or not effective_symbol else ["未获取到持仓关注标的的最新行情，规划基于缓存数据生成。"],
    )
    return holdings_text, build_watchlist_entries(watchlist), planner, runtime
