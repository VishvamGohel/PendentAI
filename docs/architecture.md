# PendentAI — Architecture Specification (v1.0)

## 1. Product Philosophy

PendentAI is an **action-oriented, hybrid-listening AI wearable** rather than a voice recorder or general-purpose chatbot. The smartphone is the primary brain; the pendant (simulated on Android in Milestones 1–2) is the physical interface.

Core engineering challenge: accurately distinguishing between **what the user said**, **what they intended**, and **what they actually want executed**.

## 2. Five Major Subsystems

1. **Wearable Hardware / Virtual Interface** — Microphone, button trigger, RGB LED / status orb, BLE transport (M3), battery health.
2. **Smartphone App & Audio Processing** — Kotlin Android client managing audio capture, ring buffer, foreground service, SQLCipher DB, Android notifications/calendar executors, and 4-screen Compose UI.
3. **AI Intelligence Engine** — Python/FastAPI service coordinating modular perception, intent, context, task, policy, and tool stages with a provider-agnostic LLM adapter (Gemini primary, Groq optional fallback).
4. **Personal Agent & Execution Engine** — Allowlisted tool registry (`reminders`, `notes`, `tasks`, `calendar` in M1), confirmation workflow, idempotency guard, and immutable audit logging.
5. **Security, Memory & Permission Management** — Cross-cutting enforcement across every subsystem; never delegated to the LLM alone.

## 3. Hardware / Software Boundary

The Android app talks to hardware strictly through four interfaces so swapping phone components for a BLE pendant in Milestone 3 requires zero backend or AI changes:

| Interface | Phone Implementation (M1–M2) | Pendant Implementation (M3) |
| --- | --- | --- |
| `AudioSource` | Android `AudioRecord` (16 kHz mono PCM) | BLE/BT compressed audio decoder to 16 kHz PCM |
| `TriggerSource` | On-screen Push-to-Talk (+ wake phrase in M2) | Physical tactile button events |
| `StatusIndicator` | Home screen orb + foreground notification | Addressable RGB LED over BLE |
| `DeviceHealth` | Phone battery + mic permission status | Pendant battery %, RSSI, charging, firmware |

## 4. Hybrid Listening & Permission Asymmetry

| Mode | Trigger | Audio Retention | Default Agent Behavior |
| --- | --- | --- | --- |
| `direct_button` / `direct_wake` | Button press (M1) or wake phrase (M2) | Discarded immediately after processing | Explicit, complete, low-risk commands may auto-execute (configurable) |
| `ambient` | User-enabled toggle (off by default) | In-memory rolling buffer only (<= 30 s) | **Suggestions only** — always requires confirmation |

### Three Intent Categories

| Category | Example | Behavior |
| --- | --- | --- |
| `explicit_command` | "Remind me to call Rahul tomorrow at 10 AM." | Execute if complete, authorized, and low-risk; else confirm |
| `potential_commitment` | "I should call Rahul tomorrow." | Suggest action; never auto-execute |
| `third_party` / `chatter` | "You should call Rahul." | Ignore unless explicitly adopted by owner |

## 5. Modular AI Pipeline

Six lightweight modules coordinated by `Orchestrator`:

1. **Perception** — Packages utterance text, VAD metadata, listening mode, timestamp, and optional speaker score.
2. **Intent** — Classifies intent category (`explicit_command`, `potential_commitment`, `question`, `third_party`, `chatter`).
3. **Context** — Resolves relative dates/times (`"tomorrow"`, `"next Monday"`, `"tonight"`) using explicit client ISO timestamp + timezone (`Asia/Kolkata` default).
4. **Task** — Extracts typed action payload validated by Pydantic.
5. **Policy** — **Pure deterministic Python** enforcing tool allowlist, confidence thresholds (`>= 0.85`), missing-field checks, Calendar confirm-by-default, ambient suggestion-only, and mute/permission flags.
6. **Tool** — Dispatches approved actions to allowlisted executors with idempotency protection and audit logging.

## 6. Voice Processing Pipeline (Phase 2 / M2)

1. Audio acquisition (16 kHz mono PCM)
2. Voice activity detection (`Silero VAD` / `WebRTC VAD`)
3. Noise suppression (`WebRTC` APM)
4. Speaker verification (`SpeechBrain` embeddings — M2; estimates likely speaker, does not separate overlapping speakers)
5. Speech-to-text (`faster-whisper`)
6. Intent classification & orchestration

## 7. Shared Status / LED States

| State | Color / Pattern | Meaning |
| --- | --- | --- |
| `IDLE` | Soft dim white / off | Ready, inactive |
| `AMBIENT` | Slow breathing cyan | Ambient listening enabled locally |
| `LISTENING` | Solid bright blue | Direct command active |
| `THINKING` | Pulsing indigo | Processing speech / intent |
| `CONFIRM` | Warm amber pulse | Action awaiting user approval |
| `SUCCESS` | Brief green flash | Action executed |
| `MUTED` | Solid muted red | Mic disabled (privacy mode) |
| `ERROR` | Double amber/red blink | Backend / mic / network error |

## 8. Milestone 1 Engineering Targets

| Metric | Target |
| --- | --- |
| Direct command recognition | 95%+ in controlled tests |
| Correct intent + slot extraction | 90%+ on golden benchmark |
| False task creation (ambient, M2) | < 1 per 8 hours |
| Direct-command response latency | < 3 seconds after speech ends |
| Duplicate actions executed | 0 |
| Unauthorized sensitive actions | 0 |
| Persistent raw ambient audio | 0 bytes by default |
