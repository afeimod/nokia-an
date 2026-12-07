#!/usr/bin/env python3
"""Compile unmodified production C against real host Unicorn and JNI/bitmap doubles.

Requires a native Linux libunicorn.so.2 and a JDK's JNI headers. Fetches only the
pinned upstream launcher and MiniPC MRP samples into a temporary directory; nothing enters APK assets.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import struct
import zlib
import tempfile
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
CPP = ROOT / 'src/main/cpp'
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--unicorn', required=True, type=Path)
parser.add_argument('--java-home', type=Path, default=Path(os.environ.get('JAVA_HOME', '/usr/lib/jvm/default-java')))
parser.add_argument('--cc', default='clang-19')
parser.add_argument('--diagnostics', action='store_true')
parser.add_argument('--frame', type=Path, help='Optional PNG of the real guest framebuffer')
parser.add_argument('--sample', type=Path, help='Existing exact pinned dsm_gm.mrp (optional, avoids network)')
parser.add_argument('--editor-sample', type=Path, help='Existing exact pinned mpc.mrp (optional, avoids network)')
args = parser.parse_args()
assert (args.java_home / 'include/jni.h').is_file(), 'Set --java-home to a JDK with JNI headers'
assert args.unicorn.is_file(), 'Supply an actual native Linux Unicorn library'
before = {str(p.relative_to(CPP)): hashlib.sha256(p.read_bytes()).hexdigest() for p in CPP.rglob('*') if p.is_file()}
with tempfile.TemporaryDirectory(prefix='nokia-mrp-host-smoke-') as temporary:
    work = Path(temporary)
    stub = work / 'android'
    stub.mkdir()
    (stub / 'bitmap.h').write_text('''#pragma once
#include <jni.h>
#include <stdint.h>
#define ANDROID_BITMAP_RESULT_SUCCESS 0
#define ANDROID_BITMAP_FORMAT_RGB_565 4
typedef struct { uint32_t width,height,stride; int32_t format; uint32_t flags; } AndroidBitmapInfo;
int AndroidBitmap_getInfo(JNIEnv*,jobject,AndroidBitmapInfo*);
int AndroidBitmap_lockPixels(JNIEnv*,jobject,void**);
int AndroidBitmap_unlockPixels(JNIEnv*,jobject);
''')
    (stub / 'log.h').write_text('''#pragma once
#include <stdarg.h>
#include <stdio.h>
#define ANDROID_LOG_ERROR 6
static inline int __android_log_print(int p,const char*t,const char*f,...) { va_list a;va_start(a,f);int n=vfprintf(stderr,f,a);fputc(10,stderr);va_end(a);return n;}
''')
    fs = work / 'fs'
    shutil.copytree(ROOT / 'src/main/assets/mrp/fs', fs)
    # Public, pinned upstream launcher is a real ARM MRP; no test runtime substitute.
    path = 'app/src/main/assets/fs/mythroad/dsm_gm.mrp'
    if args.sample:
        data = args.sample.read_bytes()
    else:
        url = 'https://raw.githubusercontent.com/MrsEWE44/mrpbox-android-open/6315fea7cf997ffdef41844656a68f6c50151f7e/' + path
        with urllib.request.urlopen(url, timeout=30) as response:
            data = response.read()
    assert len(data) == 41315
    assert hashlib.sha1(b'blob 41315\0' + data).hexdigest() == '2ea16cc0283c50d671bf558c1d698ad97b27c3f9'
    (fs / 'mythroad/game.mrp').write_bytes(data)
    if args.editor_sample:
        editor_data = args.editor_sample.read_bytes()
    else:
        url = 'https://raw.githubusercontent.com/MrsEWE44/mrpbox-android-open/6315fea7cf997ffdef41844656a68f6c50151f7e/app/src/main/assets/fs/mythroad/mpc.mrp'
        with urllib.request.urlopen(url, timeout=30) as response:
            editor_data = response.read()
    assert len(editor_data) == 144474
    assert hashlib.sha1(b'blob 144474\0' + editor_data).hexdigest() == '5985b339c85aace1ac439ca8daf888f2ad1a7f2f'
    (fs / 'mythroad/editor.mrp').write_bytes(editor_data)
    compiler = [args.cc, '-std=gnu11', '-O1', '-g', '-DMRPBOX', '-D__ANDROID__',
        '-I' + str(work), '-I' + str(CPP), '-I' + str(CPP / 'core'),
        '-I' + str(CPP / 'unicorn/include'), '-I' + str(args.java_home / 'include'),
        '-I' + str(args.java_home / 'include/linux'), '-Wno-implicit-function-declaration',
        '-Wno-int-conversion', '-Wno-incompatible-pointer-types', '-Wno-pointer-sign',
        '-Wno-format', '-Wno-return-type', '-Wno-unused-value']
    if args.diagnostics:
        compiler.append('-DMRPBOX_DIAGNOSTICS')
    sources = [ROOT / 'tests/native-smoke.c'] + [CPP / name for name in (
        'stb_image_impl.c', 'core/bridge.c', 'core/fileLib.c', 'core/network.c',
        'core/utils.c', 'core/rbtree.c', 'core/memory.c')]
    binary = work / 'native-smoke'
    command = compiler + [str(p) for p in sources] + [str(args.unicorn.resolve()),
        '-Wl,-rpath,' + str(args.unicorn.resolve().parent), '-rdynamic', '-lz', '-lm', '-pthread', '-o', str(binary)]
    subprocess.run(command, check=True, timeout=90)
    print('Pinned launcher SHA-256:', hashlib.sha256(data).hexdigest(), flush=True)
    print('Pinned MiniPC SHA-256:', hashlib.sha256(editor_data).hexdigest(), flush=True)
    print('Host Unicorn SHA-256:', hashlib.sha256(args.unicorn.read_bytes()).hexdigest(), flush=True)
    env = dict(os.environ)
    if args.frame:
        env['MRP_SMOKE_PPM'] = str(work / 'frame.ppm')
    subprocess.run([str(binary), str(fs), 'game.mrp'], check=True, timeout=25, env=env)
    if args.frame:
        magic, dimensions, maximum, pixels = (work / 'frame.ppm').read_bytes().split(b'\n', 3)
        assert magic == b'P6' and maximum == b'255'
        width, height = map(int, dimensions.split())
        assert len(pixels) == width * height * 3
        def chunk(kind, data):
            return struct.pack('>I', len(data)) + kind + data + struct.pack('>I', zlib.crc32(kind + data))
        rows = b''.join(b'\0' + pixels[i:i + width * 3] for i in range(0, len(pixels), width * 3))
        png = b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', width, height, 8, 2, 0, 0, 0))
        args.frame.write_bytes(png + chunk(b'IDAT', zlib.compress(rows)) + chunk(b'IEND', b''))
        print('Real guest framebuffer:', args.frame)
after = {str(p.relative_to(CPP)): hashlib.sha256(p.read_bytes()).hexdigest() for p in CPP.rglob('*') if p.is_file()}
assert before == after, 'Production source changed during smoke test'
print('Production C files unchanged; host test does not certify Android .so execution, graphics or audio')
