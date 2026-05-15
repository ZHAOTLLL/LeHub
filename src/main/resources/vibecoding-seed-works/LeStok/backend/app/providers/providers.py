from __future__ import annotations

from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
import json
from pathlib import Path
from typing import Any, Protocol

import httpx

from app.core.config import get_settings
from app.schemas import QuoteData, SourceItem
from app.services.rag import RAGService
from app.services.seed_data import load_knowledge_file, load_seed_data


BASE_DIR = Path(__file__).resolve().parents[2]
CACHE_DIR = BASE_DIR / "data" / "cache"
STOCK_CODE_NAME_CACHE_FILE = CACHE_DIR / "stock_code_name.json"
SNAPSHOT_CACHE_FILE = CACHE_DIR / "a_share_snapshot.json"
SNAPSHOT_SEED_FILE = BASE_DIR / "data" / "seeds" / "a_share_snapshot_latest.json"
FINANCIAL_CACHE_FILE = CACHE_DIR / "stock_fina_yjbb.json"
INDUSTRY_CACHE_FILE = CACHE_DIR / "stock_em_industry.json"


@dataclass
class KnowledgeResult:
    industry: str
    snippets: list[str]
    raw_text: str
    references: list[SourceItem]
    from_rag: bool
    has_symbol_match: bool


class MarketProvider(Protocol):
    def get_quote(self, symbol: str) -> QuoteData | None: ...

    def screen(self) -> list[dict]: ...

    def search(self, keyword: str | None = None, industry: str | None = None, limit: int = 20) -> list[dict]: ...

    def get_stock_meta(self, symbol: str) -> dict[str, Any] | None: ...

    def resolve_symbol(self, query: str) -> dict[str, Any] | None: ...


class NewsProvider(Protocol):
    def get_news(self, symbol: str | None = None) -> list[SourceItem]: ...


class KnowledgeProvider(Protocol):
    def get_knowledge(self, industry: str, query: str | None = None, symbol: str | None = None) -> KnowledgeResult: ...


class DemoMarketProvider:
    def __init__(self) -> None:
        self.data = load_seed_data()
        self.last_source = "demo"

    def get_quote(self, symbol: str) -> QuoteData | None:
        for item in self.data["stocks"]:
            if item["symbol"] == symbol:
                return QuoteData(**{k: item[k] for k in QuoteData.model_fields.keys() if k in item})
        return None

    def resolve_symbol(self, query: str) -> dict[str, Any] | None:
        keyword_text = query.strip().lower()
        for item in self.data["stocks"]:
            if keyword_text in item["symbol"].lower() or keyword_text in item["name"].lower():
                return {"symbol": item["symbol"], "name": item["name"], "industry": item["industry"]}
        return None

    def screen(self) -> list[dict]:
        return self.data["stocks"]

    def search(self, keyword: str | None = None, industry: str | None = None, limit: int = 20) -> list[dict]:
        keyword_text = (keyword or "").strip().lower()
        industry_text = (industry or "").strip().lower()
        results: list[dict] = []
        for item in self.data["stocks"]:
            if industry_text and item["industry"].lower() != industry_text:
                continue
            if keyword_text and not any(
                keyword_text in str(item[field]).lower() for field in ["symbol", "name", "industry"]
            ):
                continue
            results.append(item)
        return results[:limit]

    def get_stock_meta(self, symbol: str) -> dict[str, Any] | None:
        normalized = normalize_symbol(symbol)
        for item in self.data["stocks"]:
            if item["symbol"] == normalized:
                return item
        return None


class DemoNewsProvider:
    def __init__(self) -> None:
        self.data = load_seed_data()
        self.last_source = "demo"

    def get_news(self, symbol: str | None = None) -> list[SourceItem]:
        items = []
        for item in self.data["news"]:
            if symbol and item["symbol"] != symbol:
                continue
            items.append(
                SourceItem(
                    title=item["title"],
                    source_type=item["source_type"],
                    summary=item["summary"],
                    timestamp=item["timestamp"],
                )
            )
        return items


class DemoKnowledgeProvider:
    def __init__(self) -> None:
        self.data = load_seed_data()
        self.last_source = "demo"

    def get_knowledge(self, industry: str, query: str | None = None, symbol: str | None = None) -> KnowledgeResult:
        snippets = self.data["knowledge"].get(industry, [])
        return KnowledgeResult(
            industry=industry,
            snippets=snippets,
            raw_text=load_knowledge_file(industry),
            references=[],
            from_rag=False,
            has_symbol_match=False,
        )


class AkshareNewsProvider:
    def __init__(self) -> None:
        self.last_source = "live"

    def _import_akshare(self):
        import akshare as ak

        return ak

    def get_news(self, symbol: str | None = None) -> list[SourceItem]:
        ak = self._import_akshare()
        items: list[SourceItem] = []
        try:
            if symbol:
                dataframe = ak.stock_news_em(symbol=extract_code(symbol))
                for row in dataframe.head(8).to_dict("records"):
                    items.append(
                        SourceItem(
                            title=str(row.get("新闻标题") or "相关新闻"),
                            source_type=str(row.get("文章来源") or "news"),
                            summary=str(row.get("新闻内容") or "").strip(),
                            timestamp=str(row.get("发布时间") or datetime.now(timezone.utc).isoformat()),
                            url=row.get("新闻链接"),
                        )
                    )
            else:
                dataframe = ak.stock_info_global_cls()
                for row in dataframe.head(10).to_dict("records"):
                    items.append(
                        SourceItem(
                            title=str(row.get("标题") or "市场快讯"),
                            source_type="cls",
                            summary=str(row.get("内容") or "").strip(),
                            timestamp=f"{row.get('发布日期')}T{row.get('发布时间')}" if row.get("发布日期") else datetime.now(timezone.utc).isoformat(),
                        )
                    )
        except Exception:
            self.last_source = "unavailable"
            return []
        self.last_source = "live" if items else "unavailable"
        return [item for item in items if item.summary]


class RAGKnowledgeProvider:
    def __init__(self) -> None:
        self.rag = RAGService()
        self.file_provider = FileKnowledgeProvider()
        self.last_source = "rag"

    def get_knowledge(self, industry: str, query: str | None = None, symbol: str | None = None) -> KnowledgeResult:
        effective_query = query or symbol or industry
        docs = self.rag.retrieve(query=effective_query, industry=industry, symbol=symbol, top_k=12)
        if not docs:
            self.last_source = "knowledge_file"
            return self.file_provider.get_knowledge(industry, query=query, symbol=symbol)
        preferred_docs = [doc for doc in docs if doc.doc_type not in {"query_insight", "quote_snapshot"}]
        effective_docs = preferred_docs[:6] or docs[:6]
        snippets = self.rag.to_snippets(effective_docs[:5])
        raw_text = "\n\n".join(f"{doc.title}\n{doc.content}" for doc in effective_docs)
        has_symbol_match = bool(symbol and any(doc.symbol == symbol for doc in effective_docs))
        references = [
            SourceItem(
                title=doc.title,
                source_type=doc.doc_type,
                summary=doc.content[:220],
                timestamp=doc.timestamp or datetime.now(timezone.utc).isoformat(),
                url=doc.url,
            )
            for doc in effective_docs[:6]
        ]
        return KnowledgeResult(
            industry=industry,
            snippets=snippets,
            raw_text=raw_text,
            references=references,
            from_rag=True,
            has_symbol_match=has_symbol_match,
        )


class ExternalProviderNotConfigured(RuntimeError):
    pass


def normalize_symbol(symbol: str) -> str:
    normalized = symbol.strip().upper()
    if "." in normalized:
        return normalized
    if normalized.startswith(("600", "601", "603", "605", "688", "689", "900", "730")):
        return f"{normalized}.SH"
    return f"{normalized}.SZ"


def extract_code(symbol: str) -> str:
    return normalize_symbol(symbol).split(".")[0]


def _to_float(value: Any) -> float | None:
    if value in (None, "", "-", "—"):
        return None
    try:
        return float(value)
    except (TypeError, ValueError):
        return None


def _load_json_file(path: Path) -> dict[str, Any]:
    if not path.exists():
        return {}
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError):
        return {}


def _compact_text_parts(*parts: str | None) -> str:
    return " ".join(part.strip() for part in parts if part and part.strip())


def categorize_industry(name: str, raw_industry: str | None) -> str:
    text = _compact_text_parts(name, raw_industry).lower()
    keyword_groups = [
        ("new_energy", ["新能源", "光伏", "锂", "储能", "风电", "电池", "氢能"]),
        ("healthcare", ["医药", "医疗", "器械", "创新药", "生物", "疫苗"]),
        ("consumer", ["消费", "白酒", "食品", "饮料", "家电", "零售", "旅游", "酒店"]),
        ("technology", ["科技", "信息", "软件", "算力", "芯片", "半导体", "通信", "人工智能", "电子"]),
        ("finance", ["金融", "银行", "证券", "保险", "信托"]),
        ("real_estate", ["地产", "房地产", "物业"]),
        ("materials", ["钢", "有色", "化工", "建材", "煤炭", "石油", "稀土"]),
    ]
    for category, keywords in keyword_groups:
        if any(keyword in text for keyword in keywords):
            return category
    return "industrial"


def _snapshot_item_to_meta(item: dict[str, Any]) -> dict[str, Any] | None:
    symbol = item.get("symbol")
    if not symbol:
        return None
    name = str(item.get("name") or symbol).strip()
    raw_industry = str(item.get("industry") or item.get("em_industry") or "").strip()
    price_series = item.get("price_series") if isinstance(item.get("price_series"), list) else []
    meta = {
        "symbol": normalize_symbol(str(symbol)),
        "name": name,
        "industry": raw_industry if raw_industry and raw_industry not in {"unknown", "real_market"} else categorize_industry(name, raw_industry),
        "price": _to_float(item.get("price")) or 0.0,
        "change_pct": _to_float(item.get("change_pct")) or 0.0,
        "volume": int(float(item.get("volume") or 0)),
        "market_cap": _to_float(item.get("market_cap")) or 0.0,
        "pe": _to_float(item.get("pe")),
        "pb": _to_float(item.get("pb")),
        "roe": _to_float(item.get("roe")),
        "revenue_growth": _to_float(item.get("revenue_growth")),
        "profit_growth": _to_float(item.get("profit_growth")),
        "price_series": [round(float(value), 2) for value in price_series if isinstance(value, (int, float))],
        "_market_source": "snapshot",
    }
    return meta


class FileKnowledgeProvider:
    def get_knowledge(self, industry: str, query: str | None = None, symbol: str | None = None) -> KnowledgeResult:
        raw_text = load_knowledge_file(industry)
        paragraphs = [chunk.strip() for chunk in raw_text.split("\n") if chunk.strip()]
        snippets = paragraphs[:5] or [f"当前缺少 {industry} 行业的结构化知识摘要。"]
        return KnowledgeResult(
            industry=industry,
            snippets=snippets,
            raw_text=raw_text,
            references=[],
            from_rag=False,
            has_symbol_match=False,
        )


class SnapshotMarketProvider:
    def __init__(self) -> None:
        self._snapshot_cache: dict[str, dict[str, Any]] | None = None
        self._financial_cache: dict[str, dict[str, Any]] | None = None
        self._industry_cache: dict[str, str] | None = None
        self.last_source = "snapshot"

    def _load_snapshot_items(self) -> dict[str, dict[str, Any]]:
        if self._snapshot_cache is not None:
            return self._snapshot_cache

        payload = _load_json_file(SNAPSHOT_CACHE_FILE) or _load_json_file(SNAPSHOT_SEED_FILE)
        items = payload.get("items") or []
        if isinstance(items, dict):
            values = items.values()
        else:
            values = items
        self._snapshot_cache = {}
        for item in values:
            if not isinstance(item, dict):
                continue
            meta = _snapshot_item_to_meta(item)
            if meta is not None:
                self._snapshot_cache[meta["symbol"]] = meta
        return self._snapshot_cache

    def _load_financial_items(self) -> dict[str, dict[str, Any]]:
        if self._financial_cache is not None:
            return self._financial_cache
        payload = _load_json_file(FINANCIAL_CACHE_FILE)
        items = payload.get("items") or {}
        self._financial_cache = items if isinstance(items, dict) else {}
        return self._financial_cache

    def _load_industry_items(self) -> dict[str, str]:
        if self._industry_cache is not None:
            return self._industry_cache
        payload = _load_json_file(INDUSTRY_CACHE_FILE)
        items = payload.get("items") or {}
        self._industry_cache = {normalize_symbol(symbol): str(value) for symbol, value in items.items()} if isinstance(items, dict) else {}
        return self._industry_cache

    def _enrich_meta(self, meta: dict[str, Any]) -> dict[str, Any]:
        symbol = meta["symbol"]
        financial = self._load_financial_items().get(symbol) or {}
        industry_name = self._load_industry_items().get(symbol)
        name = meta.get("name") or symbol
        enriched = dict(meta)
        enriched["industry"] = categorize_industry(str(name), industry_name or str(meta.get("industry") or ""))
        for field in ("roe", "revenue_growth", "profit_growth"):
            value = _to_float(financial.get(field))
            if value is not None:
                enriched[field] = value
        return enriched

    def get_quote(self, symbol: str) -> QuoteData | None:
        item = self.get_stock_meta(symbol)
        if item is None:
            return None
        return QuoteData(**{k: item[k] for k in QuoteData.model_fields.keys() if k in item})

    def screen(self) -> list[dict]:
        self.last_source = "snapshot"
        return [self._enrich_meta(item) for item in self._load_snapshot_items().values()]

    def search(self, keyword: str | None = None, industry: str | None = None, limit: int = 20) -> list[dict]:
        self.last_source = "snapshot"
        keyword_text = (keyword or "").strip().lower()
        industry_text = (industry or "").strip().lower()
        results: list[dict] = []
        for item in self._load_snapshot_items().values():
            enriched = self._enrich_meta(item)
            if keyword_text and not any(keyword_text in str(enriched[field]).lower() for field in ["symbol", "name", "industry"]):
                continue
            if industry_text and industry_text not in str(enriched["industry"]).lower():
                continue
            results.append(enriched)
            if len(results) >= limit:
                break
        return results

    def get_stock_meta(self, symbol: str) -> dict[str, Any] | None:
        self.last_source = "snapshot"
        normalized = normalize_symbol(symbol)
        item = self._load_snapshot_items().get(normalized)
        if item is None:
            return None
        return self._enrich_meta(item)

    def resolve_symbol(self, query: str) -> dict[str, Any] | None:
        self.last_source = "snapshot"
        lowered = query.strip().lower()
        if not lowered:
            return None
        for item in self._load_snapshot_items().values():
            if lowered in str(item["symbol"]).lower() or lowered in str(item["name"]).lower():
                return self._enrich_meta(item)
        return None


class AkshareMarketProvider:
    def __init__(self) -> None:
        self.snapshot = SnapshotMarketProvider()
        self._code_name_cache: list[dict[str, Any]] = []
        self._code_name_cache_at: datetime | None = None
        self._meta_cache: dict[str, tuple[datetime, dict[str, Any]]] = {}
        self.last_source = "live"

    def _import_akshare(self):
        import akshare as ak

        return ak

    def _should_refresh_cache(self) -> bool:
        if self._code_name_cache_at is None:
            return True
        return datetime.now(timezone.utc) - self._code_name_cache_at > timedelta(seconds=60)

    def _get_code_name_rows(self) -> list[dict[str, Any]]:
        if self._code_name_cache and self._code_name_cache_at and not self._should_refresh_cache():
            return self._code_name_cache

        try:
            ak = self._import_akshare()
            dataframe = ak.stock_info_a_code_name()
            rows = []
            for row in dataframe.to_dict("records"):
                code = str(row.get("code") or "").zfill(6)
                rows.append(
                    {
                        "symbol": normalize_symbol(code),
                        "name": str(row.get("name") or "").strip() or normalize_symbol(code),
                    }
                )
            CACHE_DIR.mkdir(parents=True, exist_ok=True)
            STOCK_CODE_NAME_CACHE_FILE.write_text(json.dumps(rows, ensure_ascii=False), encoding="utf-8")
            self._code_name_cache = rows
            self._code_name_cache_at = datetime.now(timezone.utc)
            return self._code_name_cache
        except Exception:
            if STOCK_CODE_NAME_CACHE_FILE.exists():
                rows = json.loads(STOCK_CODE_NAME_CACHE_FILE.read_text(encoding="utf-8"))
                self._code_name_cache = rows
                self._code_name_cache_at = datetime.now(timezone.utc)
                return self._code_name_cache
            raise

    def _build_meta_from_code(self, symbol: str, name: str | None = None) -> dict[str, Any] | None:
        normalized_symbol = normalize_symbol(symbol)
        cached = self._meta_cache.get(normalized_symbol)
        if cached and datetime.now(timezone.utc) - cached[0] <= timedelta(seconds=60):
            return cached[1]

        ak = self._import_akshare()
        code = extract_code(normalized_symbol)
        snapshot_item = self.snapshot.get_stock_meta(normalized_symbol) or {}
        realtime = self._fetch_tencent_quote(normalized_symbol)
        hist_series = self._fetch_price_series(normalized_symbol)

        info_map: dict[str, Any] = {}
        try:
            info_df = ak.stock_individual_info_em(symbol=code)
            if not info_df.empty:
                info_map = {str(row["item"]): row["value"] for row in info_df.to_dict("records")}
        except Exception:
            info_map = {}

        if realtime is None and not info_map and not hist_series and not snapshot_item:
            return None

        latest_price = realtime["price"] if realtime else (_to_float(info_map.get("最新")) or snapshot_item.get("price") or 0.0)
        change_pct = realtime["change_pct"] if realtime else 0.0
        volume = realtime["volume"] if realtime else int(snapshot_item.get("volume", 0) or 0)
        if not realtime and len(hist_series) >= 2 and hist_series[-2]:
            change_pct = round(((hist_series[-1] - hist_series[-2]) / hist_series[-2]) * 100, 2)
            latest_price = hist_series[-1]

        market_cap_value = _to_float(info_map.get("总市值"))
        market_cap = round((market_cap_value or 0) / 100000000, 2) if market_cap_value else snapshot_item.get("market_cap", 0.0)
        live_source = "live"
        if realtime is None and not info_map:
            live_source = "snapshot"
        meta = {
            "symbol": normalized_symbol,
            "name": str((realtime or {}).get("name") or info_map.get("股票简称") or name or snapshot_item.get("name") or normalized_symbol).strip(),
            "industry": categorize_industry(
                str((realtime or {}).get("name") or info_map.get("股票简称") or name or snapshot_item.get("name") or normalized_symbol).strip(),
                str(info_map.get("行业") or snapshot_item.get("industry") or ""),
            ),
            "price": latest_price,
            "change_pct": change_pct,
            "volume": volume,
            "market_cap": market_cap,
            "pe": _to_float(info_map.get("市盈率")) if _to_float(info_map.get("市盈率")) is not None else snapshot_item.get("pe"),
            "pb": snapshot_item.get("pb"),
            "roe": snapshot_item.get("roe"),
            "revenue_growth": snapshot_item.get("revenue_growth"),
            "profit_growth": snapshot_item.get("profit_growth"),
            "price_series": hist_series or snapshot_item.get("price_series", []),
            "_market_source": live_source,
        }
        self.last_source = live_source
        self._meta_cache[normalized_symbol] = (datetime.now(timezone.utc), meta)
        return meta

    def _fetch_tencent_quote(self, symbol: str) -> dict[str, Any] | None:
        normalized = normalize_symbol(symbol)
        code = extract_code(normalized)
        market_prefix = "sh" if normalized.endswith(".SH") else "sz"
        url = f"https://qt.gtimg.cn/q={market_prefix}{code}"
        try:
            response = httpx.get(
                url,
                timeout=15.0,
                headers={"User-Agent": "Mozilla/5.0"},
            )
            response.raise_for_status()
            text = response.text
            if '"' not in text:
                return None
            payload = text.split('"', 1)[1].rsplit('"', 1)[0]
            parts = payload.split("~")
            if len(parts) < 10:
                return None
            return {
                "name": parts[1],
                "code": parts[2],
                "price": float(parts[3] or 0),
                "prev_close": float(parts[4] or 0),
                "open": float(parts[5] or 0),
                "volume": int(float(parts[6] or 0)),
                "change_amount": float(parts[31] or 0) if len(parts) > 31 and parts[31] else 0.0,
                "change_pct": float(parts[32] or 0) if len(parts) > 32 and parts[32] else 0.0,
            }
        except Exception:
            return None

    def _fetch_price_series(self, symbol: str) -> list[float]:
        ak = self._import_akshare()
        code = extract_code(symbol)
        end_date = datetime.now().strftime("%Y%m%d")
        start_date = (datetime.now() - timedelta(days=30)).strftime("%Y%m%d")
        try:
            dataframe = ak.stock_zh_a_hist(
                symbol=code,
                period="daily",
                start_date=start_date,
                end_date=end_date,
                adjust="",
            )
            if dataframe.empty:
                snapshot_item = self.snapshot.get_stock_meta(symbol)
                return snapshot_item.get("price_series", []) if snapshot_item else []
            close_col = "收盘"
            return [round(float(value), 2) for value in dataframe[close_col].tail(20).tolist()]
        except Exception:
            snapshot_item = self.snapshot.get_stock_meta(symbol)
            return snapshot_item.get("price_series", []) if snapshot_item else []

    def get_quote(self, symbol: str) -> QuoteData | None:
        item = self.get_stock_meta(symbol)
        if item is None:
            return None
        return QuoteData(**{k: item[k] for k in QuoteData.model_fields.keys() if k in item})

    def screen(self) -> list[dict]:
        live_items: list[dict] = []
        try:
            live_items = self.search(limit=200)
        except Exception:
            live_items = []
        snapshot_items = self.snapshot.screen()
        merged: dict[str, dict] = {item["symbol"]: item for item in snapshot_items}
        for item in live_items:
            merged[item["symbol"]] = {**merged.get(item["symbol"], {}), **item}
        results = list(merged.values())
        for item in results:
            item.setdefault("_market_source", "snapshot")
        self.last_source = "live" if live_items else "snapshot"
        return results

    def search(self, keyword: str | None = None, industry: str | None = None, limit: int = 20) -> list[dict]:
        keyword_text = (keyword or "").strip().lower()
        industry_text = (industry or "").strip().lower()
        results: list[dict] = []
        candidates: list[dict[str, Any]] = []

        for item in self._get_code_name_rows():
            if keyword_text and not any(keyword_text in str(item[field]).lower() for field in ["symbol", "name"]):
                continue
            candidates.append(item)
            if len(candidates) >= max(limit * 2, 20):
                break

        for item in candidates:
            meta = self._build_meta_from_code(item["symbol"], name=item["name"])
            if meta is None:
                continue
            if industry_text and industry_text not in meta["industry"].lower():
                continue
            results.append(meta)
            if len(results) >= limit:
                break

        return results

    def get_stock_meta(self, symbol: str) -> dict[str, Any] | None:
        normalized = normalize_symbol(symbol)
        for item in self._get_code_name_rows():
            if item["symbol"] == normalized:
                return self._build_meta_from_code(item["symbol"], name=item["name"])
        if extract_code(normalized).isdigit():
            return self._build_meta_from_code(normalized)
        return None

    def resolve_symbol(self, query: str) -> dict[str, Any] | None:
        cleaned = query.strip()
        if not cleaned:
            return None
        lowered = cleaned.lower()
        candidates: list[dict[str, Any]] = []
        for item in self._get_code_name_rows():
            name = str(item["name"])
            symbol = str(item["symbol"])
            if name.lower() in lowered or extract_code(symbol) in lowered or lowered in name.lower():
                candidates.append(item)
                if len(candidates) >= 5:
                    break
        if not candidates:
            return None
        ranked = sorted(
            candidates,
            key=lambda item: (
                1 if str(item["name"]).lower() == lowered else 0,
                len(str(item["name"])),
            ),
            reverse=True,
        )
        top = ranked[0]
        return self.get_stock_meta(top["symbol"]) or top


class HybridMarketProvider:
    def __init__(self, primary: MarketProvider, fallback: MarketProvider) -> None:
        self.primary = primary
        self.fallback = fallback

    def get_quote(self, symbol: str) -> QuoteData | None:
        try:
            quote = self.primary.get_quote(symbol)
            if quote is not None:
                return quote
        except Exception:
            pass
        return self.fallback.get_quote(symbol)

    def screen(self) -> list[dict]:
        try:
            return self.primary.screen()
        except Exception:
            return self.fallback.screen()

    def search(self, keyword: str | None = None, industry: str | None = None, limit: int = 20) -> list[dict]:
        try:
            results = self.primary.search(keyword=keyword, industry=industry, limit=limit)
            if results:
                return results
        except Exception:
            pass
        return self.fallback.search(keyword=keyword, industry=industry, limit=limit)

    def get_stock_meta(self, symbol: str) -> dict[str, Any] | None:
        try:
            result = self.primary.get_stock_meta(symbol)
            if result is not None:
                return result
        except Exception:
            pass
        return self.fallback.get_stock_meta(symbol)

    def resolve_symbol(self, query: str) -> dict[str, Any] | None:
        try:
            result = self.primary.resolve_symbol(query)
            if result is not None:
                return result
        except Exception:
            pass
        return self.fallback.resolve_symbol(query)


class ExternalMarketProvider:
    def get_quote(self, symbol: str) -> QuoteData | None:
        raise ExternalProviderNotConfigured("真实行情 Provider 尚未配置。")

    def screen(self) -> list[dict]:
        raise ExternalProviderNotConfigured("真实行情 Provider 尚未配置。")

    def search(self, keyword: str | None = None, industry: str | None = None, limit: int = 20) -> list[dict]:
        raise ExternalProviderNotConfigured("真实行情 Provider 尚未配置。")

    def get_stock_meta(self, symbol: str) -> dict[str, Any] | None:
        raise ExternalProviderNotConfigured("真实行情 Provider 尚未配置。")

    def resolve_symbol(self, query: str) -> dict[str, Any] | None:
        raise ExternalProviderNotConfigured("真实行情 Provider 尚未配置。")


class ExternalNewsProvider:
    def get_news(self, symbol: str | None = None) -> list[SourceItem]:
        raise ExternalProviderNotConfigured("真实新闻 Provider 尚未配置。")


class ExternalKnowledgeProvider:
    def get_knowledge(self, industry: str, query: str | None = None, symbol: str | None = None) -> KnowledgeResult:
        raise ExternalProviderNotConfigured("真实向量检索 Provider 尚未配置。")


def build_news_provider() -> NewsProvider:
    settings = get_settings()
    if settings.news_data_provider in {"akshare", "real"}:
        return AkshareNewsProvider()
    if settings.news_data_provider == "demo":
        return DemoNewsProvider()
    return AkshareNewsProvider()


def build_knowledge_provider() -> KnowledgeProvider:
    return RAGKnowledgeProvider()


def build_market_provider() -> MarketProvider:
    settings = get_settings()
    snapshot = SnapshotMarketProvider()
    if settings.market_data_provider == "akshare":
        return HybridMarketProvider(primary=AkshareMarketProvider(), fallback=snapshot)
    if settings.market_data_provider == "demo":
        return DemoMarketProvider()
    if settings.market_data_provider in {"snapshot", "real"}:
        return snapshot
    return snapshot
