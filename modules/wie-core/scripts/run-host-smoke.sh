#!/usr/bin/env bash
set -euo pipefail

module_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source_arg="${WIE_SOURCE:-${1:-}}"
if [[ -z "$source_arg" ]]; then
    echo "Usage: WIE_SOURCE=/path/to/mini $0 [path/to/mini]" >&2
    exit 2
fi
if [[ ! -d "$source_arg" ]]; then
    echo "WIE source directory does not exist: $source_arg" >&2
    exit 2
fi
wie_source="$(cd "$source_arg" && pwd)"
if [[ -z "${WIE_SOURCE:-}" ]]; then shift; fi
packages=("$@")
if [[ ${#packages[@]} -eq 0 ]]; then
    packages=("$wie_source/test_data/helloworld_ktf.zip" "$wie_source/test_data/helloworld_lgt.zip")
fi

host_lib="${WIE_HOST_LIB:-}"
if [[ -z "$host_lib" ]]; then
    for candidate in "$wie_source"/target/debug/build/wie_android/*/out/libwie_android.so \
                    "$wie_source"/target/debug/libwie_android.so; do
        if [[ -f "$candidate" ]]; then
            host_lib="$candidate"
            break
        fi
    done
fi
if [[ -z "$host_lib" || ! -f "$host_lib" ]]; then
    echo "No host libwie_android.so found; set WIE_HOST_LIB to its path." >&2
    exit 2
fi
host_lib="$(cd "$(dirname "$host_lib")" && pwd)/$(basename "$host_lib")"
if ! ldd "$host_lib" >/dev/null 2>&1; then
    echo "The selected library is not loadable as a host library: $host_lib" >&2
    echo "This smoke check requires a host Rust build; Android ABI libraries are not supported." >&2
    exit 2
fi

for tool in javac java; do
    if ! command -v "$tool" >/dev/null 2>&1; then
        echo "Required tool not found: $tool" >&2
        exit 2
    fi
done
for fixture in "${packages[@]}"; do
    if [[ ! -f "$fixture" ]]; then
        echo "Required WIE fixture not found: $fixture" >&2
        exit 2
    fi
done

work_dir="$(mktemp -d "${TMPDIR:-/tmp}/wie-host-smoke.XXXXXXXX")"
case "$work_dir" in
    "${TMPDIR:-/tmp}"/wie-host-smoke.*) ;;
    *) echo "Unexpected temporary directory path: $work_dir" >&2; exit 2 ;;
esac
trap 'rm -rf -- "$work_dir"' EXIT
mkdir -p "$work_dir/classes" "$work_dir/data"
javac -d "$work_dir/classes" \
    "$module_dir/src/main/java/com/jjongjjongs/minimobile/NativeBridge.java" \
    "$module_dir/scripts/HostSmoke.java"
java -Dwie.requireFrames="${WIE_REQUIRE_FRAMES:-false}" -Djava.library.path="$(dirname "$host_lib")" \
    -cp "$work_dir/classes" \
    com.nokia.ultra.wie.HostSmoke \
    "$work_dir/data" "${packages[@]}"
