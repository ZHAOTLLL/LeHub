from __future__ import annotations

import json
import math
import re
from hashlib import sha1
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path
from typing import Iterable, Sequence


BASE_DIR = Path(__file__).resolve().parents[2]
KNOWLEDGE_DIR = BASE_DIR / "data" / "knowledge"
INDEX_FILE = KNOWLEDGE_DIR / "index" / "documents.jsonl"
RUNTIME_DIR = KNOWLEDGE_DIR / "runtime"


@dataclass
class KnowledgeDocument:
    doc_id: str
    title: str
    content: str
    industry: str
    symbol: str | None
    doc_type: str
    source: str
    timestamp: str | None
    url: str | None
    tags: list[str]


def _tokenize(text: str) -> list[str]:
    lowered = text.lower()
    tokens = re.findall(r"[\u4e00-\u9fff]{2,}|[a-z0-9_.-]{2,}", lowered)
    return tokens


def _parse_timestamp(value: str | None) -> datetime | None:
    if not value:
        return None
    normalized = value.replace("Z", "+00:00")
    try:
        parsed = datetime.fromisoformat(normalized)
        if parsed.tzinfo is None:
            return parsed.replace(tzinfo=timezone.utc)
        return parsed
    except ValueError:
        return None


class RAGService:
    def __init__(self, index_file: Path | None = None) -> None:
        self.index_file = index_file or INDEX_FILE
        self._documents: list[KnowledgeDocument] = []
        self._loaded = False

    def _ensure_loaded(self) -> None:
        if self._loaded:
            return
        self._documents = []
        if self.index_file.exists():
            for line in self.index_file.read_text(encoding="utf-8").splitlines():
                if not line.strip():
                    continue
                payload = json.loads(line)
                self._documents.append(
                    KnowledgeDocument(
                        doc_id=payload["doc_id"],
                        title=payload["title"],
                        content=payload["content"],
                        industry=payload["industry"],
                        symbol=payload.get("symbol"),
                        doc_type=payload["doc_type"],
                        source=payload["source"],
                        timestamp=payload.get("timestamp"),
                        url=payload.get("url"),
                        tags=payload.get("tags", []),
                    )
                )
        self._loaded = True

    def reload(self) -> None:
        self._loaded = False
        self._ensure_loaded()

    def filter_new_documents(self, documents: Sequence[KnowledgeDocument]) -> list[KnowledgeDocument]:
        if not documents:
            return []
        self._ensure_loaded()
        existing_ids = {doc.doc_id for doc in self._documents}
        return [doc for doc in documents if doc.doc_id not in existing_ids]

    def get_recent_documents(
        self,
        *,
        industry: str | None = None,
        symbol: str | None = None,
        doc_types: set[str] | None = None,
        limit: int = 20,
    ) -> list[KnowledgeDocument]:
        self._ensure_loaded()
        normalized_symbol = symbol.upper() if symbol else None
        filtered: list[KnowledgeDocument] = []
        for doc in self._documents:
            if doc_types and doc.doc_type not in doc_types:
                continue
            if normalized_symbol and doc.symbol != normalized_symbol:
                continue
            if industry and doc.industry != industry and not (normalized_symbol and doc.symbol == normalized_symbol):
                continue
            filtered.append(doc)
        filtered.sort(
            key=lambda doc: (
                _parse_timestamp(doc.timestamp) or datetime.fromtimestamp(0, tz=timezone.utc),
                doc.doc_id,
            ),
            reverse=True,
        )
        return filtered[:limit]

    def append_documents(self, documents: Sequence[KnowledgeDocument]) -> int:
        if not documents:
            return 0
        new_docs = self.filter_new_documents(documents)
        if not new_docs:
            return 0

        self.index_file.parent.mkdir(parents=True, exist_ok=True)
        needs_leading_newline = False
        if self.index_file.exists() and self.index_file.stat().st_size > 0:
            with self.index_file.open("rb") as reader:
                reader.seek(-1, 2)
                needs_leading_newline = reader.read(1) != b"\n"
        with self.index_file.open("a", encoding="utf-8") as handle:
            if needs_leading_newline:
                handle.write("\n")
            for doc in new_docs:
                handle.write(
                    json.dumps(
                        {
                            "doc_id": doc.doc_id,
                            "title": doc.title,
                            "content": doc.content,
                            "industry": doc.industry,
                            "symbol": doc.symbol,
                            "doc_type": doc.doc_type,
                            "source": doc.source,
                            "timestamp": doc.timestamp,
                            "url": doc.url,
                            "tags": doc.tags,
                        },
                        ensure_ascii=False,
                    )
                    + "\n"
                )
        self._documents.extend(new_docs)
        return len(new_docs)

    def stats(self) -> dict[str, int]:
        self._ensure_loaded()
        industries: dict[str, int] = {}
        doc_types: dict[str, int] = {}
        for doc in self._documents:
            industries[doc.industry] = industries.get(doc.industry, 0) + 1
            doc_types[doc.doc_type] = doc_types.get(doc.doc_type, 0) + 1
        return {
            "total_documents": len(self._documents),
            "industry_count": len(industries),
            "doc_type_count": len(doc_types),
        }

    def retrieve(
        self,
        *,
        query: str,
        industry: str | None = None,
        symbol: str | None = None,
        top_k: int = 8,
    ) -> list[KnowledgeDocument]:
        self._ensure_loaded()
        query_tokens = _tokenize(query)
        scored: list[tuple[float, KnowledgeDocument]] = []
        normalized_symbol = symbol.upper() if symbol else None

        for doc in self._documents:
            if industry and doc.industry != industry and not (doc.symbol and normalized_symbol and doc.symbol == normalized_symbol):
                continue
            if normalized_symbol and doc.symbol and doc.symbol != normalized_symbol and doc.industry != industry:
                continue

            score = self._score_document(doc=doc, query=query, query_tokens=query_tokens, industry=industry, symbol=normalized_symbol)
            if score <= 0:
                continue
            scored.append((score, doc))

        scored.sort(key=lambda item: item[0], reverse=True)
        return [doc for _, doc in scored[:top_k]]

    def _score_document(
        self,
        *,
        doc: KnowledgeDocument,
        query: str,
        query_tokens: list[str],
        industry: str | None,
        symbol: str | None,
    ) -> float:
        haystack = f"{doc.title}\n{doc.content}\n{' '.join(doc.tags)}".lower()
        score = 0.0

        if symbol and doc.symbol == symbol:
            score += 8.0
        if industry and doc.industry == industry:
            score += 3.0
        if doc.doc_type == "news":
            score += 1.5
        elif doc.doc_type == "research":
            score += 1.2
        elif doc.doc_type == "profile":
            score += 1.0
        elif doc.doc_type == "industry":
            score += 0.8

        exact_query = query.strip().lower()
        if exact_query and exact_query in haystack:
            score += 6.0

        for token in query_tokens:
            if token in haystack:
                occurrences = haystack.count(token)
                score += min(occurrences, 5) * 1.4

        doc_time = _parse_timestamp(doc.timestamp)
        if doc_time:
            age_days = max((datetime.now(timezone.utc) - doc_time).days, 0)
            score += max(0.0, 4.0 - math.log(age_days + 1, 2))

        return score

    def to_snippets(self, docs: Iterable[KnowledgeDocument], *, max_chars: int = 180) -> list[str]:
        snippets: list[str] = []
        for doc in docs:
            text = doc.content.replace("\n", " ").strip()
            snippet = text[:max_chars].strip()
            suffix = "..." if len(text) > max_chars else ""
            snippets.append(f"[{doc.doc_type}] {doc.title}: {snippet}{suffix}")
        return snippets


def make_doc_id(*parts: str) -> str:
    digest = sha1("::".join(parts).encode("utf-8")).hexdigest()[:16]
    return digest
