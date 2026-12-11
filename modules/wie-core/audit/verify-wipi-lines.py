#!/usr/bin/env python3
"""Run independent line tests in an isolated copy without editing runtime code.

The copied pixel algorithm is byte-identical; only an include of reviewer tests
is appended to the copied graphics module. Existing workspace dependencies stay
at their original paths, so Cargo can reuse dependency artifacts safely.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import time


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    module = Path(__file__).resolve().parents[1]
    parser.add_argument("--source", type=Path, default=module / "build/wipi-source")
    parser.add_argument("--cargo", default=os.environ.get("WIPI_AUDIT_CARGO") or shutil.which("cargo") or "/root/.rustup/toolchains/stable-aarch64-unknown-linux-gnu/bin/cargo")
    parser.add_argument("--filter", default="audit_wipi_")
    args = parser.parse_args()
    source = args.source.resolve()
    audit = Path(__file__).resolve().parent
    output = audit / ("verify-wipi-run-" + time.strftime("%Y%m%dT%H%M%SZ", time.gmtime()))
    output.mkdir(exist_ok=False)
    workspace = output / "workspace"
    workspace.mkdir()
    for name in ["wie_wipi_c", "test_utils"]:
        shutil.copytree(source / name, workspace / name)
    original = source / "wie_wipi_c/src/api/graphics.rs"
    original_pixel = source / "wie_wipi_c/src/api/graphics/pixel_op.rs"
    copied = workspace / "wie_wipi_c/src/api/graphics.rs"
    copied_pixel = workspace / "wie_wipi_c/src/api/graphics/pixel_op.rs"
    before = {str(original): digest(original), str(original_pixel): digest(original_pixel)}
    assert digest(copied) == before[str(original)]
    assert digest(copied_pixel) == before[str(original_pixel)]
    reviewer_tests = audit / "verify-wipi-lines.rs"
    copied.write_text(copied.read_text() + '\n#[cfg(test)]\nmod reviewer_line_tests {\ninclude!(' + json.dumps(str(reviewer_tests)) + ');\n}\n')
    manifest = (source / "Cargo.toml").read_text()
    manifest = re.sub(r"members = \[.*?\]", 'members = ["wie_wipi_c", "test_utils"]', manifest, count=1, flags=re.S)
    manifest = manifest.replace('default-members = ["wie_cli"]', 'default-members = ["wie_wipi_c"]')
    def path_dependency(match):
        path = match.group(1)
        if path in ["wie_wipi_c", "test_utils"]:
            return match.group(0)
        return 'path = ' + json.dumps(str(source / path))
    manifest = re.sub(r'path = "([^\"]+)"', path_dependency, manifest)
    (workspace / "Cargo.toml").write_text(manifest)
    shutil.copyfile(source / "Cargo.lock", workspace / "Cargo.lock")
    env = dict(os.environ)
    env["PATH"] = str(Path(args.cargo).resolve().parent) + os.pathsep + env.get("PATH", "")
    # Separate target directory avoids conflicting with production ABI builds.
    env["CARGO_TARGET_DIR"] = str(module / "build/verify-wipi-audit-target")
    command = [args.cargo, "test", "--offline", "-p", "wie_wipi_c", "--lib", args.filter, "--", "--test-threads=1", "--nocapture"]
    print("Workspace:", workspace, flush=True)
    print("Command:", json.dumps(command), flush=True)
    with (output / "cargo.log").open("w") as log:
        result = subprocess.run(command, cwd=workspace, env=env, stdout=log, stderr=subprocess.STDOUT)
    after = {str(original): digest(original), str(original_pixel): digest(original_pixel)}
    report = {"source": str(source), "workspace": str(workspace), "command": command,
              "exit_code": result.returncode, "source_before": before, "source_after": after,
              "copied_pixel_sha256": digest(copied_pixel),
              "production_source_unchanged": before == after,
              "test_source_sha256": digest(reviewer_tests)}
    (output / "result.json").write_text(json.dumps(report, indent=2) + "\n")
    print((output / "cargo.log").read_text(), end="")
    print("Result:", output / "result.json", flush=True)
    return result.returncode


if __name__ == "__main__":
    sys.exit(main())
