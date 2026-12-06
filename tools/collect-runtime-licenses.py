#!/usr/bin/env python3
"""Preserve resolved Android runtime dependencies' original license resources.

Pass the JSON emitted by the exportRuntimeLicenseArtifacts Gradle inventory task.
The report intentionally distinguishes bundled notices from missing package notices;
it does not infer a license for a component that supplies no license metadata.
"""
import argparse
import hashlib
import io
import json
from pathlib import Path
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[1]


def archive_notices(data, prefix=''):
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        for name in sorted(archive.namelist()):
            base = name.rsplit('/', 1)[-1].lower()
            if base == 'classes.jar' or (name.startswith('libs/') and base.endswith('.jar')):
                yield from archive_notices(archive.read(name), prefix + name + '!')
            elif base.startswith(('license', 'notice', 'copying', 'copyright')) and not name.endswith('/'):
                payload = archive.read(name)
                if len(payload) > 1024 * 1024 or b'\0' in payload:
                    continue
                try:
                    text = payload.decode('utf-8-sig')
                except UnicodeDecodeError:
                    text = payload.decode('latin-1')
                if text.strip():
                    yield prefix + name, text


def generate(inventory_path, output):
    inventory = json.loads(inventory_path.read_text(encoding='utf-8'))
    cache = Path(inventory['cache']) / 'caches/modules-2/files-2.1'
    groups = {}
    dependencies = []
    missing_notices = []
    ns = {'m': 'http://maven.apache.org/POM/4.0.0'}
    for artifact in inventory['artifacts']:
        coordinate = artifact['coordinate']
        group, name, version = coordinate.split(':')
        folder = cache / group / name / version
        poms = sorted(folder.glob('*/*.pom'))
        metadata = []
        if poms:
            pom = ET.fromstring(poms[0].read_bytes())
            for license_node in pom.findall('m:licenses/m:license', ns):
                metadata.append(' / '.join(filter(None, (
                    license_node.findtext('m:name', namespaces=ns),
                    license_node.findtext('m:url', namespaces=ns)))))
            project_url = pom.findtext('m:url', namespaces=ns)
            if project_url:
                metadata.append('Project: ' + project_url)
        dependencies.append(coordinate + '\n' + '\n'.join(metadata or ['No license metadata in cached POM; consult upstream.']))
        archives = [p for ext in ('aar', 'jar') for p in sorted(folder.glob('*/*.' + ext))
                    if p.name == name + '-' + version + '.' + ext]
        found = False
        for archive in archives:
            for path, text in archive_notices(archive.read_bytes()):
                found = True
                digest = hashlib.sha256(text.encode('utf-8')).hexdigest()
                if digest not in groups:
                    groups[digest] = {'sources': [], 'text': text}
                groups[digest]['sources'].append(coordinate + ' :: ' + archive.name + '!' + path)
        if not found:
            missing_notices.append(coordinate)
    heading = ('Resolved external modules in app debugRuntimeClasspath.\n'
               'Generated from Gradle resolution, not from every artifact present in the cache.\n'
               'Independent native/runtime assets and fonts are listed separately in the app.\n\n')
    output.mkdir(parents=True, exist_ok=True)
    (output / 'DEPENDENCIES.txt').write_text(heading + '\n\n'.join(dependencies) + '\n', encoding='utf-8')
    notice_heading = ('Original LICENSE / NOTICE / COPYING / COPYRIGHT resources preserved from the resolved JAR/AAR packages.\n'
                      'Identical texts are stored once, with every source package listed.\n'
                      'A missing package notice is not a new license grant. See POM metadata, upstream sources and component-specific notices.\n\n')
    parts = [notice_heading]
    for item in groups.values():
        parts.extend(['=' * 72 + '\n', '\n'.join(item['sources']) + '\n\n', item['text'], '\n\n'])
    parts.append('Packages without matching original notice resources:\n' + '\n'.join(missing_notices) + '\n')
    notices = ''.join(parts)
    if len(notices) > 1024 * 1024:
        raise ValueError('Notice collection exceeds in-app document reading limit')
    (output / 'DEPENDENCY-NOTICES.txt').write_text(notices, encoding='utf-8')
    print(f'{len(dependencies)} resolved external modules; {len(groups)} unique notice texts; {len(notices.encode("utf-8"))} notice bytes')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('inventory', type=Path)
    parser.add_argument('--output', type=Path, default=ROOT / 'app/src/main/assets/open-source')
    args = parser.parse_args()
    generate(args.inventory, args.output)
