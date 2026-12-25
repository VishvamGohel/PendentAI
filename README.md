# PendentAI

An action-oriented, hybrid-listening AI wearable system — **smartphone-centric, local-first, and privacy-first**.

> **The pendant is the physical interface; the smartphone is the brain.**

Rather than acting as a passive voice recorder or generic chatbot, PendentAI listens deliberately, distinguishes **explicit commands** from **potential commitments** and **ambient chatter**, converts speech into validated structured action requests, and executes approved tasks locally on your phone with a full audit trail.

---

## Project Brief

People lose dozens of small commitments every day — *"I should call the supplier tomorrow"*, *"Schedule a meeting with Rahul at 4 PM"*, *"Save this note about pricing"* — because pulling out a phone breaks focus. PendentAI explores a calmer alternative:

1. **Ambient + Direct Hybrid Listening:** Toggle between active push-to-talk / wake phrase (`"Hey Pendant"`) and a user-controlled ambient mode that **only suggests** inferred commitments and never silently executes them.
2. **Modular AI Intelligence:** Speech passes through a deterministic pipeline (`decode → noise filter → RMS/VAD → faster-whisper → speaker verification → wake phrase → prompt-injection guard → LLM structured extraction → deterministic date guard → policy engine → idempotency check → tool execution`).
3. **Hybrid "Smart Translator + Local Vault" Recall:** Natural-language (and multilingual / Hinglish) questions are parsed by Groq into a deep structured `SearchFilter` JSON. **Zero personal database rows are uploaded to the cloud** — your Android app executes the filter locally against encrypted **SQLCipher** storage and real phone **`CalendarContract.Instances`**.
4. **Hardware-Agnostic MVP First:** Before building custom ESP32-S3 hardware, the Android app implements clean wearable contracts (`AudioSource`, `ButtonEvents`, `LedController`, `DeviceConnection`) so swapping the phone mic for a physical BLE pendant later won't require rewriting the AI engine.

---

## Current Status

- **Milestone 1 (Core Software MVP)** — ✅ Complete (text + multi-command extraction, policy engine, idempotency, audit log, native Android app with Warm Alabaster UI, SQLCipher, real Alarms & Calendar).
- **Milestone 2 (Hybrid Voice & Memory Recall v3)** — ✅ Built & verified on Android hardware (Samsung Galaxy A15 5G):
  - Local `faster-whisper` (`base`, `int8` CPU) voice pipeline + in-memory `ffmpeg` filtering
  - 4-sentence guided speaker enrollment & spectral MFCC voiceprint verification
  - Fuzzy wake-phrase detection (`"Hey Pendant"`, `"Okay Pendant"`)
  - Hybrid LLM-first deep `SearchFilter` JSON + status filtering (`"open"` default) + real `CalendarContract.Instances` reads + honest type-specific empty replies
  - 23/23 backend unit tests passing (`0.314s`)
- **Milestone 3 (Physical Pendant Hardware)** — Planned (`hardware/` reserved for ESP32-S3 + INMP441 I2S mic prototype).

---

## System Architecture

```mermaid
flowchart LR
    subgraph Input["Interface Layer"]
        P["Phone Mic / Future ESP32-S3 Pendant"]
        A["Ambient Service (RAM-only, mute button)"]
    end

    subgraph Backend["Python / FastAPI Perception & Intent"]
        V["ffmpeg 80-7600Hz + RMS + faster-whisper"]
        S["Speaker Verify (MFCC) + Wake Phrase"]
        G["Injection Guard + Date Guard"]
        L["LLM Orchestrator (Groq / Gemini / Offline)"]
        E["Policy Engine + Idempotency + Audit"]
    end

    subgraph Android["Android Client (Local-First Vault)"]
        DB["Room + SQLCipher (Android Keystore AES-256)"]
        CAL["CalendarContract.Instances (Read/Write)"]
        ALM["AlarmManager + Samsung Clock Intent"]
        UI["Jetpack Compose (Warm Alabaster UI)"]
    end

    P --> V
    A --> V
    V --> S --> G --> L --> E
    E -->|Structured Action / SearchFilter JSON| UI
    UI <--> DB
    UI <--> CAL
    UI --> ALM
```

---

## Key Features

### Voice & Intent Pipeline
- **Layered multi-command execution:** Speak compound instructions like *"Remind me to call Rahul tomorrow at 4 PM and also add a note about the deck"* — PendentAI splits them into ordered actions and links related notes (`[Related: ...]`).
- **Deterministic date & safety guards:** Relative dates (`"next Monday"`, `"tomorrow"`, `"yesterday"`) are corrected deterministically after LLM parsing; prompt injections are blocked pre-LLM (`0 ms`).
- **Zero-PyTorch voiceprint enrollment:** A Google-Assistant-style 4-sentence guided enrollment checks audio quality/consistency and stores a spectral MFCC voiceprint.
- **Built-in browser tester UI:** Open `http://localhost:8000/tester` to test voice with either `Local faster-whisper` or Browser STT, tunable silence wait (`1.0s / 1.8s / 2.5s`), and multi-action previews.

### Local-First Recall v3 ("Smart Translator + Local Vault")
- **Deep `SearchFilter` JSON:** Extracts `query_type`, `target_types`, `status_filter`, `priority_filter`, `time_scope`, `date`/`date_start`/`date_end`, `time_of_day`, `time`, `person`, `keywords`, `exclude_keywords`, `sort_by`, `prefer_latest`, `is_briefing`, `limit`, and `empty_reply_hint`.
- **Multilingual ready:** Supports English and Hinglish queries (e.g., *"Mere kal ke meetings batao"*), automatically stripping generic item-type nouns from `keywords` when `target_types` is already scoped so events like `"Sync with Rahul"` still match.
- **Strict status awareness:** Defaults to `status_filter: "open"` so checked-off reminders never pollute active queries — while still returning them when you explicitly ask for completed items.
- **Real calendar integration:** Reads recurring and single events directly from Android `CalendarContract.Instances` and writes only to writable calendars (`CALENDAR_ACCESS_LEVEL >= 500`).
- **Bounded conversational recall:** Clarifying follow-up questions when key slots (like time) are missing, grounded Q&A replies, and a one-tap `"Today"` daily briefing.

### Android App Design (`Warm Alabaster`)
- **Selective Warm Glassmorphism:** Ivory parchment canvas (`#F5F1E9`), terracotta accents (`#C86D3B`), static lightweight radial aura (`WarmAuraBackground`), frosted floating rounded pill taskbar with pending dot, and tactile pearl orb driven by live mic amplitude.
- **Claude Editorial Typography:** Bundled open-source `Newsreader` (serif) + `Inter` (sans), with `Newsreader` labels on the floating taskbar.
- **Four focused screens:**
  - **Home:** Orb interaction, `"Today"` briefing pill, `"Type"` dialog, collapsible timing details, and `Approve | Edit | Skip` confirmation cards.
  - **Activity:** Grouped timeline (`Today` / `Yesterday` / `Earlier`) with edit controls and collapsed ignored/duplicate drawer.
  - **Memory:** Local encrypted Reminders, Tasks, Notes, and Calendar entries with manual `+` creation, animated check-offs, Alarm quick-launch, and Calendar `"Open"`.
  - **Settings:** Silence wait tuning, 4-sentence Voice Profile trainer, and collapsible Developer & Connection controls.

---

## Privacy & Security Boundaries

| Boundary | Guarantee |
| --- | --- |
| **Audio privacy** | Raw audio is processed in RAM only and dropped immediately after STT/verification — zero persistent raw audio saved on disk by default. |
| **Personal memory privacy** | Notes, tasks, reminders, and calendar rows live locally in **Room + SQLCipher** (256-bit key in Android Keystore) and are never sent to cloud LLMs. |
| **Execution safety** | Allowlisted tools only, per-tool permission toggles, explicit user confirmation for ambient/sensitive actions, idempotency dedup window, and immutable audit logs. |
| **Network security** | Android `network_security_config.xml` enforces HTTPS by default and permits cleartext HTTP strictly for local dev hosts (`10.0.2.2`, `127.0.0.1`, `localhost`, and your configured LAN IP). |
| **Physical privacy** | Immediate mute toggle overrides audio processing in both the Android foreground service notification and the backend endpoint. |

---

## Tech Stack

| Layer | Technology |
| --- | --- |
| **Android App** | Kotlin, Jetpack Compose, Material 3 (API 29+, targetSdk 35), Gradle 8.10.2 |
| **Local Encrypted DB** | Room + SQLCipher + Android Keystore (AES-256) |
| **Android Integrations** | `AlarmManager` (exact alarms), `SET_ALARM` (Clock app), `CalendarContract.Instances` |
| **Backend API** | Python 3.13, FastAPI, Pydantic v2, Uvicorn |
| **Local STT & Audio** | `faster-whisper` (`base`, `int8` CPU), `ffmpeg` bandpass filter, numpy/scipy RMS & MFCC voiceprint |
| **LLM Reasoning** | Groq (`openai/gpt-oss-20b`), Gemini (`gemini-2.5-flash` optional), offline `RuleBasedProvider` fallback |
| **Hardware (Planned)** | ESP32-S3, INMP441 I2S MEMS mic, tactile button, RGB LED, BLE / BT audio evaluation |

---

## Repository Structure

```text
PendentAI/
├── README.md
├── docs/
│   ├── architecture.md       # System architecture & boundaries
│   ├── privacy.md            # Security & privacy specifications
│   ├── api.md                # Structured contracts & API docs
│   └── design_system.md      # Warm Alabaster tokens & typography
├── backend/
│   ├── config.py             # Environment settings loader
│   ├── .env.example          # Safe template (never commit .env)
│   ├── requirements.txt
│   ├── api/
│   │   ├── main.py           # FastAPI app & routes
│   │   ├── schemas.py        # Pydantic contracts incl. deep SearchFilter
│   │   └── static/tester.html
│   ├── context/
│   │   ├── date_resolver.py  # Deterministic relative date/time math
│   │   └── search_parser.py  # Offline deep SearchFilter fallback
│   ├── execution/
│   │   ├── policy.py         # Confirmation & permission rules
│   │   ├── idempotency.py    # Duplicate-action protection
│   │   ├── tools.py          # Allowlisted tool executors
│   │   └── store.py          # SQLite dev store & search engine
│   ├── intent/
│   │   └── prompts.py        # Multi-command & multilingual SearchFilter prompts
│   ├── orchestrator/
│   │   ├── llm_adapter.py    # Groq / Gemini / RuleBased providers
│   │   └── orchestrator.py   # Central pipeline coordinator
│   ├── perception/
│   │   ├── pipeline.py       # ffmpeg filter + RMS gate + faster-whisper
│   │   ├── speaker_verify.py # 4-sentence MFCC voiceprint enrollment
│   │   └── wake_phrase.py    # Fuzzy "Hey Pendant" detector
│   ├── security/
│   │   ├── auth.py           # Constant-time X-Device-Token auth
│   │   └── redaction.py      # Secret redaction & prompt-injection guard
│   └── tests/
│       ├── test_intents.py
│       ├── test_milestone2.py
│       ├── benchmark_llm.py
│       └── test_voice_e2e.py
├── mobile/
│   └── app/src/main/java/com/pendentai/
│       ├── hardware/         # Hardware-agnostic contracts & AmbientListeningService
│       ├── data/local/       # Room + SQLCipher entities, DAOs, PreferencesStore
│       ├── data/remote/      # ApiModels & PendentApiClient
│       ├── executors/        # MemorySearchEngine, CalendarExecutor, Alarm, FollowUp
│       ├── theme/            # WarmAlabasterTheme (Newsreader + Inter)
│       └── ui/               # AppViewModel, components/, screens/
└── hardware/
    └── README.md             # Deferred ESP32-S3 hardware notes (Milestone 3)
```

---

## Backend API Reference

All `/v1/*` routes require `X-Device-Token` authentication when `DEVICE_API_TOKEN` is set in `.env`.

| Method | Endpoint | Purpose |
| --- | --- | --- |
| `GET` | `/health` | Public health check (model, providers, enrollment status) |
| `GET` | `/tester` | Browser-based mic & multi-action tester UI |
| `POST` | `/v1/text/process` | Process text command into structured actions or `SearchFilter` |
| `POST` | `/v1/voice/process` | Decode audio → VAD → STT → speaker verify → wake phrase → agent |
| `GET` | `/v1/search` | Read-only backend dev search across stored items |
| `GET` | `/v1/actions` | List pending, executed, ignored, or duplicate action requests |
| `POST` | `/v1/actions/{request_id}/decision` | Approve, edit-and-approve, or reject a pending action |
| `GET` | `/v1/audit` | Retrieve execution & policy audit log |
| `GET` | `/v1/items/{item_type}` | List stored `reminders`, `tasks`, `notes`, or `calendar_events` |
| `GET` | `/v1/speaker/prompts` | Fetch the 4 guided voice enrollment sentences |
| `GET` | `/v1/speaker/profile` | Check current speaker voiceprint enrollment status |
| `POST` | `/v1/speaker/enroll/start` | Start a new speaker enrollment session |
| `POST` | `/v1/speaker/enroll/sample` | Upload one enrollment clip (`step_index`, `audio`) |
| `DELETE` | `/v1/speaker/profile` | Delete the stored voiceprint profile |

---

## Quick Start

### 1. Run the Backend Server (Windows PowerShell)

```powershell
cd backend
python -m venv .venv
.venv\Scripts\Activate.ps1
pip install -r requirements.txt
copy .env.example .env
# Fill in GROQ_API_KEY (or GEMINI_API_KEY) and DEVICE_API_TOKEN in .env
python -m uvicorn api.main:app --host 0.0.0.0 --port 8000
```

> **Optional Voice Dependencies:** For local STT and speaker verification, install `faster-whisper`, `python-multipart`, `numpy`, and `scipy`, and ensure `ffmpeg` is available on `PATH`.

Run the test suite:

```powershell
cd backend
python -m unittest discover -s tests -v
```

### 2. Build & Install the Android App

Requirements: **JDK 17** and **Android SDK 35** (`mobile/local.properties` pointing to your SDK path).

```powershell
cd mobile
.\gradlew.bat assembleDebug --no-daemon
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n com.pendentai/.MainActivity
```

> Connect the phone and PC to the same Wi-Fi network, update the allowed dev host in `mobile/app/src/main/res/xml/network_security_config.xml` if your LAN IP differs, and point the app's **Settings → Developer & Connection** URL to `http://<your-pc-ip>:8000`.

---

## Roadmap

- [x] **Milestone 1:** Software MVP — modular backend, policy engine, audit logs, Android app, real Alarms & Calendar.
- [x] **Milestone 2:** Hybrid voice (`faster-whisper`), 4-sentence speaker enrollment, wake phrase, deep LLM-first `SearchFilter` JSON recall + `CalendarContract.Instances`.
- [ ] **Milestone 2.5 (Refinements):** On-device ONNX Silero VAD (~2 MB), on-device speaker pre-filter, Evening Digest grouping, R8 release shrink (~12–18 MB APK).
- [ ] **Milestone 3:** Physical pendant prototype (ESP32-S3 + INMP441 I2S mic, tactile button, RGB LED, BLE compressed audio vs BT audio evaluation).
- [ ] **Milestone 4:** Custom PCB, circular enclosure, charging dock, power optimization, and pilot testing.

---

## Documentation

- [Architecture Specification](docs/architecture.md)
- [Privacy & Security Specification](docs/privacy.md)
- [API Contract](docs/api.md)
- [Design System](docs/design_system.md)
- [Hardware Notes](hardware/README.md)
