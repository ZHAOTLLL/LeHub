from __future__ import annotations

from datetime import datetime, timezone
from typing import Any

from app.schemas import ExecutionTraceStep


def trace_now() -> datetime:
    return datetime.now(timezone.utc)


def make_trace_step(
    *,
    step_id: str,
    label: str,
    layer: str,
    status: str,
    started_at: datetime,
    ended_at: datetime | None = None,
    detail: dict[str, Any] | None = None,
) -> ExecutionTraceStep:
    finished_at = ended_at or trace_now()
    duration_ms = max(int((finished_at - started_at).total_seconds() * 1000), 0)
    return ExecutionTraceStep(
        step_id=step_id,
        label=label,
        layer=layer,
        status=status,  # type: ignore[arg-type]
        started_at=started_at,
        ended_at=finished_at,
        duration_ms=duration_ms,
        detail=detail or {},
    )


def instant_trace_step(
    *,
    step_id: str,
    label: str,
    layer: str,
    status: str,
    detail: dict[str, Any] | None = None,
) -> ExecutionTraceStep:
    started_at = trace_now()
    return make_trace_step(
        step_id=step_id,
        label=label,
        layer=layer,
        status=status,
        started_at=started_at,
        ended_at=started_at,
        detail=detail,
    )
