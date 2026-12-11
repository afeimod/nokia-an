#!/usr/bin/env python3
"""Check an APK's ARM-only portable runtimes, ELF dependencies and JNI exports.

Requires host readelf. This is static packaging validation, not an Android
runtime, graphics, audio, ROM-compatibility or APK-signature test.
"""
import argparse
import hashlib
import json
from pathlib import Path
import re
import struct
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
ABIS = {'arm64-v8a': (2, 183), 'armeabi-v7a': (1, 40)}
REQUIRED = {
    'libwie_android.so', 'libwie_midi.so', 'libnescore.so', 'libsnescore.so', 'libgbacore.so',
    'libgenesicore.so', 'libpcecore.so',
    'libgenesis_plus_gx_libretro_android.so', 'libgeargrafx_libretro_android.so',
}
JNI_LIBRARIES = {
    'WieNative': 'libwie_android.so', 'NativeBridge': 'libwie_android.so',
    'MidiSynthBridge': 'libwie_midi.so', 'NesNative': 'libnescore.so',
    'SnesNative': 'libsnescore.so', 'GbaNative': 'libgbacore.so',
    'GenesisNative': 'libgenesicore.so', 'PceNative': 'libpcecore.so',
}
ANDROID_LIBS = {
    'libc.so', 'libm.so', 'libdl.so', 'liblog.so', 'libandroid.so', 'libz.so',
    'libEGL.so', 'libGLESv1_CM.so', 'libGLESv2.so', 'libGLESv3.so',
    'libjnigraphics.so', 'libOpenSLES.so', 'libstdc++.so', 'libvulkan.so',
    'libmediandk.so', 'libaaudio.so', 'libnativewindow.so', 'libcamera2ndk.so',
}


def require(condition, message):
    if not condition:
        raise ValueError(message)


def jni_escape(value):
    return ''.join('_1' if c == '_' else '_' if c in './' else
                   '_2' if c == ';' else '_3' if c == '[' else
                   c if c.isascii() and c.isalnum() else f'_0{ord(c):04x}'
                   for c in value)


def expected_jni():
    result = {}
    for module in ('console-core', 'wie-core'):
        base = ROOT / 'modules' / module / 'src/main/java'
        for source in sorted(base.rglob('*.java')):
            text = source.read_text(encoding='utf-8')
            package = re.search(r'^\s*package\s+([\w.]+)\s*;', text, re.M)
            if not package:
                continue
            prefix = 'Java_' + jni_escape(package[1] + '.' + source.stem) + '_'
            methods = re.findall(r'\bnative\s+[\w<>\[\].]+\s+(\w+)\s*\(', text)
            if methods:
                result[source.stem] = [prefix + jni_escape(m) for m in methods]
    require(result, 'No module JNI declarations found')
    return result


def check(apk, readelf='readelf'):
    report = {'apk': str(apk), 'sha256': hashlib.sha256(apk.read_bytes()).hexdigest(),
              'bytes': apk.stat().st_size, 'abis': {}, 'static_validation_only': True}
    declarations = expected_jni()
    with zipfile.ZipFile(apk) as package, tempfile.TemporaryDirectory(prefix='portable-apk-') as tmp:
        names = package.namelist()
        require(len(names) == len(set(names)), 'Duplicate APK ZIP entries')
        entries = [n for n in names if n.startswith('lib/') and n.endswith('.so')]
        require(all(len(n.split('/')) == 3 for n in entries), 'Malformed native library path')
        present = {n.split('/')[1] for n in entries}
        require(present == set(ABIS), f'Expected exactly both ARM ABIs, found {sorted(present)}')
        for abi, (elf_class, machine) in ABIS.items():
            libraries = {n.split('/')[2]: n for n in entries if n.split('/')[1] == abi}
            require(REQUIRED <= libraries.keys(), f'{abi}: missing {sorted(REQUIRED - libraries.keys())}')
            records = {}
            exports = {}
            for name, entry in sorted(libraries.items()):
                data = package.read(entry)
                require(len(data) >= 52 and data[:4] == b'\x7fELF', f'{entry}: not ELF')
                require(data[4] == elf_class and data[5] == 1, f'{entry}: wrong ELF class/endian')
                require(struct.unpack_from('<H', data, 18)[0] == machine, f'{entry}: wrong ARM machine')
                local = Path(tmp) / name
                local.write_bytes(data)
                dynamic = subprocess.run([readelf, '--wide', '--dynamic', str(local)],
                                         capture_output=True, text=True, check=True).stdout
                needed = re.findall(r'\(NEEDED\).*\[([^\]]+)\]', dynamic)
                require(not (set(needed) - libraries.keys() - ANDROID_LIBS),
                        f'{entry}: unbundled non-system dependencies {sorted(set(needed) - libraries.keys() - ANDROID_LIBS)}')
                require('(TEXTREL)' not in dynamic, f'{entry}: Android-prohibited text relocations')
                symbols = subprocess.run([readelf, '--wide', '--dyn-syms', str(local)],
                                         capture_output=True, text=True, check=True).stdout
                library_exports = set()
                for line in symbols.splitlines():
                    fields = line.split()
                    if len(fields) >= 8 and fields[6] != 'UND':
                        library_exports.add(fields[7].split('@')[0])
                exports[name] = library_exports
                if name in REQUIRED:
                    records[name] = {'bytes': len(data), 'sha256': hashlib.sha256(data).hexdigest(),
                                     'needed': needed}
            for cls, methods in declarations.items():
                require(cls in JNI_LIBRARIES, f'JNI library mapping missing: {cls}')
                library_exports = exports[JNI_LIBRARIES[cls]]
                for symbol in methods:
                    require(symbol in library_exports or any(s.startswith(symbol + '__') for s in library_exports),
                            f'{abi}: JNI export missing in {JNI_LIBRARIES[cls]} for {cls}: {symbol}')
            report['abis'][abi] = {'total_libraries': len(libraries), 'required_libraries': records,
                                  'jni_methods_checked': sum(map(len, declarations.values()))}
    return report


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('apk', type=Path)
    parser.add_argument('--readelf', default='readelf')
    parser.add_argument('--report', type=Path)
    args = parser.parse_args()
    result = check(args.apk, args.readelf)
    output = json.dumps(result, indent=2, ensure_ascii=False) + '\n'
    if args.report:
        args.report.write_text(output, encoding='utf-8')
    print(output, end='')
