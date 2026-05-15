from __future__ import annotations

import json
import sys
from datetime import datetime, timezone
from pathlib import Path

_BACKEND_ROOT = Path(__file__).resolve().parents[1]
if str(_BACKEND_ROOT) not in sys.path:
    sys.path.insert(0, str(_BACKEND_ROOT))

from app.providers.providers import AkshareMarketProvider, SnapshotMarketProvider


BASE_DIR = Path(__file__).resolve().parents[1]
CACHE_FILE = BASE_DIR / "data" / "cache" / "a_share_snapshot.json"
SEED_FILE = BASE_DIR / "data" / "seeds" / "a_share_snapshot_latest.json"


def _sanitize_rows(rows: list[dict]) -> list[dict]:
    cleaned: list[dict] = []
    for item in rows:
        if not isinstance(item, dict) or not item.get("symbol"):
            continue
        cleaned.append(
            {
                "symbol": item["symbol"],
                "name": item.get("name") or item["symbol"],
                "industry": item.get("industry") or "industrial",
                "price": float(item.get("price") or 0.0),
                "change_pct": float(item.get("change_pct") or 0.0),
                "volume": int(float(item.get("volume") or 0)),
                "market_cap": float(item.get("market_cap") or 0.0),
                "pe": item.get("pe"),
                "pb": item.get("pb"),
                "roe": item.get("roe"),
                "revenue_growth": item.get("revenue_growth"),
                "profit_growth": item.get("profit_growth"),
                "price_series": item.get("price_series") or [],
            }
        )
    cleaned.sort(key=lambda item: (item["market_cap"], item["volume"]), reverse=True)
    return cleaned


def main() -> None:
    live_provider = AkshareMarketProvider()
    snapshot_provider = SnapshotMarketProvider()

    source = "akshare"
    try:
        rows = _sanitize_rows(live_provider.screen())
    except Exception:
        rows = []

    if len(rows) < 1000:
        rows = _sanitize_rows(snapshot_provider.screen())
        source = "snapshot"

    if len(rows) < 1000:
        raise RuntimeError(f"snapshot too small: {len(rows)}")

    payload = {
        "date": datetime.now(timezone.utc).strftime("%Y-%m-%d"),
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "source": source,
        "total": len(rows),
        "items": rows,
    }
    SEED_FILE.parent.mkdir(parents=True, exist_ok=True)
    CACHE_FILE.parent.mkdir(parents=True, exist_ok=True)
    SEED_FILE.write_text(json.dumps(payload, ensure_ascii=False), encoding="utf-8")
    if source == "akshare":
        CACHE_FILE.write_text(json.dumps(payload, ensure_ascii=False), encoding="utf-8")
    print(f"saved A-share snapshot: {SEED_FILE} (source={source}, total={len(rows)})")
    if source != "akshare":
        print("live snapshot unavailable, reused local snapshot payload")


if __name__ == "__main__":
    main()
