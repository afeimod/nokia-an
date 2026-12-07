#!/usr/bin/env python3
"""Convert the complete N82 attachment to a native-size lossless PNG.

No crop, resize, repaint or network access. Uses existing FFmpeg and stdlib PNG.
Run normally to rebuild; --check verifies every decoded source pixel and geometry.
"""
from pathlib import Path
from hashlib import sha256
import argparse
import shutil
import struct
import subprocess
import zlib

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "tools/handset-source/nokia-n82.webp"
OUTPUT = ROOT / "app/src/main/assets/images/nokia-n82-body.png"
SOURCE_SHA256 = "da77a323c929fd882d14cb8d07a23b283e3cde3eb1de4c698808402e91389bb7"
SIZE = (705, 1579)


def decode(path):
    if not shutil.which("ffmpeg"):
        raise RuntimeError("An existing FFmpeg is required to decode WebP; no dependencies are installed")
    data = subprocess.run(["ffmpeg", "-v", "error", "-nostdin", "-i", str(path),
                           "-frames:v", "1", "-f", "rawvideo", "-pix_fmt", "rgba", "-"],
                          check=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE).stdout
    if len(data) != SIZE[0] * SIZE[1] * 4:
        raise ValueError(f"Unexpected decoded dimensions for {path}")
    return data


def png_bytes(pixels):
    def chunk(kind, data):
        return (struct.pack(">I", len(data)) + kind + data
                + struct.pack(">I", zlib.crc32(kind + data) & 0xffffffff))
    stride = SIZE[0] * 4
    rows = b"".join(b"\0" + pixels[y * stride:(y + 1) * stride] for y in range(SIZE[1]))
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", *SIZE, 8, 6, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(rows, 9)) + chunk(b"IEND", b""))


def verify_source(source):
    if sha256(source.read_bytes()).hexdigest() != SOURCE_SHA256:
        raise ValueError("N82 source differs from the read-only user attachment")


def verify_output(output, pixels):
    data = output.read_bytes()
    if data[:8] != b"\x89PNG\r\n\x1a\n" or struct.unpack(">II", data[16:24]) != SIZE:
        raise ValueError("N82 PNG dimensions changed: full native 705x1579 image is required")
    if decode(output) != pixels:
        raise ValueError("N82 PNG differs from source pixels: crop/scale/repaint is forbidden")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, default=SOURCE)
    parser.add_argument("--output", type=Path, default=OUTPUT)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    if args.source.resolve() == args.output.resolve():
        raise ValueError("Output must never overwrite the source attachment")
    verify_source(args.source)
    pixels = decode(args.source)
    if not args.check:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_bytes(png_bytes(pixels))
    verify_output(args.output, pixels)
    print(f"N82 source fidelity: {SIZE[0]}x{SIZE[1]}, all pixels identical, SHA256 {SOURCE_SHA256}")


if __name__ == "__main__":
    main()
