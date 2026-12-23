#!/usr/bin/env python3
"""Build the standalone JLMod M3G runtime for both Android ARM ABIs.

Native Linux x86_64: pass --ndk /path/to/ndk --output /path/to/output.
On ARM Linux, pass --qemu-prefix pointing to an x86_64 glibc root and
--qemu-library-path for any extra x86_64 runtime libraries. Outputs are
not staged into the app automatically.
"""
import argparse
import os
from pathlib import Path
import shlex
import subprocess

ROOT = Path(__file__).resolve().parents[1]
SOURCES = ("CSynchronization.cpp", "m3g_android_java_api.cpp", "src/m3g_core.c",
           "src/m3g_android.cpp", "src/m3g_android_gl.cpp")
ABIS = {"arm64-v8a": "aarch64-linux-android23",
        "armeabi-v7a": "armv7a-linux-androideabi23"}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ndk", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--qemu-prefix", type=Path)
    parser.add_argument("--qemu-library-path", type=Path)
    args = parser.parse_args()
    ndk = args.ndk.resolve() / "toolchains/llvm/prebuilt/linux-x86_64"
    source_root = ROOT / "runtime/jlmod/src/cpp/m3g"
    output = args.output.resolve()
    output.mkdir(parents=True, exist_ok=True)
    runner = []
    if args.qemu_prefix:
        runner = ["qemu-x86_64", "-L", str(args.qemu_prefix.resolve())]
        if args.qemu_library_path:
            runner += ["-E", "LD_LIBRARY_PATH=" + str(args.qemu_library_path.resolve())]
    linker = ndk / "bin/ld.lld"
    if runner:
        linker = output / "qemu-ld.lld"
        linker.write_text("#!/bin/sh\nexec " + shlex.join(runner + [str(ndk / "bin/ld.lld")]) + ' "$@"\n')
        linker.chmod(0o755)
    for abi, target in ABIS.items():
        dest = output / abi
        dest.mkdir(exist_ok=True)
        objects = []
        for source in SOURCES:
            obj = dest / (Path(source).name + ".o")
            compiler = "clang++" if source.endswith(".cpp") else "clang"
            command = runner + [str(ndk / "bin" / compiler), "--target=" + target,
                "--sysroot=" + str(ndk / "sysroot"), "-O2", "-fPIC", "-fvisibility=hidden",
                "-DM3G_TARGET_ANDROID", "-I" + str(source_root / "inc"),
                "-c", str(source_root / source), "-o", str(obj)]
            print("Compile", abi, source, flush=True)
            subprocess.run(command, check=True)
            objects.append(str(obj))
        library = dest / "libjavam3g.so"
        # Keep this small library independent of the app's pinned libc++_shared.
        # Hide static runtime exports so other emulator libraries cannot bind to them.
        command = runner + [str(ndk / "bin/clang++"), "--target=" + target,
            "--sysroot=" + str(ndk / "sysroot"), "-fuse-ld=" + str(linker), "-shared",
            "-static-libstdc++", "-Wl,--exclude-libs,ALL", "-Wl,--no-undefined",
            "-Wl,-soname,libjavam3g.so", "-Wl,-z,max-page-size=16384"] + objects + [
            "-llog", "-lEGL", "-lGLESv1_CM", "-lz", "-ljnigraphics", "-o", str(library)]
        subprocess.run(command, check=True)
        subprocess.run(runner + [str(ndk / "bin/llvm-strip"), "--strip-unneeded", str(library)], check=True)
        print("Built", library, flush=True)


if __name__ == "__main__":
    main()
