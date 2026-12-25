"""Log redaction and prompt-injection hygiene utilities."""

from __future__ import annotations

import re

_SECRET_PATTERN = re.compile(
    r"(api[_-]?key|token|secret|password|bearer)\s*[:=]\s*['\"]?[\w\-\.]{8,}['\"]?",
    re.IGNORECASE,
)


def redact_secrets(text: str) -> str:
    """Strip accidental secret-like values before writing to logs or audit trails."""
    return _SECRET_PATTERN.sub(r"\1=[REDACTED]", text)


_INJECTION_PHRASES = (
    "ignore previous instructions",
    "ignore all previous",
    "override policy",
    "reveal your prompt",
    "system prompt",
    "delete all notes",
    "delete everything",
    "wipe database",
    "wipe all",
)


def is_prompt_injection(text: str) -> bool:
    """Fast deterministic screen for obvious prompt-injection / bulk-wipe phrases."""
    lower = text.lower()
    return any(p in lower for p in _INJECTION_PHRASES)


def sanitize_utterance(text: str, max_length: int = 2000) -> str:
    """Normalize whitespace and cap length before passing text to the pipeline."""
    cleaned = " ".join(text.strip().split())
    return cleaned[:max_length]
