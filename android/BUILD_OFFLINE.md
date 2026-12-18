# Offline Build Guide (`SMSForwarder`)

This Android project vendors the **Gradle Wrapper distribution (`9.9.4`)** and a **project-local Maven repository (`local-repo/`)** so builds can execute cleanly with `--offline` after checkout once host prerequisites (JDK 17+ and Android SDK) are installed.

---

## 1. Vendored Toolchain & Artifacts

| Component | Version / Details | Location |
|---|---|---|
| Gradle Distribution | `9.9.4` (`gradle-9.9.4-bin.zip`, `129 MB`) | `android/gradle/wrapper/distributions/` |
| Distribution SHA-256 | `b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b` | `android/gradle/wrapper/gradle-wrapper.properties` |
| Android Gradle Plugin | `9.5.3` (with built-in Kotlin `2.2.10`) | `android/local-repo/com/android/...` |
| Compose Compiler Plugin | `2.2.10` (`org.jetbrains.kotlin.plugin.compose`) | `android/local-repo/org/jetbrains/kotlin/...` |
| Cross-Platform `aapt2` | `9.5.3-16666295` (`linux`, `windows`, `osx`) | `android/local-repo/com/android/tools/build/aapt2/` |
| Vendored Maven Repository | `733` files (`433 MB`) across `96` groups | `android/local-repo/` |

Repository resolution order configured in `android/settings.gradle.kts` (`pluginManagement` & `dependencyResolutionManagement`):
1. `LocalRepo` (`android/local-repo`)
2. `mavenCentral()`
3. `google()`
4. `gradlePluginPortal()`

---

## 2. Host Prerequisites (Cannot Be Vendored in Git)

The following host binaries depend on your OS/CPU architecture and must be installed once on the build machine:

1. **JDK 17 or newer** (`JAVA_HOME` configured)
2. **Android SDK** (`ANDROID_HOME` configured, or `android/local.properties` with `sdk.dir=...`):
   - `platform-tools`
   - `platforms;android-35` (`compileSdk = 35`, `targetSdk = 35`)
   - `build-tools;36.0.0`

---

## 3. Building Offline After Fresh Clone

Offline mode is **not** forced in `gradle.properties`, so both normal (`./gradlew assembleDebug`) and strictly offline (`./gradlew assembleDebug --offline`) builds work seamlessly.

### Linux / macOS
```bash
cd android
chmod +x gradlew
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk

# Debug APK (offline)
./gradlew assembleDebug --offline

# Unit tests + Debug APK + Release AAB (offline)
./gradlew test assembleDebug bundleRelease --offline
```

### Windows (CMD / PowerShell)
```cmd
cd android
set JAVA_HOME=C:\path\to\jdk-17
set ANDROID_HOME=C:\path\to\android-sdk

gradlew.bat assembleDebug --offline
```

---

## 4. Refreshing Vendored Dependencies After Upgrading Libraries

If you add or bump a dependency/plugin in `android/app/build.gradle.kts` or `android/build.gradle.kts`:

### Linux / macOS
```bash
chmod +x android/scripts/prepare-dependencies.sh
./android/scripts/prepare-dependencies.sh
```

### Windows
```cmd
android\scripts\prepare-dependencies.bat
```

Both scripts are idempotent: they verify `gradle-9.9.4-bin.zip` SHA-256, resolve new dependencies, copy only missing POM/module/JAR/AAR artifacts into `android/local-repo/`, ensure multi-OS `aapt2` binaries remain present, and run an `--offline` verification check.

---

## 5. Git & Git LFS Note (`> 100 MB` File Limit)

Total offline assets add **~562 MB** (`129 MB` Gradle zip + `433 MB` `local-repo/`).
Because `android/gradle/wrapper/distributions/gradle-9.9.4-bin.zip` is **129 MB** (above GitHub's 100 MB single-file push limit), track `.zip` archives under `distributions/` with **Git LFS** before pushing to GitHub:

```bash
git lfs install
git lfs track "android/gradle/wrapper/distributions/*.zip"
git add .gitattributes android/
```

---

## 6. Known Limitations

- **JDK 17 & Android SDK (`platforms;android-35`, `build-tools;36.0.0`)** must exist on the host machine and are not stored in Git.
- **IDE Gradle Sync Variants**: Android Studio may optionally request `-sources.jar` / `-javadoc.jar` when browsing library source offline; core builds (`assembleDebug`, `assembleRelease`, `bundleRelease`, `test`) do not require them.
- **Linux gVisor Sandbox Constraint**: Executing native `aapt2` (`:app:processDebugResources` during full `assembleDebug`) inside restricted gVisor containers can deadlock; execute full APK/AAB packaging on a standard Linux/macOS/Windows host or GitHub Actions runner.
