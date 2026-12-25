"""Strict Pydantic schemas defining the contract across all AI and execution modules."""

from __future__ import annotations

from enum import Enum
from typing import Any, Literal, Optional
from pydantic import BaseModel, Field


class SourceMode(str, Enum):
    DIRECT_BUTTON = "direct_button"
    DIRECT_WAKE = "direct_wake"
    AMBIENT = "ambient"


class IntentCategory(str, Enum):
    EXPLICIT_COMMAND = "explicit_command"
    POTENTIAL_COMMITMENT = "potential_commitment"
    QUESTION = "question"
    THIRD_PARTY = "third_party"
    CHATTER = "chatter"


class EventType(str, Enum):
    CREATE_REMINDER = "create_reminder"
    COMPLETE_REMINDER = "complete_reminder"
    DELETE_REMINDER = "delete_reminder"
    CREATE_NOTE = "create_note"
    APPEND_NOTE = "append_note"
    DELETE_NOTE = "delete_note"
    CREATE_TASK = "create_task"
    COMPLETE_TASK = "complete_task"
    DELETE_TASK = "delete_task"
    CREATE_CALENDAR_EVENT = "create_calendar_event"
    DELETE_CALENDAR_EVENT = "delete_calendar_event"
    NONE = "none"


class ActionStatus(str, Enum):
    DETECTED = "detected"
    IGNORED = "ignored"
    PENDING = "pending"
    EXECUTED = "executed"
    REJECTED = "rejected"
    EXPIRED = "expired"
    FAILED = "failed"
    DUPLICATE = "duplicate"


class RiskLevel(str, Enum):
    LOW = "low"
    MEDIUM = "medium"
    HIGH = "high"


class Priority(str, Enum):
    LOW = "low"
    NORMAL = "normal"
    HIGH = "high"


class ToolPermissions(BaseModel):
    reminders_enabled: bool = True
    reminders_auto_execute: bool = True
    notes_enabled: bool = True
    notes_auto_execute: bool = True
    tasks_enabled: bool = True
    tasks_auto_execute: bool = True
    calendar_enabled: bool = True
    calendar_auto_execute: bool = False  # Confirm by default to avoid clutter/invites
    mic_muted: bool = False


class SearchFilter(BaseModel):
    """Deep structured query contract emitted by Groq (or offline fallback) and executed 100% locally."""

    raw_query: str = ""
    detected_language: Optional[str] = None
    query_type: Literal["lookup", "count", "briefing", "existence_check", "latest"] = "lookup"
    target_types: list[str] = Field(default_factory=list)
    status_filter: Literal["open", "done", "all"] = "open"
    priority_filter: Literal["high", "normal", "low", "any"] = "any"
    time_scope: Literal[
        "today", "tomorrow", "yesterday", "this_week", "upcoming", "overdue",
        "specific_date", "date_range", "all",
    ] = "all"
    date: Optional[str] = None
    date_start: Optional[str] = None
    date_end: Optional[str] = None
    time_of_day: Literal["morning", "afternoon", "evening", "night", "any"] = "any"
    time: Optional[str] = None
    person: Optional[str] = None
    keywords: list[str] = Field(default_factory=list)
    exclude_keywords: list[str] = Field(default_factory=list)
    sort_by: Literal["relevance", "date_asc", "date_desc", "created_desc", "priority_desc"] = "relevance"
    prefer_latest: bool = False
    is_briefing: bool = False
    limit: int = Field(default=8, ge=1, le=20)
    empty_reply_hint: Optional[str] = None


class LLMExtractionOutput(BaseModel):
    """Typed JSON schema returned by any LLM provider (never trusted without PolicyEngine)."""

    intent_category: IntentCategory
    event_type: EventType = EventType.NONE
    task: Optional[str] = Field(default=None, description="Concise action title or note text")
    person: Optional[str] = None
    date: Optional[str] = Field(default=None, description="ISO date YYYY-MM-DD if known")
    time: Optional[str] = Field(default=None, description="24-hour HH:MM if known")
    duration_minutes: Optional[int] = Field(default=None, ge=1, le=1440)
    notes: Optional[str] = None
    priority: Priority = Priority.NORMAL
    confidence: float = Field(default=0.0, ge=0.0, le=1.0)
    reasoning_brief: Optional[str] = Field(default=None, max_length=240)
    search_filter: Optional[SearchFilter] = None


class LLMExtractionBatch(BaseModel):
    """Ordered list of 1+ actions extracted from a single (possibly compound) utterance."""

    actions: list[LLMExtractionOutput] = Field(min_length=1, max_length=6)


class TextProcessRequest(BaseModel):
    text: str = Field(min_length=1, max_length=2000)
    source_mode: SourceMode = SourceMode.DIRECT_BUTTON
    client_timestamp: Optional[str] = None
    timezone: str = "Asia/Kolkata"
    speaker_confidence: Optional[float] = Field(default=None, ge=0.0, le=1.0)
    user_id: str = Field(default="owner", min_length=1, max_length=64)
    permissions: Optional[ToolPermissions] = None


class ActionRequest(BaseModel):
    """Validated structured action request passed to the PolicyEngine and Execution Engine."""

    request_id: str
    idempotency_key: str
    event_type: EventType
    source: str = "owner_voice"
    source_mode: SourceMode
    intent_category: IntentCategory
    speaker_confidence: Optional[float] = None
    task: Optional[str] = None
    person: Optional[str] = None
    date: Optional[str] = None
    time: Optional[str] = None
    timezone: str = "Asia/Kolkata"
    duration_minutes: Optional[int] = None
    notes: Optional[str] = None
    priority: Priority = Priority.NORMAL
    confidence: float = Field(ge=0.0, le=1.0)
    risk_level: RiskLevel = RiskLevel.LOW
    requires_confirmation: bool = True
    confirmation_reason: Optional[str] = None
    status: ActionStatus = ActionStatus.PENDING
    is_duplicate: bool = False
    created_at: str
    expires_at: str
    raw_transcript_preview: Optional[str] = Field(default=None, max_length=200)


class ToolResult(BaseModel):
    success: bool
    tool_name: str
    action: str
    item_id: Optional[str] = None
    summary: str
    error: Optional[str] = None


class VoiceStageTimings(BaseModel):
    decode_ms: int = 0
    vad_ms: int = 0
    stt_ms: int = 0
    llm_ms: int = 0
    total_ms: int = 0
    audio_duration_s: float = 0.0
    detected_language: Optional[str] = None
    language_probability: Optional[float] = None
    stt_model: Optional[str] = None
    is_silence: bool = False


class MemorySearchHit(BaseModel):
    kind: str
    id: Optional[str] = None
    title: Optional[str] = None
    snippet: Optional[str] = None
    date: Optional[str] = None
    time: Optional[str] = None
    person: Optional[str] = None
    score: int = 0


class ProcessResponse(BaseModel):
    request_id: str
    transcript: str
    intent_category: IntentCategory
    llm_provider: str
    latency_ms: int
    action: ActionRequest
    actions: list[ActionRequest] = Field(default_factory=list)
    tool_result: Optional[ToolResult] = None
    tool_results: list[ToolResult] = Field(default_factory=list)
    voice_timings: Optional[VoiceStageTimings] = None
    wake_detected: bool = False
    speaker_confidence: Optional[float] = None
    speaker_verified: Optional[bool] = None
    search_query: Optional[str] = None
    search_filter: Optional[SearchFilter] = None
    search_results: list[MemorySearchHit] = Field(default_factory=list)
    reply_text: Optional[str] = None
    follow_up_question: Optional[str] = None
    message: str


class ActionDecisionRequest(BaseModel):
    decision: Literal["approve", "edit", "reject"]
    edits: Optional[dict[str, Any]] = None


class ActionDecisionResponse(BaseModel):
    request_id: str
    status: ActionStatus
    tool_result: Optional[ToolResult] = None
    message: str


class AuditEvent(BaseModel):
    id: str
    request_id: str
    actor: str
    tool_name: str
    action: str
    outcome: str
    detail: Optional[str] = None
    created_at: str
