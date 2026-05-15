#!/usr/bin/env python3
"""
从百度百科 BaikeLemmaCardApi 拉取各角色词条「摘要图」URL，写入 frontend/lord_avatar_urls.json。
依赖：可访问 baike.baidu.com；部分梗名需在 ALIASES 中配置标准词条名。

用法：在项目根目录执行
  python3 scripts/fetch_baike_avatars.py
"""

from __future__ import annotations

import json
import time
import urllib.parse
import urllib.request

API = (
    "https://baike.baidu.com/api/openapi/BaikeLemmaCardApi"
    "?scope=103&format=json&appid=379020&bk_length=600&bk_key="
)

# 梗名 -> 优先尝试的百科检索词（可多轮）
ALIASES: dict[str, list[str]] = {
    "窃·格瓦拉": ["周立齐"],
    "Giao哥": ["展亚鹏", "Giao哥"],
    "郭语学者": ["郭蓓蓓", "郭老师"],
    "杀马特团长": ["罗福兴", "杀马特"],
    "鸡汤来喽": ["陆二喜", "鸡汤来喽"],
    "马牛bi": ["刀哥"],
    "影流之主": ["影流之主"],
    "新宝岛": ["新宝岛", "加减乘除舞"],
    "黑人抬棺": ["黑人抬棺"],
    "熊猫头": ["表情包"],
    "狗头": ["狗头表情包"],
    "可达鸭": ["可达鸭"],
    "假笑男孩": ["加文·托马斯", "假笑男孩"],
    "学友脸": ["张学友"],
    "姚明脸": ["姚明"],
    "尼克杨": ["尼克·杨"],
    "面筋哥搭档": ["程书林", "面筋哥"],
    "二仙桥大爷": ["谭谈交通", "二仙桥"],
    "老八": ["岛市老八", "老八"],
    "药水哥": ["刘波", "药水哥"],
    "韩美娟": ["韩佩泉", "韩美娟"],
    "丁真": ["丁真珍珠", "丁真"],
    "郭老师": ["郭蓓蓓", "郭老师"],
    "面筋哥": ["程书林", "面筋哥"],
    "高音哥": ["吴强", "高音哥"],
    "刘华强": ["孙红雷", "刘华强"],
    "小亮": ["沈阳大街"],  # 无独立词条，用梗源地摘要图
}


def fetch_lemma(pic_key: str) -> dict:
    url = API + urllib.parse.quote(pic_key)
    req = urllib.request.Request(
        url,
        headers={
            "User-Agent": "Mozilla/5.0 (compatible; MyGameKvDev/1.0)",
            "Referer": "https://baike.baidu.com/",
        },
    )
    with urllib.request.urlopen(req, timeout=20) as r:
        return json.loads(r.read().decode("utf-8", errors="replace"))


def main() -> None:
    names: list[str] = []
    with open("config/lord_name_pool.jsonl", encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if line:
                names.append(json.loads(line)["name"])

    by_name: dict[str, str] = {}
    for raw in names:
        trials = ALIASES.get(raw, []) + [raw]
        seen: set[str] = set()
        for trial in trials:
            if trial in seen:
                continue
            seen.add(trial)
            try:
                d = fetch_lemma(trial)
                time.sleep(0.4)
            except Exception as e:
                print("ERR", raw, trial, e)
                time.sleep(0.2)
                continue
            if d.get("errno"):
                continue
            img = (d.get("image") or "").strip()
            if img:
                by_name[raw] = img
                print("OK", raw, "<-", trial)
                break
        else:
            print("MISS", raw)

    out = {
        "readme": "头像 URL 来自百度百科 BaikeLemmaCardApi 的词条摘要图（bkimg.cdn.bcebos.com）。"
        "更新：python3 scripts/fetch_baike_avatars.py",
        "byName": by_name,
        "byId": {},
    }
    with open("frontend/lord_avatar_urls.json", "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, indent=2)
    print("written", len(by_name), "/", len(names), "-> frontend/lord_avatar_urls.json")


if __name__ == "__main__":
    main()
