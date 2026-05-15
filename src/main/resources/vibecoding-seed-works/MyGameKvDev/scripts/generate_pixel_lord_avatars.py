#!/usr/bin/env python3
"""
为领主名池生成一套本地像素风 SVG 头像，并写入 frontend/lord_avatar_urls.json。

用法：
  python3 scripts/generate_pixel_lord_avatars.py
"""

from __future__ import annotations

import hashlib
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
POOL = ROOT / "config" / "lord_name_pool.jsonl"
OUT_DIR = ROOT / "frontend" / "pixel_avatars"
OUT_JSON = ROOT / "frontend" / "lord_avatar_urls.json"

BG_COLORS = ["#2d1f17", "#24303c", "#2b243f", "#253424", "#362524"]
SKIN_COLORS = ["#f0c7a1", "#d9a87c", "#bd8d62", "#8f5f40"]
ARMOR_COLORS = ["#d4af37", "#8fb6d9", "#7ec28b", "#c78484", "#b79ad9"]
ACCENT_COLORS = ["#6b2f2f", "#2d5878", "#355d44", "#7f5b24", "#63407b"]


def stable_seed(text: str) -> int:
    digest = hashlib.sha256(text.encode("utf-8")).digest()
    return int.from_bytes(digest[:8], "big")


def pixel_svg(seed: int) -> str:
    bg = BG_COLORS[seed % len(BG_COLORS)]
    skin = SKIN_COLORS[(seed >> 3) % len(SKIN_COLORS)]
    armor = ARMOR_COLORS[(seed >> 5) % len(ARMOR_COLORS)]
    accent = ACCENT_COLORS[(seed >> 7) % len(ACCENT_COLORS)]
    cloak = ACCENT_COLORS[(seed >> 11) % len(ACCENT_COLORS)]
    eye = "#101010"
    highlight = "#efe2bd"

    rects: list[str] = []

    def add(x: int, y: int, color: str, w: int = 1, h: int = 1) -> None:
      rects.append(f'<rect x="{x}" y="{y}" width="{w}" height="{h}" fill="{color}"/>')

    add(0, 0, bg, 16, 16)
    add(4, 1, accent, 8, 2)
    add(3, 2, accent, 10, 1)
    add(4, 3, skin, 8, 5)
    add(5, 4, eye)
    add(10, 4, eye)
    add(4, 8, armor, 8, 4)
    add(2, 9, cloak, 2, 5)
    add(12, 9, cloak, 2, 5)
    add(5, 9, highlight, 1, 1)
    add(10, 9, highlight, 1, 1)
    add(5, 12, accent, 2, 2)
    add(9, 12, accent, 2, 2)
    add(6, 13, "#d3c7a2", 4, 1)

    return (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 16 16" shape-rendering="crispEdges">'
        + "".join(rects)
        + "</svg>"
    )


def load_names() -> list[str]:
    names: list[str] = []
    with POOL.open("r", encoding="utf-8") as fh:
        for line in fh:
            line = line.strip()
            if not line or line.startswith("#"):
                continue
            names.append(json.loads(line)["name"])
    return names


def main() -> None:
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    by_name: dict[str, str] = {}

    for idx, name in enumerate(load_names(), start=1):
        filename = f"lord_{idx:03d}.svg"
        seed = stable_seed(name)
        svg = pixel_svg(seed)
        (OUT_DIR / filename).write_text(svg, encoding="utf-8")
        by_name[name] = f"/pixel_avatars/{filename}"

    payload = {
        "readme": "本地生成的像素小人头像。更新：python3 scripts/generate_pixel_lord_avatars.py",
        "byName": by_name,
        "byId": {},
    }
    OUT_JSON.write_text(json.dumps(payload, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"generated {len(by_name)} avatars -> {OUT_DIR}")


if __name__ == "__main__":
    main()
