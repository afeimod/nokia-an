#!/usr/bin/env python3
"""Compile and run the shell catalog contract test with only the JDK and Python stdlib."""
from pathlib import Path
import os
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
JAVA_BIN = Path(os.environ['JAVA_HOME'])/'bin' if os.environ.get('JAVA_HOME') else None
JAVAC = str(JAVA_BIN/'javac') if JAVA_BIN else shutil.which('javac')
JAVA = str(JAVA_BIN/'java') if JAVA_BIN else shutil.which('java')
if not JAVAC or not JAVA:
    raise SystemExit('A desktop JDK is required; set JAVA_HOME or add java/javac to PATH.')
with tempfile.TemporaryDirectory(prefix='nokia-shell-themes-test-') as output:
    subprocess.run([
        JAVAC, '-encoding', 'UTF-8', '-d', output,
        str(ROOT/'app/src/main/java/com/nokia/ultra/ShellThemes.java'),
        str(ROOT/'tools/tests/ShellThemesTest.java'),
    ], check=True)
    subprocess.run([
        JAVA, '-Djava.awt.headless=true', '-cp', output, 'com.nokia.ultra.ShellThemesTest',
        str(ROOT/'app/src/main/assets'),
    ], check=True)
