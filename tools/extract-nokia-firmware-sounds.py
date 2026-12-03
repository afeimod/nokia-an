#!/usr/bin/env python3
"""Copy only known short UI WAVs from the user's already-packaged 5320 ZIP.

Never downloads firmware, rewrites the preset, normalizes gain, trims audio, or synthesizes samples.
Only 8-bit PCM camera start/stop is losslessly expanded to PCM16 for Android AudioTrack.
"""
from pathlib import Path
import hashlib
import io
import json
import struct
import wave
import zipfile

ROOT = Path(__file__).resolve().parents[1]
PRESET = ROOT / 'app/src/main/assets/presets'
OUT = ROOT / 'app/src/main/assets/sounds/nokia-5320'
ARCHIVE_SHA256 = 'e32aa3a1b630d9206ed04b1127145f5e9b085d55dc22930f93f520ee061f78e9'
NAMES = ('basic_tone', 'error_tone', 'stopping_tone', 'namediallerstarttone',
         'namediallerconfirmtone', 'camcorderstart', 'camcorderstop',
         'camcordercapture', 'camcorderjavacapture')


def main():
    parts = sorted(PRESET.glob('nokia-5320.zip.*'))
    before = {p.name: hashlib.sha256(p.read_bytes()).hexdigest() for p in parts}
    archive = b''.join(p.read_bytes() for p in parts)
    if hashlib.sha256(archive).hexdigest() != ARCHIVE_SHA256:
        raise SystemExit('Unexpected source firmware; refusing extraction')
    OUT.mkdir(parents=True, exist_ok=True)
    manifest = {'sourceKind': 'user-existing-firmware', 'model': 'Nokia 5320 XpressMusic / RM-409',
                'archive': 'assets/presets/nokia-5320.zip.000 … .003',
                'archiveSha256': ARCHIVE_SHA256,
                'rights': 'Proprietary Nokia firmware audio; not an open asset license. Derived only from the user-provided preset already in this project. No additional distribution grant is asserted. Verify firmware/audio rights before distributing an APK.',
                'excluded': ['silent_tone.wav: digital silence',
                             'camcorderjavastart.wav: byte-identical to camcorderstart.wav',
                             'voicesearchstarttone.wav: byte-identical to namediallerstarttone.wav'],
                'files': []}
    with zipfile.ZipFile(io.BytesIO(archive)) as source:
        for name in NAMES:
            entry = 'data/drives/z/rm-409/system/sounds/digital/' + name + '.wav'
            original = source.read(entry)
            with wave.open(io.BytesIO(original), 'rb') as sound:
                channels, width, rate, frames = sound.getnchannels(), sound.getsampwidth(), sound.getframerate(), sound.getnframes()
                raw = sound.readframes(frames)
            conversion = 'none; original WAV bytes preserved'
            output = original
            if width == 1:
                pcm = struct.pack('<' + 'h' * len(raw), *((value - 128) << 8 for value in raw))
                buffer = io.BytesIO()
                with wave.open(buffer, 'wb') as sound:
                    sound.setparams((channels, 2, rate, 0, 'NONE', 'not compressed'))
                    sound.writeframes(pcm)
                output = buffer.getvalue()
                conversion = 'Lossless unsigned PCM8 to signed PCM16 expansion: (sample-128)<<8; no resampling/gain/trimming'
            (OUT / (name + '.wav')).write_bytes(output)
            manifest['files'].append({'file': name + '.wav', 'sourceEntry': entry,
                                     'originalSha256': hashlib.sha256(original).hexdigest(),
                                     'sha256': hashlib.sha256(output).hexdigest(), 'bytes': len(output),
                                     'originalBits': width * 8, 'bits': 16, 'channels': channels,
                                     'sampleRate': rate, 'frames': frames, 'seconds': frames / rate,
                                     'conversion': conversion})
    (OUT / 'provenance.json').write_text(json.dumps(manifest, indent=2, ensure_ascii=False) + '\n')
    assert all(hashlib.sha256(p.read_bytes()).hexdigest() == before[p.name] for p in parts)
    print('Extracted', len(manifest['files']), 'unique non-silent short UI WAVs; all firmware parts unchanged.')


if __name__ == '__main__':
    main()
