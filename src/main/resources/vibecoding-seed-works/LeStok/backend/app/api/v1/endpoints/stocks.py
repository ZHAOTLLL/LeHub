from fastapi import APIRouter, HTTPException, Query

from app.agents.workflows import get_stock_detail, news_provider, query_stocks
from app.schemas import RuntimeInfo, StockDetailResponse, StockQueryResponse
from app.services.reporting import DISCLAIMER

router = APIRouter(prefix="/stocks")


@router.get("", response_model=StockQueryResponse)
def search_stocks(
    keyword: str | None = Query(default=None, description="按股票代码、名称或行业关键字搜索"),
    industry: str | None = Query(default=None, description="按行业筛选"),
    limit: int = Query(default=20, ge=1, le=50),
) -> StockQueryResponse:
    results = query_stocks(keyword=keyword, industry=industry, limit=limit)
    return StockQueryResponse(results=results, total=len(results), disclaimer=DISCLAIMER)


@router.get("/{symbol}", response_model=StockDetailResponse)
def fetch_stock_detail(symbol: str) -> StockDetailResponse:
    result = get_stock_detail(symbol=symbol)
    if result is None:
        raise HTTPException(status_code=404, detail="未找到对应股票。")

    recent_news = news_provider.get_news(symbol)
    return StockDetailResponse(
        symbol=result.symbol,
        name=result.name,
        industry=result.industry,
        quote=result.quote,
        recent_news=recent_news,
        runtime=RuntimeInfo(
            market_source="live" if result.quote.price else "snapshot",
            news_source=getattr(news_provider, "last_source", "live" if recent_news else "unavailable"),
            knowledge_source="not_used",
            llm_provider="not_used",
            llm_status="not_used",
            degraded=not bool(recent_news),
            warnings=[] if recent_news else ["未获取到相关新闻，详情页仅展示行情和基础信息。"],
        ),
        disclaimer=DISCLAIMER,
    )
