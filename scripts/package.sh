#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VERSION="0.9.6"
NAME="sheep-loader-${VERSION}"
RELEASE_DIR="${ROOT}/release/${NAME}"

PC_ONLY=0
if [ "${1:-}" = "--pc-only" ] || [ "${SHEEP_PACKAGE_PC_ONLY:-0}" = "1" ]; then
  PC_ONLY=1
fi

PC_MODULES="sheep-core,sheep-loader,sheep-api,sheep-installer,examples/example-code-mod,examples/example-data-mod,examples/example-mixin-mod"

REQUIRED_LIBS=(
  sponge-mixin-0.15.5.jar
  asm-9.6.jar
  asm-tree-9.6.jar
  asm-commons-9.6.jar
  asm-util-9.6.jar
  asm-analysis-9.6.jar
)
missing=0
for lib in "${REQUIRED_LIBS[@]}"; do
  if [ ! -f "${ROOT}/runtime-libs/${lib}" ]; then
    missing=1
  fi
done
if [ "$missing" = "1" ]; then
  echo "[package] runtime-libs/ is incomplete. runtime-libs jars are not committed to this source repository." >&2
  echo "[package] See docs/BUILDING.md section '获取 runtime-libs/' for the Maven commands to populate:" >&2
  for lib in "${REQUIRED_LIBS[@]}"; do
    [ -f "${ROOT}/runtime-libs/${lib}" ] || echo "[package]   missing runtime-libs/${lib}" >&2
  done
  exit 2
fi

cd "${ROOT}"
MVN="./mvnw"
if [ ! -x "${MVN}" ]; then
  MVN="mvn"
fi
if [ "$PC_ONLY" = "1" ]; then
  echo "[package] PC-only mode: building desktop loader/installer modules only"
  "${MVN}" -q -B -T1 -pl "${PC_MODULES}" -am package
else
  # 1. Build shared core/API/runtime classes and assemble the Android runtime DEX embedded in the patcher.
  "${MVN}" -q -B -pl sheep-mobile-runtime -am compile
  bash scripts/build-mobile-runtime.sh
  # 2. Build all modules (includes sheep-mobile-patcher fat jar and example mods).
  "${MVN}" -q -B package
fi

rm -rf "${RELEASE_DIR}"
mkdir -p "${RELEASE_DIR}/payload/loader" "${RELEASE_DIR}/payload/api" "${RELEASE_DIR}/payload/adapters" "${RELEASE_DIR}/payload/lib" "${RELEASE_DIR}/docs"

cp sheep-installer/target/sheep-installer.jar "${RELEASE_DIR}/sheep-installer.jar"
if [ "$PC_ONLY" != "1" ]; then
  cp sheep-mobile-patcher/target/sheep-mobile-patcher.jar "${RELEASE_DIR}/sheep-mobile-patcher.jar"
fi
cp sheep-loader/target/sheep-agent.jar "${RELEASE_DIR}/payload/loader/sheep-agent.jar"
cp sheep-api/target/sheep-api.jar "${RELEASE_DIR}/payload/api/sheep-api.jar"
cp adapters/*.json "${RELEASE_DIR}/payload/adapters/"
cp runtime-libs/*.jar "${RELEASE_DIR}/payload/lib/"
cp scripts/install.bat scripts/uninstall.bat scripts/install.sh scripts/uninstall.sh "${RELEASE_DIR}/"
chmod +x "${RELEASE_DIR}/install.sh" "${RELEASE_DIR}/uninstall.sh"
cp README.md README.en.md LICENSE LICENSE-CLOSED-SOURCE.md "${RELEASE_DIR}/"
if [ "$PC_ONLY" = "1" ]; then
  for doc in docs/*.md; do
    base="$(basename "$doc")"
    [ "$base" = "MOBILE.md" ] && continue
    [ "$base" = "MOBILE.en.md" ] && continue
    cp "$doc" "${RELEASE_DIR}/docs/"
  done
else
  cp docs/*.md "${RELEASE_DIR}/docs/"
fi
printf '%s\n' "${VERSION}" > "${RELEASE_DIR}/VERSION"

find "${RELEASE_DIR}" -name '*.tmp' -delete

if [ "$PC_ONLY" = "1" ]; then
  python3 scripts/verify-release.py "${RELEASE_DIR}" --pc-only
  ARCHIVE_BASE="sheep-loader-${VERSION}-pc-only"
  SOURCE_PREFIX="sheep-loader-${VERSION}-pc-only"
else
  python3 scripts/verify-release.py "${RELEASE_DIR}"
  ARCHIVE_BASE="sheep-loader-android-${VERSION}"
  SOURCE_PREFIX="sheep-loader-android-${VERSION}"
fi
echo "[package] ${RELEASE_DIR}"

python3 scripts/make_release_archive.py \
  --release-dir release \
  --folder "${NAME}" \
  --binary "${ARCHIVE_BASE}.zip" \
  --source "${ARCHIVE_BASE}-src.zip" \
  --source-prefix "${SOURCE_PREFIX}"
