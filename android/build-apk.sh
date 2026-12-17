#!/usr/bin/env bash
set -euo pipefail

echo "=============================================="
echo " SMS Forwarder - Cloud & Shell Build Script"
echo "=============================================="

# Ensure JAVA_HOME is set or java is on PATH
if ! command -v java &> /dev/null; then
    echo "ERROR: Java 17+ is required. Please install OpenJDK 17."
    exit 1
fi

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

echo "[1/3] Checking Gradle wrapper..."
chmod +x ./gradlew

echo "[2/3] Running automated unit tests..."
./gradlew test

echo "[3/3] Compiling and generating debug APK..."
./gradlew assembleDebug

APK_PATH="app/build/outputs/apk/debug/app-debug.apk"
if [ -f "$APK_PATH" ]; then
    echo "=============================================="
    echo " SUCCESS: APK compiled successfully!"
    echo " Output: $(pwd)/$APK_PATH"
    echo " Size: $(du -h "$APK_PATH" | cut -f1)"
    echo "=============================================="
else
    echo "Build finished, but APK was not found at expected path: $APK_PATH"
    exit 1
fi
