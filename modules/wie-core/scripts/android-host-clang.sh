#!/usr/bin/env bash
# Run ARM-host clang with Android NDK's headers, CRT and runtime libraries.
set -euo pipefail
ndk_root="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
: "${ndk_root:?Set ANDROID_NDK_HOME to the Android NDK directory}"
llvm="$ndk_root/toolchains/llvm/prebuilt/linux-x86_64"
clang="${WIE_HOST_CLANG:-/usr/bin/clang-19}"
linker="${WIE_HOST_LLD:-/usr/bin/ld.lld-19}"
resource="$(printf '%s\n' "$llvm"/lib/clang/* | sort -V | tail -n 1)"
case "$(basename "$0")" in
    *armv7*) triple=armv7a-linux-androideabi23; runtime=arm ;;
    *) triple=aarch64-linux-android23; runtime=aarch64 ;;
esac
exec "$clang" --target="$triple" --sysroot="$llvm/sysroot" \
    -resource-dir="$resource" -L"$resource/lib/linux/$runtime" \
    -fuse-ld="$linker" "$@"
