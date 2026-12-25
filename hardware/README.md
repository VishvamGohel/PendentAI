# Hardware (Deferred to Milestone 3)

Do **not** commit to a final microcontroller until audio quality, latency, and power draw are benchmarked after Milestones 1 and 2 pass.

## Exploration Checklist (M3)
- Evaluate **ESP32-S3** dev board + **INMP441** I2S MEMS mic + tactile button + WS2812 RGB LED + small LiPo battery.
- **Important transport caveat:** ESP32-S3 supports Wi-Fi and BLE, **not** Bluetooth Classic audio (HFP/A2DP). Benchmark compressed audio over BLE (Opus/ADPCM + jitter buffer + 2M PHY) versus a Bluetooth-audio-capable dual-mode SoC.
- Keep firmware aligned with the four mobile interfaces (`AudioSource`, `TriggerSource`, `StatusIndicator`, `DeviceHealth`).
