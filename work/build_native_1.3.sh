#!/usr/bin/env bash
# Build nativo USA 1.3 SIN Gradle: CMake + NDK r28c, igual que 1.0.
# Uso: work/build_native_usa_1.3.sh [configure|build|all]
# Salida: work/build/apk-libs/arm64-v8a/{libSssvRecomp.so,libSDL2.so} (stripped)
set -euo pipefail
export TMPDIR=~/workspace/sssv-recompilado-apk/work/tmp
mkdir -p "$TMPDIR"

PROJ=~/workspace/sssv-recompilado-apk
WORK=$PROJ/work
NDK=~/workspace/android-toolchain/android-ndk-r28c
SRC=$PROJ/android-port/host
BUILD=$WORK/build/host-android-1.3
LIBS=$WORK/build/apk-libs-1.3/arm64-v8a
MODE="${1:-all}"

if [ "$MODE" = "configure" ] || [ "$MODE" = "all" ]; then
  echo "== configure 1.3 (USA+EU) =="
  cmake -S "$SRC" -B "$BUILD" -G "Unix Makefiles" \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-30 \
    -DCMAKE_BUILD_TYPE=RelWithDebInfo -DSSSV_RT64=ON \
    > "$WORK/logs/cmake_configure_usa_1_3.log" 2>&1
  echo "configure OK (log: work/logs/cmake_configure_usa_1_3.log)"
fi

if [ "$MODE" = "build" ] || [ "$MODE" = "all" ]; then
  echo "== build 1.3 (-j2) =="
  cmake --build "$BUILD" -j2 > "$WORK/logs/cmake_build_usa_1_3.log" 2>&1
  echo "build OK (log: work/logs/cmake_build_usa_1_3.log)"
  echo "== stage libs =="
  mkdir -p "$LIBS"
  find "$BUILD" -name "libSssvRecomp.so" -o -name "libSDL2.so" | sort
  cp "$(find "$BUILD" -name "libSssvRecomp.so" | head -1)" "$LIBS/"
  cp "$(find "$BUILD" -name "libSDL2.so" | head -1)" "$LIBS/"
  "$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" "$LIBS/libSssvRecomp.so" "$LIBS/libSDL2.so" || true
  ls -la "$LIBS/"
fi
echo "BUILD_NATIVE_USA_1_3_OK"
