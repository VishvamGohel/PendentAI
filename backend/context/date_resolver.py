"""Deterministic date, time, and timezone resolver for spoken expressions."""

from __future__ import annotations

import re
from datetime import datetime, timedelta
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

_WEEKDAYS = {
    "monday": 0,
    "tuesday": 1,
    "wednesday": 2,
    "thursday": 3,
    "friday": 4,
    "saturday": 5,
    "sunday": 6,
}

_TIME_COLON_RE = re.compile(
    r"\b(?:at\s+)?(\d{1,2}):(\d{2})\s*(am|pm|a\.m\.|p\.m\.)?\b", re.IGNORECASE
)
_TIME_SIMPLE_RE = re.compile(
    r"\b(?:at\s+)(\d{1,2})\s*(am|pm|a\.m\.|p\.m\.)\b", re.IGNORECASE
)
_TIME_BARE_AMPM_RE = re.compile(
    r"\b(\d{1,2})\s*(am|pm|a\.m\.|p\.m\.)\b", re.IGNORECASE
)
_IN_DELTA_RE = re.compile(
    r"\bin\s+(\d+)\s*(minute|minutes|min|mins|hour|hours|hr|hrs|day|days)\b",
    re.IGNORECASE,
)
_ISO_DATE_RE = re.compile(r"\b(\d{4}-\d{2}-\d{2})\b")


def parse_client_now(client_timestamp: str | None, timezone_name: str) -> datetime:
    """Parse client ISO timestamp or fall back to current time in client timezone."""
    try:
        tz = ZoneInfo(timezone_name)
    except ZoneInfoNotFoundError:
        tz = ZoneInfo("UTC")

    if client_timestamp:
        try:
            dt = datetime.fromisoformat(client_timestamp.replace("Z", "+00:00"))
            if dt.tzinfo is None:
                return dt.replace(tzinfo=tz)
            return dt.astimezone(tz)
        except ValueError:
            pass
    return datetime.now(tz)


def resolve_date_time(text: str, now: datetime) -> tuple[str | None, str | None]:
    """Extract normalized (YYYY-MM-DD, HH:MM) from common spoken phrases.

    Returns (None, None) when neither date nor time is specified.
    """
    lower = text.lower()
    resolved_date: str | None = None
    resolved_time: str | None = None

    # Relative delta: "in 20 minutes", "in 2 hours", "in 3 days"
    delta_match = _IN_DELTA_RE.search(lower)
    if delta_match:
        qty = int(delta_match.group(1))
        unit = delta_match.group(2)
        if unit.startswith("min"):
            target = now + timedelta(minutes=qty)
            return target.strftime("%Y-%m-%d"), target.strftime("%H:%M")
        if unit.startswith("h"):
            target = now + timedelta(hours=qty)
            return target.strftime("%Y-%m-%d"), target.strftime("%H:%M")
        if unit.startswith("d"):
            target = now + timedelta(days=qty)
            resolved_date = target.strftime("%Y-%m-%d")

    # Explicit ISO date
    if resolved_date is None:
        iso_match = _ISO_DATE_RE.search(lower)
        if iso_match:
            resolved_date = iso_match.group(1)

    # Keywords: day after tomorrow / tomorrow / today / tonight
    if resolved_date is None:
        if "day after tomorrow" in lower:
            resolved_date = (now + timedelta(days=2)).strftime("%Y-%m-%d")
        elif "tomorrow" in lower:
            resolved_date = (now + timedelta(days=1)).strftime("%Y-%m-%d")
        elif "tonight" in lower:
            resolved_date = now.strftime("%Y-%m-%d")
        elif "today" in lower or "this evening" in lower or "this morning" in lower:
            resolved_date = now.strftime("%Y-%m-%d")

    # Weekday phrases: "next Monday", "on Friday", "this Thursday"
    if resolved_date is None:
        for name, target_wd in _WEEKDAYS.items():
            pattern = rf"\b(next|this|on)?\s*{name}\b"
            match = re.search(pattern, lower)
            if match:
                qualifier = (match.group(1) or "").strip()
                days_ahead = (target_wd - now.weekday()) % 7
                if qualifier == "next" or days_ahead == 0:
                    if days_ahead == 0:
                        days_ahead = 7
                target = now + timedelta(days=days_ahead)
                resolved_date = target.strftime("%Y-%m-%d")
                break

    # Explicit time extraction
    time_match = (
        _TIME_COLON_RE.search(lower)
        or _TIME_SIMPLE_RE.search(lower)
        or _TIME_BARE_AMPM_RE.search(lower)
    )
    if time_match:
        hour = int(time_match.group(1))
        if len(time_match.groups()) == 3:
            minute = int(time_match.group(2))
            ampm = (time_match.group(3) or "").replace(".", "").lower()
        else:
            minute = 0
            ampm = (time_match.group(2) or "").replace(".", "").lower()

        if ampm == "pm" and hour < 12:
            hour += 12
        elif ampm == "am" and hour == 12:
            hour = 0

        if 0 <= hour <= 23 and 0 <= minute <= 59:
            resolved_time = f"{hour:02d}:{minute:02d}"
    elif "tonight" in lower:
        resolved_time = "20:00"
    elif "this evening" in lower or "evening" in lower:
        resolved_time = "18:00"
    elif "noon" in lower or "midday" in lower:
        resolved_time = "12:00"
    elif "midnight" in lower:
        resolved_time = "00:00"

    # If a time is given without a date, assume today (or tomorrow if already passed)
    if resolved_time and not resolved_date:
        hh, mm = map(int, resolved_time.split(":"))
        candidate = now.replace(hour=hh, minute=mm, second=0, microsecond=0)
        if candidate < now:
            candidate += timedelta(days=1)
        resolved_date = candidate.strftime("%Y-%m-%d")

    return resolved_date, resolved_time
