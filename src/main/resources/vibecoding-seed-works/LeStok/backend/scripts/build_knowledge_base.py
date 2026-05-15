from __future__ import annotations

import json
from datetime import datetime, timezone
from pathlib import Path

import akshare as ak


BASE_DIR = Path(__file__).resolve().parents[1]
KNOWLEDGE_DIR = BASE_DIR / "data" / "knowledge"
CONFIG_FILE = KNOWLEDGE_DIR / "config" / "symbol_universe.json"
INDEX_DIR = KNOWLEDGE_DIR / "index"
INDEX_FILE = INDEX_DIR / "documents.jsonl"
COMPANIES_DIR = KNOWLEDGE_DIR / "companies"
EVENTS_DIR = KNOWLEDGE_DIR / "events"
INDUSTRIES_DIR = KNOWLEDGE_DIR / "industries"


def normalize_symbol(symbol: str) -> str:
    normalized = symbol.strip().upper()
    if "." in normalized:
        return normalized
    if normalized.startswith(("600", "601", "603", "605", "688", "689", "900", "730")):
        return f"{normalized}.SH"
    return f"{normalized}.SZ"


def extract_code(symbol: str) -> str:
    return normalize_symbol(symbol).split(".")[0]


def load_universe() -> dict[str, list[str]]:
    return json.loads(CONFIG_FILE.read_text(encoding="utf-8"))


def build_industry_documents() -> list[dict]:
    docs: list[dict] = []
    for industry_dir in INDUSTRIES_DIR.iterdir():
        if not industry_dir.is_dir():
            continue
        for file_path in industry_dir.glob("*.md"):
            content = file_path.read_text(encoding="utf-8").strip()
            docs.append(
                {
                    "doc_id": f"industry::{industry_dir.name}::{file_path.stem}",
                    "title": file_path.stem,
                    "content": content,
                    "industry": industry_dir.name,
                    "symbol": None,
                    "doc_type": "industry",
                    "source": "local_curated",
                    "timestamp": datetime.now(timezone.utc).isoformat(),
                    "url": None,
                    "tags": [industry_dir.name, "industry"],
                }
            )
    return docs


def build_company_profile(symbol: str, industry: str) -> dict | None:
    code = extract_code(symbol)
    info_map: dict[str, object] = {}
    try:
        info_df = ak.stock_individual_info_em(symbol=code)
        if not info_df.empty:
            info_map = {str(row["item"]): row["value"] for row in info_df.to_dict("records")}
    except Exception:
        info_map = {}
    name = str(info_map.get("股票简称") or symbol)
    content_lines = [
        f"股票简称：{name}",
        f"股票代码：{symbol}",
        f"行业：{info_map.get('行业') or industry}",
        f"最新价：{info_map.get('最新')}",
        f"总股本：{info_map.get('总股本')}",
        f"流通股：{info_map.get('流通股')}",
        f"总市值：{info_map.get('总市值')}",
        f"流通市值：{info_map.get('流通市值')}",
        f"上市时间：{info_map.get('上市时间')}",
    ]
    profile = {
        "doc_id": f"profile::{symbol}",
        "title": f"{name} 公司概况",
        "content": "\n".join(content_lines),
        "industry": industry,
        "symbol": symbol,
        "doc_type": "profile",
        "source": "akshare.stock_individual_info_em",
        "timestamp": datetime.now(timezone.utc).isoformat(),
        "url": None,
        "tags": [industry, symbol, name, "profile"],
    }
    file_path = COMPANIES_DIR / f"{symbol}.json"
    file_path.write_text(json.dumps(profile, ensure_ascii=False, indent=2), encoding="utf-8")
    return profile


def build_news_documents(symbol: str, industry: str, limit: int = 8) -> list[dict]:
    code = extract_code(symbol)
    news_df = ak.stock_news_em(symbol=code)
    docs: list[dict] = []
    for idx, row in enumerate(news_df.head(limit).to_dict("records"), start=1):
        title = str(row.get("新闻标题") or f"{symbol} 新闻 {idx}")
        content = str(row.get("新闻内容") or "").strip()
        if not content:
            continue
        docs.append(
            {
                "doc_id": f"news::{symbol}::{idx}",
                "title": title,
                "content": content,
                "industry": industry,
                "symbol": symbol,
                "doc_type": "news",
                "source": str(row.get("文章来源") or "eastmoney"),
                "timestamp": str(row.get("发布时间") or datetime.now(timezone.utc).isoformat()),
                "url": row.get("新闻链接"),
                "tags": [industry, symbol, "news"],
            }
        )
    if docs:
        file_path = EVENTS_DIR / f"{symbol}_news.jsonl"
        file_path.write_text("\n".join(json.dumps(doc, ensure_ascii=False) for doc in docs), encoding="utf-8")
    return docs


def build_research_documents(symbol: str, industry: str, limit: int = 6) -> list[dict]:
    code = extract_code(symbol)
    report_df = ak.stock_research_report_em(symbol=code)
    docs: list[dict] = []
    for idx, row in enumerate(report_df.head(limit).to_dict("records"), start=1):
        title = str(row.get("报告名称") or f"{symbol} 研报 {idx}")
        content_lines = [
            f"机构：{row.get('机构')}",
            f"评级：{row.get('东财评级')}",
            f"行业：{row.get('行业') or industry}",
            f"日期：{row.get('日期')}",
            f"2026盈利预测收益：{row.get('2026-盈利预测-收益')}",
            f"2026盈利预测市盈率：{row.get('2026-盈利预测-市盈率')}",
            f"2027盈利预测收益：{row.get('2027-盈利预测-收益')}",
            f"2027盈利预测市盈率：{row.get('2027-盈利预测-市盈率')}",
        ]
        docs.append(
            {
                "doc_id": f"research::{symbol}::{idx}",
                "title": title,
                "content": "\n".join(content_lines),
                "industry": industry,
                "symbol": symbol,
                "doc_type": "research",
                "source": str(row.get("机构") or "eastmoney_research"),
                "timestamp": str(row.get("日期") or datetime.now(timezone.utc).date().isoformat()),
                "url": row.get("报告PDF链接"),
                "tags": [industry, symbol, "research"],
            }
        )
    if docs:
        file_path = EVENTS_DIR / f"{symbol}_research.jsonl"
        file_path.write_text("\n".join(json.dumps(doc, ensure_ascii=False) for doc in docs), encoding="utf-8")
    return docs


def build_global_market_documents(limit: int = 12) -> list[dict]:
    market_df = ak.stock_info_global_cls()
    docs: list[dict] = []
    for idx, row in enumerate(market_df.head(limit).to_dict("records"), start=1):
        title = str(row.get("标题") or f"市场快讯 {idx}").strip() or f"市场快讯 {idx}"
        content = str(row.get("内容") or "").strip()
        if not content:
            continue
        publish_date = row.get("发布日期")
        publish_time = row.get("发布时间")
        timestamp = datetime.now(timezone.utc).isoformat()
        if publish_date:
            timestamp = f"{publish_date}T{publish_time}" if publish_time else str(publish_date)
        docs.append(
            {
                "doc_id": f"market::{idx}",
                "title": title,
                "content": content,
                "industry": "macro",
                "symbol": None,
                "doc_type": "market_news",
                "source": "cls",
                "timestamp": timestamp,
                "url": None,
                "tags": ["macro", "market_news"],
            }
        )
    return docs


def main() -> None:
    INDEX_DIR.mkdir(parents=True, exist_ok=True)
    COMPANIES_DIR.mkdir(parents=True, exist_ok=True)
    EVENTS_DIR.mkdir(parents=True, exist_ok=True)

    universe = load_universe()
    documents: list[dict] = []
    documents.extend(build_industry_documents())
    documents.extend(build_global_market_documents())

    for industry, symbols in universe.items():
        for symbol in symbols:
            normalized = normalize_symbol(symbol)
            try:
                profile = build_company_profile(normalized, industry)
                if profile:
                    documents.append(profile)
            except Exception as exc:
                print(f"profile failed: {normalized}: {exc}")

            try:
                documents.extend(build_news_documents(normalized, industry))
            except Exception as exc:
                print(f"news failed: {normalized}: {exc}")

            try:
                documents.extend(build_research_documents(normalized, industry))
            except Exception as exc:
                print(f"research failed: {normalized}: {exc}")

    INDEX_FILE.write_text(
        "\n".join(json.dumps(doc, ensure_ascii=False) for doc in documents),
        encoding="utf-8",
    )
    print(f"knowledge documents written: {len(documents)}")
    print(f"index file: {INDEX_FILE}")


if __name__ == "__main__":
    main()
