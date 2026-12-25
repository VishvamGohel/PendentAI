"""Deterministic PolicyEngine — never delegates permission decisions to an LLM."""

from __future__ import annotations

from dataclasses import dataclass
from api.schemas import (
    EventType,
    IntentCategory,
    RiskLevel,
    SourceMode,
    ToolPermissions,
)

# Static allowlist mapping every supported event_type to its tool category.
EVENT_TO_TOOL: dict[EventType, str] = {
    EventType.CREATE_REMINDER: "reminders",
    EventType.COMPLETE_REMINDER: "reminders",
    EventType.DELETE_REMINDER: "reminders",
    EventType.CREATE_NOTE: "notes",
    EventType.APPEND_NOTE: "notes",
    EventType.DELETE_NOTE: "notes",
    EventType.CREATE_TASK: "tasks",
    EventType.COMPLETE_TASK: "tasks",
    EventType.DELETE_TASK: "tasks",
    EventType.CREATE_CALENDAR_EVENT: "calendar",
    EventType.DELETE_CALENDAR_EVENT: "calendar",
}

DELETE_EVENTS = {
    EventType.DELETE_REMINDER,
    EventType.DELETE_NOTE,
    EventType.DELETE_TASK,
    EventType.DELETE_CALENDAR_EVENT,
}

COMPLETE_EVENTS = {
    EventType.COMPLETE_REMINDER,
    EventType.COMPLETE_TASK,
}


@dataclass(frozen=True)
class PolicyDecision:
    allow: bool
    ignore: bool
    requires_confirmation: bool
    risk_level: RiskLevel
    reason: str | None = None


class PolicyEngine:
    """Enforces listening mode asymmetry, tool permissions, risk levels, and completeness."""

    def __init__(self, confidence_threshold: float = 0.85) -> None:
        self.confidence_threshold = confidence_threshold

    def evaluate(
        self,
        *,
        intent_category: IntentCategory,
        event_type: EventType,
        source_mode: SourceMode,
        task: str | None,
        date: str | None,
        time_str: str | None,
        confidence: float,
        permissions: ToolPermissions,
        speaker_confidence: float | None = None,
    ) -> PolicyDecision:
        if permissions.mic_muted:
            return PolicyDecision(
                allow=False,
                ignore=True,
                requires_confirmation=False,
                risk_level=RiskLevel.LOW,
                reason="Microphone is muted (privacy mode active)",
            )

        if (
            event_type == EventType.NONE
            or intent_category
            in {
                IntentCategory.THIRD_PARTY,
                IntentCategory.CHATTER,
                IntentCategory.QUESTION,
            }
        ):
            return PolicyDecision(
                allow=False,
                ignore=True,
                requires_confirmation=False,
                risk_level=RiskLevel.LOW,
                reason=f"Non-actionable ({intent_category.value})",
            )

        tool_name = EVENT_TO_TOOL.get(event_type)
        if tool_name is None:
            return PolicyDecision(
                allow=False,
                ignore=True,
                requires_confirmation=False,
                risk_level=RiskLevel.HIGH,
                reason="Tool not in allowlist",
            )

        # Check tool enablement
        enabled_map = {
            "reminders": permissions.reminders_enabled,
            "notes": permissions.notes_enabled,
            "tasks": permissions.tasks_enabled,
            "calendar": permissions.calendar_enabled,
        }
        auto_map = {
            "reminders": permissions.reminders_auto_execute,
            "notes": permissions.notes_auto_execute,
            "tasks": permissions.tasks_auto_execute,
            "calendar": permissions.calendar_auto_execute,
        }

        if not enabled_map[tool_name]:
            return PolicyDecision(
                allow=False,
                ignore=True,
                requires_confirmation=False,
                risk_level=RiskLevel.LOW,
                reason=f"Tool '{tool_name}' is disabled in user permissions",
            )

        # Risk classification
        if event_type in DELETE_EVENTS:
            risk_level = RiskLevel.HIGH
        elif event_type in COMPLETE_EVENTS or tool_name == "calendar":
            risk_level = RiskLevel.MEDIUM
        else:
            risk_level = RiskLevel.LOW

        # Always confirm destructive or state-changing actions
        if event_type in DELETE_EVENTS:
            return PolicyDecision(
                allow=True,
                ignore=False,
                requires_confirmation=True,
                risk_level=risk_level,
                reason="Destructive action requires confirmation",
            )

        if event_type in COMPLETE_EVENTS:
            return PolicyDecision(
                allow=True,
                ignore=False,
                requires_confirmation=True,
                risk_level=risk_level,
                reason="Modifying existing item requires confirmation",
            )

        # Ambient mode: strictly suggestion-only
        if source_mode == SourceMode.AMBIENT:
            return PolicyDecision(
                allow=True,
                ignore=False,
                requires_confirmation=True,
                risk_level=risk_level,
                reason="Ambient detection — suggestion awaiting confirmation",
            )

        # Potential commitment even in direct mode: confirm first
        if intent_category == IntentCategory.POTENTIAL_COMMITMENT:
            return PolicyDecision(
                allow=True,
                ignore=False,
                requires_confirmation=True,
                risk_level=risk_level,
                reason="Inferred commitment — please confirm",
            )

        # Speaker verification safeguard when score is provided (M2+)
        if speaker_confidence is not None and speaker_confidence < 0.70:
            return PolicyDecision(
                allow=True,
                ignore=False,
                requires_confirmation=True,
                risk_level=risk_level,
                reason="Low speaker verification confidence",
            )

        # Missing required fields
        if not task or not task.strip():
            return PolicyDecision(
                allow=True,
                ignore=False,
                requires_confirmation=True,
                risk_level=risk_level,
                reason="Missing task description",
            )

        if event_type == EventType.CREATE_REMINDER:
            if not date and not time_str:
                return PolicyDecision(
                    allow=True,
                    ignore=False,
                    requires_confirmation=True,
                    risk_level=risk_level,
                    reason="Missing reminder date and time",
                )
            if not time_str:
                return PolicyDecision(
                    allow=True,
                    ignore=False,
                    requires_confirmation=True,
                    risk_level=risk_level,
                    reason="Missing reminder time",
                )

        if event_type == EventType.CREATE_CALENDAR_EVENT:
            if not date or not time_str:
                return PolicyDecision(
                    allow=True,
                    ignore=False,
                    requires_confirmation=True,
                    risk_level=risk_level,
                    reason="Missing event date or time",
                )

        # Confidence threshold
        if confidence < self.confidence_threshold:
            return PolicyDecision(
                allow=True,
                ignore=False,
                requires_confirmation=True,
                risk_level=risk_level,
                reason=f"Low extraction confidence ({confidence:.2f})",
            )

        # Per-tool auto-execute preference (Calendar defaults to False)
        if not auto_map[tool_name]:
            return PolicyDecision(
                allow=True,
                ignore=False,
                requires_confirmation=True,
                risk_level=risk_level,
                reason=f"User preference requires confirmation for {tool_name}",
            )

        return PolicyDecision(
            allow=True,
            ignore=False,
            requires_confirmation=False,
            risk_level=risk_level,
            reason=None,
        )
