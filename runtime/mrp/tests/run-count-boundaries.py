#!/usr/bin/env python3
"""Compile and run the standalone real-Unicorn instruction-boundary regression."""
import argparse
import os
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--unicorn', type=Path, required=True,
                    help='Native Linux libunicorn.so.2, not an Android library')
parser.add_argument('--cc', default=os.environ.get('CC', 'clang-19'))
args = parser.parse_args()
unicorn = args.unicorn.resolve(strict=True)
with tempfile.TemporaryDirectory(prefix='mrp-count-boundaries-') as temporary:
    binary = Path(temporary) / 'count-boundaries'
    subprocess.run([args.cc, '-std=gnu11', '-O1',
                    '-I' + str(ROOT / 'src/main/cpp/unicorn/include'),
                    str(ROOT / 'tests/count-boundaries.c'), str(unicorn),
                    '-Wl,-rpath,' + str(unicorn.parent), '-o', str(binary)],
                   check=True, timeout=60)
    subprocess.run([str(binary)], check=True, timeout=60)
