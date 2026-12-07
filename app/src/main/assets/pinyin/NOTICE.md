# Offline pinyin data notices

This directory contains a derived, offline full-pinyin input dictionary. No network service or external input method is required at runtime. Full reproducible input URLs, pinned commits, SHA-256 hashes, transformation rules and coverage counts are recorded in `SOURCES.json`.

Upstream datasets and frequency data:

- **mozillazg/pinyin-data**, commit `056e333e26926c3f532519264ec32a6c71aafed2`: character pronunciations, MIT, Copyright (c) 2016 mozillazg. Source: https://github.com/mozillazg/pinyin-data . Original license: `licenses/pinyin-data-MIT.txt`.
- **mozillazg/phrase-pinyin-data**, commit `99b9fa87503f6598c94dd7c083c170b71675410b`: phrase pronunciations, MIT, Copyright (c) 2017 mozillazg. Source: https://github.com/mozillazg/phrase-pinyin-data . Original license: `licenses/phrase-pinyin-data-MIT.txt`.
- **fxsjy/jieba**, commit `67fa2e36e72f69d9134b8a1037b83fbb070b9775`: common word list/frequencies, MIT, Copyright (c) 2013 Sun Junyi. Source: https://github.com/fxsjy/jieba . Original license: `licenses/jieba-MIT.txt`.

These are the licenses published by the pinned upstream repositories. Upstream pinyin-data documents its source lineage, including Unicode Unihan, general character tables and other pronunciation resources. Upstream phrase-pinyin-data documents initial phrase data and correction sources. This build uses the projects' `pinyin.txt`, not `large_pinyin.txt` or the separate CC-CEDICT files. Source README hashes and URLs are retained in `SOURCES.json`; no separate CC-CEDICT corpus is bundled by this build.

Nokia Ultra transforms the files by removing tone marks, using `v` for ü, retaining all BMP character pronunciations, selecting frequent short words, applying phrase pronunciation overrides, sorting by frequency, and removing duplicate spelling/text pairs. A small original product/name vocabulary is listed openly in `tools/build-offline-pinyin.py`. It improves common examples and product terms without replacing the broad source dictionary.

Rebuild with Python 3:

```sh
python3 tools/build-offline-pinyin.py --source-dir /path/to/pinned-inputs --download
```

The build works without network access when that directory already holds the pinned source files. Input filenames are `<project>-<upstream-path-with-slashes-replaced-by-hyphens>`.

The dictionary covers ordinary Mandarin full pinyin and arbitrary names by choosing characters or word segments. It is not a statistical sentence language model or fuzzy/initials input method. Explicit apostrophes disambiguate syllables, e.g. `xi'an`. Alternative ü entry uses `v`, `ü` or `u:`. Traditional and rare BMP characters are retained behind common characters; supplementary CJK characters outside the BMP are intentionally excluded for the handset font environment.
