#!/usr/bin/env python3
"""Render precisely centered launcher artwork through circle and squircle masks.

Run: python3 -B tools/tests/render_launcher_icon_preview.py
Outputs stay under tools/tests/launcher-icon-preview-1.4.5/ and do not replace
previous preview deliveries. Center crosshairs and the cropped-art rectangle are
shown as thin guides in each image.
"""
import importlib.util
from pathlib import Path
import subprocess

ROOT = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("launcher_icons", ROOT / "tools/generate-launcher-icon.py")
icons = importlib.util.module_from_spec(spec)
spec.loader.exec_module(icons)
OUT = Path(__file__).resolve().parent / "launcher-icon-preview-1.4.5"
PREVIEW_BACKGROUND = (232, 237, 244, 255)
ART_BACKGROUND = (255, 255, 255, 255)
CENTER_GUIDE = (16, 132, 100)
BOUND_GUIDE = (206, 117, 35)


def blend_pixel(image, width, x, y, color, alpha=0.8):
    if not (0 <= x < width and 0 <= y < len(image) // (width * 4)):
        return
    offset = (y * width + x) * 4
    for channel in range(3):
        image[offset + channel] = round(image[offset + channel] * (1 - alpha) + color[channel] * alpha)
    image[offset + 3] = 255


def add_guides(image, size, bounds, source_inset):
    """Mark center axes and exact crop perimeter in preview coordinates."""
    image = bytearray(image)
    center = size // 2
    # Short dashed centerlines remain legible without obscuring the artwork.
    for pos in range(size):
        if pos % 5 in (0, 1):
            blend_pixel(image, size, center, pos, CENTER_GUIDE)
            blend_pixel(image, size, pos, center, CENTER_GUIDE)
    x0, y0, x1, y1 = bounds
    x0, x1 = x0 - source_inset, x1 - 1 - source_inset
    y0, y1 = y0 - source_inset, y1 - 1 - source_inset
    for x in range(max(0, x0), min(size, x1 + 1)):
        blend_pixel(image, size, x, y0, BOUND_GUIDE)
        blend_pixel(image, size, x, y1, BOUND_GUIDE)
    for y in range(max(0, y0), min(size, y1 + 1)):
        blend_pixel(image, size, x0, y, BOUND_GUIDE)
        blend_pixel(image, size, x1, y, BOUND_GUIDE)
    return bytes(image)


def mask_preview(pixels, canvas, adaptive, shape, bounds):
    size = 288 if adaptive else canvas
    inset = (canvas - size) // 2
    result = bytearray(PREVIEW_BACKGROUND * (size * size))
    half = size / 2
    corner = size * 0.23
    for y in range(size):
        for x in range(size):
            dx, dy = x + 0.5 - half, y + 0.5 - half
            if shape == "circle":
                inside = dx * dx + dy * dy <= half * half
            else:
                qx = max(abs(dx) - (half - corner), 0)
                qy = max(abs(dy) - (half - corner), 0)
                inside = qx * qx + qy * qy <= corner * corner
            if not inside:
                continue
            source = ((y + inset) * canvas + x + inset) * 4
            r, g, b, a = pixels[source:source + 4]
            rgb = tuple(round(v * a / 255 + 255 - a) for v in (r, g, b))
            destination = (y * size + x) * 4
            result[destination:destination + 4] = bytes((*rgb, 255))
    return add_guides(bytes(result), size, bounds, inset), size


def main():
    OUT.mkdir(exist_ok=True)
    previews = {}
    for adaptive, canvas, artwork in (
        (True, icons.ADAPTIVE_CANVAS, icons.ADAPTIVE_ARTWORK),
        (False, icons.LEGACY_CANVAS, icons.LEGACY_ARTWORK),
    ):
        label = "adaptive" if adaptive else "legacy"
        background = (0, 0, 0, 0) if adaptive else (255, 255, 255, 255)
        source = icons.RES / ("ic_ultra_foreground_image.png" if adaptive else "ic_ultra_legacy_image.png")
        pixels = icons.read_rgba(source, (canvas, canvas))
        _, bounds = icons.compose(canvas, artwork, background)
        for shape in ("circle", "rounded-square"):
            preview, size = mask_preview(pixels, canvas, adaptive, shape, bounds)
            name = f"{label}-{shape}-center-guides.png"
            icons.save_png(OUT / name, (size, size), preview)
            previews[(label, shape)] = (preview, size)
            print(f"{OUT / name}: {size}x{size}; artwork bounds {bounds}")

    # Contact sheet: columns are masks, rows are adaptive and legacy assets.
    sheet_width, sheet_height, tile = 680, 680, 272
    sheet = bytearray(PREVIEW_BACKGROUND * (sheet_width * sheet_height))
    positions = {"circle": 40, "rounded-square": 368}
    row_positions = {"adaptive": 72, "legacy": 390}
    for (label, shape), (pixels, size) in previews.items():
        x0, y0 = positions[shape], row_positions[label]
        for y in range(tile):
            sy = min(size - 1, int((y + 0.5) * size / tile))
            for x in range(tile):
                sx = min(size - 1, int((x + 0.5) * size / tile))
                source = (sy * size + sx) * 4
                target = ((y0 + y) * sheet_width + x0 + x) * 4
                sheet[target:target + 4] = pixels[source:source + 4]
    labels = [
        "drawtext=fontfile=/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf:text='Adaptive 55.5dp crop - circle':x=40:y=42:fontsize=16:fontcolor=0x1b2838",
        "drawtext=fontfile=/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf:text='Adaptive 55.5dp crop - rounded square':x=368:y=42:fontsize=16:fontcolor=0x1b2838",
        "drawtext=fontfile=/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf:text='Legacy 484px crop - circle':x=40:y=360:fontsize=16:fontcolor=0x1b2838",
        "drawtext=fontfile=/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf:text='Legacy 484px crop - rounded square':x=368:y=360:fontsize=16:fontcolor=0x1b2838",
    ]
    target = OUT / "launcher-icon-centered-preview.png"
    subprocess.run([
        "ffmpeg", "-v", "error", "-nostdin", "-y", "-f", "rawvideo", "-pix_fmt", "rgba",
        "-s", f"{sheet_width}x{sheet_height}", "-i", "-", "-vf", ",".join(labels),
        "-frames:v", "1", "-update", "1", str(target),
    ], input=sheet, check=True)
    print(target)


if __name__ == "__main__":
    main()
