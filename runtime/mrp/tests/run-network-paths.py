#!/usr/bin/env python3
"""Compile production network/file APIs and test real loopback transport locally."""
from pathlib import Path
import os
import subprocess
import tempfile
ROOT = Path(__file__).resolve().parents[1]
CPP = ROOT / 'src/main/cpp'
with tempfile.TemporaryDirectory(prefix='mrp-network-paths-') as temporary:
    work = Path(temporary)
    fs = work / 'fs'
    (fs / 'mythroad/Data').mkdir(parents=True)
    (fs / 'mythroad/Data/Sprite.dat').write_bytes(b'asset')
    outside = work / 'outside'
    outside.mkdir()
    (outside / 'secret').write_bytes(b'private')
    (fs / 'mythroad/Link').symlink_to(outside, target_is_directory=True)
    binary = work / 'network-paths'
    command = [os.environ.get('CC', 'clang-19'), '-std=gnu11', '-g', '-O1',
               '-ffunction-sections', '-fdata-sections', '-Wl,--gc-sections',
               '-I' + str(CPP), '-I' + str(CPP / 'unicorn/include'),
               str(ROOT / 'tests/network-paths.c'), str(CPP / 'core/fileLib.c'),
               str(CPP / 'core/utils.c'), str(CPP / 'core/rbtree.c'), '-pthread', '-lz', '-o', str(binary)]
    subprocess.run(command, check=True, timeout=60)
    subprocess.run([str(binary), str(fs)], check=True, timeout=20)
    assert (outside / 'secret').read_bytes() == b'private'
    assert not (outside / 'new').exists()
