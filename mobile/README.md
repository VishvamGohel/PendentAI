# PendentAI — Android Companion App (`mobile/`)

Native **Kotlin + Jetpack Compose + Material 3** companion app using the locked **`02 · Warm Alabaster`** palette and **floating rounded frosted-glass bottom taskbar** ([docs/design_system.md](../docs/design_system.md)).

## Architecture Highlights
- **Thin APK (Stage A):** Zero Python or Whisper models bundled inside the app. Audio clips are recorded strictly in RAM (`PhoneAudioSource`), sent over Wi-Fi/HTTPS to your `backend/` FastAPI server (`faster-whisper` + Groq/Gemini), and discarded immediately.
- **Local-First Encrypted Memory:** Room + **SQLCipher** with a random 256-bit key generated & stored in Android Keystore via `EncryptedSharedPreferences`.
- **Real Phone Executors ("Hands"):**
  - `ReminderNotificationScheduler` — `AlarmManager` + local notification channel
  - `CalendarExecutor` — Android `CalendarContract` event insert/delete
  - `ActionExecutor` — Allowlisted dispatcher with local duplicate guard, Undo, and audit log
- **Hardware-Agnostic Contracts:** `app/src/main/java/com/pendentai/hardware/Contracts.kt` keeps `AudioSource`, `TriggerSource`, `StatusIndicator`, and `DeviceHealth` ready for Milestone 3 BLE pendant drop-in.

> The early standalone interface stub files previously placed under `mobile/audio/` and `mobile/bluetooth/` are superseded by `app/src/main/java/com/pendentai/hardware/Contracts.kt` so Gradle has a single canonical source.

## How to Open & Run (Android Studio)
1. Install **Android Studio** (bundles **JDK 17** and **Android SDK 35**).
2. Open the **`PendentAI/mobile/`** folder in Android Studio and let Gradle sync.
3. Start your Python backend on your PC:
   ```powershell
   cd backend
   python -m uvicorn api.main:app --host 0.0.0.0 --port 8000
   ```
4. In the app's **Prefs** tab:
   - **Android Emulator:** keep `http://10.0.2.2:8000`
   - **Physical Android Phone (same Wi-Fi):** use `http://<your-PC-LAN-IP>:8000` (and add your PC IP to `res/xml/network_security_config.xml` for dev HTTP, or use HTTPS)
   - Paste your `DEVICE_API_TOKEN` from `backend/.env` → tap **Save & Test**.
5. Tap the **pearl orb** on Home and speak!
