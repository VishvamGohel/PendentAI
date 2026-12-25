"""Reusable live LLM benchmark runner against the golden utterances.

Usage:
  cd backend
  python tests/benchmark_llm.py            # runs 10-case representative suite
  python tests/benchmark_llm.py --all      # runs all 50 golden utterances
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

BACKEND_DIR = Path(__file__).resolve().parent.parent
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))

from api.schemas import (
    ActionStatus,
    EventType,
    IntentCategory,
    SourceMode,
    TextProcessRequest,
)
from config import get_settings
from execution.store import ExecutionStore
from orchestrator.orchestrator import AgentOrchestrator
from tests.test_intents import GOLDEN_UTTERANCES, REF_TIME, TZ

REPRESENTATIVE_INDICES = [0, 1, 8, 12, 17, 24, 31, 35, 39, 46, 48]


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--all", action="store_true", help="Run all 50 golden utterances")
    args = parser.parse_args()

    settings = get_settings()
    cases = (
        GOLDEN_UTTERANCES
        if args.all
        else [GOLDEN_UTTERANCES[i] for i in REPRESENTATIVE_INDICES]
    )

    print(f"Provider config: {settings.llm_provider} | Groq model: {settings.groq_model} | Gemini model: {settings.gemini_model}")
    print(f"Running {len(cases)} case(s)...\n")

    passed = 0
    latencies: list[int] = []
    for idx, (text, mode, exp_intent, exp_event, exp_status) in enumerate(cases, 1):
        store = ExecutionStore(":memory:")
        orch = AgentOrchestrator(settings=settings, store=store)
        try:
            resp = orch.process_text(
                TextProcessRequest(
                    text=text,
                    source_mode=mode,
                    client_timestamp=REF_TIME,
                    timezone=TZ,
                )
            )
        finally:
            store.close()

        ok = (
            resp.intent_category == exp_intent
            and resp.action.event_type == exp_event
            and resp.action.status == exp_status
        )
        # Also verify exact "Next Monday" date math
        if "Next Monday" in text and resp.action.date != "2026-12-28":
            ok = False

        passed += int(ok)
        latencies.append(resp.latency_ms)
        tag = "PASS" if ok else "FAIL"
        print(
            f"[{idx:02d}] {tag} | {resp.llm_provider:14s} | {resp.latency_ms:4d}ms | "
            f"{resp.intent_category.value:20s} | {resp.action.event_type.value:21s} | "
            f"{resp.action.status.value:8s} | d={resp.action.date} t={resp.action.time} | {text}"
        )
        if not ok:
            print(
                f"     expected: ({exp_intent.value}, {exp_event.value}, {exp_status.value})"
            )

    avg_ms = sum(latencies) / max(len(latencies), 1)
    print(
        f"\nSCORE: {passed}/{len(cases)} ({passed / len(cases):.0%}) | "
        f"avg latency: {avg_ms:.0f}ms | max: {max(latencies)}ms"
    )


if __name__ == "__main__":
    main()
