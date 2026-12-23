#!/usr/bin/env python3
"""Generate the V5-only Vertu handset skin with a traced alpha silhouette.

The clean source is app/src/v5/assets/images/vertu-700-body-source.webp; the red-marked
reference at tools/reference-vertu-700-red.webp is validated as the key-mask guide only.
The generator applies the traced anti-aliased exterior polygon to the clean source and
encodes a lossless-alpha WebP for the v5 asset set, so the red guide is never displayed.
"""
from __future__ import annotations
import argparse
import hashlib
import shutil
import struct
import subprocess
import zlib
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "app/src/v5/assets/images/vertu-700-body-source.webp"
MASK_REFERENCE = ROOT / "tools/reference-vertu-700-red.webp"
PNG = ROOT / "tools/generated/.vertu-700-body.png"
OUTPUT = ROOT / "app/src/v5/assets/images/vertu-700-body.webp"
SIZE = (845, 1862)
SOURCE_SHA256 = "f211b09b00ba3f5f2b085ed83982c8405f2672cd809ef92ab05f139cfdfbca34"
MASK_SHA256 = "9d5483e3510b712e0cd45e11ae0c8252be17eb5bc846b22b9c5e1d6f39f57477"

# Exterior contour traced around the actual Vertu shell. The black outside corners
# of the reference stay transparent; the silver rails and leather base remain opaque.
SILHOUETTE = [
    (145, 0), (699, 0), (720, 12), (748, 30), (775, 52), (798, 80),
    (815, 115), (825, 155), (831, 205), (832, 1575), (828, 1630),
    (820, 1680), (808, 1725), (792, 1770), (773, 1810), (748, 1838),
    (716, 1856), (680, 1862), (165, 1862), (128, 1857), (98, 1842),
    (73, 1817), (53, 1784), (36, 1745), (24, 1700), (16, 1645),
    (12, 1580), (12, 250), (16, 198), (24, 151), (38, 113), (58, 80),
    (82, 53), (111, 28),
]


def decode(path: Path) -> bytes:
    if not shutil.which("ffmpeg"):
        raise RuntimeError("FFmpeg is required to decode the supplied WebP")
    raw = subprocess.run(
        ["ffmpeg", "-v", "error", "-nostdin", "-i", str(path), "-frames:v", "1",
         "-f", "rawvideo", "-pix_fmt", "rgba", "-"],
        check=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
    ).stdout
    expected = SIZE[0] * SIZE[1] * 4
    if len(raw) != expected:
        raise ValueError(f"unexpected decoded byte count: {len(raw)} != {expected}")
    return raw


def inside(x: float, y: float) -> bool:
    hit = False
    j = len(SILHOUETTE) - 1
    for i, (xi, yi) in enumerate(SILHOUETTE):
        xj, yj = SILHOUETTE[j]
        if (yi > y) != (yj > y):
            cross = (xj - xi) * (y - yi) / (yj - yi) + xi
            if x < cross:
                hit = not hit
        j = i
    return hit


def rgba_with_mask(raw: bytes) -> bytes:
    w, h = SIZE
    # Four sub-pixel samples keep the curved rails and leather base antialiased.
    offsets = ((.25, .25), (.75, .25), (.25, .75), (.75, .75))
    out = bytearray(raw)
    for y in range(h):
        for x in range(w):
            alpha = 0
            for ox, oy in offsets:
                if inside(x + ox, y + oy):
                    alpha += 64
            alpha = round(alpha * 255 / 256)
            pos = (y * w + x) * 4 + 3
            out[pos] = alpha
            if alpha == 0:
                # Avoid retaining a dark matte in fully transparent texels.
                base = pos - 3
                out[base:base + 3] = b"\0\0\0"
    return bytes(out)


def png_bytes(pixels: bytes) -> bytes:
    w, h = SIZE
    def chunk(kind: bytes, data: bytes) -> bytes:
        return (struct.pack(">I", len(data)) + kind + data
                + struct.pack(">I", zlib.crc32(kind + data) & 0xffffffff))
    stride = w * 4
    rows = b"".join(b"\0" + pixels[y * stride:(y + 1) * stride] for y in range(h))
    return (b"\x89PNG\r\n\x1a\n"
            + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(rows, 9)) + chunk(b"IEND", b""))


def encode_webp(png: Path, output: Path) -> None:
    subprocess.run([
        "ffmpeg", "-v", "error", "-y", "-nostdin", "-i", str(png),
        "-frames:v", "1", "-c:v", "libwebp", "-lossless", "1",
        "-compression_level", "6", str(output),
    ], check=True)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    if hashlib.sha256(SOURCE.read_bytes()).hexdigest() != SOURCE_SHA256:
        raise SystemExit("clean source checksum differs from the original Vertu attachment")
    if hashlib.sha256(MASK_REFERENCE.read_bytes()).hexdigest() != MASK_SHA256:
        raise SystemExit("red key-mask reference checksum differs from the supplied attachment")
    if not shutil.which("ffmpeg"):
        raise SystemExit("FFmpeg is required")
    raw = rgba_with_mask(decode(SOURCE))
    if not args.check:
        PNG.parent.mkdir(parents=True, exist_ok=True)
        PNG.write_bytes(png_bytes(raw))
        try:
            encode_webp(PNG, OUTPUT)
        finally:
            PNG.unlink(missing_ok=True)
        if not OUTPUT.is_file():
            raise SystemExit("generated Vertu asset is missing")
    print(f"Vertu V5 body source: {SIZE[0]}x{SIZE[1]}, clean source SHA256 {SOURCE_SHA256}, "
          f"key-mask SHA256 {MASK_SHA256}")


if __name__ == "__main__":
    main()
