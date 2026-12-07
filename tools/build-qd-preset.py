#!/usr/bin/env python3
"""Build the QD-only EKA preset; never extract the mixed C:/E: or change the input ZIP."""
from __future__ import annotations
import argparse
import hashlib
import json
from pathlib import Path
import zipfile

ROOT = Path(__file__).resolve().parents[1]
QD_METADATA = ("RH-29:\n  platver: epoc6\n  manufacturer: (c)NMP\n  firmcode: RH-29\n"
               "  model: N-Gage QD\n  machine-uid: 270512817\n  isolated-drives: true\n")
PREFIXES = ("data/roms/rh-29/", "data/drives/z/rh-29/")

def sha(data):
    return hashlib.sha256(data).hexdigest()

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path, nargs="?", default=ROOT / "data.zip")
    parser.add_argument("--output", type=Path, default=ROOT / "app/src/main/assets/presets/ngage-qd.zip")
    parser.add_argument("--check", action="store_true", help="verify preset against source without writing")
    args = parser.parse_args()
    source, output = args.source.resolve(), args.output.resolve()
    if source == output:
        raise SystemExit("Source archive must remain untouched")
    with zipfile.ZipFile(source) as archive:
        metadata = archive.read("data/devices.yml").decode("utf-8-sig")
        qd = metadata.split("RH-29:\n", 1)[1].split("\nRM-", 1)[0]
        if not all(s in qd for s in ("platver: epoc6", "model: N-Gage QD", "machine-uid: 270512817")):
            raise SystemExit("Input is missing the verified QD device identity")
        selected = [i for i in archive.infolist() if not i.is_dir() and i.filename.startswith(PREFIXES)]
        payloads = {}
        for info in selected:
            parts = info.filename.split("/")
            if any(p in ("", ".", "..") for p in parts) or "\\" in info.filename:
                raise SystemExit("Unsafe QD member: " + info.filename)
            payloads[info.filename] = archive.read(info)
        if len(payloads) != 1154 or len(payloads.get("data/roms/rh-29/SYM.ROM", b"")) != 19464192:
            raise SystemExit("QD dump size/count differs from the inspected archive")
        version = payloads["data/drives/z/rh-29/system/versions/sw.txt"].decode("utf-16")
        if "04.24" not in version or "RH-29" not in version:
            raise SystemExit("QD firmware version differs from inspected RH-29 04.24")
        source_inventory = {}
        for info in archive.infolist():
            if info.is_dir():
                continue
            parts = info.filename.split("/")
            key = "/".join(parts[:4] if len(parts) > 3 and parts[1] == "drives" else parts[:3])
            record = source_inventory.setdefault(key, {"files": 0, "bytes": 0})
            record["files"] += 1
            record["bytes"] += info.file_size
    payloads["data/devices.yml"] = QD_METADATA.encode()
    manifest = {"source_sha256": sha(source.read_bytes()), "source_device_metadata": metadata,
                "source_inventory": source_inventory, "firmware_code": "RH-29", "model": "N-Gage QD",
                "platform": "epoc6", "machine_uid": "0x101FB2B1", "version": version,
                "isolated_drives": True, "excluded": ["shared C/D/E", "RM-99", "RM-409", "RM-670", "cache", "j2me"],
                "files": {n: {"bytes": len(b), "sha256": sha(b)} for n, b in sorted(payloads.items())}}
    manifest_path = output.with_suffix(".manifest.json")
    if args.check:
        with zipfile.ZipFile(output) as preset:
            if set(preset.namelist()) != set(payloads):
                raise SystemExit("QD preset member inventory mismatch")
            for name, data in payloads.items():
                if preset.read(name) != data:
                    raise SystemExit("QD preset checksum mismatch: " + name)
        if json.loads(manifest_path.read_text()) != manifest:
            raise SystemExit("QD manifest mismatch")
    else:
        if output.exists() or manifest_path.exists():
            raise SystemExit("Output exists; use --check or choose a new output path")
        output.parent.mkdir(parents=True, exist_ok=True)
        with zipfile.ZipFile(output, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as preset:
            for name, data in sorted(payloads.items()):
                info = zipfile.ZipInfo(name, (2026, 1, 1, 0, 0, 0))
                info.compress_type = zipfile.ZIP_DEFLATED
                info.external_attr = 0o100644 << 16
                preset.writestr(info, data)
        manifest_path.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n")
    print(f"Verified RH-29 04.24: {len(payloads)} members, {sum(map(len, payloads.values()))} bytes; "
          f"source preserved; preset {output}")

if __name__ == "__main__":
    main()
