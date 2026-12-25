# PendentAI — Privacy & Security Specification (v1.0)

## Non-Negotiable Principle

The pendant should understand the user without unnecessarily retaining or exposing everyone's conversations. Every subsystem enforces its own security boundary.

## Three Privacy Boundaries

### 1. Audio Privacy
- Ambient VAD and silence filtering happen **locally** — never stream continuous silence or background chatter.
- Temporary audio buffers live **in memory only** and auto-expire (<= 30 seconds).
- Raw audio is **never saved to disk** by default. Debug recording requires explicit opt-in with a visible warning.
- Cloud LLM APIs receive **only minimal text transcripts** plus required scheduling context (current timestamp, timezone, tool schemas) — never raw audio.

### 2. Agent & Data Privacy
- Personal data lives in an encrypted local SQLite database (**SQLCipher** on Android, encryption key stored in Android Keystore).
- Optional hybrid cloud sync is **disabled by default** and strictly opt-in.
- API credentials (`GEMINI_API_KEY`, `GROQ_API_KEY`) stay server-side in environment variables — **never** inside the Android APK or inside LLM prompts.
- Every tool has explicit, least-privilege permissions (`reminders`, `notes`, `tasks`, `calendar`).
- All action proposals, user decisions, executions, and failures are recorded in an immutable audit log.
- The LLM never receives unrestricted access to filesystems, SMS/messages, shell commands, or OS APIs.

### 3. Physical & Consent Privacy
- Active listening always displays a persistent Android foreground notification and mirrors state on the app orb / pendant LED.
- Immediate one-tap **Mute** (and physical mute control in M3) immediately cuts audio capture.
- Privacy mode disables microphones entirely.
- UX is designed to signal recording clearly to bystanders for consent.

## Threat Model & Mitigations

| Threat | Mitigation |
| --- | --- |
| Voice replay / impersonation | Voice match alone **never** authorizes sensitive actions (deletes, calendar invites, future external messages). Sensitive actions require physical confirmation on the unlocked phone. |
| Prompt injection via speech | LLM outputs strictly typed JSON matching allowlisted tools; the deterministic Python `PolicyEngine` independently enforces permissions, risk level, and confirmation rules. |
| Duplicate action execution | Deterministic SHA-256 `idempotency_key` over normalized user/tool/payload within a configurable deduplication window (default 5 minutes). |
| Third-party bystander command | `third_party` intent classification + ambient mode restricted to non-executing suggestions. |
| Token / key exposure | `X-Device-Token` stored in Android Keystore; constant-time token comparison on backend; log redaction helper strips secrets and raw payloads where sensitive. |
