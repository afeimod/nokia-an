#!/usr/bin/env python3
"""Generate launcher artwork directly from the complete user-provided image.

Legacy is an edge-to-edge resize with no crop, white canvas, frame, or inset.
Adaptive keeps the complete square in Android's central 72dp viewport; the
surrounding 18dp on each side is transparent platform animation overscan, not
an added white border. Launcher-selected masks can clip the image's corners.

Uses existing Pillow when available, otherwise existing FFmpeg and the Python
standard library. Neither backend installs dependencies or accesses the network.
Run: python3 tools/generate-launcher-icon.py
"""

from hashlib import sha256
from pathlib import Path
import shutil
import struct
import subprocess
import zlib

try:
    from PIL import Image
except ImportError:
    Image = None

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "tools/icon-source/nokia-handshake.webp"
SOURCE_SHA256 = "836ddc7786af655f869b54c5e32aee2dca507f5ea1041f6777560525e61b0ca1"
SOURCE_SIZE = (1407, 1407)
RES = ROOT / "app/src/main/res/drawable-nodpi"
# Preserve the complete attachment, including its original frame and wordmark.
CROP_BOX = (0, 0, *SOURCE_SIZE)
LEGACY_CANVAS = 576
LEGACY_ARTWORK = LEGACY_CANVAS
ADAPTIVE_CANVAS = 432
ADAPTIVE_ARTWORK = 288  # Android's visible 72 dp viewport at 4 px/dp.
ADAPTIVE_SAFE_RADIUS = 132  # Informational only: user artwork takes priority over safe-circle shrinking.


def ffmpeg(arguments):
    if not shutil.which("ffmpeg"):
        raise RuntimeError("Use an existing Pillow environment or existing FFmpeg")
    return subprocess.run(
        ["ffmpeg", "-v", "error", "-nostdin", *arguments],
        check=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
    ).stdout


def read_rgba(path, size):
    if Image is not None:
        with Image.open(path) as image:
            if image.size != size:
                raise ValueError(f"Unexpected image size: {image.size}, expected {size}")
            return image.convert("RGBA").tobytes()
    pixels = ffmpeg(["-i", str(path), "-frames:v", "1", "-f", "rawvideo",
                     "-pix_fmt", "rgba", "-"])
    if len(pixels) != size[0] * size[1] * 4:
        raise ValueError(f"Unexpected decoded size for {path}")
    return pixels


def resized_source(width, crop_box=CROP_BOX):
    left, top, right, bottom = crop_box
    height = round(width * (bottom - top) / (right - left))
    if Image is not None:
        with Image.open(SOURCE) as original:
            if original.format != "WEBP" or original.size != SOURCE_SIZE:
                raise ValueError("Unexpected launcher source format or size")
            pixels = original.convert("RGBA").crop(crop_box).resize(
                (width, height), Image.Resampling.LANCZOS
            ).tobytes()
    else:
        pixels = ffmpeg([
            "-i", str(SOURCE), "-vf",
            f"crop={right-left}:{bottom-top}:{left}:{top},"
            f"scale={width}:{height}:flags=lanczos,format=rgba",
            "-frames:v", "1", "-f", "rawvideo", "-pix_fmt", "rgba", "-",
        ])
    if len(pixels) != width * height * 4:
        raise ValueError("Unexpected resized image dimensions")
    return pixels, height


def compose(canvas_size, artwork_size, background, crop_box=CROP_BOX):
    artwork, height = resized_source(artwork_size, crop_box)
    x = (canvas_size - artwork_size) // 2
    y = (canvas_size - height) // 2
    if x < 0 or y < 0 or x + artwork_size > canvas_size or y + height > canvas_size:
        raise ValueError("Artwork would be clipped by its canvas")
    canvas = bytearray(bytes(background) * (canvas_size * canvas_size))
    for row in range(height):
        start = ((y + row) * canvas_size + x) * 4
        canvas[start:start + artwork_size * 4] = artwork[row * artwork_size * 4:(row + 1) * artwork_size * 4]
    return bytes(canvas), (x, y, x + artwork_size, y + height)


def save_png(path, size, pixels):
    """Write RGBA without needing an additional PNG dependency in fallback mode."""
    if len(pixels) != size[0] * size[1] * 4:
        raise ValueError("RGBA byte count does not match output dimensions")
    if Image is not None:
        Image.frombytes("RGBA", size, pixels).save(path, optimize=True)
        return

    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xffffffff)

    stride = size[0] * 4
    scanlines = b"".join(b"\x00" + pixels[y * stride:(y + 1) * stride] for y in range(size[1]))
    path.write_bytes(
        b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", *size, 8, 6, 0, 0, 0))
        + chunk(b"IDAT", zlib.compress(scanlines, 9)) + chunk(b"IEND", b"")
    )


def main():
    if sha256(SOURCE.read_bytes()).hexdigest() != SOURCE_SHA256:
        raise ValueError("Launcher source checksum does not match the user attachment")
    read_rgba(SOURCE, SOURCE_SIZE)
    RES.mkdir(parents=True, exist_ok=True)
    for canvas, artwork, background, name in (
        (ADAPTIVE_CANVAS, ADAPTIVE_ARTWORK, (0, 0, 0, 0), "ic_ultra_foreground_image.png"),
        (LEGACY_CANVAS, LEGACY_ARTWORK, (255, 255, 255, 255), "ic_ultra_legacy_image.png"),
    ):
        pixels, bounds = compose(canvas, artwork, background)
        save_png(RES / name, (canvas, canvas), pixels)
        print(f"{name}: {canvas}x{canvas}, crop {CROP_BOX}, artwork bounds {bounds}")
    print("Backend:", "Pillow" if Image is not None else "existing FFmpeg + stdlib PNG")


if __name__ == "__main__":
    main()
