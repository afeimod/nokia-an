#!/usr/bin/env python3
"""Build E72i Chinese fonts from bundled 5320 bytes, without N-Gage content."""
import argparse
import hashlib
import io
import json
from pathlib import Path
import zipfile

ROOT = Path(__file__).resolve().parents[1]
PRESETS = ROOT / 'app/src/standard/assets/presets'


def digest(data):
    return hashlib.sha256(data).hexdigest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true')
    args = parser.parse_args()
    source = json.loads((PRESETS / 'manifest.json').read_text())
    chunks = []
    for part in source['parts']:
        data = (PRESETS / part['name']).read_bytes()
        assert len(data) == part['bytes'] and digest(data) == part['sha256'], part['name']
        chunks.append(data)
    data = b''.join(chunks)
    assert len(data) == source['bytes'] and digest(data) == source['sha256']
    selected, origins = {}, {}
    with zipfile.ZipFile(io.BytesIO(data)) as firmware:
        for name in firmware.namelist():
            if name.endswith('/'):
                continue
            target = None
            if name.startswith('data/drives/z/rm-409/resource/fonts/'):
                target = name.replace('/z/rm-409/', '/z/rm-530/', 1)
            elif name.startswith('data/drives/c/resource/fonts/'):
                target = name.replace('/drives/c/', '/drives/rm-530/c/', 1)
            if target:
                selected[target], origins[target] = firmware.read(name), name
    assert len(selected) == 9, '5320 font inventory changed'
    cleanup = (PRESETS / 'e72i-ngage-remove.files').read_bytes()
    cleanup_paths = cleanup.decode().splitlines()
    assert cleanup_paths == sorted(set(cleanup_paths))
    assert all(path.startswith(tuple(f'data/drives/rm-530/{drive}/' for drive in 'cde'))
               and '/resource/fonts/' not in path and '..' not in path.split('/')
               for path in cleanup_paths)
    manifest = {
        'source_5320_sha256': source['sha256'],
        'font_files': len(selected),
        'client_files': 0,
        'ngage_cleanup_sha256': digest(cleanup),
        'files': {name: {'source': origins[name], 'bytes': len(payload), 'sha256': digest(payload)}
                  for name, payload in sorted(selected.items())},
    }
    target = PRESETS / 'e72i-defaults.zip'
    metadata = target.with_suffix('.manifest.json')
    inventory = target.with_suffix('.files')
    paths = ''.join(name + '\n' for name in sorted(selected))
    if args.check:
        with zipfile.ZipFile(target) as output:
            assert set(output.namelist()) == set(selected)
            for name, payload in selected.items():
                assert output.read(name) == payload, name
        assert json.loads(metadata.read_text()) == manifest
        assert inventory.read_text() == paths
    else:
        with zipfile.ZipFile(target, 'w', compression=zipfile.ZIP_DEFLATED, compresslevel=9) as output:
            for name, payload in sorted(selected.items()):
                info = zipfile.ZipInfo(name, (2026, 1, 1, 0, 0, 0))
                info.compress_type = zipfile.ZIP_DEFLATED
                info.external_attr = 0o100644 << 16
                output.writestr(info, payload)
        metadata.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + '\n')
        inventory.write_text(paths)
    print('E72i defaults verified: 9 fonts, no N-Gage files;', target.stat().st_size, 'bytes')


if __name__ == '__main__':
    main()
