#!/usr/bin/env python3
"""Produce two complete S60 colorways from this project's original RGBA artwork.

Only Python's standard library is required. Source icons are never written.
No downloaded icons, fonts, screenshots, or third-party image textures are used.
"""
from pathlib import Path
import colorsys
import hashlib
import json
import struct
import zlib

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / 'app/src/main/assets/icons'
OUTPUT = ROOT / 'app/src/main/assets/icons-themes'


def paeth(a, b, c):
    p = a + b - c
    distances = (abs(p-a), abs(p-b), abs(p-c))
    return (a, b, c)[distances.index(min(distances))]


def read_png(path):
    data = path.read_bytes()
    assert data[:8] == b'\x89PNG\r\n\x1a\n', path
    pos, compressed = 8, bytearray()
    while pos < len(data):
        size = struct.unpack('>I', data[pos:pos+4])[0]
        kind, payload = data[pos+4:pos+8], data[pos+8:pos+8+size]
        assert zlib.crc32(kind + payload) & 0xffffffff == struct.unpack('>I', data[pos+8+size:pos+12+size])[0]
        if kind == b'IHDR':
            width, height, depth, color, comp, filt, interlace = struct.unpack('>IIBBBBB', payload)
            assert (depth, color, comp, filt, interlace) == (8, 6, 0, 0, 0), (path, depth, color)
        elif kind == b'IDAT':
            compressed.extend(payload)
        pos += size + 12
    raw = zlib.decompress(compressed)
    stride = width * 4
    rows, previous = [], bytearray(stride)
    for y in range(height):
        start = y * (stride + 1)
        mode, row = raw[start], bytearray(raw[start+1:start+1+stride])
        for x in range(stride):
            a, b, c = (row[x-4] if x >= 4 else 0), previous[x], (previous[x-4] if x >= 4 else 0)
            predictor = (0, a, b, (a+b)//2, paeth(a, b, c))[mode]
            row[x] = (row[x] + predictor) & 255
        rows.append(row)
        previous = row
    return width, height, b''.join(rows)


def write_png(path, width, height, pixels):
    def chunk(kind, payload):
        return struct.pack('>I', len(payload)) + kind + payload + struct.pack('>I', zlib.crc32(kind+payload) & 0xffffffff)
    scanlines = b''.join(b'\x00' + pixels[y*width*4:(y+1)*width*4] for y in range(height))
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', width, height, 8, 6, 0, 0, 0)) + chunk(b'IDAT', zlib.compress(scanlines, 9)) + chunk(b'IEND', b''))


def recolor(pixels, style):
    output = bytearray(pixels)
    for pos in range(0, len(pixels), 4):
        r, g, b, alpha = pixels[pos:pos+4]
        if not alpha:
            continue
        hue, lightness, saturation = colorsys.rgb_to_hls(r/255, g/255, b/255)
        if style == 'deep-blue':
            # Icy steel for silver surfaces; saturated blue/cyan for colored enamel.
            # Preserve local lightness, bevels, anti-aliasing, and transparent silhouettes.
            target_hue = .565 + .045 * (1 - lightness)
            target_saturation = .23 + .66 * saturation
            target_lightness = .055 + .90 * lightness
        else:
            # Amethyst enamel and warm copper/gold highlights form a distinct palette.
            warm = saturation > .25 and (hue < .20 or hue > .92)
            target_hue = .078 if warm else .766 + .020 * lightness
            target_saturation = (.40 + .38 * saturation) if warm else (.18 + .50 * saturation)
            target_lightness = .06 + .88 * lightness
        rgb = colorsys.hls_to_rgb(target_hue, target_lightness, min(.95, target_saturation))
        output[pos:pos+3] = bytes(round(channel*255) for channel in rgb)
    return bytes(output)


def preview(sets, names, destination):
    cell, columns, width = 76, 12, 12*76
    rows_per_set = (len(names) + columns - 1) // columns
    height = len(sets) * rows_per_set * cell
    pixels = bytearray([28, 40, 50, 255] * (width*height))
    for band, icons in enumerate(sets):
        for index, rgba in enumerate(icons):
            x0, y0 = (index % columns)*cell+6, (band*rows_per_set+index//columns)*cell+6
            # Nearest-neighbor downsample to actual small menu-icon scale, not 128px only.
            for y in range(64):
                for x in range(64):
                    sp = ((y*2)*128+x*2)*4
                    dp = ((y0+y)*width+x0+x)*4
                    a = rgba[sp+3]/255
                    for c in range(3):
                        pixels[dp+c] = round(rgba[sp+c]*a + pixels[dp+c]*(1-a))
    write_png(destination, width, height, bytes(pixels))


def theme_manifest():
    # These module-specific icons retain their own palette, including one Android vector.
    external = {'nesstation-original.png', 'mini-mobile.png', 'maopao.png', 'brick-game.png'}
    manifest = json.loads((SOURCE/'manifest.json').read_text())
    return {key: name for key, name in manifest.items() if name not in external}


def generate():
    manifest = theme_manifest()
    originals = {name: read_png(SOURCE/name) for name in manifest.values()}
    before = {name: hashlib.sha256((SOURCE/name).read_bytes()).hexdigest() for name in manifest.values()}
    all_sets = [[item[2] for item in originals.values()]]
    for style in ('deep-blue', 'violet'):
        themed = []
        for name, (width, height, pixels) in originals.items():
            assert (width, height) == (128, 128)
            rendered = recolor(pixels, style)
            assert rendered[3::4] == pixels[3::4]
            assert rendered != pixels
            write_png(OUTPUT/style/name, width, height, rendered)
            themed.append(rendered)
        (OUTPUT/style/'manifest.json').write_text(json.dumps(manifest, ensure_ascii=False, indent=2)+'\n')
        all_sets.append(themed)
    metadata = {
        'format': '128x128 RGBA PNG; transparent silhouette and original alpha preserved',
        'source': 'Project-authored tools/draw-s60-icons.py and assets/icons/*.png',
        'generator': 'tools/generate-nokia-themes.py (Python standard library)',
        'styles': [{'key': 'classic', 'name': '经典原色', 'assetPath': 'icons/'},
                   {'key': 'deep-blue', 'name': '冰蓝钢色', 'assetPath': 'icons-themes/deep-blue/'},
                   {'key': 'violet', 'name': '紫晶铜色', 'assetPath': 'icons-themes/violet/'}],
        'originalSha256': before,
    }
    (OUTPUT/'catalog.json').write_text(json.dumps(metadata, ensure_ascii=False, indent=2)+'\n')
    assert before == {name: hashlib.sha256((SOURCE/name).read_bytes()).hexdigest() for name in before}
    preview(all_sets, list(originals), Path('/tmp/nokia-theme-icons-preview.png'))
    print(f'Generated {len(before)*2} themed PNGs; {len(before)} original SHA-256 digests unchanged.')
    print('Preview bands: original, deep-blue, violet: /tmp/nokia-theme-icons-preview.png')


if __name__ == '__main__':
    generate()
