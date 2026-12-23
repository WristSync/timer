# WristSync Timer — Roadmap & Feature Ideas

This document tracks candidate features and improvements for future releases of **WristSync Timer** following **v1.0.0**.

> **Scope Note:** Alarm clock functionality is intentionally kept out of scope for WristSync Timer and reserved for a separate future app (**WristSync Alarm**) under the WristSync umbrella.

---

## High-Priority Candidates (v1.1.0)
*Lean, everyday wins with a relatively small implementation footprint.*

- [ ] **Quick "+1 min" / "+5 min" buttons:** Add time on the fly from the active timer card, notification, or ringing screen without stopping and recreating a timer.
- [ ] **Overtime (count-up) after `00:00`:** Once a timer finishes and starts ringing, display elapsed overtime (e.g., `-00:15`, `-00:42`) so you can see how long ago it went off.
- [ ] **Per-timer target device (Watch only / Phone only / Both):** Allow choosing which device rings/vibrates for a given timer or preset (e.g., silent wrist-only tap in meetings or late at night).

---

## Timer Controls
- [ ] **Chained / Multi-step timers:** Link presets in sequence (e.g., `25m Focus -> 5m Break`, or `10m Bake -> 5m Rest`) with a short chime between steps and a full ring at the end.
- [ ] **Auto-repeat toggle:** Automatically restart a timer after it finishes—useful for recurring intervals like stretching, watering, or flipping food.

---

## Smart Ringing & Audio
- [ ] **Auto-silence timeout:** Automatically stop ringing after a configurable duration (e.g., 1, 2, or 5 minutes) to prevent battery drain if a timer goes off unattended.
- [ ] **Custom watch vibration patterns:** Assign distinct haptic patterns per preset (e.g., short-short vs. long pulse) to identify which timer finished without looking at the watch.
- [ ] **Volume ramp-up (crescendo):** Start alarm audio softly and fade up over 5–10 seconds instead of jumping straight to full volume.

---

## Organization & Power-User Extras
- [ ] **Color-coded presets or tags:** Add color accents or categories (e.g., Kitchen, Laundry, Work) to make scanning the phone preset list and Wear OS Tile faster.
- [ ] **Export / Import presets (JSON backup):** Export presets and settings to a local JSON file for easy backup and restore when switching devices.
- [ ] **Android App Shortcuts & Quick Settings Tile:** Long-press the phone app icon or tap a Quick Settings tile to launch top starred presets without opening the app.

---

## Future Umbrella Projects
- **WristSync Alarm:** A dedicated cross-device alarm clock app sharing the same Wear OS Data Layer architecture and design language.