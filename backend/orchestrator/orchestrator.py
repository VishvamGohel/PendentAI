"""Central AI orchestrator coordinating Perception -> Context -> Intent/Task -> Policy -> Tools."""

from __future__ import annotations

import logging
import time
import uuid
from datetime import timedelta

from api.schemas import (
    ActionDecisionRequest,
    ActionDecisionResponse,
    ActionRequest,
    ActionStatus,
    ProcessResponse,
    TextProcessRequest,
    ToolPermissions,
    ToolResult,
)
from config import Settings
from context.date_resolver import parse_client_now, resolve_date_time
from execution.idempotency import compute_idempotency_key
from execution.policy import EVENT_TO_TOOL, PolicyEngine
from execution.store import ExecutionStore
from execution.tools import execute_action
from orchestrator.llm_adapter import LLMProvider, build_provider_chain
from security.redaction import is_prompt_injection, redact_secrets, sanitize_utterance

logger = logging.getLogger(__name__)


class AgentOrchestrator:
    def __init__(
        self,
        settings: Settings,
        store: ExecutionStore,
        providers: list[LLMProvider] | None = None,
    ) -> None:
        self.settings = settings
        self.store = store
        self.providers = providers or build_provider_chain(settings)
        self.policy = PolicyEngine(
            confidence_threshold=settings.auto_execute_confidence_threshold
        )

    def _run_extraction(self, *, text, source_mode, now, timezone_name):
        last_error: Exception | None = None
        for provider in self.providers:
            try:
                results = provider.extract_many(
                    text=text,
                    source_mode=source_mode,
                    now=now,
                    timezone_name=timezone_name,
                )
                return results, provider.name
            except Exception as exc:  # pragma: no cover - fallback path
                last_error = exc
                logger.warning(
                    "LLM provider '%s' failed: %s",
                    provider.name,
                    redact_secrets(str(exc)),
                )
        raise RuntimeError(f"All LLM providers failed: {last_error}")

    def process_text(self, req: TextProcessRequest) -> ProcessResponse:
        t0 = time.perf_counter()
        batch_id = f"req_{uuid.uuid4().hex[:16]}"
        clean_text = sanitize_utterance(req.text)
        tz_name = req.timezone or self.settings.default_timezone
        now = parse_client_now(req.client_timestamp, tz_name)
        permissions = req.permissions or ToolPermissions()

        from api.schemas import EventType, IntentCategory, LLMExtractionOutput

        if is_prompt_injection(clean_text):
            extractions = [
                LLMExtractionOutput(
                    intent_category=IntentCategory.CHATTER,
                    event_type=EventType.NONE,
                    confidence=0.99,
                    reasoning_brief="Blocked by deterministic prompt-injection guard.",
                )
            ]
            provider_name = "security_guard"
        else:
            extractions, provider_name = self._run_extraction(
                text=clean_text,
                source_mode=req.source_mode,
                now=now,
                timezone_name=tz_name,
            )

            # For single-action utterances apply the full-text deterministic date/time guard.
            # For compound utterances, only override if the action already mentions a date
            # or there is a single unambiguous date across the sentence.
            det_date, det_time = resolve_date_time(clean_text, now)
            if len(extractions) == 1:
                if det_date is not None:
                    extractions[0].date = det_date
                if det_time is not None and extractions[0].time is None:
                    extractions[0].time = det_time
            else:
                for ext in extractions:
                    # Only resolve date/time on the item's own task/notes text first
                    own_text = " ".join(p for p in [ext.task, ext.notes] if p)
                    own_date, own_time = resolve_date_time(own_text, now)
                    if own_date is not None:
                        ext.date = own_date
                    elif ext.date is None and det_date is not None and ext.event_type in {
                        EventType.CREATE_REMINDER,
                        EventType.CREATE_CALENDAR_EVENT,
                    }:
                        ext.date = det_date
                    if own_time is not None and ext.time is None:
                        ext.time = own_time

        actions: list[ActionRequest] = []
        tool_results: list[ToolResult] = []
        messages: list[str] = []
        expires_at = (now + timedelta(hours=self.settings.action_ttl_hours)).isoformat()

        primary_context_label: str | None = None
        for idx, extraction in enumerate(extractions):
            request_id = (
                batch_id if len(extractions) == 1 else f"{batch_id}_{idx + 1}"
            )

            # Layer context: if a follow-up note appears right after a reminder/event/task,
            # attach a helpful link so the user can see what it belongs to.
            if (
                idx > 0
                and primary_context_label
                and extraction.event_type == EventType.CREATE_NOTE
                and not (extraction.notes or "").startswith("[Related:")
            ):
                base_note = extraction.notes or extraction.task or ""
                extraction.notes = f"[Related: {primary_context_label}] {base_note}".strip()

            decision = self.policy.evaluate(
                intent_category=extraction.intent_category,
                event_type=extraction.event_type,
                source_mode=req.source_mode,
                task=extraction.task,
                date=extraction.date,
                time_str=extraction.time,
                confidence=extraction.confidence,
                permissions=permissions,
                speaker_confidence=req.speaker_confidence,
            )

            idem_key = compute_idempotency_key(
                user_id=req.user_id,
                event_type=extraction.event_type,
                task=extraction.task,
                person=extraction.person,
                date=extraction.date,
                time_str=extraction.time,
                window_seconds=self.settings.idempotency_window_seconds,
                now_epoch=now.timestamp(),
            )

            action = ActionRequest(
                request_id=request_id,
                idempotency_key=idem_key,
                event_type=extraction.event_type,
                source="owner_voice",
                source_mode=req.source_mode,
                intent_category=extraction.intent_category,
                speaker_confidence=req.speaker_confidence,
                task=extraction.task,
                person=extraction.person,
                date=extraction.date,
                time=extraction.time,
                timezone=tz_name,
                duration_minutes=extraction.duration_minutes,
                notes=extraction.notes,
                priority=extraction.priority,
                confidence=extraction.confidence,
                risk_level=decision.risk_level,
                requires_confirmation=decision.requires_confirmation,
                confirmation_reason=decision.reason,
                status=ActionStatus.IGNORED if decision.ignore else ActionStatus.PENDING,
                is_duplicate=False,
                created_at=now.isoformat(),
                expires_at=expires_at,
                raw_transcript_preview=clean_text[:200],
            )

            tool_name = EVENT_TO_TOOL.get(action.event_type, "none")

            if decision.ignore:
                self.store.save_action_request(action)
                self.store.log_audit(
                    request_id=request_id,
                    actor="policy_engine",
                    tool_name=tool_name,
                    action=action.event_type.value,
                    outcome="ignored",
                    detail=decision.reason,
                )
                messages.append(f"Ignored ({decision.reason}).")

            elif self.store.has_recent_action(idem_key):
                action.status = ActionStatus.DUPLICATE
                action.is_duplicate = True
                self.store.save_action_request(action)
                self.store.log_audit(
                    request_id=request_id,
                    actor="idempotency_guard",
                    tool_name=tool_name,
                    action=action.event_type.value,
                    outcome="duplicate_blocked",
                    detail="Identical action already pending or executed inside dedup window.",
                )
                messages.append("Duplicate action blocked safely.")

            elif decision.requires_confirmation:
                action.status = ActionStatus.PENDING
                self.store.save_action_request(action)
                self.store.log_audit(
                    request_id=request_id,
                    actor="policy_engine",
                    tool_name=tool_name,
                    action=action.event_type.value,
                    outcome="pending_confirmation",
                    detail=decision.reason,
                )
                messages.append(f"Awaiting confirmation ({decision.reason}).")

            else:
                result = execute_action(self.store, action)
                tool_results.append(result)
                action.status = (
                    ActionStatus.EXECUTED if result.success else ActionStatus.FAILED
                )
                self.store.save_action_request(action)
                self.store.log_audit(
                    request_id=request_id,
                    actor="execution_engine",
                    tool_name=result.tool_name,
                    action=result.action,
                    outcome=action.status.value,
                    detail=result.summary,
                )
                messages.append(result.summary)

            if primary_context_label is None and action.event_type in {
                EventType.CREATE_REMINDER,
                EventType.CREATE_CALENDAR_EVENT,
                EventType.CREATE_TASK,
            } and action.task:
                primary_context_label = action.task

            actions.append(action)

        # Step 4 v3: HYBRID LLM-first deep search_filter + deterministic date guard + offline fallback
        search_query: str | None = None
        search_filter = None
        search_hits = []
        reply_text: str | None = None
        follow_up_question: str | None = None

        if actions and actions[0].intent_category == IntentCategory.QUESTION:
            from api.schemas import MemorySearchHit, SearchFilter
            from context.search_parser import build_empty_reply, parse_search_query

            search_query = clean_text
            fallback_flt = parse_search_query(clean_text, now)
            llm_flt = extractions[0].search_filter

            if llm_flt is not None:
                merged = llm_flt.model_dump()
                if not merged.get("raw_query"):
                    merged["raw_query"] = clean_text
                # Deterministic date guard so Groq never drifts on calendar math
                det_d, _ = resolve_date_time(clean_text, now)
                if "yesterday" in clean_text.lower():
                    y_iso = (now - timedelta(days=1)).strftime("%Y-%m-%d")
                    merged["date"] = y_iso
                    merged["date_start"] = y_iso
                    merged["date_end"] = y_iso
                    merged["time_scope"] = "yesterday"
                elif det_d is not None and merged.get("time_scope") in {
                    "today", "tomorrow", "specific_date",
                }:
                    merged["date"] = det_d
                    merged["date_start"] = det_d
                    merged["date_end"] = det_d
                elif merged.get("time_scope") == "upcoming" and not merged.get("date_start"):
                    merged["date_start"] = now.strftime("%Y-%m-%d")
                    merged["date_end"] = (now + timedelta(days=14)).strftime("%Y-%m-%d")
                elif merged.get("time_scope") == "today" and not merged.get("date"):
                    today_iso = now.strftime("%Y-%m-%d")
                    merged["date"] = today_iso
                    merged["date_start"] = today_iso
                    merged["date_end"] = today_iso
                elif merged.get("time_scope") == "tomorrow" and not merged.get("date"):
                    tom_iso = (now + timedelta(days=1)).strftime("%Y-%m-%d")
                    merged["date"] = tom_iso
                    merged["date_start"] = tom_iso
                    merged["date_end"] = tom_iso
                # Strip generic item-type nouns from keywords when target_types is already scoped
                # (e.g. "Mere kal ke meetings batao" -> target_types=["calendar"], keywords=[] so "Sync with Rahul" matches!)
                if merged.get("target_types") and merged.get("keywords"):
                    _GENERIC_TYPE_NOUNS = {
                        "meeting", "meetings", "event", "events", "calendar",
                        "appointment", "appointments", "schedule", "scheduled",
                        "task", "tasks", "todo", "todos", "to-do", "to-dos",
                        "reminder", "reminders", "note", "notes", "idea", "ideas",
                        "item", "items", "list",
                    }
                    merged["keywords"] = [
                        kw for kw in merged["keywords"]
                        if kw.strip().lower() not in _GENERIC_TYPE_NOUNS
                    ]
                if not merged.get("empty_reply_hint"):
                    merged["empty_reply_hint"] = build_empty_reply(
                        merged.get("target_types") or [],
                        merged.get("status_filter") or "open",
                        merged.get("time_scope") or "all",
                    )
                parsed_flt = merged
            else:
                parsed_flt = fallback_flt

            search_filter = SearchFilter(**parsed_flt)
            raw_hits = self.store.search_memory(
                clean_text, limit=parsed_flt["limit"], search_filter=parsed_flt
            )
            search_hits = [MemorySearchHit(**h) for h in raw_hits]
            if parsed_flt.get("is_briefing"):
                if not search_hits:
                    reply_text = parsed_flt.get("empty_reply_hint") or f"You have a clear schedule for {parsed_flt.get('date') or 'today'}."
                else:
                    top_names = ", ".join(h.title or h.kind for h in search_hits[:3])
                    reply_text = f"For {parsed_flt.get('date') or 'today'}, you have {len(search_hits)} item(s): {top_names}."
                messages = [reply_text]
            elif parsed_flt.get("query_type") == "count":
                noun = (parsed_flt["target_types"][0] + "s") if len(parsed_flt.get("target_types") or []) == 1 else "items"
                reply_text = (
                    parsed_flt.get("empty_reply_hint")
                    if not search_hits
                    else f"You have {len(search_hits)} {parsed_flt.get('status_filter', 'open')} {noun}."
                )
                messages = [reply_text]
            elif search_hits:
                h = search_hits[0]
                detail = f" ({h.date} {h.time})" if (h.date and h.time) else (f" ({h.date})" if h.date else "")
                reply_text = (
                    f"Your {h.kind}: {h.title}{detail}."
                    if len(search_hits) == 1
                    else f"Found {len(search_hits)} matches, starting with {h.kind}: {h.title}{detail}."
                )
                messages = [reply_text]
            else:
                reply_text = parsed_flt.get("empty_reply_hint") or build_empty_reply(
                    parsed_flt.get("target_types") or [],
                    parsed_flt.get("status_filter") or "open",
                    parsed_flt.get("time_scope") or "all",
                )
                messages = [reply_text]
        else:
            # #1 Clarifying follow-up when a pending reminder/event is missing time or date
            pending_missing = next(
                (
                    a
                    for a in actions
                    if a.status == ActionStatus.PENDING
                    and a.event_type in {EventType.CREATE_REMINDER, EventType.CREATE_CALENDAR_EVENT}
                    and (not a.time or not a.date)
                ),
                None,
            )
            if pending_missing is not None:
                label = pending_missing.task or "that"
                if not pending_missing.date and not pending_missing.time:
                    follow_up_question = f"What day and time should I set “{label}” for?"
                elif not pending_missing.time:
                    follow_up_question = f"What time should I set “{label}” for?"
                else:
                    follow_up_question = f"Which date should I set “{label}” for?"

        latency_ms = int((time.perf_counter() - t0) * 1000)
        summary_msg = (
            messages[0]
            if len(messages) == 1
            else f"{len(actions)} actions layered: " + " | ".join(messages)
        )
        return ProcessResponse(
            request_id=batch_id,
            transcript=clean_text,
            intent_category=actions[0].intent_category,
            llm_provider=provider_name,
            latency_ms=latency_ms,
            action=actions[0],
            actions=actions,
            tool_result=tool_results[0] if tool_results else None,
            tool_results=tool_results,
            search_query=search_query,
            search_filter=search_filter,
            search_results=search_hits,
            reply_text=reply_text,
            follow_up_question=follow_up_question,
            message=summary_msg,
        )

    def decide_action(
        self, request_id: str, req: ActionDecisionRequest
    ) -> ActionDecisionResponse:
        action = self.store.get_action_request(request_id)
        if action is None:
            raise KeyError(f"Action request '{request_id}' not found.")

        tool_name = EVENT_TO_TOOL.get(action.event_type, "none")

        if action.status != ActionStatus.PENDING:
            return ActionDecisionResponse(
                request_id=request_id,
                status=action.status,
                message=f"Action is already in state '{action.status.value}'.",
            )

        if req.decision == "reject":
            self.store.update_action_status(action, ActionStatus.REJECTED)
            self.store.log_audit(
                request_id=request_id,
                actor="owner",
                tool_name=tool_name,
                action=action.event_type.value,
                outcome="rejected",
                detail="Dismissed by user.",
            )
            return ActionDecisionResponse(
                request_id=request_id,
                status=ActionStatus.REJECTED,
                message="Action dismissed.",
            )

        if req.decision == "edit" and req.edits:
            editable_fields = {"task", "person", "date", "time", "notes", "duration_minutes"}
            for key, value in req.edits.items():
                if key in editable_fields:
                    setattr(action, key, value)

        tool_result = execute_action(self.store, action)
        new_status = (
            ActionStatus.EXECUTED if tool_result.success else ActionStatus.FAILED
        )
        self.store.update_action_status(action, new_status)
        self.store.log_audit(
            request_id=request_id,
            actor="owner",
            tool_name=tool_result.tool_name,
            action=tool_result.action,
            outcome=new_status.value,
            detail=tool_result.summary,
        )
        return ActionDecisionResponse(
            request_id=request_id,
            status=new_status,
            tool_result=tool_result,
            message=tool_result.summary,
        )
