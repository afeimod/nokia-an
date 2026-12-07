#!/usr/bin/env python3
"""Compile/run production policy, render plan, postprocessor on deterministic GLES fake."""
from pathlib import Path
import os
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
TESTS = ROOT / 'tests'
GRAPHICS = ROOT / 'src/java/javax/microedition/lcdui/graphics'
JDK = Path(os.environ.get('JAVA_HOME', '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64'))
with tempfile.TemporaryDirectory(prefix='nokia-chain-test-') as folder:
    sources = [GRAPHICS / (name + '.java') for name in (
        'PresentationPolicy', 'PresentationShaders', 'PresentationRenderPlan', 'PresentationPostProcessor',
        'LcdColorMatrix', 'LcdColorUniforms')]
    sources += sorted((TESTS / 'presentation-stubs').rglob('*.java'))
    tests = ['PresentationPolicyTest', 'PresentationShadersTest', 'PresentationPostProcessorTest', 'PresentationChainTest', 'PresentationPerformanceTest']
    sources += [TESTS / (name + '.java') for name in tests]
    subprocess.run([str(JDK / 'bin/javac'), '-encoding', 'UTF-8', '-d', folder, *map(str, sources)], check=True)
    for test in tests:
        subprocess.run([str(JDK / 'bin/java'), '-Xmx512m', '-cp', folder, test], check=True)
