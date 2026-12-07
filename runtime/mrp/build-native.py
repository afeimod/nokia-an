#!/usr/bin/env python3
"""Build both Android MRP ABIs; --check verifies shipped binaries without a toolchain.

No Gradle invocation. Outputs default to a new explicit directory; --install is
required to replace checked-in .so files and NATIVE-BUILD.json after a rebuild.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import urllib.request

ROOT = Path(__file__).resolve().parent
CPP = ROOT / 'src/main/cpp'
ABIS = {'arm64-v8a': 'aarch64-linux-android23',
        'armeabi-v7a': 'armv7a-linux-androideabi23'}
SOURCES = ('android_platform.c', 'stb_image_impl.c', 'core/emulator.c',
           'core/bridge.c', 'core/fileLib.c', 'core/network.c',
           'core/utils.c', 'core/rbtree.c', 'core/memory.c')
WARNINGS = ('-Wall', '-Wno-unused-variable', '-Wno-unused-function',
            '-Wno-unused-value', '-Wno-implicit-function-declaration',
            '-Wno-int-conversion', '-Wno-incompatible-pointer-types',
            '-Wno-pointer-sign', '-Wno-format', '-Wno-return-type')
PIN = '6315fea7cf997ffdef41844656a68f6c50151f7e'


def sha256(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def verify_shipped():
    report = json.loads((ROOT / 'NATIVE-BUILD.json').read_text())
    assert report['source_files'], 'Empty source inventory'
    for relative, expected in report['source_files'].items():
        assert sha256(CPP / relative) == expected, 'Stale native source: ' + relative
    for abi in ABIS:
        path = ROOT / 'src/main/jniLibs' / abi / 'libnokia_mrp.so'
        assert sha256(path) == report['abis'][abi]['sha256'], 'Stale binary: ' + abi
        assert path.stat().st_size == report['abis'][abi]['size']
    assets = ROOT / 'src/main/assets/mrp'
    for asset in json.loads((assets / 'ASSETS.json').read_text())['assets']:
        path = assets / asset['path']
        assert sha256(path) == asset['sha256'] and path.stat().st_size == asset['size'], path
    print('Verified all native source hashes, both shipped ABI binaries and 3 runtime data files')


def archive_item(abi):
    upstream = json.loads((ROOT / 'UPSTREAM.json').read_text())
    assert upstream['commit'] == PIN
    suffix = '/unicorn/lib/' + abi + '/libunicorn.a'
    return next(item for item in upstream['files'] if item['path'].endswith(suffix))


def verify_archive(path, item):
    data = path.read_bytes()
    gitsha = hashlib.sha1(b'blob ' + str(len(data)).encode() + b'\0' + data).hexdigest()
    assert len(data) == item['size'] and gitsha == item['sha'], 'Wrong pinned archive: ' + str(path)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true')
    parser.add_argument('--toolchain', type=Path, help='NDK toolchains/llvm/prebuilt/<host> directory')
    parser.add_argument('--compiler', default=os.environ.get('CC', 'clang'), help='Executable host Clang')
    parser.add_argument('--linker', help='Executable ld.lld path (optional)')
    parser.add_argument('--unicorn-dir', type=Path, help='Directory containing <ABI>/libunicorn.a')
    parser.add_argument('--fetch-unicorn', action='store_true', help='Fetch missing pinned archives and verify Git blobs')
    parser.add_argument('--output', type=Path, help='New, nonexistent output directory')
    parser.add_argument('--install', action='store_true', help='Install built binaries and regenerate NATIVE-BUILD.json')
    args = parser.parse_args()
    if args.check:
        verify_shipped()
        return
    if not args.output or not args.toolchain or not args.unicorn_dir:
        parser.error('building requires --output, --toolchain and --unicorn-dir')
    output = args.output.resolve()
    if output.exists():
        parser.error('--output must not already exist; keep previous build evidence intact')
    toolchain = args.toolchain.resolve()
    assert (toolchain / 'sysroot').is_dir(), 'Missing NDK sysroot'
    resource_dirs = list((toolchain / 'lib/clang').iterdir())
    assert len(resource_dirs) == 1, 'Expected one NDK Clang resource directory'
    resource = resource_dirs[0]
    compiler = shutil.which(args.compiler)
    assert compiler, 'Host Clang executable not found'
    archives = {}
    for abi in ABIS:
        item = archive_item(abi)
        path = args.unicorn_dir.resolve() / abi / 'libunicorn.a'
        if not path.exists() and args.fetch_unicorn:
            url = 'https://raw.githubusercontent.com/MrsEWE44/mrpbox-android-open/' + PIN + '/' + item['path']
            with urllib.request.urlopen(url, timeout=60) as response:
                data = response.read()
            path.parent.mkdir(parents=True, exist_ok=True)
            with path.open('xb') as stream:
                stream.write(data)
        verify_archive(path, item)
        archives[abi] = path
    output.mkdir(parents=True)
    snapshot = output / 'source-snapshot'
    shutil.copytree(CPP, snapshot)
    report = {'source': str(CPP), 'source_files': {
        str(path.relative_to(snapshot)): sha256(path) for path in sorted(snapshot.rglob('*')) if path.is_file()
    }, 'toolchain': str(toolchain), 'upstream_commit': PIN, 'abis': {}}
    for abi, triple in ABIS.items():
        directory = output / abi
        directory.mkdir()
        common = [compiler, '--target=' + triple, '--sysroot=' + str(toolchain / 'sysroot'),
                  '-resource-dir', str(resource), '-std=gnu11', '-O2', '-fPIC',
                  '-ffunction-sections', '-fdata-sections', '-DMRPBOX',
                  '-I' + str(snapshot), '-I' + str(snapshot / 'core'),
                  '-I' + str(snapshot / 'unicorn/include'), *WARNINGS]
        if abi == 'armeabi-v7a':
            common += ['-march=armv7-a', '-mthumb', '-mfloat-abi=softfp', '-mfpu=neon']
        objects = []
        for relative in SOURCES:
            obj = directory / (relative.replace('/', '_') + '.o')
            subprocess.run([*common, '-c', str(snapshot / relative), '-o', str(obj)], check=True)
            objects.append(str(obj))
        binary = directory / 'libnokia_mrp.so'
        link = [*common, '-fuse-ld=' + (args.linker or 'lld'), '-rtlib=compiler-rt',
                '-shared', '-Wl,--no-undefined', '-Wl,-soname,libnokia_mrp.so',
                '-Wl,-z,max-page-size=16384', '-Wl,--gc-sections', *objects,
                '-Wl,--start-group', str(archives[abi]), '-Wl,--end-group',
                '-lz', '-lm', '-llog', '-ljnigraphics', '-o', str(binary)]
        subprocess.run(link, check=True)
        data = binary.read_bytes()
        assert data[:4] == b'\x7fELF' and int.from_bytes(data[18:20], 'little') == (183 if abi == 'arm64-v8a' else 40)
        report['abis'][abi] = {'compile': common, 'objects': objects, 'link': link,
            'output': str(binary), 'sha256': sha256(binary), 'size': len(data),
            'unicorn_git_blob': archive_item(abi)['sha'], 'unicorn_sha256': sha256(archives[abi])}
        print(abi, len(data), sha256(binary), flush=True)
    rendered = json.dumps(report, indent=2) + '\n'
    (output / 'build-report.json').write_text(rendered)
    if args.install:
        # Both ABIs have linked successfully before any installed artifact is replaced.
        for abi in ABIS:
            destination = ROOT / 'src/main/jniLibs' / abi / 'libnokia_mrp.so'
            destination.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(output / abi / 'libnokia_mrp.so', destination)
        (ROOT / 'NATIVE-BUILD.json').write_text(rendered)
        verify_shipped()
    print('Build evidence:', output / 'build-report.json')


if __name__ == '__main__':
    main()
