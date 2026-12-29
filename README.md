# Carrom Aim Guide — Android Port (Kotlin + Jetpack Compose)

Complete native Android port of [balabalaji15/carrom-aim-guide](https://github.com/balabalaji15/carrom-aim-guide) using **Kotlin**, **Jetpack Compose**, **Material 3**, and a **pure Kotlin `carrom-engine` module**.

## Key Advantage on Android
Unlike iOS (which restricts floating overlays), Android allows a **true transparent, touch-through live overlay** above gameplay using:
- **`MediaProjection` + `ImageReader`** (real-time on-device frame capture)
- **`WindowManager` (`TYPE_APPLICATION_OVERLAY` + `FLAG_NOT_TOUCHABLE`)** (hardware-accelerated Canvas overlay)
- **Chain collision & trajectory prediction** (ghost ball, striker deflection, cushion rebounds, secondary/tertiary coin chains, `POT` markers, cut-angle badges)

## Project Structure
```
carrom-aim-guide-android/
├── carrom-engine/    Pure Kotlin physics engine (1:1 port of CarromEngine) + JUnit tests
└── app/              Jetpack Compose UI, on-device detectors, GuidePlan renderer, LiveOverlayService
```

## Screens
1. **Home** — Quick actions for Live Overlay, Screenshot Import, Demo Board, Calibration, and Settings
2. **Aim Assistant** — Interactive board canvas (drag aim handle, drag pieces, tap coins/pockets, fine slider & nudge buttons, **AutoCoach** best shots, playable 60fps `BoardSimulator` shot launch)
3. **Live Overlay** — Real-time `MediaProjection` capture + transparent touch-through floating trajectory overlay
4. **Board Calibration** — Drag 4 corners onto the playing surface with live dashed grid and pocket preview
5. **Settings** — Line color presets, width, opacity, guide length, arrowheads, trajectories, collisions/chains, rebounds (0–3), pocket radius & inset, haptics, reset

## Building
1. Open `carrom-aim-guide-android` in **Android Studio** (JDK 17 + Android SDK 35).
2. Let Gradle sync (wrapper/AGP 8.7.3, Kotlin 2.0.21, Compose BOM 2024.12.01).
3. Run unit tests: `./gradlew :carrom-engine:test` (or right-click `CarromEngineTest` in Android Studio).
4. Run on an Android device (API 26+).

## Disclaimer
All image analysis runs 100% on-device. Independent project; not affiliated with Miniclip.
