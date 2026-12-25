"""FastAPI entrypoint for the PendentAI Phase 1 backend."""

from __future__ import annotations

import time
import uuid
from pathlib import Path
from fastapi import Depends, FastAPI, File, Form, HTTPException, Query, UploadFile, status
from fastapi.responses import FileResponse

from api.schemas import (
    ActionDecisionRequest,
    ActionDecisionResponse,
    ActionRequest,
    ActionStatus,
    AuditEvent,
    IntentCategory,
    ProcessResponse,
    SourceMode,
    TextProcessRequest,
    ToolPermissions,
    VoiceStageTimings,
    EventType,
    RiskLevel,
)
from config import get_settings
from context.date_resolver import parse_client_now
from execution.idempotency import compute_idempotency_key
from execution.store import ExecutionStore
from orchestrator.orchestrator import AgentOrchestrator
from perception.pipeline import AudioDecodeError, LocalVoicePipeline, decode_to_pcm16_mono
from perception.speaker_verify import SpeakerVerificationManager
from perception.wake_phrase import detect_wake_phrase
from security.auth import verify_device_token

settings = get_settings()
store = ExecutionStore(settings.backend_db_path)
orchestrator = AgentOrchestrator(settings=settings, store=store)
voice_pipeline = LocalVoicePipeline(settings=settings)
speaker_manager = SpeakerVerificationManager(store=store)

app = FastAPI(
    title="PendentAI Backend API",
    version="0.1.0",
    description="Modular AI perception, policy, and execution engine for PendentAI.",
)

STATIC_DIR = Path(__file__).resolve().parent / "static"


@app.get("/", include_in_schema=False)
@app.get("/tester", include_in_schema=False)
def serve_tester_ui() -> FileResponse:
    return FileResponse(STATIC_DIR / "tester.html")


@app.get("/health")
def health() -> dict:
    profile = speaker_manager.get_profile_status()
    return {
        "status": "ok",
        "version": "0.3.0-m2",
        "env": settings.env,
        "providers": [p.name for p in orchestrator.providers],
        "voice_pipeline": "ready",
        "whisper_model": settings.whisper_model,
        "whisper_loaded": voice_pipeline.is_model_loaded,
        "speaker_enrolled": profile["enrolled"],
        "auth_required": bool(settings.device_api_token),
    }


@app.post(
    "/v1/text/process",
    response_model=ProcessResponse,
    dependencies=[Depends(verify_device_token)],
)
def process_text(req: TextProcessRequest) -> ProcessResponse:
    return orchestrator.process_text(req)


@app.post(
    "/v1/voice/process",
    response_model=ProcessResponse,
    dependencies=[Depends(verify_device_token)],
)
async def process_voice(
    audio: UploadFile = File(...),
    source_mode: SourceMode = Form(default=SourceMode.DIRECT_BUTTON),
    client_timestamp: str | None = Form(default=None),
    timezone: str = Form(default="Asia/Kolkata"),
    language: str | None = Form(default=None),
    mic_muted: bool = Form(default=False),
) -> ProcessResponse:
    t_total_start = time.perf_counter()

    # Privacy boundary: respect mute immediately before touching audio
    if mic_muted:
        now = parse_client_now(client_timestamp, timezone)
        req_id = f"req_{uuid.uuid4().hex[:16]}"
        muted_action = ActionRequest(
            request_id=req_id,
            idempotency_key=compute_idempotency_key("owner", EventType.NONE, None, None, None, None),
            event_type=EventType.NONE,
            source_mode=source_mode,
            intent_category=IntentCategory.CHATTER,
            confidence=1.0,
            risk_level=RiskLevel.LOW,
            requires_confirmation=False,
            confirmation_reason="Microphone is muted (privacy mode active)",
            status=ActionStatus.IGNORED,
            created_at=now.isoformat(),
            expires_at=now.isoformat(),
        )
        return ProcessResponse(
            request_id=req_id,
            transcript="",
            intent_category=IntentCategory.CHATTER,
            llm_provider="privacy_guard",
            latency_ms=0,
            action=muted_action,
            actions=[muted_action],
            voice_timings=VoiceStageTimings(is_silence=True, stt_model=settings.whisper_model),
            message="Ignored (Microphone is muted).",
        )

    raw_bytes = await audio.read(settings.max_audio_bytes + 1)
    if len(raw_bytes) > settings.max_audio_bytes:
        raise HTTPException(
            status_code=status.HTTP_413_REQUEST_ENTITY_TOO_LARGE,
            detail=f"Audio clip exceeds max allowed size ({settings.max_audio_bytes} bytes).",
        )

    try:
        stt_result, voiced_samples = voice_pipeline.transcribe_with_samples(
            raw_bytes, language=language
        )
    except AudioDecodeError as exc:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)
        ) from exc
    finally:
        # Release reference promptly — zero raw audio retained
        del raw_bytes

    if stt_result.is_silence or not stt_result.transcript:
        total_ms = int((time.perf_counter() - t_total_start) * 1000)
        now = parse_client_now(client_timestamp, timezone)
        req_id = f"req_{uuid.uuid4().hex[:16]}"
        silent_action = ActionRequest(
            request_id=req_id,
            idempotency_key=compute_idempotency_key("owner", EventType.NONE, None, None, None, None),
            event_type=EventType.NONE,
            source_mode=source_mode,
            intent_category=IntentCategory.CHATTER,
            confidence=1.0,
            risk_level=RiskLevel.LOW,
            requires_confirmation=False,
            confirmation_reason="No speech detected",
            status=ActionStatus.IGNORED,
            created_at=now.isoformat(),
            expires_at=now.isoformat(),
        )
        return ProcessResponse(
            request_id=req_id,
            transcript="",
            intent_category=IntentCategory.CHATTER,
            llm_provider="vad_silence_gate",
            latency_ms=total_ms,
            action=silent_action,
            actions=[silent_action],
            voice_timings=VoiceStageTimings(
                decode_ms=stt_result.decode_ms,
                vad_ms=stt_result.vad_ms,
                stt_ms=stt_result.stt_ms,
                llm_ms=0,
                total_ms=total_ms,
                audio_duration_s=stt_result.audio_duration_s,
                detected_language=stt_result.detected_language,
                language_probability=stt_result.language_probability,
                stt_model=stt_result.stt_model,
                is_silence=True,
            ),
            message="No speech detected — skipped AI call.",
        )

    # Step 2: Owner speaker verification on the in-memory PCM (then immediately dropped)
    verify_res = speaker_manager.verify(voiced_samples)
    del voiced_samples

    # Step 5: Wake phrase detection ("Hey Pendant, ...")
    wake = detect_wake_phrase(stt_result.transcript)
    effective_text = wake.stripped_text if wake.detected and wake.stripped_text else stt_result.transcript
    effective_mode = source_mode
    if wake.detected and source_mode == SourceMode.AMBIENT and verify_res.verified:
        effective_mode = SourceMode.DIRECT_WAKE

    resp = orchestrator.process_text(
        TextProcessRequest(
            text=effective_text,
            source_mode=effective_mode,
            client_timestamp=client_timestamp,
            timezone=timezone,
            speaker_confidence=verify_res.score,
            permissions=ToolPermissions(mic_muted=False),
        )
    )
    resp.transcript = stt_result.transcript
    resp.wake_detected = wake.detected
    resp.speaker_confidence = verify_res.score
    resp.speaker_verified = verify_res.verified if verify_res.enrolled else None

    total_ms = int((time.perf_counter() - t_total_start) * 1000)
    resp.voice_timings = VoiceStageTimings(
        decode_ms=stt_result.decode_ms,
        vad_ms=stt_result.vad_ms,
        stt_ms=stt_result.stt_ms,
        llm_ms=resp.latency_ms,
        total_ms=total_ms,
        audio_duration_s=stt_result.audio_duration_s,
        detected_language=stt_result.detected_language,
        language_probability=stt_result.language_probability,
        stt_model=stt_result.stt_model,
        is_silence=False,
    )
    resp.latency_ms = total_ms
    return resp


# --- Step 2: Guided 4-sentence speaker enrollment endpoints ---
@app.get(
    "/v1/speaker/prompts",
    dependencies=[Depends(verify_device_token)],
)
def speaker_prompts() -> dict:
    return {"total_steps": 4, "prompts": speaker_manager.get_prompts()}


@app.get(
    "/v1/speaker/profile",
    dependencies=[Depends(verify_device_token)],
)
def speaker_profile() -> dict:
    return speaker_manager.get_profile_status()


@app.post(
    "/v1/speaker/enroll/start",
    dependencies=[Depends(verify_device_token)],
)
def speaker_enroll_start() -> dict:
    return speaker_manager.start_session()


@app.post(
    "/v1/speaker/enroll/sample",
    dependencies=[Depends(verify_device_token)],
)
async def speaker_enroll_sample(
    step_index: int = Form(...),
    audio: UploadFile = File(...),
) -> dict:
    raw = await audio.read(settings.max_audio_bytes + 1)
    if len(raw) > settings.max_audio_bytes:
        raise HTTPException(
            status_code=status.HTTP_413_REQUEST_ENTITY_TOO_LARGE,
            detail="Audio sample exceeds max allowed size.",
        )
    try:
        samples, _ = decode_to_pcm16_mono(raw, noise_filter=True)
    except AudioDecodeError as exc:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)
        ) from exc
    finally:
        del raw

    return speaker_manager.enroll_sample(step_index=step_index, samples=samples)


@app.delete(
    "/v1/speaker/profile",
    dependencies=[Depends(verify_device_token)],
)
def speaker_profile_delete() -> dict:
    return speaker_manager.delete_profile()


# --- Step 4: Read-only personal memory search ---
@app.get(
    "/v1/search",
    dependencies=[Depends(verify_device_token)],
)
def search_memory(
    q: str = Query(min_length=1, max_length=200),
    limit: int = Query(default=10, ge=1, le=50),
) -> dict:
    return {"query": q, "results": store.search_memory(q, limit=limit)}


@app.get(
    "/v1/actions",
    response_model=list[ActionRequest],
    dependencies=[Depends(verify_device_token)],
)
def list_actions(
    action_status: str | None = Query(default=None, alias="status"),
    limit: int = Query(default=50, ge=1, le=200),
) -> list[ActionRequest]:
    return store.list_actions(status=action_status, limit=limit)


@app.post(
    "/v1/actions/{request_id}/decision",
    response_model=ActionDecisionResponse,
    dependencies=[Depends(verify_device_token)],
)
def decide_action(
    request_id: str, req: ActionDecisionRequest
) -> ActionDecisionResponse:
    try:
        return orchestrator.decide_action(request_id, req)
    except KeyError as exc:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND, detail=str(exc)
        ) from exc


@app.get(
    "/v1/audit",
    response_model=list[AuditEvent],
    dependencies=[Depends(verify_device_token)],
)
def list_audit(limit: int = Query(default=100, ge=1, le=500)) -> list[AuditEvent]:
    return store.list_audit(limit=limit)


@app.get(
    "/v1/items/{item_type}",
    dependencies=[Depends(verify_device_token)],
)
def list_items(
    item_type: str, limit: int = Query(default=100, ge=1, le=500)
) -> list[dict]:
    try:
        return store.list_items(item_type, limit=limit)
    except ValueError as exc:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)
        ) from exc
