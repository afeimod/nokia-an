#!/usr/bin/env python3
"""Read-only ELF/JNI and APK payload audit for the two staged WIE ABIs.

This checks binary shape and payload equality, not the provenance of a compiled
algorithm. Build logs plus the pinned source/patch hashes establish that link.
"""
import argparse
import datetime
import hashlib
import json
from pathlib import Path
import re
import struct
import subprocess
import sys
import zipfile


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def elf_info(data):
    assert data[:4] == b"\x7fELF" and data[5] == 1, "Expected little-endian ELF"
    wide = data[4] == 2
    header = struct.unpack_from("<16sHHIQQQIHHHHHH" if wide else "<16sHHIIIIIHHHHHH", data)
    segments = []
    for index in range(header[10]):
        values = struct.unpack_from("<IIQQQQQQ" if wide else "<IIIIIIII", data, header[5] + index * header[9])
        if values[0] == 1:
            segments.append({"offset": values[2] if wide else values[1],
                             "virtual_address": values[3] if wide else values[2],
                             "alignment": values[7]})
    sections = [struct.unpack_from("<IIQQQQIIQQ" if wide else "<IIIIIIIIII", data, header[6] + i * header[11]) for i in range(header[12])]
    exports = set()
    for section in sections:
        if section[1] != 11:
            continue
        strings = sections[section[6]]
        names = data[strings[4]:strings[4] + strings[5]]
        for offset in range(section[4], section[4] + section[5], section[9]):
            symbol = struct.unpack_from("<IBBHQQ" if wide else "<IIIBBH", data, offset)
            defined = symbol[3] if wide else symbol[5]
            value = symbol[4] if wide else symbol[1]
            if symbol[0] and defined and value:
                end = names.find(b"\0", symbol[0])
                name = names[symbol[0]:end].decode("ascii")
                if name.startswith("Java_"):
                    exports.add(name)
    return {"elf_class": 64 if wide else 32, "machine": header[2], "type": header[1],
            "load_segments": segments, "jni_exports": sorted(exports)}


def main():
    module = Path(__file__).resolve().parents[1]
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", type=Path)
    parser.add_argument("--output", type=Path)
    parser.add_argument("--expect-changed-from-initial", action="store_true")
    args = parser.parse_args()
    declarations = module / "src/main/java/com/jjongjjongs/minimobile/NativeBridge.java"
    methods = re.findall(r"public static native\s+\S+\s+(\w+)\s*\(", declarations.read_text())
    expected = {"Java_com_jjongjjongs_minimobile_NativeBridge_" + method for method in methods}
    baseline = json.loads((module / "audit/verify-wipi-initial-binaries.json").read_text())
    result = {"captured_utc": datetime.datetime.now(datetime.timezone.utc).isoformat(),
              "java_declarations": str(declarations), "required_export_count": len(expected),
              "libraries": {}, "errors": [],
              "scope": "ELF/JNI shape and payload equality; does not independently prove compiled source provenance"}
    archive = zipfile.ZipFile(args.apk) if args.apk else None
    try:
        if args.apk:
            result["apk"] = {"path": str(args.apk.resolve()), "sha256": sha256(args.apk.read_bytes()), "size": args.apk.stat().st_size}
        for abi, machine, bits in [("arm64-v8a", 183, 64), ("armeabi-v7a", 40, 32)]:
            path = module / "src/main/jniLibs" / abi / "libwie_android.so"
            data = path.read_bytes()
            info = elf_info(data)
            info.update({"path": str(path), "sha256": sha256(data), "size": len(data),
                         "modified_utc": datetime.datetime.fromtimestamp(path.stat().st_mtime, datetime.timezone.utc).isoformat()})
            info["changed_from_initial"] = info["sha256"] != baseline["libraries"][abi]["sha256"]
            info["missing_required_exports"] = sorted(expected - set(info["jni_exports"]))
            if info["machine"] != machine or info["elf_class"] != bits or info["type"] != 3:
                result["errors"].append(f"{abi}: wrong ELF identity")
            if info["missing_required_exports"]:
                result["errors"].append(f"{abi}: required JNI exports missing")
            if args.expect_changed_from_initial and not info["changed_from_initial"]:
                result["errors"].append(f"{abi}: unchanged initial prebuilt")
            dynamic = subprocess.run(["readelf", "-d", str(path)], capture_output=True, text=True, check=True).stdout
            info["needed"] = re.findall(r"\(NEEDED\).*?\[(.*?)\]", dynamic)
            if archive:
                packaged = archive.read(f"lib/{abi}/libwie_android.so")
                info["apk_sha256"] = sha256(packaged)
                info["apk_payload_matches_staged"] = info["apk_sha256"] == info["sha256"]
                if not info["apk_payload_matches_staged"]:
                    result["errors"].append(f"{abi}: APK payload differs from staged library")
            result["libraries"][abi] = info
    finally:
        if archive:
            archive.close()
    result["passed"] = not result["errors"]
    text = json.dumps(result, indent=2) + "\n"
    if args.output:
        args.output.write_text(text)
    print(text, end="")
    return 0 if result["passed"] else 1


if __name__ == "__main__":
    sys.exit(main())
