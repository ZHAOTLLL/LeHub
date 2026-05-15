"""
从 a_share 全市场种子快照 + 财务/东财行业缓存 生成 data/seeds/demo_data.json 中的 stocks 全量，并保留原有 news/knowledge 且略作扩充。

用法: cd backend && python3 scripts/build_demo_data.py
"""

from __future__ import annotations

import hashlib
import json
import sys
from pathlib import Path
from typing import Any

_ROOT = Path(__file__).resolve().parents[1]
if str(_ROOT) not in sys.path:
    sys.path.insert(0, str(_ROOT))

BASE = _ROOT
SEEDS = BASE / "data" / "seeds"
CACHE = BASE / "data" / "cache"
A_SHARE = SEEDS / "a_share_snapshot_latest.json"
DEMO = SEEDS / "demo_data.json"
FINA = CACHE / "stock_fina_yjbb.json"
EM_IND = CACHE / "stock_em_industry.json"


def _map_em_industry_to_category(name: str, em: str) -> str:
    text = f"{name} {em}".lower()
    for kw, cat in [
        ("金融|银行|证券|保险|信托|j 金融", "finance"),
        ("新能源|电池|光伏|风|储|氢|锂电", "new_energy"),
        ("医|药|疗|康|护|健", "healthcare"),
        ("酒|食|饮|家|服|商|消|白电|旅", "consumer"),
        ("地|产|置", "real_estate"),
        ("钢|色|化|建|材|煤|油|矿", "materials"),
        ("i 信息|软件|算力|芯片|半导|通|电", "technology"),
    ]:
        for part in kw.split("|"):
            if part and part in text:
                return cat
    h = int(hashlib.md5(text.encode("utf-8")).hexdigest(), 16)
    return ["technology", "consumer", "industrial", "new_energy", "healthcare", "finance", "materials", "real_estate"][
        h % 8
    ]


def _synth_price_series(last_price: float, n: int = 8) -> list[float]:
    p = max(float(last_price) or 1.0, 0.01)
    if p > 2000:
        step = p * 0.002
    elif p > 100:
        step = p * 0.005
    else:
        step = p * 0.01
    out: list[float] = []
    for i in range(n):
        t = p - (n - 1 - i) * step * 0.6 + (i % 3) * step * 0.1
        out.append(round(max(t, 0.01), 2 if p < 200 else 1))
    out[-1] = round(p, 2 if p < 200 else 1)
    return out


def _round_opt(v: Any, nd: int) -> float | None:
    if v is None:
        return None
    try:
        if v in ("", "-", "—"):
            return None
        return round(float(v), nd)
    except (TypeError, ValueError):
        return None


def main() -> None:
    if not A_SHARE.exists():
        print(f"缺少 {A_SHARE}，请先运行 scripts/fetch_a_share_snapshot.py", file=sys.stderr)
        sys.exit(1)
    with open(A_SHARE, encoding="utf-8") as f:
        snap = json.load(f)
    items: list[dict] = list(snap.get("items") or [])

    fina: dict[str, Any] = {}
    if FINA.exists():
        with open(FINA, encoding="utf-8") as f:
            fina = (json.load(f) or {}).get("items") or {}
    em_map: dict[str, str] = {}
    if EM_IND.exists():
        with open(EM_IND, encoding="utf-8") as f:
            em_map = (json.load(f) or {}).get("items") or {}

    old_demo: dict[str, Any] = {}
    if DEMO.exists():
        with open(DEMO, encoding="utf-8") as f:
            old_demo = json.load(f) or {}
    old_news: list = list(old_demo.get("news") or [])
    old_kn: dict = dict(old_demo.get("knowledge") or {})

    stocks_out: list[dict[str, Any]] = []
    for it in items:
        sym = str(it.get("symbol") or "")
        if not sym:
            continue
        name = str(it.get("name") or sym).strip()
        em = (em_map.get(sym) or it.get("em_industry") or "").strip()
        ind = (it.get("industry") or "").strip() if isinstance(it.get("industry"), str) else None
        if not ind or ind in ("unknown", "real_market"):
            ind = _map_em_industry_to_category(name, em)
        pr = _round_opt(it.get("price"), 2) or 0.0
        mc = _round_opt(it.get("market_cap"), 2)
        if mc is None or mc <= 0:
            mc = _round_opt(it.get("流通市值") or it.get("总市值"), 2)  # 若快照曾带
        if mc is None or float(mc) <= 0:
            mc = 0.0
        frow = fina.get(sym) or {}
        roe = _round_opt(frow.get("roe") if frow else None, 2)
        if roe is None:
            roe = _round_opt(it.get("roe"), 2)
        rg = _round_opt(frow.get("revenue_growth") if frow else None, 2)
        if rg is None:
            rg = _round_opt(it.get("revenue_growth"), 2)
        pg = _round_opt(frow.get("profit_growth") if frow else None, 2)
        if pg is None:
            pg = _round_opt(it.get("profit_growth"), 2)
        pe = _round_opt(it.get("pe"), 1)
        pb = _round_opt(it.get("pb"), 2)
        ser = it.get("price_series")
        if not isinstance(ser, list) or len(ser) < 4:
            ser = _synth_price_series(float(pr) or 1.0, 8)
        stocks_out.append(
            {
                "symbol": sym,
                "name": name,
                "industry": ind,
                "price": float(pr) if pr else 0.0,
                "change_pct": _round_opt(it.get("change_pct"), 2) or 0.0,
                "volume": int(float(it.get("volume") or 0)) if it.get("volume") is not None else 0,
                "market_cap": float(mc) if mc is not None else 0.0,
                "pe": pe,
                "pb": pb,
                "roe": roe,
                "revenue_growth": rg,
                "profit_growth": pg,
                "price_series": ser,
            }
        )

    # 补充 knowledge 键（与 industry 可能取值对齐）
    extra_kn = {
        "finance": [
            "银行与非银金融需关注息差、资产质量、资本充足率与政策利率。",
        ],
        "industrial": [
            "制造业与装备关注订单、产能利用率、成本与出口环境。",
        ],
        "materials": [
            "周期品关注供需、库存、价格与下游开工。",
        ],
        "real_estate": [
            "地产链关注销售、回款、土储与融资环境。",
        ],
    }
    for k, v in extra_kn.items():
        if k not in old_kn:
            old_kn[k] = v
        else:
            old_kn[k] = list(dict.fromkeys([*old_kn[k], *v]))[:8]

    # 在原有 news 上为更多标的补示例（去重 symbol 后最多补 20 条）
    seen: set = {(n.get("symbol"), n.get("title")) for n in old_news if isinstance(n, dict)}
    extra_news: list = []
    for s in stocks_out[:200]:
        sym, nm = s["symbol"], s["name"]
        if any(x.get("symbol") == sym for x in old_news if isinstance(x, dict)):
            continue
        t = f"{nm} 近期基本面与行业景气跟踪"
        if (sym, t) in seen:
            continue
        seen.add((sym, t))
        extra_news.append(
            {
                "symbol": sym,
                "title": t,
                "summary": f"{nm} 业绩与估值随行业与宏观预期波动，需结合最新财报与公告。",
                "timestamp": "2026-04-20T10:00:00Z",
                "source_type": "demo",
            }
        )
        if len(extra_news) >= 20:
            break

    out: dict[str, Any] = {
        "stocks": stocks_out,
        "news": old_news + extra_news,
        "knowledge": old_kn,
        "_meta": {
            "generated_by": "scripts/build_demo_data.py",
            "source_snapshot": str(A_SHARE.name),
            "stock_count": len(stocks_out),
        },
    }
    with open(DEMO, "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, indent=2)
    print(f"written {DEMO} stocks={len(stocks_out)}")


if __name__ == "__main__":
    main()
