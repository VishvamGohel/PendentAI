"""SQLite persistence layer for backend dev items, action requests, and immutable audit logs.

Note: On Android (Phase 3), SQLCipher on-device is the encrypted primary source of truth.
"""

from __future__ import annotations

import json
import sqlite3
import uuid
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

from api.schemas import ActionRequest, ActionStatus, AuditEvent


def _utc_now_iso() -> str:
    return datetime.now(timezone.utc).isoformat()


class ExecutionStore:
    def __init__(self, db_path: str = "pendentai_dev.db") -> None:
        self.db_path = db_path
        if db_path != ":memory:":
            Path(db_path).parent.mkdir(parents=True, exist_ok=True)
        self._conn = sqlite3.connect(db_path, check_same_thread=False)
        self._conn.row_factory = sqlite3.Row
        self._init_schema()

    def _init_schema(self) -> None:
        with self._conn:
            self._conn.executescript(
                """
                CREATE TABLE IF NOT EXISTS action_requests (
                    request_id TEXT PRIMARY KEY,
                    idempotency_key TEXT NOT NULL,
                    event_type TEXT NOT NULL,
                    source_mode TEXT NOT NULL,
                    intent_category TEXT NOT NULL,
                    status TEXT NOT NULL,
                    payload_json TEXT NOT NULL,
                    created_at TEXT NOT NULL,
                    updated_at TEXT NOT NULL
                );
                CREATE INDEX IF NOT EXISTS idx_action_idem
                    ON action_requests(idempotency_key);

                CREATE TABLE IF NOT EXISTS audit_logs (
                    id TEXT PRIMARY KEY,
                    request_id TEXT NOT NULL,
                    actor TEXT NOT NULL,
                    tool_name TEXT NOT NULL,
                    action TEXT NOT NULL,
                    outcome TEXT NOT NULL,
                    detail TEXT,
                    created_at TEXT NOT NULL
                );

                CREATE TABLE IF NOT EXISTS reminders (
                    id TEXT PRIMARY KEY,
                    title TEXT NOT NULL,
                    due_date TEXT,
                    due_time TEXT,
                    person TEXT,
                    notes TEXT,
                    status TEXT NOT NULL DEFAULT 'open',
                    source_request_id TEXT,
                    created_at TEXT NOT NULL
                );

                CREATE TABLE IF NOT EXISTS notes (
                    id TEXT PRIMARY KEY,
                    title TEXT NOT NULL,
                    body TEXT NOT NULL,
                    source_request_id TEXT,
                    created_at TEXT NOT NULL
                );

                CREATE TABLE IF NOT EXISTS tasks (
                    id TEXT PRIMARY KEY,
                    title TEXT NOT NULL,
                    due_date TEXT,
                    priority TEXT NOT NULL DEFAULT 'normal',
                    person TEXT,
                    status TEXT NOT NULL DEFAULT 'open',
                    source_request_id TEXT,
                    created_at TEXT NOT NULL
                );

                CREATE TABLE IF NOT EXISTS calendar_events (
                    id TEXT PRIMARY KEY,
                    title TEXT NOT NULL,
                    event_date TEXT,
                    event_time TEXT,
                    duration_minutes INTEGER,
                    person TEXT,
                    notes TEXT,
                    status TEXT NOT NULL DEFAULT 'scheduled',
                    source_request_id TEXT,
                    created_at TEXT NOT NULL
                );

                CREATE TABLE IF NOT EXISTS speaker_profiles (
                    user_id TEXT PRIMARY KEY,
                    embedding_json TEXT NOT NULL,
                    threshold REAL NOT NULL,
                    samples_count INTEGER NOT NULL,
                    updated_at TEXT NOT NULL
                );
                """
            )

    def close(self) -> None:
        self._conn.close()

    def has_recent_action(self, idempotency_key: str) -> bool:
        row = self._conn.execute(
            """
            SELECT 1 FROM action_requests
            WHERE idempotency_key = ?
              AND status IN ('pending', 'executed')
            LIMIT 1
            """,
            (idempotency_key,),
        ).fetchone()
        return row is not None

    def save_action_request(self, action: ActionRequest) -> None:
        now = _utc_now_iso()
        with self._conn:
            self._conn.execute(
                """
                INSERT INTO action_requests (
                    request_id, idempotency_key, event_type, source_mode,
                    intent_category, status, payload_json, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(request_id) DO UPDATE SET
                    status = excluded.status,
                    payload_json = excluded.payload_json,
                    updated_at = excluded.updated_at
                """,
                (
                    action.request_id,
                    action.idempotency_key,
                    action.event_type.value,
                    action.source_mode.value,
                    action.intent_category.value,
                    action.status.value,
                    action.model_dump_json(),
                    action.created_at,
                    now,
                ),
            )

    def get_action_request(self, request_id: str) -> ActionRequest | None:
        row = self._conn.execute(
            "SELECT payload_json FROM action_requests WHERE request_id = ?",
            (request_id,),
        ).fetchone()
        if not row:
            return None
        return ActionRequest.model_validate_json(row["payload_json"])

    def update_action_status(self, action: ActionRequest, status: ActionStatus) -> None:
        action.status = status
        self.save_action_request(action)

    def list_actions(
        self, status: str | None = None, limit: int = 50
    ) -> list[ActionRequest]:
        if status:
            rows = self._conn.execute(
                """
                SELECT payload_json FROM action_requests
                WHERE status = ?
                ORDER BY created_at DESC LIMIT ?
                """,
                (status, limit),
            ).fetchall()
        else:
            rows = self._conn.execute(
                """
                SELECT payload_json FROM action_requests
                ORDER BY created_at DESC LIMIT ?
                """,
                (limit,),
            ).fetchall()
        return [ActionRequest.model_validate_json(r["payload_json"]) for r in rows]

    def log_audit(
        self,
        *,
        request_id: str,
        actor: str,
        tool_name: str,
        action: str,
        outcome: str,
        detail: str | None = None,
    ) -> AuditEvent:
        event = AuditEvent(
            id=f"aud_{uuid.uuid4().hex[:16]}",
            request_id=request_id,
            actor=actor,
            tool_name=tool_name,
            action=action,
            outcome=outcome,
            detail=detail,
            created_at=_utc_now_iso(),
        )
        with self._conn:
            self._conn.execute(
                """
                INSERT INTO audit_logs (
                    id, request_id, actor, tool_name, action, outcome, detail, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    event.id,
                    event.request_id,
                    event.actor,
                    event.tool_name,
                    event.action,
                    event.outcome,
                    event.detail,
                    event.created_at,
                ),
            )
        return event

    def list_audit(self, limit: int = 100) -> list[AuditEvent]:
        rows = self._conn.execute(
            "SELECT * FROM audit_logs ORDER BY created_at DESC LIMIT ?", (limit,)
        ).fetchall()
        return [AuditEvent(**dict(r)) for r in rows]

    def list_items(self, table: str, limit: int = 100) -> list[dict[str, Any]]:
        allowed_tables = {
            "reminders": "reminders",
            "notes": "notes",
            "tasks": "tasks",
            "calendar": "calendar_events",
        }
        sql_table = allowed_tables.get(table)
        if not sql_table:
            raise ValueError(f"Unsupported item type: {table}")
        rows = self._conn.execute(
            f"SELECT * FROM {sql_table} ORDER BY created_at DESC LIMIT ?", (limit,)
        ).fetchall()
        return [dict(r) for r in rows]

    # --- Speaker voiceprint storage (numeric vector only — zero raw audio) ---
    def save_speaker_profile(
        self,
        *,
        user_id: str,
        embedding: list[float],
        threshold: float,
        samples_count: int,
        updated_at: str,
    ) -> None:
        with self._conn:
            self._conn.execute(
                """
                INSERT INTO speaker_profiles (user_id, embedding_json, threshold, samples_count, updated_at)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT(user_id) DO UPDATE SET
                    embedding_json = excluded.embedding_json,
                    threshold = excluded.threshold,
                    samples_count = excluded.samples_count,
                    updated_at = excluded.updated_at
                """,
                (user_id, json.dumps(embedding), threshold, samples_count, updated_at),
            )

    def get_speaker_profile(self, user_id: str = "owner") -> dict[str, Any] | None:
        row = self._conn.execute(
            "SELECT * FROM speaker_profiles WHERE user_id = ?", (user_id,)
        ).fetchone()
        if not row:
            return None
        return {
            "user_id": row["user_id"],
            "embedding": json.loads(row["embedding_json"]),
            "threshold": float(row["threshold"]),
            "samples_count": int(row["samples_count"]),
            "updated_at": row["updated_at"],
        }

    def delete_speaker_profile(self, user_id: str = "owner") -> None:
        with self._conn:
            self._conn.execute(
                "DELETE FROM speaker_profiles WHERE user_id = ?", (user_id,)
            )

    # --- Step 4 v3: Deep structured, status-aware, time-scoped personal memory search ---
    def search_memory(
        self,
        query: str,
        limit: int = 10,
        *,
        search_filter: dict[str, Any] | None = None,
    ) -> list[dict[str, Any]]:
        import re as _re
        from context.search_parser import edit_distance_le1, light_stem, parse_search_query

        now_utc = datetime.now(timezone.utc)
        today_iso = now_utc.strftime("%Y-%m-%d")
        flt = search_filter or parse_search_query(query, now_utc)
        target_types = set(flt.get("target_types") or [])
        status_filter = (flt.get("status_filter") or "open").lower()
        priority_filter = (flt.get("priority_filter") or "any").lower()
        time_scope = (flt.get("time_scope") or "all").lower()
        target_date = flt.get("date")
        date_start = flt.get("date_start")
        date_end = flt.get("date_end")
        person_raw = flt.get("person") or ""
        target_person = person_raw.lower()
        keywords: list[str] = [light_stem(k) for k in (flt.get("keywords") or [])]
        exclude_kw: list[str] = [light_stem(k) for k in (flt.get("exclude_keywords") or [])]
        sort_by = (flt.get("sort_by") or "relevance").lower()
        prefer_latest = bool(flt.get("prefer_latest"))
        effective_limit = min(limit, int(flt.get("limit") or limit))

        # Never dump all 4 tables blindly when no real constraint exists
        if not (
            target_types
            or target_date
            or date_start
            or date_end
            or time_scope in {"today", "tomorrow", "yesterday", "this_week", "upcoming", "overdue"}
            or target_person
            or keywords
            or priority_filter != "any"
            or prefer_latest
        ):
            return []

        sources = [
            ("reminder", "reminders", "title", ("notes",), "due_date", "due_time", "person", "status", None),
            ("task", "tasks", "title", ("priority",), "due_date", None, "person", "status", "priority"),
            ("note", "notes", "title", ("body",), None, None, None, None, None),
            ("calendar", "calendar_events", "title", ("notes",), "event_date", "event_time", "person", "status", None),
        ]

        prio_rank = {"high": 3, "normal": 2, "low": 1}
        results: list[tuple[int, str, str, int, dict[str, Any]]] = []
        for kind, tbl, title_col, body_cols, date_col, time_col, person_col, status_col, prio_col in sources:
            if target_types and kind not in target_types:
                continue
            rows = self._conn.execute(
                f"SELECT * FROM {tbl} ORDER BY created_at DESC LIMIT 150"
            ).fetchall()
            for r in rows:
                d = dict(r)
                item_status = str(d.get(status_col) or "open").lower() if status_col else "open"
                # Default strict status filtering ("open" excludes done/completed!)
                if status_filter == "open" and item_status in {"done", "completed", "cancelled"}:
                    continue
                if status_filter == "done" and item_status not in {"done", "completed"}:
                    continue

                item_prio = str(d.get(prio_col) or "normal").lower() if prio_col else "normal"
                if priority_filter != "any" and item_prio != priority_filter:
                    continue

                title_text = str(d.get(title_col) or "")
                body_text = " ".join(str(d.get(c) or "") for c in body_cols)
                person_text = str(d.get(person_col) or "") if person_col else ""
                item_date = str(d.get(date_col) or "") if date_col else ""
                created_date = str(d.get("created_at") or "")[:10]
                effective_date = item_date or created_date

                # Exclude keywords check
                if exclude_kw:
                    all_stems = [
                        light_stem(t)
                        for t in _re.findall(r"[a-z0-9]+", f"{title_text} {body_text}".lower())
                    ]
                    if any(ex in all_stems for ex in exclude_kw):
                        continue

                score = 0

                # Time scope / date filtering
                if time_scope == "overdue":
                    if not item_date or item_date >= today_iso:
                        continue
                    score += 5
                elif time_scope == "upcoming":
                    low = date_start or today_iso
                    if item_date and item_date < low:
                        continue
                    if date_end and item_date and item_date > date_end:
                        continue
                    score += 4
                elif date_start and date_end and date_start != date_end:
                    if not effective_date or effective_date < date_start or effective_date > date_end:
                        continue
                    score += 5
                elif target_date:
                    date_match = (item_date == target_date) or (created_date == target_date and not item_date)
                    if not date_match:
                        continue
                    score += 5

                # Person filter (fuzzy typo tolerant: "Darm" matches "Dharm")
                if target_person:
                    p_tokens = _re.findall(r"[a-z0-9]+", f"{person_text} {title_text} {body_text}".lower())
                    if any(edit_distance_le1(target_person, pt) for pt in p_tokens):
                        score += 6 if target_person in person_text.lower() else 4
                    else:
                        continue

                # Keyword matching with stemming + 1-edit typo tolerance
                if keywords:
                    title_stems = [light_stem(t) for t in _re.findall(r"[a-z0-9]+", title_text.lower())]
                    body_stems = [light_stem(t) for t in _re.findall(r"[a-z0-9]+", body_text.lower())]
                    matched = 0
                    for kw in keywords:
                        if any(kw == ts or edit_distance_le1(kw, ts) for ts in title_stems):
                            score += 4
                            matched += 1
                        elif any(kw == bs or edit_distance_le1(kw, bs) for bs in body_stems):
                            score += 2
                            matched += 1
                    if matched == 0:
                        continue
                else:
                    score += 2

                results.append(
                    (
                        score,
                        effective_date or "9999-99-99",
                        str(d.get("created_at") or ""),
                        prio_rank.get(item_prio, 2),
                        {
                            "kind": kind,
                            "id": d.get("id"),
                            "title": d.get(title_col),
                            "snippet": body_text.strip(),
                            "date": item_date or created_date or None,
                            "time": d.get(time_col) if time_col else None,
                            "person": person_text or None,
                            "score": score,
                        },
                    )
                )

        if prefer_latest or sort_by == "created_desc":
            results.sort(key=lambda t: (t[2], t[0]), reverse=True)
        elif sort_by == "date_asc":
            results.sort(key=lambda t: (t[1], -t[0]))
        elif sort_by == "date_desc":
            results.sort(key=lambda t: (t[1], t[0]), reverse=True)
        elif sort_by == "priority_desc":
            results.sort(key=lambda t: (t[3], t[0], t[2]), reverse=True)
        else:
            results.sort(key=lambda t: (t[0], t[2]), reverse=True)

        return [item for _, _, _, _, item in results[:effective_limit]]

    # --- Tool write helpers ---
    def create_reminder(self, action: ActionRequest) -> str:
        item_id = f"rem_{uuid.uuid4().hex[:12]}"
        with self._conn:
            self._conn.execute(
                """
                INSERT INTO reminders (
                    id, title, due_date, due_time, person, notes, status, source_request_id, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, 'open', ?, ?)
                """,
                (
                    item_id,
                    action.task or "Untitled reminder",
                    action.date,
                    action.time,
                    action.person,
                    action.notes,
                    action.request_id,
                    _utc_now_iso(),
                ),
            )
        return item_id

    def complete_reminder(self, title_hint: str) -> str | None:
        row = self._conn.execute(
            "SELECT id FROM reminders WHERE LOWER(title) LIKE ? AND status = 'open' ORDER BY created_at DESC LIMIT 1",
            (f"%{title_hint.lower()}%",),
        ).fetchone()
        if not row:
            return None
        with self._conn:
            self._conn.execute(
                "UPDATE reminders SET status = 'done' WHERE id = ?", (row["id"],)
            )
        return row["id"]

    def delete_reminder(self, title_hint: str) -> str | None:
        row = self._conn.execute(
            "SELECT id FROM reminders WHERE LOWER(title) LIKE ? ORDER BY created_at DESC LIMIT 1",
            (f"%{title_hint.lower()}%",),
        ).fetchone()
        if not row:
            return None
        with self._conn:
            self._conn.execute("DELETE FROM reminders WHERE id = ?", (row["id"],))
        return row["id"]

    def create_note(self, action: ActionRequest) -> str:
        item_id = f"not_{uuid.uuid4().hex[:12]}"
        title = action.task or "Voice note"
        body = action.notes or title
        with self._conn:
            self._conn.execute(
                """
                INSERT INTO notes (id, title, body, source_request_id, created_at)
                VALUES (?, ?, ?, ?, ?)
                """,
                (item_id, title, body, action.request_id, _utc_now_iso()),
            )
        return item_id

    def append_note(self, action: ActionRequest) -> str:
        row = self._conn.execute(
            "SELECT id, body FROM notes ORDER BY created_at DESC LIMIT 1"
        ).fetchone()
        if not row:
            return self.create_note(action)
        addition = action.notes or action.task or ""
        new_body = f"{row['body']}\n{addition}".strip()
        with self._conn:
            self._conn.execute(
                "UPDATE notes SET body = ? WHERE id = ?", (new_body, row["id"])
            )
        return row["id"]

    def delete_note(self, title_hint: str) -> str | None:
        row = self._conn.execute(
            "SELECT id FROM notes WHERE LOWER(title) LIKE ? OR LOWER(body) LIKE ? ORDER BY created_at DESC LIMIT 1",
            (f"%{title_hint.lower()}%", f"%{title_hint.lower()}%"),
        ).fetchone()
        if not row:
            return None
        with self._conn:
            self._conn.execute("DELETE FROM notes WHERE id = ?", (row["id"],))
        return row["id"]

    def create_task(self, action: ActionRequest) -> str:
        item_id = f"tsk_{uuid.uuid4().hex[:12]}"
        with self._conn:
            self._conn.execute(
                """
                INSERT INTO tasks (
                    id, title, due_date, priority, person, status, source_request_id, created_at
                ) VALUES (?, ?, ?, ?, ?, 'open', ?, ?)
                """,
                (
                    item_id,
                    action.task or "Untitled task",
                    action.date,
                    action.priority.value,
                    action.person,
                    action.request_id,
                    _utc_now_iso(),
                ),
            )
        return item_id

    def complete_task(self, title_hint: str) -> str | None:
        row = self._conn.execute(
            "SELECT id FROM tasks WHERE LOWER(title) LIKE ? AND status = 'open' ORDER BY created_at DESC LIMIT 1",
            (f"%{title_hint.lower()}%",),
        ).fetchone()
        if not row:
            return None
        with self._conn:
            self._conn.execute(
                "UPDATE tasks SET status = 'done' WHERE id = ?", (row["id"],)
            )
        return row["id"]

    def delete_task(self, title_hint: str) -> str | None:
        row = self._conn.execute(
            "SELECT id FROM tasks WHERE LOWER(title) LIKE ? ORDER BY created_at DESC LIMIT 1",
            (f"%{title_hint.lower()}%",),
        ).fetchone()
        if not row:
            return None
        with self._conn:
            self._conn.execute("DELETE FROM tasks WHERE id = ?", (row["id"],))
        return row["id"]

    def create_calendar_event(self, action: ActionRequest) -> str:
        item_id = f"cal_{uuid.uuid4().hex[:12]}"
        with self._conn:
            self._conn.execute(
                """
                INSERT INTO calendar_events (
                    id, title, event_date, event_time, duration_minutes,
                    person, notes, status, source_request_id, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, 'scheduled', ?, ?)
                """,
                (
                    item_id,
                    action.task or "Untitled event",
                    action.date,
                    action.time,
                    action.duration_minutes or 30,
                    action.person,
                    action.notes,
                    action.request_id,
                    _utc_now_iso(),
                ),
            )
        return item_id

    def delete_calendar_event(self, title_hint: str) -> str | None:
        row = self._conn.execute(
            "SELECT id FROM calendar_events WHERE LOWER(title) LIKE ? ORDER BY created_at DESC LIMIT 1",
            (f"%{title_hint.lower()}%",),
        ).fetchone()
        if not row:
            return None
        with self._conn:
            self._conn.execute(
                "DELETE FROM calendar_events WHERE id = ?", (row["id"],)
            )
        return row["id"]
