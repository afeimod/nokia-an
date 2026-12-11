#!/usr/bin/env python3
"""Validate both WIE ABI outputs, strip, and stage them with a build manifest."""
import argparse
import datetime
import hashlib
import importlib.util
import json
from pathlib import Path
import re
import shutil
import subprocess
import tempfile

MODULE = Path(__file__).resolve().parents[1]


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--source', required=True, type=Path)
    parser.add_argument('--arm64', required=True, type=Path)
    parser.add_argument('--armv7', required=True, type=Path)
    parser.add_argument('--strip-tool', required=True)
    args = parser.parse_args()
    source = args.source.resolve(strict=True)
    subprocess.run(['python3', str(MODULE / 'scripts/prepare-native-source.py'), '--check', str(source)], check=True)
    spec = importlib.util.spec_from_file_location('wie_elf_audit', MODULE / 'audit/verify-wipi-artifacts.py')
    audit = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(audit)
    declarations = (MODULE / 'src/main/java/com/jjongjjongs/minimobile/NativeBridge.java').read_text()
    required = {'Java_com_jjongjjongs_minimobile_NativeBridge_' + name
                for name in re.findall(r'public static native\s+\S+\s+(\w+)\s*\(', declarations)}
    build = {
        'schemaVersion': 1,
        'builtAtUtc': datetime.datetime.now(datetime.timezone.utc).isoformat(),
        'sourceCommit': subprocess.check_output(['git', '-C', str(source), 'rev-parse', 'HEAD'], text=True).strip(),
        'sourceLockSha256': digest(MODULE / 'native-source.json'),
        'patchSha256': digest(MODULE / 'patches/wipi-dynamic-mix.patch'),
        'sourceFiles': {name: digest(source / name) for name in (
            'Cargo.lock', 'wie_wipi_c/src/api/graphics.rs',
            'wie_wipi_c/src/api/graphics/pixel_op.rs', 'data/binary_patches.toml')},
        'rustc': subprocess.check_output(['rustc', '--version'], text=True).strip(),
        'cargo': subprocess.check_output(['cargo', '--version'], text=True).strip(),
        'stripTool': str(Path(shutil.which(args.strip_tool) or args.strip_tool).resolve()),
        'abis': {},
        'scope': 'Source-verified native build and payload hashes; device rendering is not established by this manifest.',
    }
    (MODULE / 'build').mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(prefix='wie-stage-', dir=MODULE / 'build') as temporary:
        ready = {}
        for abi, original, bits, machine in (
                ('arm64-v8a', args.arm64, 64, 183), ('armeabi-v7a', args.armv7, 32, 40)):
            original = original.resolve(strict=True)
            target = Path(temporary) / abi / 'libwie_android.so'
            target.parent.mkdir(parents=True)
            shutil.copyfile(original, target)
            subprocess.run([args.strip_tool, '--strip-unneeded', str(target)], check=True)
            info = audit.elf_info(target.read_bytes())
            if (info['elf_class'], info['machine'], info['type']) != (bits, machine, 3):
                raise ValueError(f'{abi}: incorrect ELF identity')
            missing = required - set(info['jni_exports'])
            if missing:
                raise ValueError(f'{abi}: missing JNI exports: {sorted(missing)}')
            if abi == 'arm64-v8a' and any(segment['alignment'] < 16384 for segment in info['load_segments']):
                raise ValueError('ARM64 library does not support 16 KiB segment alignment')
            dynamic = subprocess.check_output(['readelf', '-d', str(target)], text=True)
            needed = re.findall(r'\(NEEDED\).*?\[(.*?)\]', dynamic)
            if set(needed) - {'liblog.so', 'libdl.so', 'libm.so', 'libc.so', 'libandroid.so'} or '(TEXTREL)' in dynamic:
                raise ValueError(f'{abi}: unexpected Android dependencies or text relocations: {needed}')
            build['abis'][abi] = {
                'sha256': digest(target), 'unstrippedSha256': digest(original),
                'bytes': target.stat().st_size, 'elfClass': bits, 'machine': machine,
                'requiredJniExports': len(required), 'needed': needed,
            }
            ready[abi] = target
        # Validate both before replacing either; publish the manifest last. A partial
        # staging failure cannot pass Gradle's manifest/hash gate.
        for abi, prepared in ready.items():
            output = MODULE / 'src/main/jniLibs' / abi / 'libwie_android.so'
            output.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(prepared, output)
            if digest(output) != build['abis'][abi]['sha256']:
                raise ValueError(f'{abi}: staged payload differs from verified output')
        (MODULE / 'native-build.json').write_text(json.dumps(build, indent=2) + '\n')
    print(json.dumps(build, indent=2))


if __name__ == '__main__':
    main()
