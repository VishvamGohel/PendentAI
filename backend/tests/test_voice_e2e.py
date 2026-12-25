"""End-to-end Phase 2 smoke test using Windows SAPI speech -> faster-whisper -> AgentOrchestrator.

Zero audio files are kept after the test (the temp WAV is deleted immediately in a finally block).

Usage:
  cd backend
  python tests/test_voice_e2e.py
"""

from __future__ import annotations

import os
import subprocess
import sys
import tempfile
from pathlib import Path

BACKEND_DIR = Path(__file__).resolve().parent.parent
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))

from api.schemas import SourceMode, TextProcessRequest
from config import get_settings
from execution.store import ExecutionStore
from orchestrator.orchestrator import AgentOrchestrator
from perception.pipeline import LocalVoicePipeline

TEST_PHRASE = (
    "Remind me to call Rahul tomorrow at 10 AM and also take a note to review the budget."
)


def synthesize_wav_bytes(text: str) -> bytes:
    fd, wav_path = tempfile.mkstemp(suffix=".wav")
    os.close(fd)
    try:
        ps_script = (
            "Add-Type -AssemblyName System.Speech; "
            "$s = New-Object System.Speech.Synthesis.SpeechSynthesizer; "
            f"$s.SetOutputToWaveFile('{wav_path}'); "
            f"$s.Speak('{text}'); "
            "$s.Dispose()"
        )
        subprocess.run(
            ["powershell", "-NoProfile", "-Command", ps_script],
            check=True,
        )
        return Path(wav_path).read_bytes()
    finally:
        if os.path.exists(wav_path):
            os.remove(wav_path)


def main() -> None:
    print(f"Synthesizing test clip ({len(TEST_PHRASE)} chars)...")
    audio_bytes = synthesize_wav_bytes(TEST_PHRASE)
    print(f"Audio bytes in memory: {len(audio_bytes)} bytes (temp file already deleted)\n")

    settings = get_settings()
    pipe = LocalVoicePipeline(settings)

    print(f"Loading faster-whisper model '{settings.whisper_model}' (downloads once if missing)...")
    pipe.preload()

    print("Running warm transcription...")
    stt = pipe.transcribe(audio_bytes)
    print(f"Transcript   : {stt.transcript!r}")
    print(f"Language     : {stt.detected_language} ({stt.language_probability})")
    print(f"Audio length : {stt.audio_duration_s}s | RMS: {stt.rms_energy}")
    print(f"Decode / VAD / STT: {stt.decode_ms}ms / {stt.vad_ms}ms / {stt.stt_ms}ms\n")

    store = ExecutionStore(":memory:")
    orch = AgentOrchestrator(settings=settings, store=store)
    try:
        resp = orch.process_text(
            TextProcessRequest(
                text=stt.transcript,
                source_mode=SourceMode.DIRECT_BUTTON,
                client_timestamp="2026-12-23T12:27:00+05:30",
                timezone="Asia/Kolkata",
            )
        )
    finally:
        store.close()

    total_ms = stt.decode_ms + stt.vad_ms + stt.stt_ms + resp.latency_ms
    print(f"LLM Provider : {resp.llm_provider} ({resp.latency_ms}ms)")
    print(f"TOTAL LATENCY: {total_ms}ms (target: < 3000ms)")
    print(f"Actions ({len(resp.actions)}):")
    for idx, a in enumerate(resp.actions, 1):
        print(
            f"  #{idx}: {a.event_type.value} | {a.status.value} | "
            f"task={a.task!r} d={a.date} t={a.time} notes={a.notes!r}"
        )


if __name__ == "__main__":
    main()
