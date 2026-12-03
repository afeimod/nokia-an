#!/usr/bin/env python3
"""Fetch and verify the pinned EKA2L1 Android runtime, then vendor its assets.

The official GitHub Actions artifact is immutable while retained. Its SHA-256,
artifact id, producing commit and ABI set are pinned here to make refreshes
reviewable. --check verifies checked-in extracted files without networking.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import sys
import tempfile
import urllib.error
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parents[1]
ARTIFACT_ID = 15579441579
RUN_ID = 46826405633
ARTIFACT_NAME = "eka2l1-release-apk"
EKA_COMMIT = "b2c393130083f133bd100f65f6142ed8d21e33c6"
ARTIFACT_SHA256 = "4d221cc9cc8c49eae4687585e0b7dd7848c0e7fc89f8755bf5e08decf8c58a1f"
APK_SHA256 = "7831aca68c7bc0a259dc3e73d6cb6f88986cc70bd32629131e9ec889a023e18e"
ABIS = ("arm64-v8a", "armeabi-v7a")
ASSET_DIRS = ("compat", "resources", "patch", "scripts")
APK_LOCAL = ROOT / "app/src/main/assets/eka-content/runtime-manifest.json"


def sha256(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for block in iter(lambda: f.read(1024 * 1024), b""):
            h.update(block)
    return h.hexdigest()


def local_check() -> None:
    manifest = json.loads(APK_LOCAL.read_text(encoding="utf-8"))
    if manifest.get("artifact_id") != ARTIFACT_ID or manifest.get("artifact_sha256") != ARTIFACT_SHA256:
        raise SystemExit("Pinned EKA artifact metadata does not match this fetch script")
    if manifest.get("apk_sha256") != APK_SHA256:
        raise SystemExit("EKA APK SHA-256 does not match the verified source artifact")
    if manifest.get("eka_commit") != EKA_COMMIT or tuple(manifest.get("abis", [])) != ABIS:
        raise SystemExit("Pinned EKA revision or ABI list does not match this fetch script")
    files = manifest.get("files", {})
    if not files:
        raise SystemExit("Runtime manifest contains no extracted files")
    for relative, expected in files.items():
        path = ROOT / relative
        if not path.is_file():
            raise SystemExit(f"Missing runtime file: {relative}")
        actual = sha256(path)
        if actual != expected:
            raise SystemExit(f"Runtime file checksum mismatch: {relative}")
    for abi in ABIS:
        libs = list((ROOT / "app/src/main/jniLibs" / abi).glob("*.so"))
        if not libs:
            raise SystemExit(f"No native libraries for {abi}")
    print(f"Verified {len(files)} vendored runtime files from artifact {ARTIFACT_ID}.")


def download(url: str, target: Path, api: bool) -> None:
    request = urllib.request.Request(url, headers={
        "User-Agent": "nokia-ultra-runtime-fetch/1.0",
        "Accept": "application/vnd.github+json" if api else "application/octet-stream",
    })
    with urllib.request.urlopen(request, timeout=90) as response, target.open("wb") as out:
        while True:
            block = response.read(1024 * 1024)
            if not block:
                break
            out.write(block)


def fetch_archive(target: Path) -> None:
    direct = f"https://nightly.link/afeimod/EKA2L1-Mod/actions/runs/{RUN_ID}/{ARTIFACT_NAME}.zip"
    api = f"https://api.github.com/repos/afeimod/EKA2L1-Mod/actions/artifacts/{ARTIFACT_ID}/zip"
    failures = []
    for url, is_api in ((direct, False), (api, True)):
        try:
            download(url, target, is_api)
            actual = sha256(target)
            if actual != ARTIFACT_SHA256:
                raise ValueError(f"SHA-256 mismatch: got {actual}")
            with zipfile.ZipFile(target) as archive:
                bad = archive.testzip()
                if bad:
                    raise ValueError(f"Corrupt zip member: {bad}")
            return
        except (OSError, urllib.error.URLError, zipfile.BadZipFile, ValueError) as exc:
            failures.append(f"{url}: {exc}")
            target.unlink(missing_ok=True)
    raise RuntimeError("Could not fetch verified EKA artifact:\n" + "\n".join(failures))


def select_apk(archive: zipfile.ZipFile) -> tuple[str, dict[str, bytes]]:
    candidates = [n for n in archive.namelist() if n.lower().endswith(".apk")]
    for name in candidates:
        try:
            payload = archive.read(name)
            import io
            with zipfile.ZipFile(io.BytesIO(payload)) as apk:
                entries = set(apk.namelist())
                needed = {f"lib/{abi}/libnative-lib.so" for abi in ABIS}
                if not needed.issubset(entries):
                    continue
                chosen = {}
                for member in apk.namelist():
                    parts = PurePosixPath(member).parts
                    if len(parts) >= 3 and parts[0] == "lib" and parts[1] in ABIS and parts[-1].endswith(".so"):
                        chosen[f"app/src/main/jniLibs/{parts[1]}/{parts[-1]}"] = apk.read(member)
                    elif len(parts) >= 3 and parts[0] == "assets" and parts[1] in ASSET_DIRS:
                        dest = PurePosixPath("app/src/main/assets/eka-content", *parts[1:])
                        chosen[str(dest)] = apk.read(member)
                for abi in ABIS:
                    if not any(k.startswith(f"app/src/main/jniLibs/{abi}/") for k in chosen):
                        raise ValueError(f"APK does not contain native libraries for {abi}")
                for directory in ASSET_DIRS:
                    if not any(k.startswith(f"app/src/main/assets/eka-content/{directory}/") for k in chosen):
                        raise ValueError(f"APK is missing assets/{directory}/")
                return name, chosen
        except (zipfile.BadZipFile, KeyError):
            continue
    raise RuntimeError("Pinned artifact has no APK with both required Android ABIs and runtime assets")


def write_runtime(files: dict[str, bytes], apk_sha256: str) -> None:
    asset_root = ROOT / "app/src/main/assets/eka-content"
    jni_root = ROOT / "app/src/main/jniLibs"
    with tempfile.TemporaryDirectory(prefix="eka-runtime-stage-") as temporary:
        stage = Path(temporary)
        for relative, payload in files.items():
            target = stage / relative
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(payload)
        generated = {}
        for relative in sorted(files):
            source = stage / relative
            dest = ROOT / relative
            dest.parent.mkdir(parents=True, exist_ok=True)
            dest.write_bytes(source.read_bytes())
            generated[relative] = sha256(dest)
        metadata = {
            "artifact_id": ARTIFACT_ID,
            "artifact_name": ARTIFACT_NAME,
            "artifact_sha256": ARTIFACT_SHA256,
            "apk_sha256": apk_sha256,
            "workflow_run_id": RUN_ID,
            "eka_commit": EKA_COMMIT,
            "abis": list(ABIS),
            "asset_directories": list(ASSET_DIRS),
            "files": generated,
        }
        (asset_root / "runtime-manifest.json").write_text(
            json.dumps(metadata, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
        )
    print(f"Extracted {len(files)} verified files from EKA artifact {ARTIFACT_ID}.")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="verify vendored files only; do not access network")
    parser.add_argument("--apk", type=Path, help="use an already verified pinned APK instead of downloading the outer GitHub artifact")
    args = parser.parse_args()
    if args.check:
        local_check()
        return
    if args.apk:
        source = args.apk.expanduser().resolve()
        if sha256(source) != APK_SHA256:
            raise SystemExit(f"APK SHA-256 mismatch for {source}")
        import io
        buffer = io.BytesIO()
        with zipfile.ZipFile(buffer, "w") as outer:
            outer.write(source, source.name)
        with zipfile.ZipFile(buffer) as archive:
            apk_name, files = select_apk(archive)
        apk_digest = APK_SHA256
    else:
        with tempfile.TemporaryDirectory(prefix="eka-runtime-") as temporary:
            archive_path = Path(temporary) / "artifact.zip"
            fetch_archive(archive_path)
            with zipfile.ZipFile(archive_path) as archive:
                apk_name, files = select_apk(archive)
                import io
                payload = archive.read(apk_name)
                apk_digest = hashlib.sha256(payload).hexdigest()
        if apk_digest != APK_SHA256:
            raise SystemExit(f"APK SHA-256 mismatch: got {apk_digest}")
    print(f"Verified APK SHA-256 {apk_digest}; selected {apk_name}.")
    write_runtime(files, apk_digest)
    local_check()


if __name__ == "__main__":
    main()
