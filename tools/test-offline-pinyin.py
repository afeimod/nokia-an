#!/usr/bin/env python3
"""Compile/run the production offline pinyin engine with only a JDK; never starts Gradle."""
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

root = Path(__file__).resolve().parents[1]
java_home = os.environ.get('JAVA_HOME')
javac = str(Path(java_home) / 'bin/javac') if java_home else shutil.which('javac')
if not javac:
    fallback = Path('/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64/bin/javac')
    javac = str(fallback) if fallback.exists() else None
if not javac:
    raise SystemExit('Set JAVA_HOME to a JDK (javac required).')
java = str(Path(javac).with_name('java'))
assets = root / 'app/src/main/assets/pinyin'
metadata = json.loads((assets / 'SOURCES.json').read_text())
dictionary = assets / 'dictionary.tsv'
raw = dictionary.read_bytes()
assert hashlib.sha256(raw).hexdigest() == metadata['sha256'], 'Dictionary integrity mismatch'
assert len(raw) == metadata['bytes'], 'Dictionary size mismatch'
rows = [line.split('\t') for line in raw.decode().splitlines() if line and not line.startswith('#')]
assert len(rows) == metadata['entries']
assert len({text for _, text, _ in rows if len(text) == 1}) == metadata['characters']
for name in ['pinyin-data', 'phrase-pinyin-data', 'jieba']:
    license_text = (assets / 'licenses' / (name + '-MIT.txt')).read_text()
    assert 'Permission is hereby granted' in license_text and 'Copyright' in license_text
assert metadata['syllables'] >= 410 and metadata['characters'] >= 20000
assert metadata['phrases'] >= 40000
print('PASS: asset SHA-256, row/repertoire counts, three MIT notices, broad dictionary coverage', flush=True)
with tempfile.TemporaryDirectory(prefix='nokia-pinyin-tests-') as out:
    subprocess.run([javac, '--release', '8', '-encoding', 'UTF-8', '-d', out,
                    str(root / 'app/src/main/java/com/nokia/ultra/OfflinePinyinEngine.java'),
                    str(root / 'app/src/test/java/com/nokia/ultra/OfflinePinyinEngineHostTest.java')], check=True)
    subprocess.run([java, '-Xmx192m', '-cp', out, 'com.nokia.ultra.OfflinePinyinEngineHostTest',
                    str(dictionary)], check=True, timeout=50)
