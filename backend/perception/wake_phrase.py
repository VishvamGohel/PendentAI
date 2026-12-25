"""Step 5 — Wake phrase detection with fuzzy phonetic tolerance for Whisper outputs."""

from __future__ import annotations

import re
from dataclasses import dataclass

# Handles common Whisper transcriptions of "Hey Pendant" / "Okay Pendant"
_WAKE_RE = re.compile(
    r"^\s*(?:hey|ok|okay|hi|hello)\s+(?:pendant|pendent|pennant|pending|pandant|pend\s+ant|penden)\b[,.:!?;\-\s]*",
    re.IGNORECASE,
)


@dataclass(frozen=True)
class WakeResult:
    detected: bool
    matched_phrase: str | None
    stripped_text: str


def detect_wake_phrase(transcript: str) -> WakeResult:
    text = transcript.strip()
    match = _WAKE_RE.match(text)
    if not match:
        return WakeResult(detected=False, matched_phrase=None, stripped_text=text)
    remainder = text[match.end() :].strip(" ,.:;!-")
    return WakeResult(
        detected=True,
        matched_phrase=match.group(0).strip(" ,.:;!-"),
        stripped_text=remainder,
    )
