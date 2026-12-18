#!/usr/bin/env bash
# ==============================================================================
# SMSForwarder - Prepare Offline Gradle Distribution & Local Maven Repository
# ==============================================================================
# Idempotent helper for Linux / macOS:
#   1. Verifies Java 17+ is installed.
#   2. Ensures gradle/wrapper/distributions/gradle-9.9.4-bin.zip matches SHA-256.
#   3. Resolves project + plugin artifacts and syncs any missing files into
#      android/local-repo/ without overwriting valid existing artifacts.
#   4. Fetches cross-platform aapt2 artifacts for Linux, Windows, and macOS.
#   5. Verifies ./gradlew --version and offline dependency resolution.
# ==============================================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ANDROID_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"

GRADLE_VERSION="9.9.4"
GRADLE_ZIP="gradle-${GRADLE_VERSION}-bin.zip"
GRADLE_EXPECTED_SHA256="b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b"
DIST_DIR="${ANDROID_DIR}/gradle/wrapper/distributions"
DIST_FILE="${DIST_DIR}/${GRADLE_ZIP}"
LOCAL_REPO="${ANDROID_DIR}/local-repo"
AAPT2_VERSION="9.5.3-16666295"

echo "[1/5] Checking Java runtime..."
if [ -n "${JAVA_HOME:-}" ] && [ -x "${JAVA_HOME}/bin/java" ]; then
  JAVA_BIN="${JAVA_HOME}/bin/java"
else
  JAVA_BIN="$(command -v java || true)"
fi

if [ -z "${JAVA_BIN}" ]; then
  echo "ERROR: Java 17+ not found on PATH or JAVA_HOME."
  exit 1
fi

JAVA_MAJOR="$("${JAVA_BIN}" -version 2>&1 | sed -n 's/.*version "\([0-9]*\).*/\1/p' | head -n 1)"
if [ -z "${JAVA_MAJOR}" ] || [ "${JAVA_MAJOR}" -lt 17 ]; then
  echo "ERROR: Java 17 or newer is required (detected: ${JAVA_MAJOR:-unknown})."
  exit 1
fi
echo "  Using Java ${JAVA_MAJOR} (${JAVA_BIN})"

echo "[2/5] Verifying local Gradle ${GRADLE_VERSION} distribution..."
mkdir -p "${DIST_DIR}"
compute_sha256() {
  if command -v sha256sum >/dev/null 2>&1; then
    sha256sum "$1" | awk '{print $1}'
  else
    shasum -a 256 "$1" | awk '{print $1}'
  fi
}

NEED_DOWNLOAD=1
if [ -f "${DIST_FILE}" ]; then
  ACTUAL_SHA="$(compute_sha256 "${DIST_FILE}")"
  if [ "${ACTUAL_SHA}" = "${GRADLE_EXPECTED_SHA256}" ]; then
    NEED_DOWNLOAD=0
    echo "  Verified existing ${GRADLE_ZIP} (SHA-256 OK)."
  else
    echo "  Checksum mismatch on ${GRADLE_ZIP}; re-downloading..."
  fi
fi

if [ "${NEED_DOWNLOAD}" -eq 1 ]; then
  curl -fSL "https://services.gradle.org/distributions/${GRADLE_ZIP}" -o "${DIST_FILE}"
  ACTUAL_SHA="$(compute_sha256 "${DIST_FILE}")"
  if [ "${ACTUAL_SHA}" != "${GRADLE_EXPECTED_SHA256}" ]; then
    echo "ERROR: Downloaded ${GRADLE_ZIP} SHA-256 mismatch!"
    echo "  Expected: ${GRADLE_EXPECTED_SHA256}"
    echo "  Actual:   ${ACTUAL_SHA}"
    exit 1
  fi
  echo "${GRADLE_EXPECTED_SHA256}  ${GRADLE_ZIP}" > "${DIST_FILE}.sha256"
  echo "  Downloaded and verified ${GRADLE_ZIP}."
fi

echo "[3/5] Resolving Gradle plugins and Maven dependencies..."
TMP_INIT="$(mktemp)"
cleanup() {
  rm -f "${TMP_INIT}"
}
trap cleanup EXIT

cat > "${TMP_INIT}" << 'EOF'
allprojects { proj ->
    proj.tasks.register("resolveOfflineArtifacts") {
        doLast {
            def resolveConfs = { container ->
                container.toList().each { cfg ->
                    if (cfg.canBeResolved) {
                        try {
                            cfg.resolve()
                        } catch (Throwable ignored) {
                            try {
                                cfg.incoming.artifactView { lenient(true) }.artifacts.artifacts
                            } catch (Throwable ignored2) {}
                        }
                    }
                }
            }
            resolveConfs(proj.buildscript.configurations)
            resolveConfs(proj.configurations)
        }
    }
}
EOF

chmod +x "${ANDROID_DIR}/gradlew"
GRADLE_HOME_DIR="${GRADLE_USER_HOME:-${HOME}/.gradle}"
"${ANDROID_DIR}/gradlew" -p "${ANDROID_DIR}" -I "${TMP_INIT}" --no-daemon --max-workers=2 -Dorg.gradle.configuration-cache=false :resolveOfflineArtifacts :app:resolveOfflineArtifacts

echo "[4/5] Syncing artifacts into local-repo/ (non-destructive)..."
mkdir -p "${LOCAL_REPO}"
python3 - "${GRADLE_HOME_DIR}/caches/modules-2/files-2.1" "${LOCAL_REPO}" "${AAPT2_VERSION}" << 'PY'
import os, shutil, sys, urllib.request

cache_root, repo_root, aapt2_ver = sys.argv[1], sys.argv[2], sys.argv[3]
copied = 0

if os.path.isdir(cache_root):
    for group in os.listdir(cache_root):
        g_path = os.path.join(cache_root, group)
        if not os.path.isdir(g_path):
            continue
        group_rel = os.path.join(*group.split("."))
        for artifact in os.listdir(g_path):
            a_path = os.path.join(g_path, artifact)
            if not os.path.isdir(a_path):
                continue
            for version in os.listdir(a_path):
                v_path = os.path.join(a_path, version)
                if not os.path.isdir(v_path):
                    continue
                dest_dir = os.path.join(repo_root, group_rel, artifact, version)
                os.makedirs(dest_dir, exist_ok=True)
                for sha_dir in os.listdir(v_path):
                    s_path = os.path.join(v_path, sha_dir)
                    if not os.path.isdir(s_path):
                        continue
                    for fname in os.listdir(s_path):
                        src = os.path.join(s_path, fname)
                        dst = os.path.join(dest_dir, fname)
                        if os.path.isfile(src) and not os.path.exists(dst):
                            shutil.copy2(src, dst)
                            copied += 1

aapt2_dir = os.path.join(repo_root, "com", "android", "tools", "build", "aapt2", aapt2_ver)
os.makedirs(aapt2_dir, exist_ok=True)
base_url = f"https://dl.google.com/dl/android/maven2/com/android/tools/build/aapt2/{aapt2_ver}"
for fname in [
    f"aapt2-{aapt2_ver}.pom",
    f"aapt2-{aapt2_ver}-linux.jar",
    f"aapt2-{aapt2_ver}-windows.jar",
    f"aapt2-{aapt2_ver}-osx.jar",
]:
    dst = os.path.join(aapt2_dir, fname)
    if not os.path.exists(dst):
        try:
            urllib.request.urlretrieve(f"{base_url}/{fname}", dst)
            copied += 1
        except Exception as exc:
            print(f"  WARN: Could not download {fname}: {exc}")

total = sum(len(files) for _, _, files in os.walk(repo_root))
print(f"  Added {copied} missing files; local-repo/ now holds {total} files.")
PY

echo "[5/5] Verifying offline wrapper and dependency resolution..."
"${ANDROID_DIR}/gradlew" -p "${ANDROID_DIR}" --version --no-daemon >/dev/null
"${ANDROID_DIR}/gradlew" -p "${ANDROID_DIR}" --offline --no-daemon --max-workers=1 -Dorg.gradle.configuration-cache=false :app:dependencies --configuration releaseRuntimeClasspath >/dev/null
echo "Done. Offline build dependencies are verified and ready."
