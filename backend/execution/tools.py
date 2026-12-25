"""Allowlisted tool execution engine for Milestone 1 tools."""

from __future__ import annotations

from typing import Callable
from api.schemas import ActionRequest, EventType, ToolResult
from execution.policy import EVENT_TO_TOOL
from execution.store import ExecutionStore

ToolHandler = Callable[[ExecutionStore, ActionRequest], ToolResult]


def _exec_create_reminder(store: ExecutionStore, action: ActionRequest) -> ToolResult:
    item_id = store.create_reminder(action)
    when = " ".join(p for p in [action.date, action.time] if p) or "unscheduled"
    return ToolResult(
        success=True,
        tool_name="reminders",
        action="create_reminder",
        item_id=item_id,
        summary=f"Reminder saved: '{action.task}' ({when})",
    )


def _exec_complete_reminder(store: ExecutionStore, action: ActionRequest) -> ToolResult:
    item_id = store.complete_reminder(action.task or "")
    if not item_id:
        return ToolResult(
            success=False,
            tool_name="reminders",
            action="complete_reminder",
            summary="No matching open reminder found.",
            error="not_found",
        )
    return ToolResult(
        success=True,
        tool_name="reminders",
        action="complete_reminder",
        item_id=item_id,
        summary=f"Marked reminder done: '{action.task}'",
    )


def _exec_delete_reminder(store: ExecutionStore, action: ActionRequest) -> ToolResult:
    item_id = store.delete_reminder(action.task or "")
    if not item_id:
        return ToolResult(
            success=False,
            tool_name="reminders",
            action="delete_reminder",
            summary="No matching reminder found.",
            error="not_found",
        )
    return ToolResult(
        success=True,
        tool_name="reminders",
        action="delete_reminder",
        item_id=item_id,
        summary=f"Deleted reminder: '{action.task}'",
    )


def _exec_create_note(store: ExecutionStore, action: ActionRequest) -> ToolResult:
    item_id = store.create_note(action)
    return ToolResult(
        success=True,
        tool_name="notes",
        action="create_note",
        item_id=item_id,
        summary=f"Note saved: '{action.task}'",
    )


def _exec_append_note(store: ExecutionStore, action: ActionRequest) -> ToolResult:
    item_id = store.append_note(action)
    return ToolResult(
        success=True,
        tool_name="notes",
        action="append_note",
        item_id=item_id,
        summary="Appended text to latest note.",
    )


def _exec_delete_note(store: ExecutionStore, action: ActionRequest) -> ToolResult:
    item_id = store.delete_note(action.task or "")
    if not item_id:
        return ToolResult(
            success=False,
            tool_name="notes",
            action="delete_note",
            summary="No matching note found.",
            error="not_found",
        )
    return ToolResult(
        success=True,
        tool_name="notes",
        action="delete_note",
        item_id=item_id,
        summary=f"Deleted note matching '{action.task}'",
    )


def _exec_create_task(store: ExecutionStore, action: ActionRequest) -> ToolResult:
    item_id = store.create_task(action)
    return ToolResult(
        success=True,
        tool_name="tasks",
        action="create_task",
        item_id=item_id,
        summary=f"Task created: '{action.task}'",
    )


def _exec_complete_task(store: ExecutionStore, action: ActionRequest) -> ToolResult:
    item_id = store.complete_task(action.task or "")
    if not item_id:
        return ToolResult(
            success=False,
            tool_name="tasks",
            action="complete_task",
            summary="No matching open task found.",
            error="not_found",
        )
    return ToolResult(
        success=True,
        tool_name="tasks",
        action="complete_task",
        item_id=item_id,
        summary=f"Marked task done: '{action.task}'",
    )


def _exec_delete_task(store: ExecutionStore, action: ActionRequest) -> ToolResult:
    item_id = store.delete_task(action.task or "")
    if not item_id:
        return ToolResult(
            success=False,
            tool_name="tasks",
            action="delete_task",
            summary="No matching task found.",
            error="not_found",
        )
    return ToolResult(
        success=True,
        tool_name="tasks",
        action="delete_task",
        item_id=item_id,
        summary=f"Deleted task: '{action.task}'",
    )


def _exec_create_calendar_event(
    store: ExecutionStore, action: ActionRequest
) -> ToolResult:
    item_id = store.create_calendar_event(action)
    when = " ".join(p for p in [action.date, action.time] if p) or "unscheduled"
    return ToolResult(
        success=True,
        tool_name="calendar",
        action="create_calendar_event",
        item_id=item_id,
        summary=f"Calendar event scheduled: '{action.task}' ({when})",
    )


def _exec_delete_calendar_event(
    store: ExecutionStore, action: ActionRequest
) -> ToolResult:
    item_id = store.delete_calendar_event(action.task or "")
    if not item_id:
        return ToolResult(
            success=False,
            tool_name="calendar",
            action="delete_calendar_event",
            summary="No matching calendar event found.",
            error="not_found",
        )
    return ToolResult(
        success=True,
        tool_name="calendar",
        action="delete_calendar_event",
        item_id=item_id,
        summary=f"Deleted calendar event: '{action.task}'",
    )


# Explicit static allowlist — no dynamic dispatch or OS shell access.
TOOL_REGISTRY: dict[EventType, ToolHandler] = {
    EventType.CREATE_REMINDER: _exec_create_reminder,
    EventType.COMPLETE_REMINDER: _exec_complete_reminder,
    EventType.DELETE_REMINDER: _exec_delete_reminder,
    EventType.CREATE_NOTE: _exec_create_note,
    EventType.APPEND_NOTE: _exec_append_note,
    EventType.DELETE_NOTE: _exec_delete_note,
    EventType.CREATE_TASK: _exec_create_task,
    EventType.COMPLETE_TASK: _exec_complete_task,
    EventType.DELETE_TASK: _exec_delete_task,
    EventType.CREATE_CALENDAR_EVENT: _exec_create_calendar_event,
    EventType.DELETE_CALENDAR_EVENT: _exec_delete_calendar_event,
}


def execute_action(store: ExecutionStore, action: ActionRequest) -> ToolResult:
    handler = TOOL_REGISTRY.get(action.event_type)
    if handler is None:
        return ToolResult(
            success=False,
            tool_name=EVENT_TO_TOOL.get(action.event_type, "unknown"),
            action=action.event_type.value,
            summary="Action is not in the allowlisted tool registry.",
            error="tool_not_allowlisted",
        )
    return handler(store, action)
