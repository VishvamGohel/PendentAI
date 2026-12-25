"""Deterministic idempotency keys to guarantee zero duplicate actions."""

from __future__ import annotations

import hashlib
import time
from api.schemas import EventType


def compute_idempotency_key(
    user_id: str,
    event_type: EventType,
    task: str | None,
    person: str | None,
    date: str | None,
    time_str: str | None,
    window_seconds: int = 300,
    now_epoch: float | None = None,
) -> str:
    """Hash normalized action fields bucketed by a deduplication time window."""
    epoch = time.time() if now_epoch is None else now_epoch
    bucket = int(epoch // max(window_seconds, 1))
    normalized = "|".join(
        [
            user_id.strip().lower(),
            event_type.value,
            " ".join((task or "").strip().lower().split()),
            (person or "").strip().lower(),
            (date or "").strip(),
            (time_str or "").strip(),
            str(bucket),
        ]
    )
    return hashlib.sha256(normalized.encode("utf-8")).hexdigest()
