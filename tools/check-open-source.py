#!/usr/bin/env python3
"""Validate every offline license reference; optionally verify exact copies inside an APK."""
import argparse
import csv
import hashlib
import json
from pathlib import Path, PurePosixPath
from urllib.parse import urlsplit
import zipfile

ROOT = Path(__file__).resolve().parents[1]
ASSETS = [ROOT / 'app/src/main/assets', ROOT / 'runtime/jlmod/src/assets',
          ROOT / 'runtime/mrp/src/main/assets',
          ROOT / 'modules/console-core/src/main/assets',
          ROOT / 'modules/wie-core/src/main/assets']


def require(condition, message):
    if not condition:
        raise ValueError(message)


def asset(path):
    parsed = PurePosixPath(path)
    require(not parsed.is_absolute() and '..' not in parsed.parts, f'Unsafe path: {path}')
    for base in ASSETS:
        candidate = base / path
        if candidate.is_file():
            return candidate
    raise ValueError(f'Missing offline document: {path}')


def check(apk=None):
    index_path = 'open-source/catalog.json'
    catalog = json.loads(asset(index_path).read_text(encoding='utf-8'))
    require(catalog['schema'] == 1, 'Unsupported catalog schema')
    require(len(catalog['components']) >= 10, 'Incomplete component catalog')
    documents = {index_path}
    titles = set()
    sources = 0
    for component in catalog['components']:
        require(component['title'] not in titles, 'Duplicate component title')
        titles.add(component['title'])
        require(component['license'] and component['description'], 'Missing component explanation')
        require(component['documents'], 'Component has no offline documents')
        for document in component['documents']:
            require(document['title'], 'Document has no title')
            path = document['path']
            text = asset(path).read_text(encoding='utf-8')
            require(0 < len(text) <= 1024 * 1024, f'Empty or unreadable-size text: {path}')
            documents.add(path)
        for source in component.get('sources', []):
            parsed = urlsplit(source['url'])
            require(parsed.scheme in ('http', 'https') and parsed.netloc
                    and not parsed.username and not parsed.password, 'Invalid source URL')
            sources += 1
    originals = {
        'open-source/GPL-3.0.txt': ROOT / 'runtime/eka/LICENSE',
        'open-source/Apache-2.0.txt': ROOT / 'runtime/jlmod/LICENSE',
        'open-source/JL-Mod-NOTICES.html': ROOT / 'runtime/jlmod/src/assets/licenses.html',
        'open-source/TinySoundFont-MIT.txt': ROOT / 'runtime/jlmod/src/cpp/mmapi_tsf/TinySoundFont/LICENSE',
    }
    for path, original in originals.items():
        require(asset(path).read_bytes() == original.read_bytes(), f'Original text altered: {path}')
    require((ROOT / 'LICENSE').read_bytes() == asset('open-source/GPL-3.0.txt').read_bytes(),
            'Root GitHub license differs from bundled GPL full text')
    require('GPL-3.0-only' in asset('open-source/NOTICE.txt').read_text(encoding='utf-8'),
            'Project license scope is missing')
    eka = next(c for c in catalog['components'] if c['title'].startswith('EKA2L1'))
    require('or-later' in eka['license'], 'EKA2L1 original or-later grant must be retained')
    require('3. Neither the name' in asset('open-source/ASM-LICENSE.txt').read_text(),
            'Incomplete original ASM BSD conditions')
    fds_bios = ROOT / 'app/src/main/assets/portable-bios/disksys.rom'
    require(hashlib.sha256(fds_bios.read_bytes()).hexdigest()
            == '99c18490ed9002d9c6d999b9d8d15be5c051bdfa7cc7e73318053c9a994b0178',
            'Bundled FDS BIOS differs from recorded source image')
    fds_notice = asset('portable-bios/NOTICE-disksys.md').read_text(encoding='utf-8')
    require('No separate license' in fds_notice and '99c18490ed9002d9c6d999b9d8d15be5c051bdfa7cc7e73318053c9a994b0178' in fds_notice,
            'FDS BIOS provenance or rights limitation is missing')
    epl = asset('open-source/EPL-1.0.txt').read_text()
    require('Eclipse Public License - v 1.0' in epl and 'Each party waives its rights to a jury trial' in epl,
            'Incomplete EPL text')
    # Registry license copies must match their recorded original bytes, not just
    # exist in the catalog. Local Cargo cache paths are provenance, not inputs.
    inventory = asset('open-source/cargo-license-files.csv')
    with inventory.open(encoding='utf-8', newline='') as stream:
        for record in csv.DictReader(stream):
            path = 'open-source/' + record['asset_path']
            require(path in documents, f'Rust license not readable from catalog: {path}')
            digest = hashlib.sha256(asset(path).read_bytes()).hexdigest()
            require(digest == record['sha256'], f'Original Rust license bytes altered: {path}')
    if apk:
        with zipfile.ZipFile(apk) as package:
            for path in sorted(documents):
                require(package.read('assets/' + path) == asset(path).read_bytes(),
                        f'APK document missing or modified: {path}')
        print(f'APK: {apk}; all {len(documents)} indexed asset texts match source bytes')
    print(f'License catalog: {len(titles)} components, {len(documents)} unique asset files, {sources} source links; originals intact')
    return documents


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apk', type=Path)
    arguments = parser.parse_args()
    check(arguments.apk)
