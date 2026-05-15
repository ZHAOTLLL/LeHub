"""
根据当前快照与已有缓存，补全 `data/cache/stock_em_industry.json`。

用法:
  cd backend && python3 scripts/enrich_stock_em_industry.py
"""

from __future__ import annotations

import json
import sys
from pathlib import Path

_BACKEND_ROOT = Path(__file__).resolve().parents[1]
if str(_BACKEND_ROOT) not in sys.path:
    sys.path.insert(0, str(_BACKEND_ROOT))

from app.providers.providers import SnapshotMarketProvider, normalize_symbol


BASE_DIR = Path(__file__).resolve().parents[1]
CODE_NAME_FILE = BASE_DIR / "data" / "cache" / "stock_code_name.json"
INDUSTRY_FILE = BASE_DIR / "data" / "cache" / "stock_em_industry.json"
SNAPSHOT_FILE = BASE_DIR / "data" / "seeds" / "a_share_snapshot_latest.json"


def _load_all_symbols() -> list[str]:
    if CODE_NAME_FILE.exists():
        rows = json.loads(CODE_NAME_FILE.read_text(encoding="utf-8"))
        return [normalize_symbol(r["symbol"]) for r in rows if r.get("symbol")]
    return []


def _load_existing() -> dict[str, str]:
    if not INDUSTRY_FILE.exists():
        return {}
    payload = json.loads(INDUSTRY_FILE.read_text(encoding="utf-8") or "{}")
    items = payload.get("items") or {}
    return {normalize_symbol(symbol): str(value) for symbol, value in items.items() if value}


def _load_from_snapshot() -> dict[str, str]:
    if not SNAPSHOT_FILE.exists():
        return {}
    payload = json.loads(SNAPSHOT_FILE.read_text(encoding="utf-8") or "{}")
    items = payload.get("items") or []
    out: dict[str, str] = {}
    for item in items:
        if not isinstance(item, dict) or not item.get("symbol"):
            continue
        industry = str(item.get("em_industry") or item.get("industry") or "").strip()
        if industry:
            out[normalize_symbol(str(item["symbol"]))] = industry
    return out


def main() -> None:
    snapshot_provider = SnapshotMarketProvider()
    current = _load_existing()
    snapshot_items = snapshot_provider.screen()
    merged = {**current, **_load_from_snapshot()}
    for item in snapshot_items:
        symbol = normalize_symbol(str(item["symbol"]))
        industry = str(item.get("industry") or "").strip()
        if industry:
            merged[symbol] = industry

    for symbol in _load_all_symbols():
        merged.setdefault(symbol, "")

    payload = {"generated_at": str(Path(__file__).stat().st_mtime), "total": len(merged), "items": merged}
    INDUSTRY_FILE.parent.mkdir(parents=True, exist_ok=True)
    INDUSTRY_FILE.write_text(json.dumps(payload, ensure_ascii=False, indent=2), encoding="utf-8")
    filled = len([value for value in merged.values() if str(value).strip()])
    print(f"industry cache updated: total={len(merged)} filled={filled} file={INDUSTRY_FILE}")


if __name__ == "__main__":
    main()
