# Gana AI – Pipo (Android)

On-demand Android AI voice assistant featuring **Pipo**, built with **Kotlin**, **Jetpack Compose**, and **Material 3**.

> **Current status:** **Stage 4.1 Standby Update complete** (live partial speech text, 5s follow-up prompt, YES listens / NO & 10s no-response enter static standby, dynamic installed app launcher, zero Gemini API yet).
> Gemini AI understanding, screen capture, and long-press app shortcut are **not** active yet.

## Stage 1–4.1 Features

- **Target SDK 35 / Compile SDK 35** (`minSdk = 24`).
- **Smart Voice Assistant & Standby Mode (Stage 4.1):** ([`SpeechInputManager`](app/src/main/java/com/ganaai/app/voice/SpeechInputManager.kt), [`SpeechOutputManager`](app/src/main/java/com/ganaai/app/voice/SpeechOutputManager.kt), [`InstalledAppsMatcher`](app/src/main/java/com/ganaai/app/actions/InstalledAppsMatcher.kt), [`VoiceCommandParser`](app/src/main/java/com/ganaai/app/actions/VoiceCommand.kt), [`DeviceActionExecutor`](app/src/main/java/com/ganaai/app/actions/DeviceActionExecutor.kt)):
  - **Live speech transcription bubble** using partial `SpeechRecognizer` results (never repeats the user's command aloud).
  - **Dynamic launch of any installed app** via `ACTION_MAIN` / `CATEGORY_LAUNCHER` (respects Android 11+ `<queries>` without `QUERY_ALL_PACKAGES`), with clarification for similar app names.
  - **5-second wait → follow-up prompt** (*"Can I help you with anything else?"*): **YES** listens again, **NO** or **10 seconds of no response** enters **static standby** (keeps Pipo visible & draggable as a static image with mic, recognition, TTS, and all animations OFF).
  - **Tap Pipo** to wake from standby and listen again; **long-press** for menu (**Voice Assistant**, **Ask About Screen**, **Cancel**, **Dismiss Pipo**).
  - Pipo only hides and stops its service when **Floating Pipo is OFF**, **Cancel / Dismiss Pipo** is selected, notification **Dismiss** is tapped, or a **game is detected** ([`ForegroundGameMonitor`](app/src/main/java/com/ganaai/app/overlay/ForegroundGameMonitor.kt)).
- **Secure In-App Updates** ([`AppUpdateManager`](app/src/main/java/com/ganaai/app/updater/AppUpdateManager.kt)): manual **Settings → Check for Updates** button hosted on Cloudflare Pages (`https://gana-ai-updates.pages.dev/version.json`) with strict HTTPS host verification, SHA-256 checksum check, package/versionCode validation, signing-certificate matching, and `FileProvider` handoff to Android's confirmation installer. Zero background polling.
- **On-Demand Floating Pipo Overlay** ([`PipoOverlayService`](app/src/main/java/com/ganaai/app/overlay/PipoOverlayService.kt), [`FloatingPipoContent`](app/src/main/java/com/ganaai/app/overlay/FloatingPipoContent.kt)): draggable inside safe screen edges with smooth edge snapping, expandable menu (**Voice Assistant**, **Ask About Screen**, **Cancel** to close menu, and **Dismiss Pipo** to stop the service completely), screen-off animation pause, and quiet foreground notification with **Dismiss**.
- **Permissions & Privacy screen** ([`PermissionsScreen`](app/src/main/java/com/ganaai/app/ui/screens/PermissionsScreen.kt)) with live status checks and direct Android Settings controls for Overlay, Microphone, and Notifications, plus screen-capture and OEM battery notes.
- **Quick Settings Tile** ([`PipoTileService`](app/src/main/java/com/ganaai/app/overlay/PipoTileService.kt)) using Android 14/15 `PendingIntent` launch via transparent [`PipoLaunchActivity`](app/src/main/java/com/ganaai/app/overlay/PipoLaunchActivity.kt): opens **Permissions** if overlay permission is missing, or starts/stops `PipoOverlayService` when granted.
- **Modular project structure:** `data/db`, `data/prefs`, `data/repository`, `overlay`, `ui/navigation`, `ui/screens`, plus prepared folders for `ai`, `actions`, `voice`, and `capture`.
- **Room (SQLite) local chat database** ([`GanaDatabase`](app/src/main/java/com/ganaai/app/data/db/GanaDatabase.kt)) supporting real conversation creation, search, delete, and clear-all in **History**.
- **DataStore Preferences** ([`GanaPreferencesRepository`](app/src/main/java/com/ganaai/app/data/prefs/GanaPreferencesRepository.kt)) persisting **Voice Settings** (mute, speech speed, pitch — wired live to the demo reply) and **Pipo Appearance** (idle animation toggle, floating size & snap-to-edge ready for Stage 3).
- **Dashboard bottom navigation:** **Home**, **History**, **Features**, and **Settings**.
- **Standing animated Pipo mascot** preserved unchanged (blinking, eye glances, head tilt/nods, breathing, and lip-synced speaking beak — no sitting animation).

## Protecting Your Gemini API Key (`local.properties`)

1. Copy `local.properties.example` to `local.properties` (already ignored by `.gitignore`).
2. Add your key locally:
   ```properties
   GEMINI_API_KEY=your_real_key_here
   ```
3. `app/build.gradle.kts` exposes it as `BuildConfig.GEMINI_API_KEY` (defaults to `""` when missing so builds still succeed).
4. **No API key field** is shown in Settings yet, and the key is never logged.
5. *Note:* Keeping the key in `local.properties` keeps it out of Git for personal testing; for a public Play Store release, move Gemini calls behind a backend proxy.

## Build

Requires Android SDK 35 and JDK 17/21.

```bash
gradle assembleDebug
```
