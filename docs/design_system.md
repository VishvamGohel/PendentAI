# PendentAI — Design System (`02 · Warm Alabaster`)

Calm, zero-UI light aesthetic inspired by **Instinct**, tactile paper stationery, and minimalist hardware companions.

## 1. Color Palette

| Token | Hex | Usage |
| --- | --- | --- |
| `Background` | `#F6F4EF` | Warm bone / alabaster app canvas |
| `Surface` | `#FFFEFB` | Ivory cards, bottom pill, search input |
| `SurfaceVariant` | `#EFECE4` | Subtle chips, secondary buttons, segmented track |
| `Border` | `#E3DFD6` | `1dp` hairline card & floating taskbar borders |
| `InkPrimary` | `#181715` | Espresso charcoal headings, body, active nav capsule |
| `InkSecondary` | `#5D5850` | Secondary body / subtle actions |
| `InkMuted` | `#777269` / `#8A847A` | Captions, timestamps, inactive icons |
| `AccentTerracotta` | `#C86D3B` | Active listening indicator, confirm actions |
| `StatusSage` | `#3F7D58` / `#4F8470` | Executed success, ambient calm indicator |
| `StatusDanger` | `#B84233` | Muted / privacy lock / destructive confirm |

## 2. Floating Bottom Taskbar

- **Shape:** Full pill (`RoundedCornerShape(999.dp)`), detached from screen edges.
- **Inset:** `16dp` horizontal, `14dp` bottom above system navigation gesture area.
- **Surface:** Translucent ivory (`rgba(255, 254, 251, 0.86)`) with soft blur (where supported), `1dp` `#E3DFD6` border, and warm soft shadow (`elevation ~ 8–10dp`).
- **Active Item:** Solid espresso charcoal capsule (`#181715`) with crisp ivory icon & tiny label (`#FFFEFB`).
- **Inactive Items:** Muted warm taupe (`#8A847A`).
- **Scroll Clearance:** Every scrollable screen adds `84dp` bottom padding so content glides cleanly underneath the floating pill without hiding the last item.

## 3. Shape & Spacing

- **Cards:** `20dp` rounded corners, `1dp` hairline border (`#E3DFD6`), whisper-light shadow.
- **Buttons & Pills:** Full pill (`999dp`).
- **Screen Horizontal Padding:** `16dp`.
- **Voice Orb:** Sculptural pearl-white frosted circle (`146dp`) with delicate warm shadow and subtle status-colored center LED dot mirroring the future pendant LED.

## 4. Typography

- **Family:** `Inter` / Android `Roboto Flex`
- **Screen Header:** `20sp` SemiBold, tight tracking (`-0.02em`)
- **Card Title:** `14sp` SemiBold
- **Body / Transcript:** `13sp` Regular
- **Metadata / Chips:** `12sp` Medium
