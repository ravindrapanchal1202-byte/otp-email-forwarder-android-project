# Encrypted SMS Forwarder v2.3.0 (Destination: +919396308530)

Native Android application that intercepts incoming SMS messages, encrypts them with AES-256-GCM (`SEC-SMS-V2`) and optional SIM lock, and forwards them via cellular SMS strictly to `+919396308530`.

## How to Build the APK & Play Store AAB from This ZIP

### Method 1: Android Studio (Recommended)
1. Extract this ZIP file.
2. Open **Android Studio** -> **Open** -> select the extracted `android` folder.
3. Wait for Gradle Sync to finish (Android SDK 35 + JDK 17).
4. In the top menu, click **Build > Build Bundle(s) / APK(s) > Build APK(s)** (or **Generate Signed App Bundle / APK** for Play Store).
5. Find outputs at:
   - Debug APK: `android/app/build/outputs/apk/debug/app-debug.apk`
   - Release AAB: `android/app/build/outputs/bundle/release/app-release.aab`

### Method 2: Command Line (JDK 17 + Android SDK)
```bash
cd android
chmod +x gradlew
./gradlew test assembleDebug bundleRelease
```
For signed release APKs/AABs, copy `android/keystore.properties.example` to `android/keystore.properties` with your upload keystore credentials and run `./gradlew assembleRelease bundleRelease`.

### Method 3: GitHub Actions (No Local Android Studio Needed)
1. Push the extracted contents (including `.github/workflows/build-apk.yml`) to a GitHub repository.
2. Open the **Actions** tab on GitHub and run **Build SMS Forwarder APK**.
3. Download `sms-forwarder-debug-apk` (and `sms-forwarder-release-aab`) from **Artifacts**.

## Installing & Granting Permissions on Android
1. Uninstall any previous build if switching signing keys.
2. Install `app-debug.apk` (or signed `app-release.apk`) on Android 8.0+ (API 26–35).
3. On first launch, the **Permission Onboarding Screen** prompts for `RECEIVE_SMS`, `SEND_SMS`, and optional `READ_PHONE_STATE` / `POST_NOTIFICATIONS`.
4. **Android 13+ Sideload Note:** If SMS permissions appear grayed out in Android Settings, open App Info -> tap the 3-dot menu (⋮) -> **Allow restricted settings**, then enable SMS permissions.
5. Tap **Enable SMS Forwarding** and choose whether to allow OTP & bank security SMS forwarding to `+919396308530`.
