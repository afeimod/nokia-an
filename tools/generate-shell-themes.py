#!/usr/bin/env python3
"""Generate original shell textures and documented S60v3 webpage adaptations.

Uses Python's standard library and existing FFmpeg for the pinned preview images.
Optional read-only preset audit never extracts or modifies the bundled firmware.
"""
from pathlib import Path
import argparse
import hashlib
import io
import json
import math
import struct
import zipfile
import zlib

ROOT = Path(__file__).resolve().parents[1]
OUTPUT = ROOT / 'app/src/main/assets/shell-themes'
WIDTH, HEIGHT = 352, 416
THEMES = (
    ('sound-wave-graphite', 3, '声波石墨·参考适配', '200039f5', 'Sound waves',
     '161b22', '363c44', 'e1c4c5', 'ffffff', '36191c', 'classic'),
    ('ember-hexagons', 4, '焰橙六边·参考适配', '20014997', 'Hexagon',
     '36170d', '733519', 'ffd6a9', 'ffffff', '441d0b', 'classic'),
    ('crimson-cubes', 5, '绯红方块·参考适配', '2001499a', 'Cubes',
     '2c101a', '672036', 'f7bdc5', 'ffffff', '441321', 'violet'),
    ('silver-dot-matrix', 6, '银灰点阵·参考适配', '2001499c', 'Dot matrix',
     'e8e9eb', 'c5c8cc', 'd5d8de', '222932', '252b32', 'deep-blue'),
)


def rgb(value):
    return tuple(bytes.fromhex(value))


def mix(first, last, amount):
    return tuple(round(a + (b-a)*amount) for a, b in zip(first, last))


def png(width, height, pixels):
    def chunk(kind, payload):
        return (struct.pack('>I', len(payload)) + kind + payload
                + struct.pack('>I', zlib.crc32(kind + payload) & 0xffffffff))
    rows = []
    # Sub filtering keeps the gradients compact without reducing color depth.
    for y in range(height):
        row = pixels[y*width*3:(y+1)*width*3]
        rows.append(b'\x01' + bytes((v - (row[x-3] if x >= 3 else 0)) & 255
                                   for x, v in enumerate(row)))
    return (b'\x89PNG\r\n\x1a\n'
            + chunk(b'IHDR', struct.pack('>IIBBBBB', width, height, 8, 2, 0, 0, 0))
            + chunk(b'IDAT', zlib.compress(b''.join(rows), 9)) + chunk(b'IEND', b''))


def texture(slug, top, bottom):
    pixels = bytearray()
    for y in range(HEIGHT):
        for x in range(WIDTH):
            base = mix(rgb(top), rgb(bottom), y/(HEIGHT-1))
            # Motifs are deliberately quiet around the text column, slightly stronger at edges.
            edge = .35 + .65*(abs(x-WIDTH/2)/(WIDTH/2))**1.5
            if slug == 'sound-wave-graphite':
                phase = y - 22*math.sin(x/65) - x*.15
                line = max(0, 1-abs((phase+21) % 42-21)/1.8)
                color = mix(base, rgb('775859'), .28*line*edge)
            elif slug == 'ember-hexagons':
                # Distance to a staggered, flat-top hexagon outline.
                nearest = 99.0
                for column in (int(x/42)-1, int(x/42), int(x/42)+1):
                    cy_offset = (column % 2)*24
                    for row in (int((y-cy_offset)/48), int((y-cy_offset)/48)+1):
                        dx, dy = abs(x-column*42), abs(y-(row*48+cy_offset))
                        signed = max(dy-24, .8660254*dx+.5*dy-24)
                        if dx <= 29 and dy <= 25:
                            nearest = min(nearest, abs(signed))
                line = max(0, 1-nearest/1.1)
                color = mix(base, rgb('e15014'), .27*line*edge)
            elif slug == 'crimson-cubes':
                # Original isometric facets; not traced from the MIF artwork.
                xx, yy = x % 64, (y+(x//64 % 2)*32) % 64
                facet = 1 if yy < 32-abs(xx-32)*.5 else 0
                rim = min(abs(yy-(32-abs(xx-32)*.5)), xx, 64-xx)
                color = mix(base, rgb('a52a2a'), (.11*facet+.14*max(0, 1-rim))*edge)
            else:
                dx, dy = (x-6) % 14-7, (y-6) % 14-7
                dot = max(0, 1-(dx*dx+dy*dy)/3.0)
                color = mix(base, rgb('a52a2a'), .13*dot*edge)
            pixels.extend(color)
    return pixels


def audit_preset():
    """Read chunk layouts documented in the repository's existing skn.h/skn.cpp."""
    preset = ROOT / 'app/src/main/assets/presets'
    manifest = json.loads((preset/'manifest.json').read_text())
    combined = bytearray()
    for part in manifest['parts']:
        data = (preset/part['name']).read_bytes()
        assert len(data) == part['bytes']
        assert hashlib.sha256(data).hexdigest() == part['sha256']
        combined.extend(data)
    archive_hash = hashlib.sha256(combined).hexdigest()
    assert archive_hash == manifest['sha256']
    archive = zipfile.ZipFile(io.BytesIO(combined))
    records = []
    for name in sorted(archive.namelist()):
        if not name.endswith('.skn'):
            continue
        data = archive.read(name)
        names, tables = [], []

        def u16(pos):
            return struct.unpack_from('<H', data, pos)[0]

        def u32(pos):
            return struct.unpack_from('<I', data, pos)[0]

        def chunks(pos, count, limit):
            for _ in range(count):
                length, kind = u32(pos), u16(pos+4)
                end = pos+length
                assert length >= 8 and end <= limit
                if kind == 1:
                    names.append(data[pos+12:pos+12+u16(pos+10)*2].decode('utf-16le'))
                elif kind == 3:
                    chunks(pos+13, u32(pos+9), end)
                elif kind == 5:
                    entries = []
                    for index in range(data[pos+16]):
                        point = pos+17+index*6
                        assert point+6 <= end
                        # SKN TRgb stores bytes R,G,B,reserved (not Java's ARGB integer).
                        entries.append({'index': u16(point), 'rgb': '#'+data[point+2:point+5].hex()})
                    tables.append({'major': f'{u32(pos+8):08x}',
                                   'minor': f'{u32(pos+12):08x}', 'entries': entries})
                elif kind == 13:
                    chunks(pos+14, u32(pos+10), end)
                elif kind == 18:
                    chunks(pos+22, u32(pos+18), end)
                elif kind == 15:
                    chunks(pos+16, u32(pos+12), end)
                pos = end

        chunks(42, u32(38), len(data))
        records.append({'archiveEntry': name, 'sha256': hashlib.sha256(data).hexdigest(),
                        'embeddedNames': names, 'colorTables': tables})
    result = {
        'archiveSha256': archive_hash,
        'archiveBytes': len(combined),
        'method': 'Read-only in-memory concatenation of manifest parts; SKN descriptor chunks. '
                  'All conditional color-table branches recorded, not a claim of runtime precedence.',
        'parserReference': 'runtime/eka/src/emu/services/include/services/ui/skin/skn.h and '
                           'runtime/eka/src/emu/services/src/ui/skin/skn.cpp',
        'artworkDecodedOrCopied': False,
        'skins': records,
    }
    (OUTPUT/'firmware-reference.json').write_text(json.dumps(result, ensure_ascii=False, indent=2)+'\n')
    print('Audited archive:', archive_hash, '; embedded names:',
          ', '.join(n for record in records for n in record['embeddedNames']))


def generate():
    OUTPUT.mkdir(parents=True, exist_ok=True)
    properties = ['# Generated by tools/generate-shell-themes.py; original reference adaptations.',
                  'formatVersion=2', 'width=352', 'height=416', 'legacyCount=3', 'count=17',
                  'artwork=original-reference-adaptation']
    for slug, index, name, uid, source_name, top, bottom, accent, fg, ink, style in THEMES:
        pixels = texture(slug, top, bottom)
        target = OUTPUT/(slug+'.png')
        encoded = png(WIDTH, HEIGHT, pixels)
        target.write_bytes(encoded)
        row = {'name': name, 'asset': 'shell-themes/'+target.name, 'referenceUid': uid,
               'referenceName': source_name, 'top': top, 'bottom': bottom, 'accent': accent,
               'foreground': fg, 'ink': ink, 'iconStyle': style,
               'sha256': hashlib.sha256(encoded).hexdigest(), 'bytes': str(len(encoded))}
        properties.extend(f'theme.{index}.{key}={value}' for key, value in row.items())
        print(f'{index}: {target.name}: {len(encoded)} bytes')
    import importlib.util
    specification = importlib.util.spec_from_file_location('web_shell_themes', ROOT / 'tools/generate-web-shell-themes.py')
    web_themes = importlib.util.module_from_spec(specification)
    specification.loader.exec_module(web_themes)
    properties = web_themes.generate(properties)
    (OUTPUT/'catalog.properties').write_text('\n'.join(properties)+'\n', encoding='utf-8')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--audit-preset', action='store_true',
                        help='verify hashes and record embedded SKN names/color tables, read-only')
    arguments = parser.parse_args()
    generate()
    if arguments.audit_preset:
        audit_preset()
