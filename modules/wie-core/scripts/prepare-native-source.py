#!/usr/bin/env python3
"""Prepare the pinned WIE workspace and verify the permanent local pixel patch."""
import argparse
import hashlib
import json
from pathlib import Path
import subprocess

MODULE = Path(__file__).resolve().parents[1]


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def run(source, *command):
    subprocess.run(['git', '-C', str(source), *command], check=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true', help='Read-only validation; never fetch, checkout or apply')
    parser.add_argument('source', nargs='?', type=Path, default=MODULE / 'build/wipi-source')
    args = parser.parse_args()
    source = args.source.resolve()
    lock = json.loads((MODULE / 'native-source.json').read_text())
    patch = MODULE / lock['patch']['path']
    if digest(patch) != lock['patch']['sha256']:
        raise ValueError('Permanent WIPI patch hash does not match native-source.json')
    if not (source / 'Cargo.toml').is_file():
        if args.check:
            raise ValueError(f'WIE source is absent: {source}')
        if source.exists() and any(source.iterdir()):
            raise ValueError(f'Refusing to replace a nonempty source directory: {source}')
        source.mkdir(parents=True, exist_ok=True)
        run(source, 'init')
        run(source, 'remote', 'add', 'origin', lock['repository']['url'])
        run(source, 'fetch', '--depth=1', 'origin', lock['repository']['commit'])
        run(source, 'checkout', '-b', 'claude/zenonia-audio-integration', 'FETCH_HEAD')
    commit = subprocess.check_output(['git', '-C', str(source), 'rev-parse', 'HEAD'], text=True).strip()
    if commit != lock['repository']['commit']:
        raise ValueError(f'Wrong WIE base: {commit}; expected {lock["repository"]["commit"]}')
    # A pinned tree may only differ by the two reviewed graphics files. Do not
    # silently build extra source changes outside the supplied permanent patch.
    changed = subprocess.check_output(['git', '-C', str(source), 'diff', 'HEAD', '--name-only'], text=True).splitlines()
    if set(changed) - set(lock['sourceFiles']):
        raise ValueError(f'Unreviewed WIE source modifications: {changed}')
    already_patched = all((source / name).is_file() and digest(source / name) == expected
                          for name, expected in lock['sourceFiles'].items())
    if not already_patched:
        if args.check:
            raise ValueError('WIPI graphics do not match the pinned patched source')
        run(source, 'apply', '--check', str(patch))
        run(source, 'apply', str(patch))
    for name, expected in {**lock['sourceFiles'], **lock['buildInputs']}.items():
        path = source / name
        if not path.is_file() or digest(path) != expected:
            raise ValueError(f'Pinned WIE input is absent or changed: {name}')
    print(f'WIE source verified: {commit} + {lock["patch"]["sha256"]} at {source}')


if __name__ == '__main__':
    main()
