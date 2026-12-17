# OTP Email Forwarder (Static Destination: panchal.ravindra@yahoo.com)

Native Android application that intercepts incoming OTP & bank security SMS messages, encrypts them with AES-256-GCM (`SEC-SMS-V2`), and emails them via TLS SMTP to `panchal.ravindra@yahoo.com`.

## How to Build the APK from This ZIP

### Method 1: Android Studio (Recommended)
1. Extract this ZIP file.
2. Open **Android Studio** -> **Open** -> select the extracted `android` folder.
3. Wait for Gradle Sync to finish downloading dependencies (Android SDK 35 + JDK 17).
4. In the top menu, click **Build > Build Bundle(s) / APK(s) > Build APK(s)**.
5. Click **locate** in the notification, or find the APK at:
   `android/app/build/outputs/apk/debug/app-debug.apk`

### Method 2: Command Line (JDK 17 + Android SDK)
```bash
cd android
chmod +x gradlew
./gradlew test assembleDebug
```
On Windows PowerShell/CMD:
```bat
cd android
gradlew.bat test assembleDebug
```
Output APK: `android/app/build/outputs/apk/debug/app-debug.apk`

### Method 3: GitHub Actions (No Local Android Studio Needed)
1. Push the extracted contents (including `.github/workflows/build-apk.yml`) to a GitHub repository.
2. Open the **Actions** tab on GitHub and run **Build SMS Forwarder APK**.
3. Download `sms-forwarder-debug-apk` from the workflow **Artifacts** section.

## Installing & Configuring on Your Phone
1. Copy `app-debug.apk` to your Android phone (Android 8.0+) and tap it to install (allow **Install unknown apps** if prompted). Do NOT install `app-release-unsigned.apk`.
2. If you previously installed an older APK build, uninstall it first so the new build's signing certificate does not conflict.
3. Open **OTP Email Forwarder** -> tap **Configure Email SMTP & App Password** -> enter your Yahoo/Gmail sender and a generated **App Password**.
4. Grant `RECEIVE_SMS` permission (on Android 13+, tap the 3-dot menu in App Info -> **Allow restricted settings** if toggled off) and tap **Enable OTP Email Forwarding**.
