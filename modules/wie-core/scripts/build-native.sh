#!/usr/bin/env bash
set -euo pipefail

module_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source_arg="${1:-${WIE_SOURCE:-$module_dir/build/wipi-source}}"
python3 "$module_dir/scripts/prepare-native-source.py" "$source_arg"
source_dir="$(cd "$source_arg" && pwd)"
stage_dir="$module_dir/build/native-staging"
mkdir -p "$stage_dir"

# Only the JNI library is an Android target. The workspace's default CLI member
# brings desktop activity/audio dependencies that cannot build as this library.
(
  cd "$source_dir"
  cargo ndk -t arm64-v8a -t armeabi-v7a -P 23 -o "$stage_dir" \
    build --locked --release --lib --package wie_android
)

strip_tool="${WIE_STRIP_TOOL:-}"
if [[ -z "$strip_tool" ]]; then
  for candidate in llvm-strip llvm-strip-19 aarch64-linux-gnu-strip; do
    if command -v "$candidate" >/dev/null 2>&1; then
      strip_tool="$(command -v "$candidate")"
      break
    fi
  done
fi
if [[ -z "$strip_tool" ]]; then
  ndk_root="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
  for candidate in "$ndk_root"/toolchains/llvm/prebuilt/*/bin/llvm-strip; do
    if [[ -x "$candidate" ]]; then strip_tool="$candidate"; break; fi
  done
fi
if [[ -z "$strip_tool" ]]; then
  echo 'Set WIE_STRIP_TOOL to a host-native strip tool supporting both ARM ABIs.' >&2
  exit 1
fi

# stage-native verifies both ELF/JNI outputs before replacing either and records
# their hashes last. Gradle rejects an incomplete or stale pair.
python3 "$module_dir/scripts/stage-native.py" --source "$source_dir" \
  --arm64 "$stage_dir/arm64-v8a/libwie_android.so" \
  --armv7 "$stage_dir/armeabi-v7a/libwie_android.so" --strip-tool "$strip_tool"
