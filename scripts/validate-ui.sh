#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

GIT_CMD=(git -c "safe.directory=$REPO_ROOT")

echo "[UI-Guard] Verifying Git repository and baseline commit..."
if ! "${GIT_CMD[@]}" rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  echo "ERROR: Not inside a Git repository at $REPO_ROOT"
  exit 1
fi

BASELINE_FILE="protection/ui-baseline.commit"
MANIFEST_FILE="protection/protected-ui-files.txt"
SHA_FILE="protection/ui-baseline.sha256"

if [[ ! -f "$BASELINE_FILE" || ! -f "$MANIFEST_FILE" || ! -f "$SHA_FILE" ]]; then
  echo "ERROR: Missing protection metadata files under protection/"
  exit 1
fi

BASELINE_COMMIT="$(tr -d '[:space:]' < "$BASELINE_FILE")"
if [[ ! "$BASELINE_COMMIT" =~ ^[0-9a-f]{40}$ ]]; then
  echo "ERROR: Invalid commit SHA in $BASELINE_FILE: $BASELINE_COMMIT"
  exit 1
fi

if ! "${GIT_CMD[@]}" cat-file -e "${BASELINE_COMMIT}^{commit}" 2>/dev/null; then
  echo "ERROR: Baseline commit $BASELINE_COMMIT does not exist in Git history"
  exit 1
fi

if ! "${GIT_CMD[@]}" merge-base --is-ancestor "$BASELINE_COMMIT" HEAD; then
  echo "ERROR: Baseline commit $BASELINE_COMMIT is not an ancestor of HEAD"
  exit 1
fi

echo "[UI-Guard] Checking zero-Java and zero-XML-UI policy..."
JAVA_FILES="$(find app/src -type f -name '*.java')"
if [[ -n "$JAVA_FILES" ]]; then
  echo "ERROR: Prohibited .java source files found:"
  echo "$JAVA_FILES"
  exit 1
fi

PROHIBITED_XML="$(find app/src -type f -name '*.xml' \
  ! -path 'app/src/main/AndroidManifest.xml' \
  ! -path 'app/src/main/res/values/strings.xml' \
  ! -path 'app/src/main/res/xml/*' \
  ! -path 'app/src/main/res/drawable/ic_launcher_*.xml' \
  ! -path 'app/src/main/res/mipmap-anydpi-v26/ic_launcher*.xml')"
if [[ -n "$PROHIBITED_XML" ]]; then
  echo "ERROR: Prohibited UI/layout/anim/values XML files found:"
  echo "$PROHIBITED_XML"
  exit 1
fi

PROTECTED_UI_PATHS=(
  "app/src/main/java/com/example/MainActivity.kt"
  "app/src/main/java/com/example/ui"
  "app/src/main/res/font"
  "app/src/main/res/drawable"
  "app/src/main/res/drawable-xhdpi"
  "app/src/main/res/mipmap-anydpi-v26"
  "app/src/main/res/mipmap-hdpi"
  "app/src/main/res/mipmap-mdpi"
  "app/src/main/res/mipmap-xhdpi"
  "app/src/main/res/mipmap-xxhdpi"
  "app/src/main/res/mipmap-xxxhdpi"
)

echo "[UI-Guard] Checking Git diff against baseline $BASELINE_COMMIT..."
CHANGED_TRACKED="$("${GIT_CMD[@]}" diff --name-only "$BASELINE_COMMIT" -- "${PROTECTED_UI_PATHS[@]}")"
if [[ -n "$CHANGED_TRACKED" ]]; then
  echo "ERROR: Protected UI files modified since baseline $BASELINE_COMMIT:"
  echo "$CHANGED_TRACKED"
  exit 1
fi

UNTRACKED_UI="$("${GIT_CMD[@]}" ls-files --others --exclude-standard -- "${PROTECTED_UI_PATHS[@]}")"
if [[ -n "$UNTRACKED_UI" ]]; then
  echo "ERROR: Untracked files detected inside protected UI paths:"
  echo "$UNTRACKED_UI"
  exit 1
fi

echo "[UI-Guard] Verifying SHA-256 checksums..."
sha256sum -c "$SHA_FILE" >/dev/null

echo "[UI-Guard] All UI protection checks passed (baseline: $BASELINE_COMMIT)."
