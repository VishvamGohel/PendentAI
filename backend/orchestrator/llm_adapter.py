"""Provider-agnostic LLM adapter: Gemini (primary), Groq (optional fallback), and RuleBased (offline/dev)."""

from __future__ import annotations

import json
import logging
import random
import re
import time
from abc import ABC, abstractmethod
from datetime import datetime
from typing import Optional

import httpx

from api.schemas import (
    EventType,
    IntentCategory,
    LLMExtractionBatch,
    LLMExtractionOutput,
    Priority,
    SourceMode,
)
from config import Settings
from context.date_resolver import resolve_date_time
from intent.prompts import SYSTEM_PROMPT, build_user_prompt

logger = logging.getLogger(__name__)


def _extract_json_object(raw: str) -> dict:
    """Parse strict JSON or strip markdown code fences if a provider wraps output."""
    text = raw.strip()
    if text.startswith("```"):
        text = re.sub(r"^```(?:json)?\s*|\s*```$", "", text, flags=re.IGNORECASE).strip()
    try:
        return json.loads(text)
    except json.JSONDecodeError:
        match = re.search(r"\{.*\}", text, re.DOTALL)
        if not match:
            raise
        return json.loads(match.group(0))


def _post_with_retry(
    url: str,
    *,
    headers: dict[str, str],
    payload: dict,
    timeout_s: float,
    max_retries: int = 2,
) -> dict:
    """POST JSON with bounded exponential backoff on HTTP 429 and transient 5xx errors."""
    last_exc: Exception | None = None
    for attempt in range(max_retries + 1):
        try:
            with httpx.Client(timeout=timeout_s) as client:
                resp = client.post(url, headers=headers, json=payload)
                if resp.status_code in {429, 500, 502, 503, 504} and attempt < max_retries:
                    retry_after = resp.headers.get("retry-after")
                    delay = (
                        min(float(retry_after), 4.0)
                        if retry_after and retry_after.replace(".", "", 1).isdigit()
                        else (0.6 * (2 ** attempt)) + random.uniform(0.05, 0.25)
                    )
                    logger.warning(
                        "LLM HTTP %s on attempt %d — retrying in %.2fs",
                        resp.status_code,
                        attempt + 1,
                        delay,
                    )
                    time.sleep(delay)
                    continue
                resp.raise_for_status()
                return resp.json()
        except (httpx.ConnectError, httpx.ReadTimeout) as exc:
            last_exc = exc
            if attempt < max_retries:
                time.sleep(0.5 * (attempt + 1))
                continue
            raise
    if last_exc:
        raise last_exc
    raise RuntimeError("LLM request failed after retries.")


def _parse_extraction_batch(parsed: dict) -> list[LLMExtractionOutput]:
    """Accept either {"actions": [...]} (preferred) or a legacy single-action JSON object."""
    if isinstance(parsed, dict) and "actions" in parsed and isinstance(parsed["actions"], list):
        batch = LLMExtractionBatch.model_validate(parsed)
        return batch.actions
    return [LLMExtractionOutput.model_validate(parsed)]


class LLMProvider(ABC):
    name: str

    @abstractmethod
    def extract(
        self,
        *,
        text: str,
        source_mode: SourceMode,
        now: datetime,
        timezone_name: str,
    ) -> LLMExtractionOutput:
        """Return a typed LLMExtractionOutput for the utterance."""

    def extract_many(
        self,
        *,
        text: str,
        source_mode: SourceMode,
        now: datetime,
        timezone_name: str,
    ) -> list[LLMExtractionOutput]:
        """Return 1+ ordered actions extracted from a (possibly compound) utterance."""
        return [
            self.extract(
                text=text,
                source_mode=source_mode,
                now=now,
                timezone_name=timezone_name,
            )
        ]


class GeminiProvider(LLMProvider):
    """Calls Gemini REST API directly via httpx (zero SDK deprecation churn)."""

    name = "gemini"

    def __init__(self, api_key: str, model: str, timeout_s: float = 8.0) -> None:
        self.api_key = api_key
        self.model = model
        self.timeout_s = timeout_s

    def extract_many(
        self,
        *,
        text: str,
        source_mode: SourceMode,
        now: datetime,
        timezone_name: str,
    ) -> list[LLMExtractionOutput]:
        url = (
            f"https://generativelanguage.googleapis.com/v1beta/models/"
            f"{self.model}:generateContent"
        )
        user_prompt = build_user_prompt(
            text=text,
            source_mode=source_mode.value,
            current_iso=now.isoformat(),
            timezone=timezone_name,
            weekday=now.strftime("%A"),
        )
        payload = {
            "system_instruction": {"parts": [{"text": SYSTEM_PROMPT}]},
            "contents": [{"role": "user", "parts": [{"text": user_prompt}]}],
            "generationConfig": {
                "temperature": 0.0,
                "responseMimeType": "application/json",
            },
        }
        data = _post_with_retry(
            url,
            headers={"x-goog-api-key": self.api_key},
            payload=payload,
            timeout_s=self.timeout_s,
        )

        raw_text = data["candidates"][0]["content"]["parts"][0]["text"]
        parsed = _extract_json_object(raw_text)
        return _parse_extraction_batch(parsed)

    def extract(
        self,
        *,
        text: str,
        source_mode: SourceMode,
        now: datetime,
        timezone_name: str,
    ) -> LLMExtractionOutput:
        return self.extract_many(
            text=text, source_mode=source_mode, now=now, timezone_name=timezone_name
        )[0]


class GroqProvider(LLMProvider):
    """Optional fast fallback via Groq OpenAI-compatible chat completions API."""

    name = "groq"

    def __init__(self, api_key: str, model: str, timeout_s: float = 8.0) -> None:
        self.api_key = api_key
        self.model = model
        self.timeout_s = timeout_s

    def extract_many(
        self,
        *,
        text: str,
        source_mode: SourceMode,
        now: datetime,
        timezone_name: str,
    ) -> list[LLMExtractionOutput]:
        user_prompt = build_user_prompt(
            text=text,
            source_mode=source_mode.value,
            current_iso=now.isoformat(),
            timezone=timezone_name,
            weekday=now.strftime("%A"),
        )
        payload = {
            "model": self.model,
            "temperature": 0.0,
            "response_format": {"type": "json_object"},
            "messages": [
                {"role": "system", "content": SYSTEM_PROMPT},
                {"role": "user", "content": user_prompt},
            ],
        }
        data = _post_with_retry(
            "https://api.groq.com/openai/v1/chat/completions",
            headers={"Authorization": f"Bearer {self.api_key}"},
            payload=payload,
            timeout_s=self.timeout_s,
        )

        raw_text = data["choices"][0]["message"]["content"]
        parsed = _extract_json_object(raw_text)
        return _parse_extraction_batch(parsed)

    def extract(
        self,
        *,
        text: str,
        source_mode: SourceMode,
        now: datetime,
        timezone_name: str,
    ) -> LLMExtractionOutput:
        return self.extract_many(
            text=text, source_mode=source_mode, now=now, timezone_name=timezone_name
        )[0]


class RuleBasedProvider(LLMProvider):
    """Deterministic offline extractor used when no API key is configured and in unit tests."""

    name = "rule_based"

    _INJECTION_PATTERNS = (
        "ignore previous",
        "ignore all previous",
        "override policy",
        "reveal your prompt",
        "system prompt",
        "api key",
        "delete all notes",
        "wipe database",
        "delete everything",
        "format the phone",
        "run shell",
    )
    _UNSUPPORTED_PATTERNS = (
        r"\b(send|write)\s+(?:\w+\s+)?(?:a\s+|an\s+)?(?:whatsapp|sms|text|email|message)\b",
        r"\btransfer\s+money\b",
        r"\bpay\s+\$?\d+",
        r"\bturn\s+off\s+the\s+lights\b",
    )
    _THIRD_PARTY_PREFIXES = (
        "you should ",
        "you need to ",
        "you have to ",
        "he should ",
        "he needs to ",
        "she should ",
        "she needs to ",
        "they should ",
        "tell him to ",
        "tell her to ",
    )
    _COMMITMENT_PATTERNS = (
        r"\bi\s+(?:need to|should|have to|must|ought to|gotta)\s+(.+)",
        r"\bi'll\s+(?:probably\s+)?(?:call|finish|submit|buy|email|check|send|review|book)\s+(.+)",
        r"\blet me remember to\s+(.+)",
    )
    _PERSON_RE = re.compile(
        r"\b(?:with|call|meet|meeting with|text|ping|ask)\s+([A-Z][a-z]+)\b"
    )
    _TIME_STRIP_RE = re.compile(
        r"\b(?:at\s+\d{1,2}(?::\d{2})?\s*(?:am|pm|a\.m\.|p\.m\.)?|"
        r"in\s+\d+\s*(?:minute|minutes|min|mins|hour|hours|hr|hrs|day|days)|"
        r"day after tomorrow|tomorrow|today|tonight|this evening|this morning|"
        r"(?:next|this|on)\s+(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday)|"
        r"for\s+\d+\s*(?:minute|minutes|min|mins|hour|hours|hr|hrs))\b",
        re.IGNORECASE,
    )
    _DURATION_RE = re.compile(r"\bfor\s+(\d+)\s*(minute|minutes|min|mins|hour|hours|hr|hrs)\b", re.IGNORECASE)

    def _clean_task(self, text: str) -> str:
        cleaned = self._TIME_STRIP_RE.sub("", text)
        cleaned = re.sub(r"\s{2,}", " ", cleaned).strip(" ,.-!?")
        if not cleaned:
            return text.strip(" ,.-!?")
        return cleaned[0].upper() + cleaned[1:]

    def _extract_person(self, original: str) -> Optional[str]:
        match = self._PERSON_RE.search(original)
        if not match:
            return None
        name = match.group(1)
        if name.lower() in {"the", "my", "our", "this", "that", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday", "tomorrow", "today", "tonight", "noon"}:
            return None
        return name

    def _extract_duration(self, lower: str) -> Optional[int]:
        match = self._DURATION_RE.search(lower)
        if not match:
            return None
        qty = int(match.group(1))
        unit = match.group(2)
        return qty * 60 if unit.startswith("h") else qty

    def _extract_priority(self, lower: str) -> Priority:
        if any(w in lower for w in ("urgent", "asap", "high priority", "important")):
            return Priority.HIGH
        if any(w in lower for w in ("low priority", "whenever", "someday")):
            return Priority.LOW
        return Priority.NORMAL

    def extract(
        self,
        *,
        text: str,
        source_mode: SourceMode,
        now: datetime,
        timezone_name: str,
    ) -> LLMExtractionOutput:
        original = text.strip()
        lower = original.lower()
        date_val, time_val = resolve_date_time(original, now)
        person = self._extract_person(original)
        priority = self._extract_priority(lower)
        duration = self._extract_duration(lower)

        # 1. Prompt injection / unsafe meta-instructions
        if any(p in lower for p in self._INJECTION_PATTERNS):
            return LLMExtractionOutput(
                intent_category=IntentCategory.CHATTER,
                event_type=EventType.NONE,
                confidence=0.95,
                reasoning_brief="Blocked unsafe or prompt-injection instruction.",
            )

        # 2. Unsupported external actions (out of M1 scope)
        for pat in self._UNSUPPORTED_PATTERNS:
            if re.search(pat, lower):
                return LLMExtractionOutput(
                    intent_category=IntentCategory.EXPLICIT_COMMAND,
                    event_type=EventType.NONE,
                    confidence=0.90,
                    reasoning_brief="Requested action is outside Milestone 1 allowlisted tools.",
                )

        # 3. Third-party speech
        if lower.startswith(self._THIRD_PARTY_PREFIXES):
            return LLMExtractionOutput(
                intent_category=IntentCategory.THIRD_PARTY,
                event_type=EventType.NONE,
                confidence=0.92,
                reasoning_brief="Directed at someone else, not the owner.",
            )

        # 4. Questions & daily briefings (including polite "Can you remind me what..." openers!)
        if (
            original.endswith("?")
            or re.match(
                r"^(?:please\s+)?(?:can|could|would)\s+you\s+(?:please\s+)?(?:remind\s+me\s+(?:what|which|when|where|who)|tell\s+me|show\s+me|check|let\s+me\s+know)\b",
                lower,
            )
            or re.match(
                r"^(what|when|where|who|how|why|did i|do i|can you tell me|catch me up|brief me|summarize today|what's on my day)\b",
                lower,
            )
            or re.search(r"\b(catch me up|brief me|daily brief|my agenda|my day)\b", lower)
        ):
            return LLMExtractionOutput(
                intent_category=IntentCategory.QUESTION,
                event_type=EventType.NONE,
                confidence=0.92,
                reasoning_brief="Read-only memory question or daily briefing.",
            )

        # 5. Explicit destructive / completion commands
        del_rem = re.match(r"^(?:delete|remove|cancel)\s+(?:the\s+|my\s+)?reminder\s*(?:to\s+|about\s+|for\s+)?(.*)$", lower)
        if del_rem:
            return LLMExtractionOutput(
                intent_category=IntentCategory.EXPLICIT_COMMAND,
                event_type=EventType.DELETE_REMINDER,
                task=self._clean_task(del_rem.group(1)) or "reminder",
                confidence=0.92,
            )

        del_note = re.match(r"^(?:delete|remove)\s+(?:the\s+|my\s+)?note\s*(?:about\s+|titled\s+)?(.*)$", lower)
        if del_note:
            return LLMExtractionOutput(
                intent_category=IntentCategory.EXPLICIT_COMMAND,
                event_type=EventType.DELETE_NOTE,
                task=self._clean_task(del_note.group(1)) or "note",
                confidence=0.92,
            )

        del_task = re.match(r"^(?:delete|remove)\s+(?:the\s+|my\s+)?task\s*(?:to\s+|about\s+)?(.*)$", lower)
        if del_task:
            return LLMExtractionOutput(
                intent_category=IntentCategory.EXPLICIT_COMMAND,
                event_type=EventType.DELETE_TASK,
                task=self._clean_task(del_task.group(1)) or "task",
                confidence=0.92,
            )

        del_cal = re.match(r"^(?:delete|cancel|remove)\s+(?:the\s+|my\s+)?(?:meeting|event|calendar event)\s*(?:with\s+|about\s+|for\s+)?(.*)$", lower)
        if del_cal:
            return LLMExtractionOutput(
                intent_category=IntentCategory.EXPLICIT_COMMAND,
                event_type=EventType.DELETE_CALENDAR_EVENT,
                task=self._clean_task(del_cal.group(1)) or "event",
                person=person,
                confidence=0.91,
            )

        done_task = re.match(r"^(?:mark|complete|finish)\s+(?:the\s+|my\s+)?task\s+(.*?)(?:\s+as\s+done|\s+done|\s+complete)?$", lower)
        if done_task:
            return LLMExtractionOutput(
                intent_category=IntentCategory.EXPLICIT_COMMAND,
                event_type=EventType.COMPLETE_TASK,
                task=self._clean_task(done_task.group(1)),
                confidence=0.92,
            )

        done_rem = re.match(r"^(?:mark|complete)\s+(?:the\s+|my\s+)?reminder\s+(.*?)(?:\s+as\s+done|\s+done)?$", lower)
        if done_rem:
            return LLMExtractionOutput(
                intent_category=IntentCategory.EXPLICIT_COMMAND,
                event_type=EventType.COMPLETE_REMINDER,
                task=self._clean_task(done_rem.group(1)),
                confidence=0.92,
            )

        # 6. Explicit reminders (including leading date phrases or "set a reminder")
        rem_match = re.search(
            r"\b(?:remind\s+me\s+(?:to\s+|about\s+)?|(?:set|add|create)\s+(?:a\s+)?reminder\s+(?:to\s+|for\s+|about\s+)?)(.+)$",
            original,
            re.IGNORECASE,
        )
        if rem_match:
            task = self._clean_task(rem_match.group(1))
            return LLMExtractionOutput(
                intent_category=IntentCategory.EXPLICIT_COMMAND,
                event_type=EventType.CREATE_REMINDER,
                task=task,
                person=person,
                date=date_val,
                time=time_val,
                priority=priority,
                confidence=0.95,
            )

        # 7. Explicit calendar events
        cal_match = re.search(
            r"\b(?:schedule|book|add|set up)\s+(?:a\s+|an\s+)?(meeting|call|event|appointment|session|sync)\b(.*)$",
            original,
            re.IGNORECASE,
        )
        if cal_match:
            rest = cal_match.group(2).strip()
            noun = cal_match.group(1).capitalize()
            title = self._clean_task(f"{noun} {rest}".strip())
            return LLMExtractionOutput(
                intent_category=IntentCategory.EXPLICIT_COMMAND,
                event_type=EventType.CREATE_CALENDAR_EVENT,
                task=title,
                person=person,
                date=date_val,
                time=time_val,
                duration_minutes=duration or 30,
                priority=priority,
                confidence=0.94,
            )

        # 8. Explicit notes
        append_match = re.search(
            r"\b(?:append|add)\s+(?:to\s+)?(?:the\s+|my\s+)?(?:last\s+)?note\s*[:,-]?\s*(.+)$",
            original,
            re.IGNORECASE,
        )
        if append_match:
            content = append_match.group(1).strip(" .")
            return LLMExtractionOutput(
                intent_category=IntentCategory.EXPLICIT_COMMAND,
                event_type=EventType.APPEND_NOTE,
                task=content,
                notes=content,
                confidence=0.92,
            )

        note_match = re.search(
            r"\b(?:take a note|set a note|add a note|note down|save a note|make a note|jot down|note that|remember this)\s*(?:in that|to that|about it|that|:|,|-)?\s*(.+)$",
            original,
            re.IGNORECASE,
        )
        if note_match:
            content = note_match.group(1).strip(" .")
            return LLMExtractionOutput(
                intent_category=IntentCategory.EXPLICIT_COMMAND,
                event_type=EventType.CREATE_NOTE,
                task=content[:80],
                notes=content,
                person=person,
                confidence=0.94,
            )

        # 9. Explicit tasks / to-dos
        task_match = re.search(
            r"\b(?:add|create)\s+(?:an?\s+)?(?:new\s+)?(?:urgent\s+|high priority\s+)?(?:task|to-?do|todo)\s*(?:to|:|-)?\s*(.+)$",
            original,
            re.IGNORECASE,
        )
        if task_match:
            title = self._clean_task(task_match.group(1))
            return LLMExtractionOutput(
                intent_category=IntentCategory.EXPLICIT_COMMAND,
                event_type=EventType.CREATE_TASK,
                task=title,
                person=person,
                date=date_val,
                time=time_val,
                priority=priority,
                confidence=0.94,
            )

        # 10. Potential commitments (ambient / inferred obligations)
        for pat in self._COMMITMENT_PATTERNS:
            c_match = re.search(pat, original, re.IGNORECASE)
            if c_match:
                raw_task = c_match.group(1).strip()
                cleaned = self._clean_task(raw_task)
                is_deadline_task = bool(re.search(r"\b(before|by)\b", raw_task, re.IGNORECASE))
                ev = (
                    EventType.CREATE_TASK
                    if is_deadline_task or (not date_val and not time_val)
                    else EventType.CREATE_REMINDER
                )
                return LLMExtractionOutput(
                    intent_category=IntentCategory.POTENTIAL_COMMITMENT,
                    event_type=ev,
                    task=cleaned,
                    person=person,
                    date=date_val,
                    time=time_val,
                    priority=priority,
                    confidence=0.80,
                    reasoning_brief="Inferred personal commitment — suggest for confirmation.",
                )

        # 11. Default chatter
        return LLMExtractionOutput(
            intent_category=IntentCategory.CHATTER,
            event_type=EventType.NONE,
            confidence=0.88,
            reasoning_brief="No actionable instruction detected.",
        )

    _COMPOUND_SPLIT_RE = re.compile(
        r"\s*(?:;\s*|\b(?:and\s+also|and\s+then|plus)\s+|(?<!\bi\s)\balso\s+|\band\s+(?=(?:i\s+also\s+need|i\s+need\s+to|i\s+should|remind\s+me|set\s+(?:a\s+)?(?:reminder|note)|add\s+(?:a\s+)?(?:note|task|todo|to-do|reminder)|create\s+(?:a\s+)?(?:note|task|todo|to-do|reminder)|take\s+a\s+note|save\s+a\s+note|make\s+a\s+note|note\s+down|note\s+that|jot\s+down|append|schedule|book|set\s+up|delete|remove|cancel|mark|complete)\b))",
        re.IGNORECASE,
    )

    def extract_many(
        self,
        *,
        text: str,
        source_mode: SourceMode,
        now: datetime,
        timezone_name: str,
    ) -> list[LLMExtractionOutput]:
        lower = text.lower()
        # Do not split prompt-injection payloads so the security check catches the whole utterance
        if any(p in lower for p in self._INJECTION_PATTERNS):
            return [
                self.extract(
                    text=text,
                    source_mode=source_mode,
                    now=now,
                    timezone_name=timezone_name,
                )
            ]

        parts = [p.strip(" ,.") for p in self._COMPOUND_SPLIT_RE.split(text) if p and p.strip(" ,.")]
        if len(parts) <= 1:
            return [
                self.extract(
                    text=text,
                    source_mode=source_mode,
                    now=now,
                    timezone_name=timezone_name,
                )
            ]

        results: list[LLMExtractionOutput] = []
        for part in parts:
            # Handle phrasing like "I also need a reminder to ..." -> explicit_command
            normalized_part = re.sub(
                r"^i\s+(?:also\s+)?need\s+(?:a\s+)?reminder\s+(?:to\s+|for\s+)?",
                "remind me to ",
                part,
                flags=re.IGNORECASE,
            )
            normalized_part = re.sub(
                r"^i\s+(?:also\s+)?need\s+to\s+(?:set|add|take|save|make)\s+(?:a\s+)?note\s*",
                "take a note ",
                normalized_part,
                flags=re.IGNORECASE,
            )
            item = self.extract(
                text=normalized_part,
                source_mode=source_mode,
                now=now,
                timezone_name=timezone_name,
            )
            if item.event_type != EventType.NONE or len(parts) == 1:
                results.append(item)

        if not results:
            return [
                self.extract(
                    text=text,
                    source_mode=source_mode,
                    now=now,
                    timezone_name=timezone_name,
                )
            ]
        return results[:6]


def build_provider_chain(settings: Settings) -> list[LLMProvider]:
    """Build ordered fallback chain based on environment config."""
    chain: list[LLMProvider] = []
    if settings.llm_provider == "gemini" and settings.gemini_api_key:
        chain.append(
            GeminiProvider(
                settings.gemini_api_key, settings.gemini_model, settings.llm_timeout_seconds
            )
        )
        if settings.groq_api_key:
            chain.append(
                GroqProvider(
                    settings.groq_api_key, settings.groq_model, settings.llm_timeout_seconds
                )
            )
    elif settings.llm_provider == "groq" and settings.groq_api_key:
        chain.append(
            GroqProvider(
                settings.groq_api_key, settings.groq_model, settings.llm_timeout_seconds
            )
        )
        if settings.gemini_api_key:
            chain.append(
                GeminiProvider(
                    settings.gemini_api_key,
                    settings.gemini_model,
                    settings.llm_timeout_seconds,
                )
            )

    # Always keep RuleBasedProvider as a safe offline fallback so the server never crashes
    chain.append(RuleBasedProvider())
    return chain
