#!/usr/bin/env python3
"""Split large firmware payloads into GitHub-safe 64 MiB asset parts.

The concatenated bytes are unchanged. ``--check`` verifies every part's size,
checksum, ordering, and combined archive checksum without needing the original
large file to remain in the checkout.
"""
from __future__ import annotations
import argparse
import hashlib
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PART_BYTES = 45 * 1024 * 1024
SPECS = {
    "nokia-700": {
        "directory": ROOT / "app/src/v5/assets/presets",
        "source": "nokia-700.zip",
        "prefix": "nokia-700.zip",
        "sha256": "8e8e75250ff6ed45b576841e4541d1e07ff30bac6337b04e4f84165fa31c2b73",
        "bytes": 152046751,
    },
    "e72i-rom": {
        "directory": ROOT / "app/src/standard/assets/presets/e72i",
        "source": "E72I.ROM",
        "prefix": "E72I.ROM",
        "sha256": "0798ff89d96b549af674e723c412cff7cc49eefbfba155473a11bc743840f4e6",
        "bytes": 53800960,
    },
    "e72i-rpkg": {
        "directory": ROOT / "app/src/standard/assets/presets/e72i",
        "source": "E72I.RPKG",
        "prefix": "E72I.RPKG",
        "sha256": "0a68d707f02b1736b1a2ef24f1271be54b122b2524cb64e0f87b929a380c76b8",
        "bytes": 173994989,
    },
}


def digest(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def part_names(spec: dict) -> list[str]:
    count = (spec["bytes"] + PART_BYTES - 1) // PART_BYTES
    return [f'{spec["prefix"]}.{i:03d}' for i in range(count)]


def verify_parts(spec: dict) -> None:
    hasher = hashlib.sha256()
    total = 0
    names = part_names(spec)
    for index, name in enumerate(names):
        path = spec["directory"] / name
        if not path.is_file():
            raise SystemExit(f"missing part: {path}")
        data = path.read_bytes()
        expected = min(PART_BYTES, spec["bytes"] - index * PART_BYTES)
        if len(data) != expected:
            raise SystemExit(f"wrong size for {path}: {len(data)} != {expected}")
        hasher.update(data)
        total += len(data)
    if total != spec["bytes"] or hasher.hexdigest() != spec["sha256"]:
        raise SystemExit(f"combined checksum mismatch for {spec['source']}")
    manifest = spec["directory"] / f"{spec['prefix']}.parts.json"
    actual = json.loads(manifest.read_text(encoding="utf-8"))
    expected = {
        "source": spec["source"], "bytes": spec["bytes"], "sha256": spec["sha256"],
        "partBytes": PART_BYTES,
        "parts": [{"name": name, "bytes": min(PART_BYTES, spec["bytes"] - i * PART_BYTES),
                   "sha256": digest((spec["directory"] / name).read_bytes())}
                  for i, name in enumerate(names)],
    }
    if actual != expected:
        raise SystemExit(f"manifest mismatch for {manifest}")


def split(spec: dict) -> None:
    source = spec["directory"] / spec["source"]
    if not source.is_file():
        raise SystemExit(f"source not found: {source}")
    data = source.read_bytes()
    if len(data) != spec["bytes"] or digest(data) != spec["sha256"]:
        raise SystemExit(f"source checksum mismatch: {source}")
    names = []
    for index, start in enumerate(range(0, len(data), PART_BYTES)):
        chunk = data[start:start + PART_BYTES]
        name = f'{spec["prefix"]}.{index:03d}'
        (spec["directory"] / name).write_bytes(chunk)
        names.append(name)
    manifest = {
        "source": spec["source"], "bytes": len(data), "sha256": spec["sha256"],
        "partBytes": PART_BYTES,
        "parts": [{"name": name, "bytes": (spec["directory"] / name).stat().st_size,
                   "sha256": digest((spec["directory"] / name).read_bytes())}
                  for name in names],
    }
    (spec["directory"] / f'{spec["prefix"]}.parts.json').write_text(
        json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    verify_parts(spec)
    print(f"{spec['source']}: {len(names)} parts, {len(data)} bytes, {spec['sha256']}")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--check", action="store_true")
    parser.add_argument("--only", choices=sorted(SPECS), action="append")
    args = parser.parse_args()
    selected = args.only or list(SPECS)
    for name in selected:
        spec = SPECS[name]
        if args.check:
            verify_parts(spec)
            print(f"checked {name}")
        else:
            split(spec)


if __name__ == "__main__":
    main()
