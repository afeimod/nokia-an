# Sound library provenance and rights

Verified 2026-12-03. This is a deliberately limited library, not an archive of every Nokia model or every Nokia key tone.

## Bundled material: the user's existing Nokia 5320 firmware

The nine additional, unique, non-silent short sounds are extracted **only** from the project's pre-existing split firmware preset:

- `assets/presets/nokia-5320.zip.000` through `.003`, concatenated archive size 227113839 bytes.
- Concatenated archive SHA-256: `e32aa3a1b630d9206ed04b1127145f5e9b085d55dc22930f93f520ee061f78e9`.
- ZIP prefix: `data/drives/z/rm-409/system/sounds/digital/`.
- Device identity is the existing preset's Nokia 5320 XpressMusic / RM-409 identity; it is not an independently authenticated dump from Nokia's servers.
- No upstream download URL or open redistribution license for that pre-existing preset was supplied or independently established. **Do not substitute an unrelated website URL as the source of these files.**
- Full source entry, original SHA-256, output SHA-256, format, duration and conversion for each file: `nokia-5320/provenance.json`.
- Reproducible extraction: `tools/extract-nokia-firmware-sounds.py`. The tool checks the archive identity and verifies every firmware part is unchanged after extraction; it never modifies the preset or downloads anything.

Nokia retains the rights to proprietary firmware recordings. Their presence in a user-provided project is not an open asset license, and this work asserts no additional redistribution grant. The project owner must verify firmware and audio rights before distributing an APK. These samples are included under the explicit task permission to use audio in the user's existing firmware, not under a claim of public-domain, Creative Commons, GPL, or EPL audio licensing.

### Exactly what was extracted

| File | Source format | Duration | Treatment |
| --- | --- | --- | --- |
| basic_tone.wav | PCM16, stereo, 16000 Hz | 0.241500 s | Original bytes preserved |
| error_tone.wav | PCM16, stereo, 16000 Hz | 0.241500 s | Original bytes preserved |
| stopping_tone.wav | PCM16, stereo, 16000 Hz | 0.381188 s | Original bytes preserved |
| namediallerstarttone.wav | PCM16, stereo, 44100 Hz | 0.293039 s | Original bytes preserved |
| namediallerconfirmtone.wav | PCM16, stereo, 44100 Hz | 0.173469 s | Original bytes preserved |
| camcorderstart.wav | unsigned PCM8, mono, 11025 Hz | 0.200091 s | Losslessly expanded to PCM16 |
| camcorderstop.wav | unsigned PCM8, mono, 11025 Hz | 0.200091 s | Losslessly expanded to PCM16 |
| camcordercapture.wav | PCM16, mono, 16000 Hz | 0.288000 s | Original bytes preserved |
| camcorderjavacapture.wav | PCM16, mono, 16000 Hz | 0.347125 s | Original bytes preserved |

PCM8 conversion is exactly `(unsignedSample - 128) << 8`, preserving every sample and its timing. There is no gain normalization, resampling, synthesis, slicing, or fade. Some original camera samples already reach full scale; that characteristic is preserved and must not be described as introduced clipping.

Excluded: `silent_tone.wav` contains digital silence; `camcorderjavastart.wav` is byte-identical to `camcorderstart.wav`; `voicesearchstarttone.wav` is byte-identical to `namediallerstarttone.wav`.

## Mapping honesty

The three firmware schemes group system, camera, and voice sounds from **one** known preset. They are not three phone models. No separate original physical-key WAV was found in the inspected preset directory. Every firmware KEY mapping says it repurposes another named original sound and **is not an original handset keypad mapping**. Other repurposing and missing-role fallbacks are recorded in `NokiaSoundCatalog.Sample.mappingNote` and in `Scheme.mappingSummary()` for the selection UI. An original waveform does not prove the original handset used it for the app's mapped event.

The existing six top-level WAV files remain original project **procedural synthesis**, not Nokia device recordings. Their existing `catalog.json` and generator provenance remain intact. The library keeps them as the separately labelled `synthetic-v1` scheme; it never renames them as original Nokia recordings. Startup and ringtone are still the existing synthetic performances.

## Actual network search and source checks

Public web/GitHub searches and source checks were performed without authentication bypass, APK downloads, or executing downloaded code:

1. Original Symbian source archive (primary original source code, preserved mirror):
   - https://github.com/SymbianSource/oss.FCL.sf.mw.classicui
   - https://api.github.com/repos/SymbianSource/oss.FCL.sf.mw.classicui
   - https://api.github.com/repos/SymbianSource/oss.FCL.sf.mw.classicui/contents/uifw/AvKon
   - https://github.com/SymbianSource/oss.FCL.sf.mw.classicui/tree/master/uifw/AvKon
   GitHub repository metadata reports `license: null`. That is not evidence that individual source files lack licenses, and source-code licensing must not be assumed to license proprietary handset audio. No independently licensed original keypad audio pack was established from this check, so no audio from this repository was copied. A large recursive tree transfer was incomplete; we do not claim to have exhaustively inspected this repository.
2. Original Symbian multimedia source archive (primary source code):
   - https://github.com/SymbianSource/oss.FCL.sf.os.mmaudio
   - https://api.github.com/repos/SymbianSource/oss.FCL.sf.os.mmaudio/git/trees/master?recursive=1
   - Verified tree revision: `a39c075cce88671b23d13598fda2f7cbf008f3bb`.
   The source tree exposes WAV test fixtures, including codec tests, speech, musical and invalid-format examples. A test-fixture filename is not proof of an authentic Nokia handset UI recording or a redistribution grant for that recording; none was bundled.
3. Actual public search URLs used:
   - https://api.github.com/search/repositories?q=nokia+sound+effects
   - https://api.github.com/search/repositories?q=nokia+sounds+in:name&per_page=10
   - https://api.github.com/search/repositories?q=nokia+ringtone+archive&per_page=6
   - https://cn.bing.com/search?q=Nokia+keypad+sound+wav+github+license
   Results included recreated Snake games, an old ringtone composer, and unrelated pages. These are not verified original handset audio sources. No sound was taken from them. The `nokia sounds in:name` search returned zero repositories; that does not prove none exists globally.
   - https://github.com/adamwojs/ringtone is explicitly a DOS ringtone *composer*, not an original Nokia handset-audio archive; repository metadata has no identified license. Excluded.

A failed Google fetch and incomplete large API response were not treated as evidence of coverage. We found **no additional external pack with both verified handset provenance and explicit applicable redistribution permission** during this search. The included genuine waveforms therefore use only the already-authorized existing project firmware. This limitation is intentional and should be disclosed, not hidden behind a claim to have collected all Nokia sounds.

## Local extension

The app can import user-selected, uncompressed PCM16 WAV files (8–48 kHz, mono/stereo, at most 2 seconds and 1 MiB, at most 16 local schemes). The user supplies a rights/source acknowledgement. Files are copied to private app storage; names are content-addressed and original URI access is not required after import. The importer validates RIFF bounds, sample format, duration, frame alignment, byte rate and non-silence before use. It accepts no remote URLs or archives. Imports remain labelled unverified local audio even when a user names a file “Nokia”.
