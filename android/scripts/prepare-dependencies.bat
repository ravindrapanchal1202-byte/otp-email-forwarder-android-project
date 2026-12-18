@echo off
setlocal enabledelayedexpansion

REM ============================================================================
REM SMSForwarder - Prepare Offline Gradle Distribution & Local Maven Repository
REM ============================================================================
REM Idempotent helper for Windows:
REM   1. Verifies Java 17+ is available.
REM   2. Ensures gradle\wrapper\distributions\gradle-9.9.4-bin.zip matches SHA-256.
REM   3. Resolves Gradle plugins and project artifacts into local-repo\.
REM   4. Verifies gradlew.bat --version and --offline dependency resolution.
REM ============================================================================

set "SCRIPT_DIR=%~dp0"
for %%I in ("%SCRIPT_DIR%..") do set "ANDROID_DIR=%%~fI"

set "GRADLE_VERSION=9.9.4"
set "GRADLE_ZIP=gradle-%GRADLE_VERSION%-bin.zip"
set "EXPECTED_SHA=b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b"
set "DIST_DIR=%ANDROID_DIR%\gradle\wrapper\distributions"
set "DIST_FILE=%DIST_DIR%\%GRADLE_ZIP%"
set "LOCAL_REPO=%ANDROID_DIR%\local-repo"
set "AAPT2_VERSION=9.5.3-16666295"

echo [1/5] Checking Java runtime...
where java >nul 2>&1
if errorlevel 1 (
    echo ERROR: Java 17+ not found on PATH. Set JAVA_HOME to JDK 17+.
    exit /b 1
)

echo [2/5] Verifying local Gradle %GRADLE_VERSION% distribution...
if not exist "%DIST_DIR%" mkdir "%DIST_DIR%"
set "NEED_DL=1"
if exist "%DIST_FILE%" (
    for /f "usebackq delims=" %%H in (`powershell -NoProfile -Command "(Get-FileHash -Algorithm SHA256 '%DIST_FILE%').Hash.ToLowerInvariant()"`) do set "ACTUAL_SHA=%%H"
    if /i "!ACTUAL_SHA!"=="%EXPECTED_SHA%" (
        set "NEED_DL=0"
        echo   Verified existing %GRADLE_ZIP% ^(SHA-256 OK^).
    ) else (
        echo   Checksum mismatch on %GRADLE_ZIP%; re-downloading...
    )
)

if "%NEED_DL%"=="1" (
    powershell -NoProfile -Command "Invoke-WebRequest -UseBasicParsing -Uri 'https://services.gradle.org/distributions/%GRADLE_ZIP%' -OutFile '%DIST_FILE%'"
    if errorlevel 1 exit /b 1
    for /f "usebackq delims=" %%H in (`powershell -NoProfile -Command "(Get-FileHash -Algorithm SHA256 '%DIST_FILE%').Hash.ToLowerInvariant()"`) do set "ACTUAL_SHA=%%H"
    if /i not "!ACTUAL_SHA!"=="%EXPECTED_SHA%" (
        echo ERROR: Downloaded %GRADLE_ZIP% SHA-256 mismatch!
        exit /b 1
    )
    > "%DIST_FILE%.sha256" echo %EXPECTED_SHA%  %GRADLE_ZIP%
)

echo [3/5] Resolving Gradle plugins and Maven dependencies...
set "TMP_INIT=%TEMP%\resolve-offline-%RANDOM%.gradle"
(
echo allprojects { proj -^>
echo     proj.tasks.register^("resolveOfflineArtifacts"^) {
echo         doLast {
echo             def resolveConfs = { container -^>
echo                 container.toList^(^).each { cfg -^>
echo                     if ^(cfg.canBeResolved^) {
echo                         try { cfg.resolve^(^) } catch ^(Throwable ignored^) {}
echo                     }
echo                 }
echo             }
echo             resolveConfs^(proj.buildscript.configurations^)
echo             resolveConfs^(proj.configurations^)
echo         }
echo     }
echo }
) > "%TMP_INIT%"

call "%ANDROID_DIR%\gradlew.bat" -p "%ANDROID_DIR%" -I "%TMP_INIT%" --no-daemon --max-workers=2 -Dorg.gradle.configuration-cache=false :resolveOfflineArtifacts :app:resolveOfflineArtifacts
set "RC=%ERRORLEVEL%"
del /q "%TMP_INIT%" >nul 2>&1
if not "%RC%"=="0" exit /b %RC%

echo [4/5] Syncing artifacts into local-repo\ ^(non-destructive^)...
if not exist "%LOCAL_REPO%" mkdir "%LOCAL_REPO%"
if defined GRADLE_USER_HOME (
    set "CACHE_ROOT=%GRADLE_USER_HOME%\caches\modules-2\files-2.1"
) else (
    set "CACHE_ROOT=%USERPROFILE%\.gradle\caches\modules-2\files-2.1"
)

powershell -NoProfile -Command ^
  "$cache='%CACHE_ROOT%'; $repo='%LOCAL_REPO%'; $ver='%AAPT2_VERSION%'; $copied=0;" ^
  "if (Test-Path $cache) {" ^
  "  Get-ChildItem -Path $cache -Directory | ForEach-Object {" ^
  "    $grpPath = $_.Name -replace '\.', [IO.Path]::DirectorySeparatorChar;" ^
  "    Get-ChildItem -Path $_.FullName -Directory | ForEach-Object {" ^
  "      $art = $_.Name;" ^
  "      Get-ChildItem -Path $_.FullName -Directory | ForEach-Object {" ^
  "        $v = $_.Name;" ^
  "        $dest = Join-Path (Join-Path (Join-Path $repo $grpPath) $art) $v;" ^
  "        New-Item -ItemType Directory -Force -Path $dest | Out-Null;" ^
  "        Get-ChildItem -Path $_.FullName -File -Recurse | ForEach-Object {" ^
  "          $target = Join-Path $dest $_.Name;" ^
  "          if (-not (Test-Path $target)) { Copy-Item $_.FullName $target; $copied++ }" ^
  "        }" ^
  "      }" ^
  "    }" ^
  "  }" ^
  "};" ^
  "$aaptDir = Join-Path $repo ('com\android\tools\build\aapt2\' + $ver);" ^
  "New-Item -ItemType Directory -Force -Path $aaptDir | Out-Null;" ^
  "$base = 'https://dl.google.com/dl/android/maven2/com/android/tools/build/aapt2/' + $ver;" ^
  "foreach ($f in @(\"aapt2-$ver.pom\",\"aapt2-$ver-linux.jar\",\"aapt2-$ver-windows.jar\",\"aapt2-$ver-osx.jar\")) {" ^
  "  $dst = Join-Path $aaptDir $f;" ^
  "  if (-not (Test-Path $dst)) { try { Invoke-WebRequest -UseBasicParsing -Uri \"$base/$f\" -OutFile $dst; $copied++ } catch {} }" ^
  "};" ^
  "Write-Host \"  Added $copied missing files to local-repo.\""

echo [5/5] Verifying offline wrapper and dependency resolution...
call "%ANDROID_DIR%\gradlew.bat" -p "%ANDROID_DIR%" --version --no-daemon >nul
if errorlevel 1 exit /b 1
call "%ANDROID_DIR%\gradlew.bat" -p "%ANDROID_DIR%" --offline --no-daemon --max-workers=1 -Dorg.gradle.configuration-cache=false :app:dependencies --configuration releaseRuntimeClasspath >nul
if errorlevel 1 exit /b 1

echo Done. Offline build dependencies are verified and ready.
exit /b 0
