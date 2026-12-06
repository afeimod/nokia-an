#!/usr/bin/env python3
"""Read-only acceptance audit for Nokia Ultra 0.1.12 (no build or repair).

Usage: python3 tools/audit-0.1.12.py dist/nokia-ultra-0.1.12-debug.apk \
           --output dist/nokia-ultra-0.1.12-audit.json
Exit 0 means every required check passed; exit 1 means failed/incomplete audit.
Only the explicitly requested JSON is written; ELF inspection uses temporary files.
Existing test/lint XML is evidence only: this script does not run tests or assert
that those reports were produced from the supplied APK/source revision.
"""
from __future__ import annotations

import argparse
from collections import Counter, defaultdict
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import struct
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[1]
SDK = Path('/tmp/eka-android-sdk')
NDK = SDK / 'ndk/30.0.16248370'
JAVA_HOME = Path('/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64')
EXPECTED = {'package': 'com.nokia.ultra', 'versionName': '0.1.12',
            'versionCode': '29', 'minSdk': '23', 'targetSdk': '35'}
CERT = '8f56c0cde13b671a96d799f209fd0349965bed9269257c3df02de5526c26b378'
ABIS = {'arm64-v8a': (2, 183), 'armeabi-v7a': (1, 40)}
JNI_EXPORTS = {'Java_com_github_eka2l1_emu_Emulator_setRenderScaleNative',
               'Java_com_github_eka2l1_emu_Emulator_getRenderBufferSizeNative'}
LICENSES = {
    'HQX-LICENSE.txt': ('GNU LESSER GENERAL PUBLIC LICENSE', 'Version 2.1',
                        'END OF TERMS AND CONDITIONS', 'How to Apply These Terms'),
    'xBR-LICENSE.txt': ('Hyllian', 'Permission is hereby granted',
                        'THE SOFTWARE IS PROVIDED "AS IS"', 'THE SOFTWARE.'),
    'PresentationShaders-NOTICE.txt': ('Maxim Stepin', 'Cameron Zemek', 'Jules Blok',
                                      'Hyllian', 'LGPL-2.1-or-later',
                                      'https://github.com/libretro/glsl-shaders'),
}
# Android public platform libraries may be absent from the APK. All other
# DT_NEEDED names must be packaged in the same ABI directory.
SYSTEM_LIBS = {'libandroid.so', 'libaaudio.so', 'libamidi.so', 'libbinder_ndk.so',
               'libc.so', 'libcamera2ndk.so', 'libdl.so', 'libEGL.so',
               'libGLESv1_CM.so', 'libGLESv2.so', 'libGLESv3.so',
               'libjnigraphics.so', 'liblog.so', 'libm.so', 'libmediandk.so',
               'libnativewindow.so', 'libneuralnetworks.so', 'libOpenMAXAL.so',
               'libOpenSLES.so', 'libstdc++.so', 'libsync.so', 'libvulkan.so',
               'libz.so'}
COUNTS = ('tests', 'failures', 'errors', 'skipped')


def sha256(path: Path) -> str:
    h = hashlib.sha256()
    with path.open('rb') as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b''):
            h.update(block)
    return h.hexdigest()


def file_info(path: Path) -> dict:
    st = path.stat()
    return {'path': str(path), 'bytes': st.st_size, 'sha256': sha256(path),
            'mtime_utc': datetime.fromtimestamp(st.st_mtime, timezone.utc).isoformat()}


def command(argv: list[str], env: dict | None = None) -> dict:
    try:
        result = subprocess.run(argv, capture_output=True, text=True,
                                errors='replace', timeout=120, env=env)
        return {'command': argv, 'returncode': result.returncode,
                'stdout': result.stdout, 'stderr': result.stderr}
    except (OSError, subprocess.TimeoutExpired) as exc:
        return {'command': argv, 'returncode': None, 'stdout': '', 'stderr': str(exc)}


def choose_tool(explicit: str | None, candidates: list[Path], name: str) -> str | None:
    if explicit:
        return str(Path(explicit).expanduser().resolve())
    for path in candidates:
        if path.is_file() and os.access(path, os.X_OK):
            return str(path)
    return shutil.which(name)


class Audit:
    def __init__(self) -> None:
        self.data = {'schema_version': 1, 'generated_at_utc': datetime.now(timezone.utc).isoformat(),
                     'root': str(ROOT), 'expected': {**EXPECTED, 'abis': sorted(ABIS),
                                                    'debug_certificate_sha256': CERT},
                     'checks': [], 'limitations': [
                         'Existing test/lint XML is collected without running Gradle.',
                         'XML timestamps and hashes are recorded; reports are not cryptographically bound to the APK.',
                         'Static ELF/JNI checks do not prove on-device rendering or runtime behavior.']}

    def check(self, name: str, ok: bool, **evidence) -> None:
        self.data['checks'].append({'name': name, 'status': 'pass' if ok else 'fail', **evidence})

    def section(self, name: str, callback, *args) -> None:
        try:
            callback(*args)
        except Exception as exc:
            self.check(name + '_inspection', False, error=f'{type(exc).__name__}: {exc}')

    def reports(self) -> None:
        self.data['test_results'] = {}
        for variant in ('debug', 'release'):
            directory = ROOT / f'app/build/test-results/test{variant.title()}UnitTest'
            files = sorted(directory.glob('*.xml'))
            item = {'directory': str(directory), 'xml_files': [], 'suites': [],
                    'totals': {key: 0 for key in COUNTS}, 'parse_errors': []}
            for path in files:
                try:
                    item['xml_files'].append(file_info(path))
                    root = ET.parse(path).getroot()
                    if root.tag not in ('testsuite', 'testsuites'):
                        raise ValueError(f'Unexpected root element: {root.tag}')
                    # Only leaf suites contribute counts, avoiding nested aggregate double counts.
                    suites = [s for s in root.iter('testsuite') if not s.findall('testsuite')]
                    if not suites:
                        raise ValueError('No testsuite records')
                    for suite in suites:
                        counts = {key: int(suite.attrib[key]) for key in COUNTS}
                        if any(value < 0 for value in counts.values()):
                            raise ValueError('Negative test counts')
                        cases = suite.findall('testcase')
                        actual = {'tests': len(cases),
                                  'failures': sum(c.find('failure') is not None for c in cases),
                                  'errors': sum(c.find('error') is not None for c in cases),
                                  'skipped': sum(c.find('skipped') is not None for c in cases)}
                        if counts != actual:
                            raise ValueError(f'Counters do not match testcases: {counts} != {actual}')
                        item['suites'].append({'file': str(path), 'name': suite.get('name'),
                                               'timestamp': suite.get('timestamp'),
                                               'time': suite.get('time'), **counts})
                        for key in COUNTS:
                            item['totals'][key] += counts[key]
                except (OSError, ValueError, ET.ParseError, KeyError) as exc:
                    item['parse_errors'].append({'path': str(path), 'error': str(exc)})
            item['suite_count'] = len(item['suites'])
            item['status'] = ('missing' if not files else 'fail' if item['parse_errors'] or
                              item['totals']['failures'] or item['totals']['errors'] or
                              not item['totals']['tests'] else 'pass')
            self.data['test_results'][variant] = item
            self.check(f'unit_tests_{variant}', item['status'] == 'pass',
                       status_detail=item['status'], suites=item['suite_count'], **item['totals'])
        self.data['lint_results'] = {}
        for variant in ('debug', 'release'):
            path = ROOT / f'app/build/reports/lint-results-{variant}.xml'
            item = {'path': str(path), 'status': 'missing'}
            if path.is_file():
                try:
                    item.update(file_info(path))
                    root = ET.parse(path).getroot()
                    if root.tag != 'issues':
                        raise ValueError(f'Unexpected lint root: {root.tag}')
                    issues = root.findall('issue')
                    severities = Counter(issue.get('severity', 'Unknown') for issue in issues)
                    item.update({'severity_counts': dict(severities),
                                 'warnings': severities['Warning'],
                                 'errors': severities['Error'] + severities['Fatal'],
                                 'issues': [{'id': i.get('id'), 'severity': i.get('severity'),
                                             'message': i.get('message')} for i in issues]})
                    item['status'] = 'pass' if item['errors'] == 0 else 'fail'
                except (OSError, ValueError, ET.ParseError) as exc:
                    item.update(status='fail', error=str(exc))
            self.data['lint_results'][variant] = item
            self.check(f'lint_{variant}', item['status'] == 'pass',
                       status_detail=item['status'], warnings=item.get('warnings'), errors=item.get('errors'))

    def badging(self, apk: Path, tool: str | None) -> None:
        if not tool:
            self.check('manifest_badging', False, error='aapt2 not found')
            return
        result = command([tool, 'dump', 'badging', str(apk)])
        self.data['badging'] = result
        found = {}
        package_line = next((line for line in result['stdout'].splitlines()
                             if line.startswith('package:')), '')
        fields = dict(re.findall(r"(\w+)='([^']*)'", package_line))
        found.update(package=fields.get('name'), versionName=fields.get('versionName'),
                     versionCode=fields.get('versionCode'))
        for name, marker in (('minSdk', '(?:minSdkVersion|sdkVersion)'),
                             ('targetSdk', 'targetSdkVersion')):
            match = re.search(r"^" + marker + r":'([^']*)'", result['stdout'], re.M)
            found[name] = match.group(1) if match else None
        self.data['manifest'] = found
        self.check('aapt2_execution', result['returncode'] == 0, returncode=result['returncode'])
        for name, expected in EXPECTED.items():
            self.check('manifest_' + name, found[name] == expected,
                       actual=found[name], expected=expected)
        match = re.search(r'^native-code:(.*)$', result['stdout'], re.M)
        declared = re.findall(r"'([^']+)'", match.group(1)) if match else []
        self.check('badging_abis', set(declared) == set(ABIS), actual=declared, expected=sorted(ABIS))

    def signature(self, apk: Path, tool: str | None, java_home: Path) -> None:
        if not tool:
            self.check('apk_signature', False, error='apksigner not found in SDK build-tools or PATH')
            return
        env = os.environ.copy()
        env['JAVA_HOME'] = str(java_home)
        env['PATH'] = str(java_home / 'bin') + os.pathsep + env.get('PATH', '')
        result = command([tool, 'verify', '--verbose', '--print-certs', str(apk)], env)
        # Match signer certificates, excluding optional source-stamp certificate digests.
        certs = re.findall(r'^Signer #\d+ certificate SHA-256 digest:\s*([0-9A-Fa-f:]+)\s*$',
                           result['stdout'], re.M)
        digests = [value.replace(':', '').lower() for value in certs]
        subjects = re.findall(r'^Signer #\d+ certificate DN:\s*(.+)$', result['stdout'], re.M)
        self.data['signature'] = {**result, 'certificate_sha256': digests, 'subjects': subjects}
        self.check('signature_verified', result['returncode'] == 0, returncode=result['returncode'])
        self.check('debug_certificate_sha256', digests == [CERT], actual=digests, expected=[CERT])

    def licenses(self, archive: zipfile.ZipFile, names: set[str]) -> None:
        self.data['licenses'] = []
        for filename, markers in LICENSES.items():
            entry = 'assets/licenses/' + filename
            source = ROOT / 'runtime/jlmod/src/assets/licenses' / filename
            item = {'entry': entry, 'source': str(source), 'present': entry in names}
            if entry in names:
                data = archive.read(entry)
                item.update(bytes=len(data), sha256=hashlib.sha256(data).hexdigest())
                text = data.decode('utf-8', errors='replace')
                item['missing_markers'] = [marker for marker in markers if marker not in text]
                if source.is_file():
                    item['source_sha256'] = sha256(source)
                item['matches_source'] = item['sha256'] == item.get('source_sha256')
            self.data['licenses'].append(item)
            self.check('license_' + filename, bool(item.get('matches_source')) and
                       not item.get('missing_markers', ['missing asset']), **item)

    def natives(self, archive: zipfile.ZipFile, names: set[str], readelf: str | None) -> None:
        native_entries = sorted(name for name in names if name.startswith('lib/') and name.endswith('.so'))
        abis = sorted({name.split('/')[1] for name in native_entries})
        self.check('native_abis', set(abis) == set(ABIS), actual=abis, expected=sorted(ABIS))
        self.data['native_libraries'] = []
        if not readelf:
            self.check('readelf_available', False, error='readelf not found; JNI/dependency checks unavailable')
        expected_entries = set()
        for abi in ABIS:
            sources = sorted((ROOT / 'app/src/main/jniLibs' / abi).glob('*.so'))
            expected_entries.update(f'lib/{abi}/{path.name}' for path in sources)
            for required in ('librenderbridge.so', 'libnative-lib.so'):
                entry = f'lib/{abi}/{required}'
                self.check(f'required_native_{abi}_{required}', entry in names,
                           entry=entry, source_exists=(ROOT / 'app/src/main/jniLibs' / abi / required).is_file())
        self.check('source_native_inventory', not (expected_entries - names),
                   missing=sorted(expected_entries - names), expected_count=len(expected_entries))
        owners = {abi: defaultdict(list) for abi in ABIS}
        with tempfile.TemporaryDirectory(prefix='nokia-012-audit-') as scratch:
            for index, entry in enumerate(native_entries):
                parts = entry.split('/')
                if len(parts) != 3 or parts[1] not in ABIS:
                    self.check('native_entry_path_' + entry, False, entry=entry)
                    continue
                _, abi, filename = parts
                data = archive.read(entry)
                item = {'entry': entry, 'abi': abi, 'bytes': len(data),
                        'sha256': hashlib.sha256(data).hexdigest()}
                source = ROOT / 'app/src/main/jniLibs' / abi / filename
                if source.is_file():
                    item['source_sha256'] = sha256(source)
                    self.check('native_hash_' + entry, item['sha256'] == item['source_sha256'],
                               actual=item['sha256'], expected=item['source_sha256'])
                elif filename in ('libnative-lib.so', 'librenderbridge.so'):
                    self.check('native_source_' + entry, False, error='Required original source library missing')
                # Dependencies may add libraries beyond app jniLibs; inventory them, too.
                item['source_path'] = str(source) if source.is_file() else None
                valid = (len(data) >= 20 and data[:4] == b'\x7fELF' and data[5] == 1)
                if valid:
                    item['elf_class'] = data[4]
                    item['elf_machine'] = struct.unpack_from('<H', data, 18)[0]
                    item['elf_type'] = struct.unpack_from('<H', data, 16)[0]
                    valid = ((item['elf_class'], item['elf_machine']) == ABIS[abi]
                             and item['elf_type'] == 3)
                self.check('native_arch_' + entry, valid, abi=abi,
                           elf_class=item.get('elf_class'), elf_machine=item.get('elf_machine'))
                if readelf and valid:
                    path = Path(scratch) / f'{index}.so'
                    path.write_bytes(data)
                    result = command([readelf, '--wide', '--dyn-syms', '--dynamic', str(path)])
                    item['readelf_returncode'] = result['returncode']
                    if result['returncode'] != 0:
                        item['readelf_error'] = result['stderr']
                    self.check('native_readelf_' + entry, result['returncode'] == 0,
                               error=result['stderr'] if result['returncode'] != 0 else None)
                    needed = re.findall(r'\(NEEDED\).*?\[([^\]]+)\]', result['stdout'])
                    item['needed'] = needed
                    missing = [lib for lib in needed if lib not in SYSTEM_LIBS
                               and f'lib/{abi}/{lib}' not in names]
                    self.check('native_dependencies_' + entry, not missing, missing=missing)
                    exports = []
                    for line in result['stdout'].splitlines():
                        cols = line.split()
                        if (len(cols) >= 8 and re.fullmatch(r'\d+:', cols[0]) and
                                cols[4] in ('GLOBAL', 'WEAK') and cols[5] in ('DEFAULT', 'PROTECTED')
                                and cols[6] != 'UND'):
                            exports.append(cols[7].split('@')[0])
                    item['bridge_jni_exports'] = sorted(JNI_EXPORTS.intersection(exports))
                    for symbol in item['bridge_jni_exports']:
                        owners[abi][symbol].append(entry)
                    if filename == 'librenderbridge.so':
                        self.check('bridge_exports_' + abi, JNI_EXPORTS.issubset(exports),
                                   actual=item['bridge_jni_exports'], expected=sorted(JNI_EXPORTS))
                        self.check('bridge_links_core_' + abi, 'libnative-lib.so' in needed, needed=needed)
                self.data['native_libraries'].append(item)
        self.data['bridge_jni_owners'] = {abi: dict(symbols) for abi, symbols in owners.items()}
        for abi in ABIS:
            expected_owner = [f'lib/{abi}/librenderbridge.so']
            for symbol in sorted(JNI_EXPORTS):
                self.check('unique_bridge_jni_' + abi + '_' + symbol,
                           owners[abi][symbol] == expected_owner,
                           actual=owners[abi][symbol], expected=expected_owner)
            hashes = defaultdict(list)
            for item in self.data['native_libraries']:
                if item['abi'] == abi:
                    hashes[item['sha256']].append(item['entry'])
            duplicates = [entries for entries in hashes.values() if len(entries) > 1]
            self.check('duplicate_native_content_' + abi, not duplicates, duplicates=duplicates)

    def apk(self, apk: Path, args) -> None:
        self.data['apk'] = {'path': str(apk), 'exists': apk.is_file()}
        self.check('apk_exists', apk.is_file(), path=str(apk))
        if not apk.is_file():
            return
        self.data['apk'].update(file_info(apk))
        self.section('badging', self.badging, apk, args.aapt2)
        self.section('signature', self.signature, apk, args.apksigner, args.java_home)
        with zipfile.ZipFile(apk) as archive:
            counts = Counter(info.filename for info in archive.infolist())
            names = set(counts)
            self.check('zip_unique_entries', all(count == 1 for count in counts.values()),
                       duplicates={name: count for name, count in counts.items() if count > 1})
            corrupt = archive.testzip()
            self.check('zip_crc_integrity', corrupt is None, first_bad_entry=corrupt)
            self.section('licenses', self.licenses, archive, names)
            self.section('natives', self.natives, archive, names, args.readelf)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('apk', type=Path, help='Final APK path')
    parser.add_argument('--output', required=True, type=Path, help='New JSON report path (existing files are refused)')
    parser.add_argument('--version-name', default=EXPECTED['versionName'], help='Required manifest versionName; defaults to 0.1.12')
    parser.add_argument('--version-code', default=EXPECTED['versionCode'], help='Required positive manifest versionCode; defaults to 29')
    parser.add_argument('--aapt2', help='Override aapt2 executable')
    parser.add_argument('--apksigner', help='Override SDK apksigner executable')
    parser.add_argument('--readelf', help='Override host-compatible readelf executable')
    parser.add_argument('--java-home', type=Path, default=JAVA_HOME)
    parser.add_argument('--ndk', type=Path, default=NDK, help='NDK path for readelf fallback discovery')
    args = parser.parse_args()
    if not args.version_name.strip() or not re.fullmatch(r'[1-9][0-9]*', args.version_code):
        parser.error('--version-name must be nonempty and --version-code must be a positive integer')
    EXPECTED.update(versionName=args.version_name, versionCode=args.version_code)
    args.apk = args.apk.expanduser().resolve()
    args.output = args.output.expanduser().resolve()
    if args.output == args.apk or args.output.exists():
        parser.error('--output must be a new path distinct from the APK; existing files are never overwritten')
    if args.output.suffix.lower() != '.json':
        parser.error('--output must end with .json')
    if not args.output.parent.is_dir():
        parser.error('--output parent directory must already exist')
    # Prevent a read-only audit from creating files inside source trees.
    for tree in ('app/src', 'runtime', 'tools'):
        if args.output.is_relative_to(ROOT / tree):
            parser.error('--output must not be inside source, runtime, or tools directories')
    args.aapt2 = choose_tool(args.aapt2, [Path('/tmp/nokia-check/bin/aapt2')], 'aapt2')
    def version_key(path):
        return tuple(int(n) for n in re.findall(r'\d+', path.parent.name))
    sdk_roots = [SDK]
    for name in ('ANDROID_HOME', 'ANDROID_SDK_ROOT'):
        if os.environ.get(name):
            sdk_roots.append(Path(os.environ[name]))
    signers = [path for root in sdk_roots for path in root.glob('build-tools/*/apksigner')]
    args.apksigner = choose_tool(args.apksigner, sorted(signers, key=version_key, reverse=True), 'apksigner')
    # Prefer native host readelf; bundled NDK tools can target a different host ISA.
    args.readelf = choose_tool(args.readelf, [Path('/usr/bin/readelf')], 'readelf')
    if not args.readelf:
        args.readelf = choose_tool(None, sorted(args.ndk.glob('toolchains/llvm/prebuilt/*/bin/llvm-readelf')), 'llvm-readelf')
    audit = Audit()
    audit.data['tools'] = {'aapt2': args.aapt2, 'apksigner': args.apksigner,
                           'readelf': args.readelf, 'java_home': str(args.java_home), 'ndk': str(args.ndk)}
    audit.section('reports', audit.reports)
    audit.section('apk', audit.apk, args.apk, args)
    checks = audit.data['checks']
    failures = [check['name'] for check in checks if check['status'] == 'fail']
    audit.data['status'] = 'fail' if failures else 'pass'
    audit.data['summary'] = {'passed': len(checks) - len(failures), 'failed': len(failures),
                             'failed_checks': failures}
    try:
        # Exclusive creation prevents clobbering files, including a concurrent audit.
        with args.output.open('x', encoding='utf-8') as stream:
            json.dump(audit.data, stream, ensure_ascii=False, indent=2)
            stream.write('\n')
    except OSError as exc:
        print(f'Cannot write JSON report: {exc}', file=sys.stderr)
        return 1
    print(f"{audit.data['status'].upper()}: {len(checks) - len(failures)} passed, {len(failures)} failed; {args.output}")
    if failures:
        print('Failed checks: ' + ', '.join(failures), file=sys.stderr)
    return 1 if failures else 0


if __name__ == '__main__':
    sys.exit(main())
