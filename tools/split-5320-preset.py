#!/usr/bin/env python3
"""Split the verified 5320-only preset into GitHub-safe Android assets."""
import hashlib
import json
from pathlib import Path
import sys

EXPECTED_SHA256 = "e32aa3a1b630d9206ed04b1127145f5e9b085d55dc22930f93f520ee061f78e9"
PART_BYTES = 45 * 1024 * 1024


def main():
    source = Path(sys.argv[1]).resolve()
    target = Path(__file__).resolve().parents[1] / "app/src/standard/assets/presets"
    data = source.read_bytes()
    if hashlib.sha256(data).hexdigest() != EXPECTED_SHA256:
        raise SystemExit("Not the verified RM-409-only preset")
    target.mkdir(parents=True, exist_ok=True)
    parts = []
    for index, start in enumerate(range(0, len(data), PART_BYTES)):
        chunk = data[start:start + PART_BYTES]
        name = f"nokia-5320.zip.{index:03d}"
        (target / name).write_bytes(chunk)
        parts.append({"name": name, "bytes": len(chunk), "sha256": hashlib.sha256(chunk).hexdigest()})
    (target / "manifest.json").write_text(json.dumps({"sha256": EXPECTED_SHA256, "bytes": len(data), "parts": parts}, indent=2) + "\n", encoding="utf-8")
    print(f"Wrote {len(parts)} parts; combined SHA-256 {EXPECTED_SHA256}")


if __name__ == "__main__":
    main()
