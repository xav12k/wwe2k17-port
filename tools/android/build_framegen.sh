#!/usr/bin/env bash
# Bloodframe (github.com/ducvd89/bloodframe, MIT; no model is in it) -> out/android/bloodframe/libbloodframe.so
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
. "$(dirname "${BASH_SOURCE[0]}")/env.sh"
need "$NDK_TOOLCHAIN_FILE" "install the NDK"
COMMIT=2eff8c871a7dadc59dc42afd2ebaac9b6c4def79
OUT="$WORK/bloodframe"
SRC="$OUT/src"
mkdir -p "$SRC"
if [ ! -d "$SRC/.git" ]; then
  git init -q "$SRC"
  git -C "$SRC" fetch -q --depth 1 https://github.com/ducvd89/bloodframe "$COMMIT"
  git -C "$SRC" checkout -q FETCH_HEAD
  git -C "$SRC" submodule update -q --init --depth 1 thirdparty/pe-parse thirdparty/volk
fi
python3 "$HERE/bloodframe_memory.py" "$SRC"
cmake -S "$SRC" -B "$OUT/build" -G Ninja -DBLOODFRAME=ON -DBUILD_TESTING=OFF "-DCMAKE_TOOLCHAIN_FILE=$NDK_TOOLCHAIN_FILE" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-29 -DANDROID_STL=c++_static -DCMAKE_BUILD_TYPE=Release \
  "-DCMAKE_SHARED_LINKER_FLAGS=-Wl,-z,max-page-size=16384"
cmake --build "$OUT/build" --target bloodframe -j "$JOBS"
cp "$(find "$OUT/build" -name libbloodframe.so | head -1)" "$OUT/libbloodframe.so"
ls -l "$OUT/libbloodframe.so"
