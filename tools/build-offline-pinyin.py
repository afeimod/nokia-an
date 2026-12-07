#!/usr/bin/env python3
"""Rebuild the bundled offline pinyin dictionary from pinned MIT-licensed upstreams.
Run with --source-dir to reuse the exact downloaded source files without network access.
"""
import argparse
import hashlib
import json
import re
import unicodedata
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'app/src/main/assets/pinyin'
SOURCES = {
    'pinyin-data': ('mozillazg/pinyin-data', '056e333e26926c3f532519264ec32a6c71aafed2', ['pinyin.txt', 'LICENSE', 'README.md']),
    'phrase-pinyin-data': ('mozillazg/phrase-pinyin-data', '99b9fa87503f6598c94dd7c083c170b71675410b', ['pinyin.txt', 'LICENSE', 'README.md']),
    'jieba': ('fxsjy/jieba', '67fa2e36e72f69d9134b8a1037b83fbb070b9775', ['jieba/dict.txt', 'LICENSE']),
}
BLOBS = {
    ('pinyin-data', 'pinyin.txt'): '0187f3b08b4b0fd6eeecfd73d0470dac5b9b8ddb',
    ('pinyin-data', 'LICENSE'): '8a7780fcc44ad1b545754138b1b3493993eaaccb',
    ('pinyin-data', 'README.md'): '27d3a37193f66b2609f5463d0a088a25399f854e',
    ('phrase-pinyin-data', 'pinyin.txt'): '46bd2aefca9420fa6ec81f9fac3eb5de62e7e742',
    ('phrase-pinyin-data', 'LICENSE'): '8ff7942e2030d9fa4bb1c8766d184abd9d45a695',
    ('phrase-pinyin-data', 'README.md'): 'ff74911ce901ead9db022ae5d127df2f49000c4b',
    ('jieba', 'jieba/dict.txt'): 'fc6075f64943e1861c420db4da38063de9d8afc5',
    ('jieba', 'LICENSE'): '9d7e66b431461c785329a1b52199d4207daefacc',
}
# Product vocabulary and ordinary names authored for Nokia Ultra; not copied from a corpus.
PRODUCT = {
    'ni hao': '你好', 'xie xie': '谢谢', 'zai jian': '再见', 'zhong guo': '中国',
    'nuo ji ya': '诺基亚', 'mao pao': '冒泡', 'shou ji': '手机', 'you xi': '游戏',
    'zhang san': '张三', 'li si': '李四', 'wang wu': '王五', 'wang xiao ming': '王小明',
    'li xiao hong': '李小红', 'zhang wei': '张伟', 'li na': '李娜', 'liu yang': '刘洋',
    'ou yang': '欧阳', 'si ma': '司马', 'lv': '吕', 'nv': '女',
    'xi an': '西安', 'chong qing': '重庆', 'yin hang': '银行', 'zhang san feng': '张三丰',
}


def normalized(value):
    value = value.lower().replace('ü', 'v').replace('u:', 'v')
    # Preserve ü before removing combining tone marks.
    value = ''.join(c for c in unicodedata.normalize('NFD', value) if not unicodedata.combining(c))
    # Toned ü decomposes to u + diaeresis; handle those characters explicitly before NFD.
    return value


def syllable(value):
    value = value.translate(str.maketrans({'ǖ': 'v', 'ǘ': 'v', 'ǚ': 'v', 'ǜ': 'v', 'ü': 'v'}))
    value = normalized(value).replace('ê', 'e')
    return value if re.fullmatch('[a-z]+', value) else None


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--source-dir', type=Path, required=True)
    parser.add_argument('--download', action='store_true', help='Download missing pinned inputs only')
    args = parser.parse_args()
    args.source_dir.mkdir(parents=True, exist_ok=True)
    provenance = []
    for name, (repo, commit, files) in SOURCES.items():
        for filename in files:
            path = args.source_dir / (name + '-' + filename.replace('/', '-'))
            url = f'https://raw.githubusercontent.com/{repo}/{commit}/{filename}'
            if not path.exists() and args.download:
                request = urllib.request.Request(url, headers={'User-Agent': 'Nokia-Ultra-dictionary-builder'})
                data = urllib.request.urlopen(request, timeout=40).read()
                with path.open('xb') as stream:
                    stream.write(data)
            data = path.read_bytes()
            blob = hashlib.sha1(b'blob ' + str(len(data)).encode() + b'\0' + data).hexdigest()
            if blob != BLOBS[(name, filename)]:
                raise ValueError(f'Pinned Git blob mismatch for {name}/{filename}: {blob}')
            provenance.append({'project': name, 'repository': f'https://github.com/{repo}',
                               'commit': commit, 'path': filename, 'url': url,
                               'sha256': hashlib.sha256(data).hexdigest(), 'bytes': len(data), 'license': 'MIT'})

    source_chars = {}
    for line in (args.source_dir / 'pinyin-data-pinyin.txt').read_text().splitlines():
        match = re.match(r'U\+([0-9A-F]+):\s*([^#]+)', line)
        if not match:
            continue
        cp = int(match[1], 16)
        # The BMP common/extension-A repertoire covers ordinary names without supplementary-font cost.
        if not (0x3400 <= cp <= 0x9fff or cp == 0x3007):
            continue
        readings = list(dict.fromkeys(filter(None, (syllable(p.strip()) for p in match[2].strip().split(',')))))
        if readings:
            source_chars[chr(cp)] = readings

    frequency = {}
    for line in (args.source_dir / 'jieba-jieba-dict.txt').read_text().splitlines():
        fields = line.split()
        if len(fields) >= 2:
            frequency[fields[0]] = int(fields[1])
    phrase_readings = {}
    for line in (args.source_dir / 'phrase-pinyin-data-pinyin.txt').read_text().splitlines():
        line = line.partition('#')[0].strip()
        if ': ' not in line:
            continue
        word, reading = line.split(': ', 1)
        parts = [syllable(p) for p in reading.split()]
        if 2 <= len(word) <= 6 and len(parts) == len(word) and all(parts) and all(c in source_chars for c in word):
            phrase_readings.setdefault(word, []).append("'".join(parts))

    entries = {}
    for char, readings in source_chars.items():
        try:
            char.encode('gb2312')
            common = True
        except UnicodeEncodeError:
            common = False
        for index, reading in enumerate(readings):
            # Common simplified characters precede rare extensions. Keep all polyphonic readings.
            rank = frequency.get(char, 0) * 100 + (20000 if common else 0) + (1000 if index == 0 else 0)
            entries[(reading, char)] = rank

    # Keep useful common words, and upstream phrase exceptions (particularly polyphones).
    frequent_words = sorted((w for w in frequency if 2 <= len(w) <= 6 and frequency[w] >= 20
                             and all(c in source_chars for c in w)), key=lambda w: (-frequency[w], w))[:40000]
    words = set(frequent_words) | set(phrase_readings)
    for word in words:
        readings = phrase_readings.get(word) or ["'".join(source_chars[c][0] for c in word)]
        for reading in readings:
            entries[(reading, word)] = max(entries.get((reading, word), 0), frequency.get(word, 1) * 100)
    for reading, text in PRODUCT.items():
        entries[(reading.replace(' ', "'"), text)] = max(50000000, entries.get((reading.replace(' ', "'"), text), 0))

    ASSETS.mkdir(parents=True, exist_ok=True)
    lines = ['# Nokia Ultra offline full-pinyin dictionary v1; see SOURCES.json and NOTICE.md.']
    lines.extend(f'{reading}\t{text}\t{rank}' for (reading, text), rank in sorted(entries.items()))
    dictionary = ('\n'.join(lines) + '\n').encode('utf-8')
    destination = ASSETS / 'dictionary.tsv'
    destination.write_bytes(dictionary)
    licenses = ASSETS / 'licenses'
    licenses.mkdir(exist_ok=True)
    for name in SOURCES:
        (licenses / (name + '-MIT.txt')).write_bytes((args.source_dir / (name + '-LICENSE')).read_bytes())
    stats = {'format': 'pinyin apostrophe syllables<TAB>text<TAB>frequency; UTF-8',
             'entries': len(entries), 'characters': len(source_chars),
             'character_readings': sum(len(v) for v in source_chars.values()),
             'syllables': len({p for (reading, text) in entries for p in reading.split("'")}),
             'phrases': len({text for reading, text in entries if len(text) > 1}),
             'bytes': len(dictionary), 'sha256': hashlib.sha256(dictionary).hexdigest(),
             'character_repertoire': 'U+3400..U+9FFF plus U+3007 (BMP common and extension A)',
             'common_frequency_word_limit': 40000, 'sources': provenance,
             'transformations': ['strip tone marks; ü/u: -> v', 'preserve all character readings',
                                 'add common jieba words using phrase overrides or primary character readings',
                                 'rank by jieba frequency, GB2312 character priority, and product vocabulary',
                                 'BMP repertoire; phrases length 2..6; deduplicate spelling+text']}
    (ASSETS / 'SOURCES.json').write_text(json.dumps(stats, ensure_ascii=False, indent=2) + '\n')
    print(json.dumps({k: v for k, v in stats.items() if k != 'sources'}, ensure_ascii=False, indent=2))


if __name__ == '__main__':
    main()
