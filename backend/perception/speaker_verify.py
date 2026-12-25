"""Owner speaker verification with a Google-Assistant-style 4-sentence enrollment session.

Privacy guarantee:
- Raw audio is processed purely in RAM and discarded immediately.
- Only a compact L2-normalized numeric voiceprint vector is persisted.

Architecture note:
- Uses a fast, zero-PyTorch numpy/scipy spectral + MFCC embedding extractor (~5 ms CPU).
- Replace `extract_embedding()` with an ONNX ECAPA-TDNN / SpeechBrain encoder later with
  zero API or mobile UI changes.
"""

from __future__ import annotations

import json
import threading
import time
from dataclasses import dataclass
from datetime import datetime, timezone
from typing import Optional

import numpy as np
from scipy.fft import dct

from perception.pipeline import SAMPLE_RATE_HZ, compute_rms, trim_leading_trailing_silence

ENROLLMENT_PROMPTS: list[str] = [
    "Hey Pendant, remind me to call home this evening.",
    "Hey Pendant, schedule a quick meeting tomorrow at ten.",
    "Hey Pendant, take a note about the project budget.",
    "Hey Pendant, add an urgent task to finish my slides.",
]

MIN_VOICED_SECONDS = 0.8
MIN_RMS_ENERGY = 0.008
MAX_CLIP_RATIO = 0.05
CONSISTENCY_MIN_SIM = 0.62
DEFAULT_MATCH_THRESHOLD = 0.70


@dataclass(frozen=True)
class QualityCheckResult:
    ok: bool
    reason: Optional[str] = None
    voiced_seconds: float = 0.0
    rms: float = 0.0


@dataclass(frozen=True)
class VerificationResult:
    enrolled: bool
    score: Optional[float]
    threshold: float
    verified: bool
    reason: Optional[str] = None


def _hz_to_mel(hz: float) -> float:
    return 2595.0 * np.log10(1.0 + hz / 700.0)


def _mel_to_hz(mel: float) -> float:
    return 700.0 * (10.0 ** (mel / 2595.0) - 1.0)


def _build_mel_filterbank(
    n_fft: int = 512, n_mels: int = 26, sample_rate: int = SAMPLE_RATE_HZ
) -> np.ndarray:
    low_mel = _hz_to_mel(80.0)
    high_mel = _hz_to_mel(min(7600.0, sample_rate / 2.0))
    mel_points = np.linspace(low_mel, high_mel, n_mels + 2)
    hz_points = np.array([_mel_to_hz(m) for m in mel_points])
    bins = np.floor((n_fft + 1) * hz_points / sample_rate).astype(int)

    fb = np.zeros((n_mels, n_fft // 2 + 1), dtype=np.float32)
    for m in range(1, n_mels + 1):
        left, center, right = bins[m - 1], bins[m], bins[m + 1]
        if center == left:
            center += 1
        if right == center:
            right += 1
        for k in range(left, min(center, fb.shape[1])):
            fb[m - 1, k] = (k - left) / max(center - left, 1)
        for k in range(center, min(right, fb.shape[1])):
            fb[m - 1, k] = (right - k) / max(right - center, 1)
    return fb


_MEL_FB = _build_mel_filterbank()


def check_sample_quality(samples: np.ndarray) -> QualityCheckResult:
    if samples.size == 0:
        return QualityCheckResult(ok=False, reason="Empty audio clip — please speak clearly.")

    rms = compute_rms(samples)
    if rms < MIN_RMS_ENERGY:
        return QualityCheckResult(
            ok=False,
            reason="Audio was too quiet — hold the phone a little closer and try again.",
            rms=round(rms, 4),
        )

    clip_ratio = float(np.mean(np.abs(samples) >= 0.985))
    if clip_ratio > MAX_CLIP_RATIO:
        return QualityCheckResult(
            ok=False,
            reason="Audio clipped / too loud — step slightly back from the mic and retry.",
            rms=round(rms, 4),
        )

    trimmed = trim_leading_trailing_silence(samples, threshold=0.005)
    voiced_s = trimmed.size / SAMPLE_RATE_HZ
    if voiced_s < MIN_VOICED_SECONDS:
        return QualityCheckResult(
            ok=False,
            reason="Too short — please read the entire sentence aloud.",
            voiced_seconds=round(voiced_s, 2),
            rms=round(rms, 4),
        )

    return QualityCheckResult(ok=True, voiced_seconds=round(voiced_s, 2), rms=round(rms, 4))


def extract_embedding(samples: np.ndarray) -> np.ndarray:
    """Compute an L2-normalized spectral + MFCC speaker voiceprint vector."""
    trimmed = trim_leading_trailing_silence(samples, threshold=0.005)
    if trimmed.size < 400:
        trimmed = samples

    # Pre-emphasis emphasizes formant structure unique to each speaker
    pre = np.append(trimmed[0], trimmed[1:] - 0.97 * trimmed[:-1]).astype(np.float32)

    frame_len = 400  # 25 ms @ 16 kHz
    hop = 160        # 10 ms hop
    n_fft = 512
    if pre.size < frame_len:
        pre = np.pad(pre, (0, frame_len - pre.size))

    n_frames = 1 + (pre.size - frame_len) // hop
    window = np.hanning(frame_len).astype(np.float32)
    frames = np.stack(
        [pre[i * hop : i * hop + frame_len] * window for i in range(n_frames)],
        axis=0,
    )

    mag = np.abs(np.fft.rfft(frames, n=n_fft, axis=1)).astype(np.float32)
    power = (mag ** 2) / n_fft

    mel_spec = np.maximum(power @ _MEL_FB.T, 1e-10)
    log_mel = np.log(mel_spec)

    # 20 MFCCs (skipping c0 energy so volume differences hurt less)
    mfcc = dct(log_mel, type=2, axis=1, norm="ortho")[:, 1:21]
    # Cepstral mean/variance normalization for robustness across mics
    mfcc_cmn = mfcc - np.mean(mfcc, axis=0, keepdims=True)
    delta = np.diff(mfcc_cmn, axis=0, prepend=mfcc_cmn[:1])

    freqs = np.linspace(0.0, SAMPLE_RATE_HZ / 2.0, mag.shape[1], dtype=np.float32)
    mag_sum = np.maximum(np.sum(mag, axis=1), 1e-10)
    centroid = np.sum(mag * freqs, axis=1) / mag_sum
    bandwidth = np.sqrt(
        np.sum(mag * ((freqs - centroid[:, None]) ** 2), axis=1) / mag_sum
    )

    # Stack compact statistics into one speaker vector
    vec = np.concatenate(
        [
            np.mean(mfcc, axis=0),
            np.std(mfcc, axis=0),
            np.mean(np.abs(delta), axis=0),
            np.std(delta, axis=0),
            np.mean(log_mel[:, :12], axis=0),
            np.array(
                [
                    np.mean(centroid) / 4000.0,
                    np.std(centroid) / 4000.0,
                    np.mean(bandwidth) / 4000.0,
                    np.std(bandwidth) / 4000.0,
                ],
                dtype=np.float32,
            ),
        ]
    ).astype(np.float32)

    norm = float(np.linalg.norm(vec))
    return vec / max(norm, 1e-8)


def cosine_similarity(a: np.ndarray, b: np.ndarray) -> float:
    na = float(np.linalg.norm(a))
    nb = float(np.linalg.norm(b))
    if na < 1e-8 or nb < 1e-8:
        return 0.0
    # Remap raw cosine [-1, 1] softly onto [0, 1] confidence for readable policy scores
    raw = float(np.dot(a, b) / (na * nb))
    return round(max(0.0, min(1.0, raw)), 4)


class SpeakerVerificationManager:
    """Manages the 4-sentence guided enrollment session and live verification."""

    def __init__(self, store, user_id: str = "owner") -> None:
        self.store = store
        self.user_id = user_id
        self._lock = threading.Lock()
        self._session_samples: dict[int, np.ndarray] = {}
        self._session_started_at: Optional[float] = None

    def get_prompts(self) -> list[dict]:
        return [
            {"step": i, "text": p} for i, p in enumerate(ENROLLMENT_PROMPTS)
        ]

    def start_session(self) -> dict:
        with self._lock:
            self._session_samples = {}
            self._session_started_at = time.time()
        return {
            "session_active": True,
            "total_steps": len(ENROLLMENT_PROMPTS),
            "prompts": self.get_prompts(),
        }

    def enroll_sample(self, step_index: int, samples: np.ndarray) -> dict:
        if not (0 <= step_index < len(ENROLLMENT_PROMPTS)):
            return {
                "accepted": False,
                "error": f"Invalid step index {step_index}. Expected 0..{len(ENROLLMENT_PROMPTS) - 1}.",
            }

        qc = check_sample_quality(samples)
        if not qc.ok:
            return {
                "accepted": False,
                "step": step_index,
                "error": qc.reason,
                "voiced_seconds": qc.voiced_seconds,
                "rms": qc.rms,
            }

        emb = extract_embedding(samples)
        with self._lock:
            # Check consistency against previously recorded steps in this session
            existing = [v for k, v in self._session_samples.items() if k != step_index]
            if existing:
                avg_existing = np.mean(np.stack(existing, axis=0), axis=0)
                sim = cosine_similarity(emb, avg_existing)
                if sim < CONSISTENCY_MIN_SIM:
                    return {
                        "accepted": False,
                        "step": step_index,
                        "similarity": sim,
                        "error": (
                            f"Voice match too low ({int(sim * 100)}%). "
                            "Make sure the same speaker reads the phrase in a quieter spot."
                        ),
                    }

            self._session_samples[step_index] = emb
            collected = len(self._session_samples)
            completed = collected >= len(ENROLLMENT_PROMPTS)

            if completed:
                ordered = [self._session_samples[i] for i in range(len(ENROLLMENT_PROMPTS))]
                centroid = np.mean(np.stack(ordered, axis=0), axis=0)
                centroid = centroid / max(float(np.linalg.norm(centroid)), 1e-8)

                sims = [cosine_similarity(v, centroid) for v in ordered]
                min_sim = min(sims)
                # Adaptive floor keeps owner matching comfortable while blocking strangers
                threshold = round(max(DEFAULT_MATCH_THRESHOLD, min(0.88, min_sim - 0.12)), 3)
                updated_at = datetime.now(timezone.utc).isoformat()
                self.store.save_speaker_profile(
                    user_id=self.user_id,
                    embedding=centroid.tolist(),
                    threshold=threshold,
                    samples_count=len(ordered),
                    updated_at=updated_at,
                )
                self._session_samples = {}
                return {
                    "accepted": True,
                    "step": step_index,
                    "collected": collected,
                    "total_steps": len(ENROLLMENT_PROMPTS),
                    "completed": True,
                    "threshold": threshold,
                    "consistency_scores": sims,
                    "message": "Voice profile enrolled! Raw audio discarded.",
                }

        return {
            "accepted": True,
            "step": step_index,
            "collected": collected,
            "total_steps": len(ENROLLMENT_PROMPTS),
            "completed": False,
            "voiced_seconds": qc.voiced_seconds,
            "message": f"Step {step_index + 1} saved. Read the next sentence.",
        }

    def get_profile_status(self) -> dict:
        profile = self.store.get_speaker_profile(self.user_id)
        if not profile:
            return {
                "enrolled": False,
                "samples_count": 0,
                "threshold": DEFAULT_MATCH_THRESHOLD,
                "updated_at": None,
                "prompts": self.get_prompts(),
            }
        return {
            "enrolled": True,
            "samples_count": profile["samples_count"],
            "threshold": profile["threshold"],
            "updated_at": profile["updated_at"],
            "prompts": self.get_prompts(),
        }

    def delete_profile(self) -> dict:
        with self._lock:
            self._session_samples = {}
        self.store.delete_speaker_profile(self.user_id)
        return {"deleted": True, "enrolled": False}

    def verify(self, samples: np.ndarray) -> VerificationResult:
        profile = self.store.get_speaker_profile(self.user_id)
        if not profile:
            return VerificationResult(
                enrolled=False,
                score=None,
                threshold=DEFAULT_MATCH_THRESHOLD,
                verified=True,
                reason="No voice profile enrolled yet",
            )

        ref = np.array(profile["embedding"], dtype=np.float32)
        threshold = float(profile["threshold"])
        probe = extract_embedding(samples)
        score = cosine_similarity(probe, ref)
        verified = score >= threshold
        return VerificationResult(
            enrolled=True,
            score=score,
            threshold=threshold,
            verified=verified,
            reason=None if verified else f"Speaker match {int(score * 100)}% below threshold {int(threshold * 100)}%",
        )
