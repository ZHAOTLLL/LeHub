from __future__ import annotations

from datetime import datetime, timezone

from sqlmodel import Field, SQLModel


def utc_now() -> datetime:
    return datetime.now(timezone.utc)


class Holding(SQLModel, table=True):
    id: int | None = Field(default=None, primary_key=True)
    symbol: str = Field(index=True)
    name: str
    cost_price: float
    quantity: int
    weight_pct: float
    note: str | None = None
    created_at: datetime = Field(default_factory=utc_now)


class WatchlistItem(SQLModel, table=True):
    id: int | None = Field(default=None, primary_key=True)
    symbol: str = Field(index=True, unique=True)
    created_at: datetime = Field(default_factory=utc_now)


class ResearchSession(SQLModel, table=True):
    id: int | None = Field(default=None, primary_key=True)
    query: str
    task_mode: str
    summary: str
    symbol: str | None = None
    generated_at: datetime = Field(default_factory=utc_now)
