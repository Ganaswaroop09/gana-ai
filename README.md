# Gana AI – Pipo (Android)

On-demand Android AI voice assistant featuring **Pipo**, built with **Kotlin**, **Jetpack Compose**, and **Material 3**.

> **Current status:** version 1.0.5 (versionCode 6), a working prototype rather than a release build. Pipo runs local voice commands, Gemini chat with an allow-listed action layer, WhatsApp and phone-call flows, the floating overlay, Ask About Screen (overlay and dashboard), in-app search and Spotify control.
> Still missing: any unit or instrumentation tests, and a backend proxy for the Gemini key, which is currently compiled into the app.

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

Requires JDK 17 (or 21) and Android SDK 35. The Gradle wrapper is committed, so a local Gradle install is not needed.

```bash
./gradlew assembleDebug
```

**Firebase is optional for a first build.** `app/google-services.json` is git-ignored, so the `google-services` plugin is applied only when that file exists (see `app/build.gradle.kts`). A clone without it builds and installs, which is what the wrapper and the optional plugin are for. Be aware that the Firebase-backed screens (welcome, sign-in, cloud history) need it: without `google-services.json` there is no Firebase app to talk to, so the app is only usable once you add the file. Add your own `app/google-services.json` to enable them — `firebase/README.md` has the console steps.

**Release builds are never signed with the debug key.** Without `keystore.properties` the release APK is left unsigned, so `./gradlew assembleRelease` produces `app-release-unsigned.apk`. Add `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) to sign it.
