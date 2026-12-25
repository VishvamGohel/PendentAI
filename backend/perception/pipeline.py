"""Local voice processing pipeline (Phase 2) — zero persistent raw audio.

Stages:
  01. In-memory decode & noise filter (ffmpeg stdin->stdout -> 16 kHz mono s16le PCM)
      Applies highpass=80 Hz + lowpass=7600 Hz to cut rumble, AC hum, and high hiss.
  02. Fast energy silence gate (numpy RMS check before waking Whisper)
  03. Local Speech-to-Text with built-in Silero VAD (faster-whisper, int8 CPU default)
"""

from __future__ import annotations

import logging
import shutil
import subprocess
import threading
import time
from dataclasses import dataclass
from typing import Optional

import numpy as np

from config import Settings

logger = logging.getLogger(__name__)

SAMPLE_RATE_HZ = 16_000


class AudioDecodeError(ValueError):
    """Raised when incoming audio bytes cannot be decoded by ffmpeg."""


@dataclass
class TranscriptionResult:
    transcript: str
    decode_ms: int
    vad_ms: int
    stt_ms: int
    audio_duration_s: float
    rms_energy: float
    detected_language: Optional[str]
    language_probability: Optional[float]
    stt_model: str
    is_silence: bool


def decode_to_pcm16_mono(audio_bytes: bytes, *, noise_filter: bool = True) -> tuple[np.ndarray, int]:
    """Decode arbitrary audio bytes to normalized float32 mono 16 kHz array IN MEMORY.

    Uses ffmpeg stdin/stdout pipes so zero raw audio bytes are ever written to disk.
    """
    if not audio_bytes:
        raise AudioDecodeError("Audio payload is empty.")
    if not shutil.which("ffmpeg"):
        raise AudioDecodeError("ffmpeg is not installed or not on PATH.")

    cmd = ["ffmpeg", "-hide_banner", "-loglevel", "error", "-i", "pipe:0"]
    if noise_filter:
        cmd.extend(["-af", "highpass=f=80,lowpass=f=7600"])
    cmd.extend(
        [
            "-ac",
            "1",
            "-ar",
            str(SAMPLE_RATE_HZ),
            "-f",
            "s16le",
            "pipe:1",
        ]
    )

    t0 = time.perf_counter()
    try:
        proc = subprocess.run(
            cmd,
            input=audio_bytes,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            timeout=20,
            check=False,
        )
    except subprocess.TimeoutExpired as exc:
        raise AudioDecodeError("Audio decode timed out.") from exc

    decode_ms = int((time.perf_counter() - t0) * 1000)
    if proc.returncode != 0 or not proc.stdout:
        stderr_hint = proc.stderr.decode("utf-8", errors="ignore").strip()[:200]
        raise AudioDecodeError(f"Could not decode audio: {stderr_hint or 'empty PCM output'}")

    pcm_i16 = np.frombuffer(proc.stdout, dtype=np.int16)
    samples = pcm_i16.astype(np.float32) / 32768.0
    return samples, decode_ms


def compute_rms(samples: np.ndarray) -> float:
    if samples.size == 0:
        return 0.0
    return float(np.sqrt(np.mean(np.square(samples, dtype=np.float32))))


def trim_leading_trailing_silence(
    samples: np.ndarray,
    *,
    frame_ms: int = 30,
    threshold: float = 0.004,
    pad_ms: int = 180,
) -> np.ndarray:
    """Trim dead air at start/end while keeping a small speech pad for clean recognition."""
    if samples.size == 0:
        return samples
    frame_len = max(int(SAMPLE_RATE_HZ * frame_ms / 1000), 1)
    n_frames = samples.size // frame_len
    if n_frames == 0:
        return samples

    framed = samples[: n_frames * frame_len].reshape(n_frames, frame_len)
    rms_per_frame = np.sqrt(np.mean(np.square(framed, dtype=np.float32), axis=1))
    voiced = np.where(rms_per_frame >= threshold)[0]
    if voiced.size == 0:
        return np.empty(0, dtype=np.float32)

    pad_samples = int(SAMPLE_RATE_HZ * pad_ms / 1000)
    start = max(int(voiced[0]) * frame_len - pad_samples, 0)
    end = min(int(voiced[-1] + 1) * frame_len + pad_samples, samples.size)
    return samples[start:end]


class LocalVoicePipeline:
    """Thread-safe lazy loader around faster-whisper + in-memory ffmpeg preprocessing."""

    def __init__(self, settings: Settings) -> None:
        self.settings = settings
        self._model = None
        self._lock = threading.Lock()

    @property
    def is_model_loaded(self) -> bool:
        return self._model is not None

    def _get_model(self):
        if self._model is not None:
            return self._model
        with self._lock:
            if self._model is None:
                from faster_whisper import WhisperModel

                logger.info(
                    "Loading faster-whisper model='%s' device='%s' compute='%s'",
                    self.settings.whisper_model,
                    self.settings.whisper_device,
                    self.settings.whisper_compute_type,
                )
                self._model = WhisperModel(
                    self.settings.whisper_model,
                    device=self.settings.whisper_device,
                    compute_type=self.settings.whisper_compute_type,
                )
        return self._model

    def preload(self) -> None:
        """Warm up the model once so the first user utterance stays fast."""
        self._get_model()

    def transcribe(
        self,
        audio_bytes: bytes,
        *,
        language: Optional[str] = None,
    ) -> TranscriptionResult:
        result, _ = self.transcribe_with_samples(audio_bytes, language=language)
        return result

    def transcribe_with_samples(
        self,
        audio_bytes: bytes,
        *,
        language: Optional[str] = None,
    ) -> tuple[TranscriptionResult, np.ndarray]:
        # Stage 01: decode + gentle bandpass noise filter in memory
        samples, decode_ms = decode_to_pcm16_mono(audio_bytes, noise_filter=True)
        audio_duration_s = round(samples.size / SAMPLE_RATE_HZ, 2)

        # Stage 02: fast RMS energy gate + dead-air trim
        t_vad = time.perf_counter()
        rms = compute_rms(samples)
        trimmed = trim_leading_trailing_silence(
            samples, threshold=self.settings.audio_rms_silence_threshold
        )
        vad_ms = int((time.perf_counter() - t_vad) * 1000)

        if trimmed.size == 0 or rms < self.settings.audio_rms_silence_threshold:
            return (
                TranscriptionResult(
                    transcript="",
                    decode_ms=decode_ms,
                    vad_ms=vad_ms,
                    stt_ms=0,
                    audio_duration_s=audio_duration_s,
                    rms_energy=round(rms, 5),
                    detected_language=None,
                    language_probability=None,
                    stt_model=self.settings.whisper_model,
                    is_silence=True,
                ),
                np.empty(0, dtype=np.float32),
            )

        # Stage 03: local faster-whisper transcription (Silero VAD enabled)
        model = self._get_model()
        lang_hint = (language if language is not None else self.settings.whisper_language).strip() or None
        t_stt = time.perf_counter()
        try:
            segments, info = model.transcribe(
                trimmed,
                language=lang_hint,
                beam_size=1,  # greedy decoding for lowest CPU latency
                vad_filter=True,
                vad_parameters={"min_silence_duration_ms": 400},
                without_timestamps=True,
            )
            text = " ".join(seg.text.strip() for seg in segments if seg.text.strip()).strip()
        except Exception as exc:
            # Graceful fallback if Silero ONNX VAD asset is unavailable
            logger.warning("VAD-filtered transcribe failed (%s); retrying without Silero VAD.", exc)
            segments, info = model.transcribe(
                trimmed,
                language=lang_hint,
                beam_size=1,
                vad_filter=False,
                without_timestamps=True,
            )
            text = " ".join(seg.text.strip() for seg in segments if seg.text.strip()).strip()

        stt_ms = int((time.perf_counter() - t_stt) * 1000)
        return (
            TranscriptionResult(
                transcript=text,
                decode_ms=decode_ms,
                vad_ms=vad_ms,
                stt_ms=stt_ms,
                audio_duration_s=audio_duration_s,
                rms_energy=round(rms, 5),
                detected_language=getattr(info, "language", lang_hint),
                language_probability=(
                    round(float(info.language_probability), 3)
                    if getattr(info, "language_probability", None) is not None
                    else None
                ),
                stt_model=self.settings.whisper_model,
                is_silence=not bool(text),
            ),
            trimmed,
        )
