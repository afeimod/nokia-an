#!/usr/bin/env python3
"""Build a Nokia 700 / RM-670-only preset from the supplied mixed firmware ZIP."""
from __future__ import annotations
import argparse
import hashlib
import json
from pathlib import Path
import zipfile

ROOT = Path(__file__).resolve().parents[1]
DEVICE_FILE = ROOT / "firmware/nokia-700/devices.yml"
PREFIXES = (
    "data/roms/rm-670/",
    "data/drives/z/rm-670/",
    "data/drives/rm-670/",
    "data/cache/icons/rm-670/",
)
EXPECTED = {
    "model": "700",
    "firmcode": "RM-670",
    "platver": "epoc100",
    "machine-uid": "5336512",
    "isolated-drives": "true",
}


def digest(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def file_digest(path: Path) -> str:
    value = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            value.update(block)
    return value.hexdigest()


def validate_device_yaml(text: str) -> None:
    if not text.startswith("RM-670:\n"):
        raise SystemExit("The Nokia 700 YAML must contain only the RM-670 device")
    for key, value in EXPECTED.items():
        if f"  {key}: {value}\n" not in text:
            raise SystemExit(f"Nokia 700 YAML has an unexpected {key}")
    if any(line.startswith(("RH-29:", "RM-99:", "RM-409:")) for line in text.splitlines()):
        raise SystemExit("Refusing to package QD, N70 or 5320 device metadata")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", nargs="?", type=Path, default=ROOT / "dataload1.zip")
    parser.add_argument("--output", type=Path,
                        default=ROOT / "app/src/v5/assets/presets/nokia-700.zip")
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    source, output = args.source.resolve(), args.output.resolve()
    if source == output:
        raise SystemExit("The original firmware archive must remain unchanged")
    if not source.is_file():
        raise SystemExit(f"Firmware archive not found: {source}")
    device_yaml = DEVICE_FILE.read_bytes()
    validate_device_yaml(device_yaml.decode("utf-8"))
    payloads: dict[str, bytes] = {}
    selected_inventory: dict[str, dict[str, object]] = {}
    with zipfile.ZipFile(source) as archive:
        names: set[str] = set()
        for info in archive.infolist():
            if info.is_dir():
                continue
            name = info.filename
            if name in names:
                raise SystemExit(f"Duplicate archive path: {name}")
            names.add(name)
            if name == "data/devices.yml":
                original = archive.read(info).decode("utf-8-sig")
                if "RM-670:\n" not in original or "model: 700" not in original:
                    raise SystemExit("Source ZIP does not identify the RM-670 Nokia 700 firmware")
                continue
            if not name.startswith(PREFIXES):
                continue
            parts = name.split("/")
            if any(part in ("", ".", "..") for part in parts) or "\\" in name:
                raise SystemExit(f"Unsafe archive path: {name}")
            payloads[name] = archive.read(info)
            selected_inventory[name] = {
                "bytes": len(payloads[name]), "sha256": digest(payloads[name])
            }
    if "data/roms/rm-670/SYM.ROM" not in payloads:
        raise SystemExit("RM-670 SYM.ROM is missing")
    version_path = "data/drives/z/rm-670/resource/versions/sw.txt"
    if version_path not in payloads:
        raise SystemExit("RM-670 software version file is missing")
    version = payloads[version_path].decode("utf-16")
    if "RM-670" not in version or "111.030.0609" not in version:
        raise SystemExit(f"Unexpected Nokia 700 software version: {version!r}")
    payloads["data/devices.yml"] = device_yaml
    files = {name: {"bytes": len(data), "sha256": digest(data)}
             for name, data in sorted(payloads.items())}
    manifest = {
        "source_archive": source.name,
        "source_sha256": file_digest(source),
        "edition": "Nokia 700 V5",
        "device_code": "RM-670",
        "model": "Nokia 700",
        "platform": "Symbian^3 / Belle (epoc100)",
        "firmware_version": "111.030.0609",
        "isolated_drives": True,
        "included_roots": list(PREFIXES) + ["data/devices.yml"],
        "excluded_devices": ["RH-29 N-Gage QD", "RM-99 N70", "RM-409 Nokia 5320"],
        "source_inventory": selected_inventory,
        "files": files,
    }
    manifest_path = output.with_suffix(".manifest.json")
    if args.check:
        if not output.is_file() or not manifest_path.is_file():
            raise SystemExit("Nokia 700 preset or manifest is missing")
        with zipfile.ZipFile(output) as built:
            if set(built.namelist()) != set(payloads):
                raise SystemExit("Nokia 700 preset member inventory differs")
            for name, data in payloads.items():
                if built.read(name) != data:
                    raise SystemExit(f"Nokia 700 preset content mismatch: {name}")
        if json.loads(manifest_path.read_text(encoding="utf-8")) != manifest:
            raise SystemExit("Nokia 700 preset manifest differs")
    else:
        if output.exists() or manifest_path.exists():
            raise SystemExit("Output exists; use --check or select a new output")
        output.parent.mkdir(parents=True, exist_ok=True)
        with zipfile.ZipFile(output, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as built:
            for name, data in sorted(payloads.items()):
                info = zipfile.ZipInfo(name, (2026, 1, 1, 0, 0, 0))
                info.compress_type = zipfile.ZIP_DEFLATED
                info.external_attr = 0o100644 << 16
                built.writestr(info, data)
        manifest_path.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n",
                                 encoding="utf-8")
    print(f"Verified RM-670 {version.strip()}: {len(payloads)} files, "
          f"{sum(map(len, payloads.values()))} bytes; source preserved; preset {output}")


if __name__ == "__main__":
    main()
