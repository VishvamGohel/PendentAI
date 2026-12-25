# PendentAI — Backend API Contract (v1.0)

Base URL (local dev): `http://<host-lan-ip>:8000`
Authentication: Header `X-Device-Token: <token>` required on all `/v1/*` routes (`GET /health` is unauthenticated).

> During local development, if `DEVICE_API_TOKEN` is unset in `.env`, the backend logs a clear warning and allows unauthenticated local testing **only** when `ENV=development`.

## Endpoints

### `GET /health`
Returns service readiness, active LLM provider(s), and pipeline status.

### `POST /v1/text/process`
Runs the modular agent pipeline starting after STT (used by automated tests and debug UI).

Request:
```json
{
  "text": "Next Monday, remind me to discuss the marketing budget with Dharm.",
  "source_mode": "direct_button",
  "client_timestamp": "2026-12-23T09:56:00+05:30",
  "timezone": "Asia/Kolkata",
  "speaker_confidence": null,
  "user_id": "owner"
}
```

Response (`200 OK`):
```json
{
  "request_id": "req_...",
  "transcript": "Next Monday, remind me to discuss the marketing budget with Dharm.",
  "intent_category": "explicit_command",
  "llm_provider": "gemini",
  "latency_ms": 420,
  "action": {
    "request_id": "req_...",
    "idempotency_key": "...",
    "event_type": "create_reminder",
    "source": "owner_voice",
    "source_mode": "direct_button",
    "intent_category": "explicit_command",
    "speaker_confidence": null,
    "task": "Discuss marketing budget",
    "person": "Dharm",
    "date": "2026-12-28",
    "time": null,
    "timezone": "Asia/Kolkata",
    "notes": null,
    "priority": "normal",
    "duration_minutes": null,
    "confidence": 0.96,
    "risk_level": "low",
    "requires_confirmation": true,
    "confirmation_reason": "Missing reminder time",
    "status": "pending",
    "is_duplicate": false,
    "created_at": "2026-12-23T09:56:00+05:30",
    "expires_at": "2026-12-24T09:56:00+05:30"
  },
  "message": "Created pending reminder awaiting confirmation (Missing reminder time)."
}
```

### `POST /v1/voice/process` *(Phase 2 — stubbed with `501` in Phase 1)*
Accepts multipart short audio clip (`wav`/`opus`) + `source_mode`, `client_timestamp`, `timezone`. Runs VAD -> Denoise -> (M2 Speaker Check) -> `faster-whisper` -> Orchestrator.

### `POST /v1/actions/{request_id}/decision`
Records owner approval, inline edit, or rejection for a pending action.

Request:
```json
{
  "decision": "approve",
  "edits": {
    "time": "10:00"
  }
}
```

`decision`: `"approve"` | `"edit"` | `"reject"`

### `GET /v1/actions`
Lists recent action requests (optional `?status=pending&limit=50`).

### `GET /v1/audit`
Returns paginated immutable audit logs (`?limit=100`).

### `GET /v1/items/{item_type}`
Lists backend-mirrored M1 items for local debugging (`reminders`, `notes`, `tasks`, `calendar`). In the Android client, SQLCipher on-device is the source of truth.

## Allowed `event_type` Values (Milestone 1)

| Tool | Allowed `event_type` |
| --- | --- |
| `reminders` | `create_reminder`, `complete_reminder`, `delete_reminder` |
| `notes` | `create_note`, `append_note`, `delete_note` |
| `tasks` | `create_task`, `complete_task`, `delete_task` |
| `calendar` | `create_calendar_event`, `delete_calendar_event` |
| *(none)* | `none` (used for `third_party`, `chatter`, or `question`) |
