#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VERSION="0.9.3"
NAME="sheep-loader-${VERSION}"
DIST="${ROOT}/dist/${NAME}"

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

rm -rf "${DIST}"
mkdir -p "${DIST}/payload/loader" "${DIST}/payload/api" "${DIST}/payload/adapters" "${DIST}/payload/lib" "${DIST}/docs"

cp sheep-installer/target/sheep-installer.jar "${DIST}/sheep-installer.jar"
if [ "$PC_ONLY" != "1" ]; then
  cp sheep-mobile-patcher/target/sheep-mobile-patcher.jar "${DIST}/sheep-mobile-patcher.jar"
fi
cp sheep-loader/target/sheep-agent.jar "${DIST}/payload/loader/sheep-agent.jar"
cp sheep-api/target/sheep-api.jar "${DIST}/payload/api/sheep-api.jar"
cp adapters/*.json "${DIST}/payload/adapters/"
cp runtime-libs/*.jar "${DIST}/payload/lib/"
cp scripts/install.bat scripts/uninstall.bat scripts/install.sh scripts/uninstall.sh "${DIST}/"
chmod +x "${DIST}/install.sh" "${DIST}/uninstall.sh"
cp README.md LICENSE LICENSE-CLOSED-SOURCE.md "${DIST}/"
if [ "$PC_ONLY" = "1" ]; then
  for doc in docs/*.md; do
    [ "$(basename "$doc")" = "MOBILE.md" ] && continue
    cp "$doc" "${DIST}/docs/"
  done
else
  cp docs/*.md "${DIST}/docs/"
fi
printf '%s\n' "${VERSION}" > "${DIST}/VERSION"

find "${DIST}" -name '*.tmp' -delete

if [ "$PC_ONLY" = "1" ]; then
  python3 scripts/verify-release.py "${DIST}" --pc-only
  ARCHIVE_BASE="sheep-loader-${VERSION}-pc-only"
  SOURCE_PREFIX="sheep-loader-${VERSION}-pc-only"
else
  python3 scripts/verify-release.py "${DIST}"
  ARCHIVE_BASE="sheep-loader-android-${VERSION}"
  SOURCE_PREFIX="sheep-loader-android-${VERSION}"
fi
echo "[package] ${DIST}"

python3 scripts/make_release_archive.py \
  --dist dist \
  --folder "${NAME}" \
  --binary "${ARCHIVE_BASE}.zip" \
  --source "${ARCHIVE_BASE}-src.zip" \
  --source-prefix "${SOURCE_PREFIX}"
