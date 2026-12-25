"""Central configuration loaded from environment variables (never hardcoded secrets)."""

from __future__ import annotations

import os
from dataclasses import dataclass, field
from dotenv import load_dotenv

load_dotenv()


@dataclass(frozen=True)
class Settings:
    env: str = field(default_factory=lambda: os.getenv("ENV", "development").lower())
    device_api_token: str = field(
        default_factory=lambda: os.getenv("DEVICE_API_TOKEN", "")
    )
    llm_provider: str = field(
        default_factory=lambda: os.getenv("LLM_PROVIDER", "gemini").lower()
    )
    gemini_api_key: str = field(
        default_factory=lambda: os.getenv("GEMINI_API_KEY", "")
    )
    gemini_model: str = field(
        default_factory=lambda: os.getenv("GEMINI_MODEL", "gemini-2.5-flash")
    )
    groq_api_key: str = field(default_factory=lambda: os.getenv("GROQ_API_KEY", ""))
    groq_model: str = field(
        default_factory=lambda: os.getenv("GROQ_MODEL", "openai/gpt-oss-20b")
    )
    default_timezone: str = field(
        default_factory=lambda: os.getenv("DEFAULT_TIMEZONE", "Asia/Kolkata")
    )
    llm_timeout_seconds: float = field(
        default_factory=lambda: float(os.getenv("LLM_TIMEOUT_SECONDS", "8.0"))
    )
    auto_execute_confidence_threshold: float = field(
        default_factory=lambda: float(
            os.getenv("AUTO_EXECUTE_CONFIDENCE_THRESHOLD", "0.85")
        )
    )
    idempotency_window_seconds: int = field(
        default_factory=lambda: int(os.getenv("IDEMPOTENCY_WINDOW_SECONDS", "300"))
    )
    action_ttl_hours: int = field(
        default_factory=lambda: int(os.getenv("ACTION_TTL_HOURS", "24"))
    )
    backend_db_path: str = field(
        default_factory=lambda: os.getenv("BACKEND_DB_PATH", "pendentai_dev.db")
    )
    # Phase 2 — Local voice pipeline (faster-whisper + ffmpeg + VAD)
    whisper_model: str = field(default_factory=lambda: os.getenv("WHISPER_MODEL", "base"))
    whisper_device: str = field(default_factory=lambda: os.getenv("WHISPER_DEVICE", "cpu"))
    whisper_compute_type: str = field(
        default_factory=lambda: os.getenv("WHISPER_COMPUTE_TYPE", "int8")
    )
    whisper_language: str = field(default_factory=lambda: os.getenv("WHISPER_LANGUAGE", ""))
    max_audio_bytes: int = field(
        default_factory=lambda: int(os.getenv("MAX_AUDIO_BYTES", "10000000"))
    )
    audio_rms_silence_threshold: float = field(
        default_factory=lambda: float(os.getenv("AUDIO_RMS_SILENCE_THRESHOLD", "0.004"))
    )


def get_settings() -> Settings:
    return Settings()
