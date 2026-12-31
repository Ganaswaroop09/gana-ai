# Gana AI — Firebase Phase 1 Setup Guide

Follow these steps in the **Firebase Console** (https://console.firebase.google.com) before we enable the Firebase Gradle plugin and Auth/Firestore SDKs in code:

## 1. Create a Firebase Project
1. Click **Add project** and name it `Gana AI` (or pick your existing project).
2. Disable or enable Google Analytics (optional).

## 2. Register the Android App
1. Click the **Android** icon.
2. **Android package name:** `com.ganaai.app` *(must match `applicationId` exactly)*.
3. **App nickname:** `Gana AI`.
4. **SHA-1 fingerprint** (needed for Google Sign-In). Read it from the keystore you actually sign with, and keep it out of this file:
   ```bash
   keytool -list -v -keystore <your-keystore>.jks -alias <your-alias>
   # debug key: ~/.android/debug.keystore, alias androiddebugkey, storepass android
   ```
5. Download **`google-services.json`** and place it at `app/google-services.json` in this repository.
   *(Already ignored in `.gitignore` — never commit it to Git.)*

## 3. Enable Firebase Authentication
1. Go to **Build → Authentication → Get started**.
2. Enable **Email/Password** (required for Sign-up, Login, and Forgot Password).
3. *(Optional)* Enable **Google** sign-in and select a support email.

## 4. Create Cloud Firestore Database
1. Go to **Build → Firestore Database → Create database**.
2. Start in **production mode** (locked by default).
3. Choose the region closest to you (e.g., `asia-south1` / Mumbai for India).
4. Paste the contents of `firestore.rules` from this repository into the **Rules** tab and click **Publish**.

## 5. Planned Firestore Data Structure
```
users/{userId}
  - displayName: string
  - email: string
  - createdAt: timestamp
  - preferences: map

users/{userId}/conversations/{conversationId}
  - title: string
  - createdAt: timestamp
  - updatedAt: timestamp

users/{userId}/conversations/{conversationId}/messages/{messageId}
  - role: "user" | "assistant"
  - content: string
  - timestamp: timestamp

users/{userId}/settings/preferences
  - voiceEnabled: boolean
  - voiceType: string ("en-in-assistant-10")
  - accent: string ("en-IN")
  - language: string ("en-IN")
```

## 6. Security Reminder (Gemini API Key)
- Do **not** store `GEMINI_API_KEY` in Firestore, Firebase Remote Config (public), or client APK `BuildConfig` for production.
- Once Auth is working, deploy a **Firebase Cloud Function / Cloud Run backend proxy** that verifies the Firebase ID token (`Authorization: Bearer <token>`) and calls Gemini (`gemini-3.5-flash-lite` + `gemini-3.8-flash-lite-tts`) server-side.
