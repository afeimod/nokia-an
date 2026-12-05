# 5320 shell theme reference adaptations

These four backgrounds and palette names are original project work for 1.4.3. They refer to verified theme names, geometric motifs suggested by those names, and color tables found in the project's existing RM-409 / Nokia 5320 preset. They are **reference adaptations, not original Nokia artwork, official theme names for these new assets, or pixel-exact firmware reproductions**. No firmware MIF/MBM artwork was decoded, traced, copied, or packaged here. Original waveform, hexagonal, faceted, and dotted textures were generated mathematically with Python's standard library.

## Verified local reference

The four existing preset parts under `app/src/main/assets/presets/nokia-5320.zip.000` through `.003` were read and concatenated in memory only. Every part's byte count and SHA-256 matched the existing preset manifest. Combined size: 227,113,839 bytes; SHA-256:

`e32aa3a1b630d9206ed04b1127145f5e9b085d55dc22930f93f520ee061f78e9`

The archive contains six SKN files, with embedded English name records:

| UID | Embedded name | New adaptation |
| --- | --- | --- |
| 101f84b9 | Series 60 Theme | Reference inventory only |
| 200039f5 | Sound waves | 声波石墨·参考适配 |
| 200039f7 | Wavelength | Reference inventory only |
| 20014997 | Hexagon | 焰橙六边·参考适配 |
| 2001499a | Cubes | 绯红方块·参考适配 |
| 2001499c | Dot matrix | 银灰点阵·参考适配 |

SKN location pattern inside that archive:
`data/drives/z/rm-409/private/10207114/import/<uid>/<uid>.skn`
(the default is `101f84b9/series60skin.skn`). Corresponding MIF and MBM resource pairs also exist under `data/drives/z/rm-409/resource/skins/<uid>/`; these were inventoried, not decoded.

[firmware-reference.json](firmware-reference.json) records the exact SKN entry names, individual hashes, embedded name records, and all six color-table records per skin. The small read-only parser follows descriptor offsets in the repository's existing `runtime/eka/src/emu/services/include/services/ui/skin/skn.h` and `runtime/eka/src/emu/services/src/ui/skin/skn.cpp`. It records all conditional branches and does not assert firmware runtime precedence. TRgb's first three stored bytes are read as R, G, B.

Specific palette evidence:

- Sound waves: grayscale/white table entries and muted reds `#775859`, `#96191e`. The adaptation uses a dark graphite field, quiet muted-red waves and a light blush control accent.
- Hexagon: `#e15014`, `#cd3c00`, `#8f2016`. The adaptation darkens the orange field for white text and uses a pale orange control accent.
- Cubes: `#ff0d06`, `#a52a2a`, `#e15014`. The adaptation shifts the red field toward dark crimson to separate it visually from Hexagon, retaining restrained red facets.
- Dot matrix: grayscale/white entries with `#e15014` and `#a52a2a`. The adaptation uses a light silver field with subdued reddish dots and dark text. A light appearance is a project design choice, not a claim about the firmware background.

The cited colors are values present in the SKN tables; they are not claimed to be sampled background colors. This distinction matters because MIF background vectors were not decoded.

## Integration contract

`com.nokia.ultra.ShellThemes` has no Android dependencies. All methods are static:

- `count()` returns 17.
- `name(index)`, `top(index)`, `bottom(index)`, `accent(index)`, `foreground(index)`, `ink(index)`, `iconStyle(index)`, `backgroundAsset(index)` expose one theme.
- `normalizeIndex(index)` maps an invalid persisted index to 0.
- `LEGACY_COUNT = 3`, `BACKGROUND_WIDTH = 352`, `BACKGROUND_HEIGHT = 416`.

Indices 0, 1, 2 retain the existing names, colors, icon style keys, order and empty background asset. Indices 3–6 are the firmware-reference adaptations in table order; indices 7–16 are the web-preview adaptations listed below. No original preference index is reassigned. All colors are opaque ARGB integers. Icon styles reuse `classic`, `deep-blue`, `violet`; new entries do not require changes to ThemeIcons.

`backgroundAsset` is an AssetManager-relative path, empty for the original three gradient themes. Assets are opaque 352×416 RGB PNGs, scaled to the LCD area. A user-selected background should keep priority. Use `foreground` for text on the background: index 6 deliberately has dark text. Use `ink` for text on an accent selection/control. For the new themes, footer/control backgrounds should remain light (for example solid `accent`); an `accent -> bottom` footer can lose contrast at its dark end. Text on a custom user backdrop cannot be guaranteed by the packaged palette tests.

The legacy white-on-blue/green and violet gradients are preserved byte-for-byte for compatibility, including their preexisting contrast limitations. The new themes meet 4.5:1 or better on every packaged background pixel and across the fallback gradients.

## Regeneration and verification

From the repository root:

```sh
python3 tools/generate-shell-themes.py
python3 tools/generate-shell-themes.py --audit-preset
python3 tools/test-shell-themes.py
```

The first command writes only this independent asset directory. The optional audit reads the original preset without extracting it. The Java runner requires a desktop JDK (`JAVA_HOME` or `java`/`javac` on PATH); it compiles only the catalog and standalone test in a temporary directory, without Gradle, JUnit, Android, network access, or external image libraries.

[Catalog metadata](catalog.properties) includes dimensions, palette values, source UID/name or web source URL, byte count and PNG SHA-256. The test checks the stable original seven indices, invalid preference fallbacks, all seventeen catalog entries, source attribution and hashes, PNG decoding and dimensions, every pixel's opacity and foreground contrast, accent text contrast and gradient fallback contrast. The original four generated PNGs retain a 32 KiB ceiling; each preview-derived PNG is bounded to 256 KiB. The ten web backgrounds total 832,767 bytes; all fourteen packaged backgrounds total 884,049 bytes.

## S60v3 webpage background adaptations (1.4.7)

These ten entries are sourced from the [Nokioteca S60 3rd Edition theme archive](https://www.nokioteca.net/blog/category/themes-wallpaper/symbian-s60-3rd-edition-themes/page/6/). They are explicitly labelled `·网页适配` in the app. Each uses a clean background-only crop of the author's published preview, resized to the shell LCD and adjusted for readable text, alongside an adapted palette. They are **not complete SIS theme ports**: original UI layouts, icons, menus and bundled fonts are not imported. Author names refer to the original themes, not authorship of this shell adaptation.

| Indices | Published theme | Original author | Article |
| --- | --- | --- | --- |
| 7 | Blue Luminence 2.0 | Rakot | [source](https://www.nokioteca.net/blog/2010/12/blue-luminence-2-0-by-rakot/) |
| 8 | S1 | Rakot | [source](https://www.nokioteca.net/blog/2010/12/s1-by-rakot/) |
| 9 | S2 | Rakot | [source](https://www.nokioteca.net/blog/2010/12/s2-by-rakot/) |
| 10 | Hitam | IND190 | [source](https://www.nokioteca.net/blog/2010/12/hitam-by-ind190/) |
| 11, 12 | WARNA Series blue and red | IND190 | [source](https://www.nokioteca.net/blog/2010/12/warna-series-themes-by-ind190/) |
| 13 | New Black 2011 | riajss | [source](https://www.nokioteca.net/blog/2011/01/new-black-2011-by-riajss/) |
| 14 | Blue Star | FG Shah | [source](https://www.nokioteca.net/blog/2012/01/blue-star-by-fgshah/) |
| 15 | Hope | FG Shah | [source](https://www.nokioteca.net/blog/2011/10/hope-by-fg-shah/) |
| 16 | Leather White | FG Shah | [source](https://www.nokioteca.net/blog/2011/10/leather-white-by-fg-shah/) |

[Web evidence](web-reference.json) records each preview URL, author, source SHA-256, exact crop, brightness multiplier and channel clamp, along with final PNG hash/size. Original downloaded previews and their byte counts/hash manifest live in `tools/theme-source/`; those tooling inputs are not packaged in the app. `tools/generate-web-shell-themes.py` verifies pinned source hashes and uses the existing FFmpeg executable to decode/crop/resize without downloading or installing anything. The top-level generator regenerates all fourteen PNGs and the full seventeen-entry catalog; FFmpeg is now required in addition to Python for this regeneration.

The shared shell font choices include system families, AnwindWeb's exact bundled SimHei at `browser/anwind-ruffle/simhei.ttf`, and a validated user-imported font in app-private storage. ThemeTypography applies only to Android shell text views; webpage DOM and game canvases keep their own rendering.
