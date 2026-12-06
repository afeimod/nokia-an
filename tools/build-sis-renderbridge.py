#!/usr/bin/env python3
"""Build the optional render bridge for the pinned, prebuilt Android EKA core.

Requires Android NDK, matching generated common/configure.h, and EKA public
headers. Missing vendor headers can be supplied with --header-include; no core
library is patched or rebuilt. The bridge is deliberately pinned to the two
core binaries whose public field layouts and exported APIs were reviewed.
"""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path
import platform
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
EKA = ROOT / "runtime/eka/src"
JNI = ROOT / "app/src/main/jniLibs"
CORES = {
    "arm64-v8a": ("aarch64-linux-android23", 2, 183,
        "73797f7a58a2cf8c3b6d9fead79362a71f598d960657fae184dc55e3fc8c8f13"),
    "armeabi-v7a": ("armv7a-linux-androideabi23", 1, 40,
        "aaaae201fc00d43c1d3356a23f0c542104b71aa49177fec311a344b391bfb26c"),
}


def digest(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for block in iter(lambda: f.read(1024 * 1024), b""):
            h.update(block)
    return h.hexdigest()


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ndk", type=Path, required=True)
    parser.add_argument("--config-include", type=Path, required=True,
                        help="Directory containing matching common/configure.h")
    parser.add_argument("--header-include", type=Path, action="append", default=[])
    parser.add_argument("--source", type=Path, default=ROOT / "tools/native/render_bridge.cpp")
    parser.add_argument("--cxx", help="Native clang++; on ARM hosts use clang++-19 or compatible")
    parser.add_argument("--linker", help="Native LLVM linker, e.g. /usr/bin/ld.lld-19")
    parser.add_argument("--report", type=Path)
    args = parser.parse_args()
    toolchain = args.ndk.resolve() / "toolchains/llvm/prebuilt/linux-x86_64"
    sysroot = toolchain / "sysroot"
    if not sysroot.is_dir() or not (args.config_include / "common/configure.h").is_file():
        parser.error("NDK sysroot and matching generated common/configure.h are required")
    if not args.source.is_file():
        parser.error(f"Bridge source does not exist: {args.source}")
    compiler = args.cxx
    if not compiler:
        compiler = (str(toolchain / "bin/clang++") if platform.machine() in ("x86_64", "AMD64")
                    else shutil.which("clang++-19"))
    if not compiler:
        parser.error("Pass --cxx with a native LLVM C++ compiler on this host")
    includes = list((EKA / "emu").glob("*/include")) + [
        EKA / "emu/android/app/src/main/cpp/include", EKA / "external/sqlite3",
        EKA / "external/fmt/include", EKA / "external/spdlog/include",
        EKA / "external/glm", EKA / "external/thread-pool/include",
        args.config_include, *args.header_include,
    ]
    source_content = args.source.read_bytes()
    report = {"source": str(args.source.resolve()),
              "source_sha256": hashlib.sha256(source_content).hexdigest(),
              "api": 23, "abis": {}}
    with tempfile.TemporaryDirectory(prefix="nokia-renderbridge-") as scratch:
        source_snapshot = Path(scratch) / "render_bridge.cpp"
        source_snapshot.write_bytes(source_content)
        abi_probe = Path(scratch) / "reviewed_core_abi.h"
        abi_probe.write_text('''#include <android/state.h>
#include <services/window/screen.h>
using Emu = eka2l1::android::emulator;
using Screen = eka2l1::epoc::screen;
constexpr bool wide = sizeof(void*) == 8;
static_assert(__builtin_offsetof(Emu, symsys) == 0, "system ABI changed");
static_assert(__builtin_offsetof(Emu, winserv) == (wide ? 1064 : 480), "winserv ABI changed");
static_assert(__builtin_offsetof(Emu, debug_mutex) == (wide ? 1136 : 512), "lifecycle mutex ABI changed");
static_assert(__builtin_offsetof(Emu, session_generation) == (wide ? 1128 : 504), "session ABI changed");
static_assert(__builtin_offsetof(Screen, flags_) == (wide ? 448 : 224), "screen flags ABI changed");
static_assert(__builtin_offsetof(Screen, display_scale_factor) == 12, "raster scale ABI changed");
''', encoding="utf-8")
        for abi, (triple, elf_class, machine, core_sha) in CORES.items():
            core = JNI / abi / "libnative-lib.so"
            if not core.is_file() or digest(core) != core_sha:
                raise SystemExit(f"Unreviewed EKA core for {abi}; revalidate its ABI before building")
            output = Path(scratch) / abi / "librenderbridge.so"
            output.parent.mkdir()
            command = [compiler, f"--target={triple}", f"--sysroot={sysroot}",
                       "-resource-dir", str(toolchain / "lib/clang/21"),
                       "-nostdinc++", "-isystem", str(sysroot / "usr/include/c++/v1"),
                       "-std=c++17", "-O2", "-fPIC", "-shared", "-fvisibility=hidden",
                       "-Wno-invalid-offsetof", "-include", str(abi_probe),
                       "-stdlib=libc++", "-rtlib=compiler-rt", "-unwindlib=libunwind",
                       "-Wl,--no-undefined", "-Wl,-soname,librenderbridge.so",
                       "-Wl,-z,max-page-size=16384"]
            if args.linker:
                command.append(f"-fuse-ld={args.linker}")
            if abi == "armeabi-v7a":
                command += ["-march=armv7-a", "-mthumb", "-mfloat-abi=softfp", "-mfpu=neon"]
            for include in includes:
                if include.is_dir():
                    command += ["-I", str(include.resolve())]
            command += [str(source_snapshot), "-L", str((JNI / abi).resolve()),
                        "-l:libnative-lib.so", "-llog", "-landroid", "-ldl", "-o", str(output)]
            subprocess.run(command, check=True, cwd=ROOT)
            header = output.read_bytes()[:20]
            if (header[:4] != b"\x7fELF" or header[4] != elf_class
                    or int.from_bytes(header[18:20], "little") != machine):
                raise SystemExit(f"Unexpected ELF architecture for {abi}")
            target = JNI / abi / "librenderbridge.so"
            if target.resolve().parent != (JNI / abi).resolve():
                raise SystemExit("Output path does not match the intended ABI directory")
            shutil.copy2(output, target)
            report["abis"][abi] = {"file": str(target), "bytes": target.stat().st_size,
                "sha256": digest(target), "core_sha256": core_sha,
                "elf_class": elf_class, "elf_machine": machine, "command": command}
            print(f"Built {abi}: {target.stat().st_size} bytes, SHA-256 {digest(target)}", flush=True)
    if args.report:
        args.report.parent.mkdir(parents=True, exist_ok=True)
        args.report.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
