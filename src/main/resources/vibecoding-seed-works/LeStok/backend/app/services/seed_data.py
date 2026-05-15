from __future__ import annotations

import json
from functools import lru_cache
from pathlib import Path
from typing import Any


BASE_DIR = Path(__file__).resolve().parents[2]
SEED_FILE = BASE_DIR / "data" / "seeds" / "demo_data.json"
KNOWLEDGE_DIR = BASE_DIR / "data" / "knowledge"


@lru_cache
def load_seed_data() -> dict[str, Any]:
    return json.loads(SEED_FILE.read_text(encoding="utf-8"))


def load_knowledge_file(industry: str) -> str:
    overview = KNOWLEDGE_DIR / industry / "overview.md"
    if overview.exists():
        return overview.read_text(encoding="utf-8")
    return ""
