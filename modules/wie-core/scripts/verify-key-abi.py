#!/usr/bin/env python3
"""Audit WIE wire keys using the evidence appropriate to the library build.

For source-built, stripped libraries, verify pinned source/JNI forwarding and
manifest payload hashes. For legacy reference prebuilts, recover the actual
lookup table and Rust labels from the ELF instructions. These are deliberately
reported as different verification methods.
"""
from pathlib import Path
import hashlib
import json
import re
import struct
import subprocess

MODULE = Path(__file__).resolve().parents[1]
EXPECTED = ["UP", "DOWN", "LEFT", "RIGHT", "OK", "LEFT_SOFT_KEY", "RIGHT_SOFT_KEY",
            "CLEAR", *["NUM" + str(i) for i in range(10)], "STAR", "HASH", "CALL", "HANGUP"]
TARGETS = ["UP", "DOWN", "LEFT", "RIGHT", "OK", "SOFT_LEFT", "SOFT_RIGHT", "CLEAR",
           *map(str, range(10)), "*", "#", "CALL", "END"]


def signed(value, bits):
    return value - (1 << bits) if value & (1 << (bits - 1)) else value


class Elf:
    def __init__(self, path):
        self.data = path.read_bytes()
        assert self.data[:4] == b"\x7fELF" and self.data[5] == 1, path
        self.wide = self.data[4] == 2
        h = struct.unpack_from("<16sHHIQQQIHHHHHH" if self.wide else "<16sHHIIIIIHHHHHH", self.data)
        self.machine = h[2]
        self.segments = []
        for i in range(h[10]):
            p = struct.unpack_from("<IIQQQQQQ" if self.wide else "<IIIIIIII", self.data, h[5] + i * h[9])
            if p[0] == 1:
                self.segments.append((p[3] if self.wide else p[2], p[5] if self.wide else p[4],
                                      p[2] if self.wide else p[1]))
        sections = [struct.unpack_from("<IIQQQQIIQQ" if self.wide else "<IIIIIIIIII", self.data,
                                      h[6] + i * h[11]) for i in range(h[12])]
        self.symbols = {}
        for section in sections:
            if section[1] not in (2, 11):
                continue
            strings = sections[section[6]]
            names = self.data[strings[4]:strings[4] + strings[5]]
            for offset in range(section[4], section[4] + section[5], section[9]):
                s = struct.unpack_from("<IBBHQQ" if self.wide else "<IIIBBH", self.data, offset)
                name = names[s[0]:names.find(b"\0", s[0])].decode("ascii")
                value = s[4] if self.wide else s[1]
                if name and value:
                    self.symbols[name] = value

    def at(self, address, size):
        for base, length, offset in self.segments:
            if base <= address and address + size <= base + length:
                return self.data[offset + address - base:offset + address - base + size]
        raise AssertionError("ELF address out of bounds: " + hex(address))

    def u32(self, address):
        return struct.unpack("<I", self.at(address, 4))[0]

    def u16(self, address):
        return struct.unpack("<H", self.at(address, 2))[0]

    def symbol(self, match):
        values = {v for k, v in self.symbols.items() if match(k)}
        assert len(values) == 1, values
        return values.pop() & ~1

    def arm64_address(self, pc):
        adrp, add = self.u32(pc), self.u32(pc + 4)
        assert adrp & 0x9F000000 == 0x90000000, hex(pc)
        assert add & 0xFFC00000 == 0x91000000, hex(pc + 4)
        assert (adrp & 31) == ((add >> 5) & 31) == (add & 31)
        page = (pc & ~0xFFF) + (signed(((adrp >> 5) & 0x7FFFF) * 4 + ((adrp >> 29) & 3), 21) << 12)
        return page + ((add >> 10) & 0xFFF)

    def thumb_address(self, ldr_pc, add_pc):
        instruction = self.u16(ldr_pc)
        assert instruction & 0xF800 == 0x4800, hex(ldr_pc)
        literal = ((ldr_pc + 4) & ~3) + (instruction & 255) * 4
        return (self.u32(literal) + add_pc + 4) & 0xFFFFFFFF


def check_library(abi):
    elf = Elf(MODULE / "src/main/jniLibs" / abi / "libwie_android.so")
    jni = elf.symbol(lambda n: n == "Java_com_jjongjjongs_minimobile_NativeBridge_nativeKey")
    runner = elf.symbol(lambda n: n.endswith("_11wie_android6runner3key"))
    debug = elf.symbol(lambda n: "7KeyCode" in n and n.endswith("5Debug3fmt"))
    if elf.machine == 183:  # AArch64
        assert elf.u32(jni + 0x14) == 0x2A0203E0  # mov w0, w2: forward the Java int unchanged
        branch = elf.u32(jni + 0x1C)
        assert branch & 0xFC000000 == 0x94000000
        assert jni + 0x1C + (signed(branch & 0x3FFFFFF, 26) << 2) == runner
        assert elf.u32(runner + 0x14) == 0x7100541F  # cmp w0, #21
        assert elf.u32(runner + 0x28) == 0x38604914  # ldrb w20, [x8, w0, uxtw]
        lookup = elf.arm64_address(runner + 0x20)
        lengths = elf.arm64_address(debug + 4)
        labels = elf.arm64_address(debug + 0x14)
        rust_names = [elf.at(labels + signed(elf.u32(labels + i * 4), 32), elf.at(lengths + i, 1)[0]).decode()
                      for i in range(24)]
    elif elf.machine == 40:  # ARM Thumb
        assert elf.u16(jni + 6) == 0x4610  # mov r0, r2: forward the Java int unchanged
        a, b = elf.u16(jni + 0xE), elf.u16(jni + 0x10)
        assert a & 0xF800 == 0xF000 and b & 0xD000 == 0xD000
        sign = (a >> 10) & 1
        delta = (sign << 24) | ((1 ^ (((b >> 13) & 1) ^ sign)) << 23)
        delta |= (1 ^ (((b >> 11) & 1) ^ sign)) << 22
        delta |= (a & 0x3FF) << 12 | (b & 0x7FF) << 1
        assert jni + 0x12 + signed(delta, 25) == runner
        assert elf.u16(runner + 6) == 0x2815  # cmp r0, #21
        assert elf.u16(runner + 0x14) == 0x5C15  # ldrb r5, [r2, r0]
        lookup = elf.thumb_address(runner + 0xC, runner + 0x10)
        lengths = elf.thumb_address(debug, debug + 8)
        labels = elf.thumb_address(debug + 4, debug + 0xA)
        rust_names = [elf.at(elf.u32(labels + i * 4), elf.at(lengths + i, 1)[0]).decode() for i in range(24)]
    else:
        raise AssertionError("Unsupported ELF machine: " + str(elf.machine))
    actual = [rust_names[tag] for tag in elf.at(lookup, 22)]
    assert actual == EXPECTED, (abi, actual)
    print(abi + ": JNI forwards wire codes 0..21; all 22 Rust KeyCode labels verified")


def check_source_build():
    """Verify provenance for stripped source builds; old layout audit stays below.

    This checks the pinned source wire contract and final payload hashes. It is
    deliberately not described as an independent instruction-level binary audit.
    """
    manifest = json.loads((MODULE / 'native-build.json').read_text())
    lock_path = MODULE / 'native-source.json'
    lock = json.loads(lock_path.read_text())
    sha = lambda path: hashlib.sha256(path.read_bytes()).hexdigest()
    assert manifest['sourceLockSha256'] == sha(lock_path), 'Native build source lock changed'
    assert manifest['sourceCommit'] == lock['repository']['commit'], 'Wrong native source revision'
    assert manifest['patchSha256'] == sha(MODULE / lock['patch']['path']), 'Native patch changed'
    source = MODULE / 'build/wipi-source'
    subprocess.run(['python3', str(MODULE / 'scripts/prepare-native-source.py'), '--check', str(source)], check=True)
    runner = (source / 'wie_android/src/runner.rs').read_text()
    body = runner.split('fn key_code(index: i32)', 1)[1].split('///', 1)[0]
    codes = {int(index): name for index, name in re.findall(r'(\d+)\s*=>\s*KeyCode::([A-Z0-9_]+)', body)}
    assert codes == dict(enumerate(EXPECTED)), codes
    jni = (source / 'wie_android/src/jni_bridge.rs').read_text()
    assert 'guard(|| runner::key(index, pressed != 0));' in jni, 'JNI no longer forwards the wire index unchanged'
    for abi, machine in [('arm64-v8a', 183), ('armeabi-v7a', 40)]:
        path = MODULE / 'src/main/jniLibs' / abi / 'libwie_android.so'
        assert sha(path) == manifest['abis'][abi]['sha256'], f'{abi}: payload differs from reviewed source build'
        elf = Elf(path)
        assert elf.machine == machine
        elf.symbol(lambda name: name == 'Java_com_jjongjjongs_minimobile_NativeBridge_nativeKey')
        print(abi + ': pinned source wire codes 0..21 and staged JNI payload hash verified (source-build provenance)')


def main():
    if (MODULE / 'native-build.json').is_file():
        check_source_build()
    else:
        for abi in ('arm64-v8a', 'armeabi-v7a'):
            check_library(abi)
    source = (MODULE / "src/main/java/com/nokia/ultra/wie/WieKey.java").read_text()
    keys = re.findall(r'^\s*[A-Z0-9_]+\("([^"]+)",\s*(\d+),\s*(\d+)\)', source, re.M)
    actual = {int(code): target for target, code, bit in keys}
    assert actual == dict(enumerate(TARGETS)), actual
    assert len(keys) == 22 and {int(bit) for _, _, bit in keys} == set(range(22))
    print("WieKey: all Java wire codes match the bundled native ABI; all 22 host bits unique")


if __name__ == "__main__":
    main()
