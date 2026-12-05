#!/usr/bin/env python3
"""Adapt documented, downloaded S60v3 preview background regions to the shell LCD.

No network at generation time. Source images are pinned in tools/theme-source/sources.json.
Only clean background regions are cropped; screenshots' UI and author lettering are excluded.
These are background/color adaptations, not complete SIS theme or icon imports.
"""
from pathlib import Path
import hashlib
import importlib.util
import json
import subprocess

ROOT = Path(__file__).resolve().parents[1]
OUTPUT = ROOT / 'app/src/main/assets/shell-themes'
# slug, source key, display, title, author, crop rectangle, brightness, palette, icon style
THEMES = (
    ('web-blue-luminence', 'blue-luminence-2-0-by-rakot', 'Blue Luminence 2·网页适配', 'Blue Luminence 2.0', 'Rakot', (36, 32, 140, 165), .56, ('03070c', '102239', 'a4d3ff', 'ffffff', '142d48'), 'deep-blue'),
    ('web-s1', 's1-by-rakot', 'S1 冰青·网页适配', 'S1', 'Rakot', (18, 52, 180, 224), .85, ('030708', '14282b', 'b2e2e4', 'ffffff', '0e2e32'), 'deep-blue'),
    ('web-s2', 's2-by-rakot', 'S2 琥珀·网页适配', 'S2', 'Rakot', (18, 52, 180, 224), .85, ('080604', '302716', 'f5dba5', 'ffffff', '3c2a0a'), 'classic'),
    ('web-hitam', 'hitam-by-ind190', 'Hitam 石墨·网页适配', 'Hitam', 'IND190', (154, 225, 273, 319), 1.0, ('252b34', '171b24', 'd6dce4', 'ffffff', '101d26'), 'deep-blue'),
    ('web-warna-blue', 'warna-series-themes-by-ind190', 'WARNA 蓝·网页适配', 'WARNA Series (blue)', 'IND190', (187, 259, 271, 353), .92, ('07446e', '041531', 'bddcff', 'ffffff', '132e4a'), 'deep-blue'),
    ('web-warna-red', 'warna-series-themes-by-ind190', 'WARNA 红·网页适配', 'WARNA Series (red)', 'IND190', (314, 304, 390, 350), .78, ('650507', '330305', 'ffc9c8', 'ffffff', '4c1318'), 'violet'),
    ('web-new-black', 'new-black-2011-by-riajss', 'New Black 2011·网页适配', 'New Black 2011', 'riajss', (15, 64, 146, 122), 1.0, ('080a09', '111410', 'f7d489', 'ffffff', '3e2c0a'), 'classic'),
    ('web-blue-star', 'blue-star-by-fgshah', 'Blue Star·网页适配', 'Blue Star', 'FG Shah', (239, 137, 365, 216), .58, ('063147', '042036', 'a4e8ff', 'ffffff', '06384d'), 'deep-blue'),
    ('web-hope', 'hope-by-fg-shah', 'Hope 蓝光·网页适配', 'Hope', 'FG Shah', (256, 132, 380, 284), .62, ('031b45', '040b1b', 'b9daff', 'ffffff', '133458'), 'deep-blue'),
    ('web-leather-white', 'leather-white-by-fg-shah', 'Leather White·网页适配', 'Leather White', 'FG Shah', (1, 1, 80, 65), 1.0, ('edede6', 'e5e5dd', 'd5d9d3', '222932', '252b32'), 'classic'),
)


def generate(properties):
    spec = importlib.util.spec_from_file_location('shell_texture_png', ROOT / 'tools/generate-shell-themes.py')
    base = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(base)
    references = {r['key']: r for r in json.loads((ROOT / 'tools/theme-source/sources.json').read_text())}
    evidence = []
    for index, (slug, source_key, name, title, author, crop, brightness, colors, style) in enumerate(THEMES, 7):
        reference = references[source_key]
        source = ROOT / reference['local']
        assert hashlib.sha256(source.read_bytes()).hexdigest() == reference['sha256'], source
        x0, y0, x1, y1 = crop
        raw = subprocess.check_output(['ffmpeg', '-v', 'error', '-nostdin', '-i', str(source), '-vf',
            f'crop={x1-x0}:{y1-y0}:{x0}:{y0},scale=352:416:flags=lanczos,format=rgb24',
            '-frames:v', '1', '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-'])
        assert len(raw) == 352 * 416 * 3
        light = colors[3] != 'ffffff'
        # Enforce text contrast while preserving the photographed background texture.
        pixels = bytes(max(190, min(250, round(v * brightness))) if light else min(110, round(v * brightness)) for v in raw)
        encoded = base.png(352, 416, pixels)
        target = OUTPUT / (slug + '.png')
        target.write_bytes(encoded)
        row = dict(name=name, asset='shell-themes/' + target.name, referenceName=title,
            referenceAuthor=author, referencePage=reference['page'], referenceImage=reference['image'],
            sourceSha256=reference['sha256'], crop=','.join(str(v) for v in crop),
            brightness=str(brightness), channelClamp='190:250' if light else '0:110',
            top=colors[0], bottom=colors[1], accent=colors[2], foreground=colors[3], ink=colors[4],
            iconStyle=style, sha256=hashlib.sha256(encoded).hexdigest(), bytes=str(len(encoded)),
            provenance='web-preview-background-adaptation')
        properties.extend(f'theme.{index}.{key}={value}' for key, value in row.items())
        evidence.append(dict(index=index, **row))
        print(f'{index}: {target.name}: {len(encoded)} bytes; {title} by {author}')
    (OUTPUT / 'web-reference.json').write_text(json.dumps(dict(
        sourceCategory='https://www.nokioteca.net/blog/category/themes-wallpaper/symbian-s60-3rd-edition-themes/page/6/',
        method='Pinned public preview clean background crops, resized and luminance adjusted for shell text contrast. Original theme packages, icons, menus and fonts are not imported.',
        themes=evidence), ensure_ascii=False, indent=2) + '\n')
    return properties


if __name__ == '__main__':
    path = OUTPUT / 'catalog.properties'
    old = path.read_text().splitlines()
    properties = [line for line in old if not any(line.startswith(f'theme.{i}.') for i in range(7, 17))]
    properties = ['count=17' if line.startswith('count=') else line for line in properties]
    path.write_text('\n'.join(generate(properties)) + '\n')
