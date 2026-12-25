"""Deep structured read-only search query parser (offline fallback for Groq SearchFilter).

Matches the exact JSON contract emitted by Groq:
- Strips polite openers ("Can you remind me what tasks...") so they never hijack target_types.
- Removes overly broad triggers ("remind", "call") from type detection.
- Parses status_filter ("open" default, "done", "all"), priority_filter, time_scope,
  date/date_start/date_end, time_of_day, person, keywords, exclude_keywords, sort_by,
  query_type, and an honest type-specific empty_reply_hint.
"""

from __future__ import annotations

import re
from datetime import datetime, timedelta
from typing import Optional

from context.date_resolver import resolve_date_time

# Strip conversational openers before detecting item type
_POLITE_PREFIX_RE = re.compile(
    r"^\s*(?:please\s+)?(?:can|could|would|will)\s+you\s+(?:please\s+)?(?:remind\s+me|tell\s+me|show\s+me|check|let\s+me\s+know|find)\s+(?:of\s+|about\s+)?",
    re.IGNORECASE,
)

# Explicit nouns only (no bare "remind" or "call"!)
_TYPE_KEYWORDS: dict[str, tuple[str, ...]] = {
    "reminder": ("reminder", "reminders"),
    "task": ("task", "tasks", "todo", "to-do", "to-dos", "todos"),
    "note": ("note", "notes", "noted", "idea", "ideas", "jotted", "wrote"),
    "calendar": ("meeting", "meetings", "event", "events", "calendar", "appointment", "appointments", "schedule", "scheduled"),
}

_STOP_WORDS = {
    "what", "were", "was", "which", "where", "when", "who", "how", "many",
    "the", "did", "do", "does", "is", "are", "am", "i", "my", "me", "mine",
    "have", "has", "had", "any", "some", "all", "about", "for", "on", "in",
    "at", "of", "to", "from", "with", "a", "an", "and", "or", "show", "find",
    "tell", "give", "list", "get", "read", "check", "recall", "remember",
    "saved", "created", "added", "discussed", "said", "mentioned", "can",
    "could", "would", "you", "remind", "please", "know", "let", "actually",
    "still", "right", "now", "currently", "left", "remaining", "pending",
    "upcoming", "overdue", "open", "completed", "complete", "done", "finished",
    "checked", "marked", "off", "urgent", "important", "high", "low", "priority",
    "yesterday", "today", "tomorrow", "tonight", "morning", "afternoon",
    "evening", "night", "next", "this", "last", "latest", "newest", "recent",
    "most", "day", "after", "week", "monday", "tuesday", "wednesday",
    "thursday", "friday", "saturday", "sunday", "one", "there", "that",
    "reminder", "reminders", "task", "tasks", "todo", "todos", "to-do",
    "note", "notes", "noted", "jotted", "wrote", "meeting", "meetings",
    "event", "events", "calendar", "appointment", "appointments", "schedule",
    "scheduled", "item", "items",
}

_PERSON_RE = re.compile(r"\b(?:with|for|about|to|call)\s+([A-Z][a-z]{2,})\b")
_SINGULAR_RE = re.compile(
    r"\b(what\s+is\s+the|what\s+was\s+the|which\s+one|the\s+one|my\s+last|my\s+latest)\b",
    re.IGNORECASE,
)
_BRIEFING_RE = re.compile(
    r"\b(catch\s+me\s+up|brief\s+me|daily\s+brief|my\s+day|what'?s\s+on\s+my\s+(?:day|agenda|schedule)|plan\s+for\s+today|summarize\s+(?:my\s+)?today|agenda\s+for\s+today|summary\s+of\s+today)\b",
    re.IGNORECASE,
)
_EXCLUDE_RE = re.compile(r"\b(?:except|excluding|without|not\s+about)\s+([a-z0-9]+)", re.IGNORECASE)


def light_stem(word: str) -> str:
    w = word.lower().strip()
    if len(w) <= 3:
        return w
    if w.endswith("ies") and len(w) > 4:
        return w[:-3] + "y"
    if w.endswith("ing") and len(w) > 5:
        return w[:-3]
    if w.endswith("ed") and len(w) > 4:
        return w[:-2]
    if w.endswith("es") and len(w) > 4 and w[-3] in "sxzho":
        return w[:-2]
    if w.endswith("s") and not w.endswith("ss") and len(w) > 3:
        return w[:-1]
    return w


def edit_distance_le1(a: str, b: str) -> bool:
    if a == b:
        return True
    la, lb = len(a), len(b)
    if abs(la - lb) > 1 or min(la, lb) < 4:
        return False
    if la == lb:
        return sum(1 for x, y in zip(a, b) if x != y) <= 1
    if la > lb:
        a, b = b, a
        la, lb = lb, la
    i = j = diffs = 0
    while i < la and j < lb:
        if a[i] == b[j]:
            i += 1
            j += 1
        else:
            diffs += 1
            if diffs > 1:
                return False
            j += 1
    return True


def is_briefing_query(query: str) -> bool:
    return bool(_BRIEFING_RE.search(query.strip()))


def build_empty_reply(target_types: list[str], status_filter: str, time_scope: str) -> str:
    label_map = {
        "reminder": "reminders",
        "task": "tasks",
        "note": "notes",
        "calendar": "events",
    }
    if len(target_types) == 1:
        noun = label_map.get(target_types[0], "items")
    else:
        noun = "items"

    status_adj = ""
    if status_filter == "done":
        status_adj = "completed "
    elif status_filter == "open" and noun in {"tasks", "reminders"}:
        status_adj = "open "

    scope_suffix = {
        "today": " today",
        "tomorrow": " tomorrow",
        "yesterday": " yesterday",
        "this_week": " this week",
        "upcoming": " in the next 14 days",
        "overdue": " overdue",
    }.get(time_scope, "")

    if status_filter == "done":
        return f"No {status_adj}{noun} found{scope_suffix}."
    if time_scope == "all":
        return f"You have no {status_adj}{noun} right now."
    return f"You have no {status_adj}{noun}{scope_suffix}."


def parse_search_query(query: str, now: datetime) -> dict:
    """Offline fallback matching the rich SearchFilter schema."""
    original = query.strip()
    cleaned = _POLITE_PREFIX_RE.sub("", original).strip()
    lower = cleaned.lower()

    if is_briefing_query(original):
        is_tom = "tomorrow" in lower
        d = (now + timedelta(days=1)).strftime("%Y-%m-%d") if is_tom else now.strftime("%Y-%m-%d")
        scope = "tomorrow" if is_tom else "today"
        return {
            "raw_query": original,
            "detected_language": "en",
            "query_type": "briefing",
            "target_types": ["reminder", "calendar", "task"],
            "status_filter": "open",
            "priority_filter": "any",
            "time_scope": scope,
            "date": d,
            "date_start": d,
            "date_end": d,
            "time_of_day": "any",
            "time": None,
            "person": None,
            "keywords": [],
            "exclude_keywords": [],
            "sort_by": "date_asc",
            "prefer_latest": False,
            "is_briefing": True,
            "limit": 10,
            "empty_reply_hint": f"You have a clear schedule for {scope}.",
        }

    # 1. Target types (strict noun match on opener-stripped text)
    target_types: list[str] = []
    for kind, words in _TYPE_KEYWORDS.items():
        if any(re.search(rf"\b{re.escape(w)}\b", lower) for w in words):
            target_types.append(kind)
    if re.search(r"\bidea(?:s)?\b", lower):
        for k in ("note", "task"):
            if k not in target_types:
                target_types.append(k)

    # 2. Status filter (default STRICT "open")
    if re.search(r"\b(completed|complete|done|finished|checked\s+off|marked\s+done)\b", lower):
        status_filter = "done"
    elif re.search(r"\ball\s+(?:my\s+)?(?:reminders|tasks|todos)\b", lower):
        status_filter = "all"
    else:
        status_filter = "open"

    # 3. Priority filter
    priority_filter = "any"
    if re.search(r"\b(urgent|high\s+priority|important|asap)\b", lower):
        priority_filter = "high"
    elif re.search(r"\blow\s+priority\b", lower):
        priority_filter = "low"

    # 4. Time scope & dates
    time_scope = "all"
    resolved_date: Optional[str] = None
    date_start: Optional[str] = None
    date_end: Optional[str] = None
    resolved_time: Optional[str] = None

    if "yesterday" in lower:
        time_scope = "yesterday"
        resolved_date = (now - timedelta(days=1)).strftime("%Y-%m-%d")
        date_start = date_end = resolved_date
    elif "tomorrow" in lower:
        time_scope = "tomorrow"
        resolved_date = (now + timedelta(days=1)).strftime("%Y-%m-%d")
        date_start = date_end = resolved_date
    elif "today" in lower or "tonight" in lower:
        time_scope = "today"
        resolved_date = now.strftime("%Y-%m-%d")
        date_start = date_end = resolved_date
    elif "this week" in lower:
        time_scope = "this_week"
        date_start = now.strftime("%Y-%m-%d")
        date_end = (now + timedelta(days=6)).strftime("%Y-%m-%d")
    elif "overdue" in lower or "missed" in lower:
        time_scope = "overdue"
        date_end = (now - timedelta(days=1)).strftime("%Y-%m-%d")
    elif "upcoming" in lower or (target_types == ["calendar"] and not re.search(r"\b(past|last|previous)\b", lower)):
        time_scope = "upcoming"
        date_start = now.strftime("%Y-%m-%d")
        date_end = (now + timedelta(days=14)).strftime("%Y-%m-%d")
    else:
        d, t = resolve_date_time(cleaned, now)
        if d:
            time_scope = "specific_date"
            resolved_date = d
            date_start = date_end = d
        resolved_time = t

    # 5. Time of day
    time_of_day = "any"
    for tod in ("morning", "afternoon", "evening", "night"):
        if re.search(rf"\b{tod}\b", lower):
            time_of_day = tod
            break

    # 6. Person
    person: Optional[str] = None
    p_match = _PERSON_RE.search(cleaned)
    if p_match and p_match.group(1).lower() not in _STOP_WORDS:
        person = p_match.group(1)

    # 7. Exclude keywords
    exclude_keywords = [light_stem(m.group(1)) for m in _EXCLUDE_RE.finditer(lower)]

    # 8. Content keywords (stemmed, zero filler words)
    raw_tokens = re.findall(r"[a-z0-9]+", lower)
    keywords: list[str] = []
    seen: set[str] = set()
    for tok in raw_tokens:
        if len(tok) < 2 or tok in _STOP_WORDS:
            continue
        if person and tok == person.lower():
            continue
        stem = light_stem(tok)
        if stem not in seen and stem not in exclude_keywords:
            seen.add(stem)
            keywords.append(stem)

    # 9. Query type, sort & limit
    is_latest = bool(re.search(r"\b(last|latest|newest|most\s+recent)\b", lower))
    if re.search(r"\bhow\s+many\b|\bcount\b", lower):
        query_type = "count"
        limit = 20
    elif is_latest:
        query_type = "latest"
        limit = 1
    elif re.match(r"^(?:do|did|have|are|is)\s+", lower):
        query_type = "existence_check"
        limit = 5
    elif _SINGULAR_RE.search(original):
        query_type = "lookup"
        limit = 1
    else:
        query_type = "lookup"
        limit = 8

    sort_by = "relevance"
    if is_latest:
        sort_by = "created_desc"
    elif time_scope in {"today", "tomorrow", "upcoming", "this_week", "specific_date"}:
        sort_by = "date_asc"
    elif priority_filter == "high":
        sort_by = "priority_desc"

    return {
        "raw_query": original,
        "detected_language": "en",
        "query_type": query_type,
        "target_types": target_types,
        "status_filter": status_filter,
        "priority_filter": priority_filter,
        "time_scope": time_scope,
        "date": resolved_date,
        "date_start": date_start,
        "date_end": date_end,
        "time_of_day": time_of_day,
        "time": resolved_time,
        "person": person,
        "keywords": keywords,
        "exclude_keywords": exclude_keywords,
        "sort_by": sort_by,
        "prefer_latest": is_latest,
        "is_briefing": False,
        "limit": limit,
        "empty_reply_hint": build_empty_reply(target_types, status_filter, time_scope),
    }
