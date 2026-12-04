# House Hunter

An Android app for cataloging the flats you visit while house hunting. Each flat gets its own entry with a GPS location. Photos, videos and text/audio/video notes are captured or imported straight into that entry, and each item is geotagged. Agent-shared media (e.g. from WhatsApp) can be shared into an entry.

The core model (Collection → Entry → Attachments/Notes, with template-defined fields) is generic, so other templates such as an Ideas/Journal can reuse it later.

See [docs/PLAN.md](docs/PLAN.md) for the roadmap and milestone progress.

## Tech
Kotlin · Jetpack Compose (Material 3) · Hilt · Room · Navigation Compose · CameraX · Google Maps/Places · WorkManager + Google Drive backup

## Setup
1. Install Android Studio (with JDK 17+) and the Android SDK (platform 36).
2. Clone the repo and open it in Android Studio. It creates `local.properties` with your `sdk.dir`.
3. *(Needed for the map and place search)* Create `secrets.properties` in the project root:
   ```properties
   MAPS_API_KEY=your-google-cloud-api-key
   ```
   This file is git-ignored. Never commit real keys; `secrets.defaults.properties` holds placeholders.
   In Google Cloud, create an API key, enable **Maps SDK for Android** and **Places API (New)**, and
   restrict the key to this app (package `com.rupeshbhurke.househunter` plus your signing certificate's
   SHA-1) and to those two APIs. Without a key everything else works; the map shows a notice and place
   search is unavailable.
4. *(Needed for Google Drive backup)* Register the app with Google once. Nothing goes in the repo:
   Google recognises the app by its package name and signing certificate.
   1. In [Google Cloud Console](https://console.cloud.google.com/), pick or create a project and
      enable the **Google Drive API** (APIs & Services → Library).
   2. Set up the **OAuth consent screen** (Google Auth Platform → Branding): user type *External*,
      app name "House Hunter", your email. Under **Audience**, leave it in *Testing* and add your
      Google account as a **test user**.
   3. Under **Clients**, create an OAuth client of type **Android**: package
      `com.rupeshbhurke.househunter`, plus the SHA-1 of the certificate that signs your build. For
      debug builds, get it with
      `keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android`.
      A release build signed with a different key needs a second Android client with that key's SHA-1.

   The app only asks for the `drive.file` scope, so it can see the files it creates in a
   "House Hunter Backup" folder and nothing else in your Drive. Until these steps are done, the
   Backup screen says the app isn't set up for Google Drive yet; everything else works.

## Build & test
```bash
./gradlew assembleDebug   # build the debug APK
./gradlew test            # unit tests
./gradlew connectedAndroidTest   # instrumented tests (device/emulator)
```
