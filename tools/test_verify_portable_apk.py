#!/usr/bin/env python3
"""Unit tests for packaging guardrails; mock readelf, never run guest code."""
import importlib.util
from pathlib import Path
import struct
import tempfile
import unittest
from unittest.mock import patch
from types import SimpleNamespace
import zipfile

spec = importlib.util.spec_from_file_location('portable_audit', Path(__file__).with_name('verify-portable-apk.py'))
audit = importlib.util.module_from_spec(spec)
spec.loader.exec_module(audit)


class PortableApkAuditTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.apk = Path(self.directory.name) / 'fixture.apk'

    def package(self, omit=None, wrong_machine=False, extra_abi=False):
        with zipfile.ZipFile(self.apk, 'w') as archive:
            for abi, (elf_class, machine) in audit.ABIS.items():
                for name in audit.REQUIRED:
                    if name == omit:
                        continue
                    data = bytearray(64)
                    data[:6] = b'\x7fELF' + bytes([elf_class, 1])
                    struct.pack_into('<H', data, 18, 62 if wrong_machine else machine)
                    archive.writestr(f'lib/{abi}/{name}', data)
            if extra_abi:
                archive.writestr('lib/x86/libwrong.so', b'not ELF')

    def readelf(self, command, **kwargs):
        if '--dynamic' in command:
            return SimpleNamespace(stdout='(NEEDED) Shared library: [libc.so]\n')
        return SimpleNamespace(stdout='1: 00000000 10 FUNC GLOBAL DEFAULT 1 Java_test_Core_tick\n')

    def check(self, readelf=None):
        with patch.object(audit, 'expected_jni', return_value={'Core': ['Java_test_Core_tick']}), \
             patch.dict(audit.JNI_LIBRARIES, {'Core': 'libwie_android.so'}), \
             patch.object(audit.subprocess, 'run', side_effect=readelf or self.readelf):
            return audit.check(self.apk)

    def test_complete_dual_arm_package_passes(self):
        self.package()
        report = self.check()
        self.assertTrue(report['static_validation_only'])
        self.assertEqual(set(audit.ABIS), set(report['abis']))
        self.assertEqual(64, len(report['sha256']))

    def test_missing_runtime_is_rejected(self):
        self.package(omit='libwie_android.so')
        with self.assertRaisesRegex(ValueError, 'missing'):
            self.check()

    def test_x86_is_rejected(self):
        self.package(extra_abi=True)
        with self.assertRaisesRegex(ValueError, 'exactly both ARM'):
            self.check()

    def test_wrong_elf_machine_is_rejected(self):
        self.package(wrong_machine=True)
        with self.assertRaisesRegex(ValueError, 'wrong ARM machine'):
            self.check()

    def test_missing_jni_symbol_is_rejected(self):
        self.package()
        with self.assertRaisesRegex(ValueError, 'JNI export missing'):
            self.check(lambda *args, **kwargs: SimpleNamespace(stdout=''))

    def test_unbundled_dependency_is_rejected(self):
        self.package()
        with self.assertRaisesRegex(ValueError, 'unbundled non-system'):
            self.check(lambda *args, **kwargs: SimpleNamespace(stdout='(NEEDED) Shared library: [libmissing.so]\n'))

    def test_text_relocations_are_rejected(self):
        self.package()
        with self.assertRaisesRegex(ValueError, 'text relocations'):
            self.check(lambda *args, **kwargs: SimpleNamespace(stdout='(TEXTREL) 0x0\n'))


if __name__ == '__main__':
    unittest.main()
