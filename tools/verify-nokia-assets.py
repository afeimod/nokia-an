#!/usr/bin/env python3
"""Dependency-free resource contract checks; optionally verifies every WAV with ffmpeg.

Does not invoke Gradle, Android builds, CI, or modify any asset.
"""
from pathlib import Path
import hashlib
import importlib.util
import json
import math
import shutil
import struct
import subprocess
import sys
import unittest
import wave
import io
import zipfile

sys.dont_write_bytecode = True
ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'app/src/main/assets'
spec = importlib.util.spec_from_file_location('nokia_theme_generator', ROOT/'tools/generate-nokia-themes.py')
themes = importlib.util.module_from_spec(spec)
spec.loader.exec_module(themes)


class ThemeResourcesTest(unittest.TestCase):
    def test_original_47_remain_untouched(self):
        manifest = json.loads((ASSETS/'icons/manifest.json').read_text())
        catalog = json.loads((ASSETS/'icons-themes/catalog.json').read_text())
        self.assertEqual(len(manifest), 47)
        self.assertEqual(set(manifest.values()), set(catalog['originalSha256']))
        for filename, expected in catalog['originalSha256'].items():
            with self.subTest(filename=filename):
                self.assertEqual(hashlib.sha256((ASSETS/'icons'/filename).read_bytes()).hexdigest(), expected)

    def test_complete_visible_themes_preserve_alpha(self):
        manifest = json.loads((ASSETS/'icons/manifest.json').read_text())
        for style in ('deep-blue', 'violet'):
            folder = ASSETS/'icons-themes'/style
            self.assertEqual(json.loads((folder/'manifest.json').read_text()), manifest)
            self.assertEqual(len(list(folder.glob('*.png'))), 47)
            for filename in manifest.values():
                with self.subTest(style=style, filename=filename):
                    width, height, original = themes.read_png(ASSETS/'icons'/filename)
                    themed_width, themed_height, themed = themes.read_png(folder/filename)
                    self.assertEqual((width, height, themed_width, themed_height), (128, 128, 128, 128))
                    self.assertEqual(original[3::4], themed[3::4])
                    self.assertIn(0, themed[3::4])
                    self.assertIn(255, themed[3::4])
                    visible = [p for p in range(0, len(original), 4) if original[p+3] >= 128]
                    changed = sum(original[p:p+3] != themed[p:p+3] for p in visible)
                    self.assertGreater(changed/len(visible), .95)
                    self.assertNotEqual((folder/filename).read_bytes(),
                                        (ASSETS/'icons-themes'/('violet' if style == 'deep-blue' else 'deep-blue')/filename).read_bytes())


class SoundResourcesTest(unittest.TestCase):
    def test_actual_pcm_and_signal_quality(self):
        catalog = json.loads((ASSETS/'sounds/catalog.json').read_text())
        self.assertEqual(set(catalog['effects']), {'startup', 'move', 'confirm', 'back', 'error', 'ringtone'})
        self.assertTrue(catalog['nokiaTune'])
        self.assertEqual(catalog['nokiaTuneSource']['composition'], 'Gran Vals')
        self.assertEqual(catalog['nokiaTuneSource']['measures'], '13-16')
        hashes = set()
        for name, data in catalog['effects'].items():
            path = ASSETS/'sounds'/data['file']
            with self.subTest(effect=name):
                digest = hashlib.sha256(path.read_bytes()).hexdigest()
                self.assertEqual(digest, data['sha256'])
                hashes.add(digest)
                with wave.open(str(path), 'rb') as sound:
                    self.assertEqual((sound.getnchannels(), sound.getsampwidth(), sound.getframerate(), sound.getcomptype()), (1, 2, 22050, 'NONE'))
                    self.assertEqual(sound.getnframes(), data['frames'])
                    samples = struct.unpack('<'+'h'*sound.getnframes(), sound.readframes(sound.getnframes()))
                self.assertEqual((samples[0], samples[-1]), (0, 0))
                self.assertGreater(len(samples)/22050, .025)
                self.assertLess(len(samples)/22050, 5 if name == 'ringtone' else 3)
                self.assertLess(max(abs(value) for value in samples), 32767)
                self.assertGreater(math.sqrt(sum(value*value for value in samples)/len(samples))/32768, .02)
                self.assertLess(abs(sum(samples)/len(samples))/32768, .01)
        self.assertEqual(len(hashes), 6)

    def test_rendered_nokia_tune_pitches_and_rhythm(self):
        # Independent score expectation: inspect the actual PCM, not the generator's note constants.
        expected = (76, 74, 66, 68, 73, 71, 62, 64, 71, 69, 61, 64, 69)
        beats = (.5, .5, 1, 1, .5, .5, 1, 1, .5, .5, 1, 1, 3)
        with wave.open(str(ASSETS/'sounds/ringtone.wav'), 'rb') as sound:
            samples = struct.unpack('<'+'h'*sound.getnframes(), sound.readframes(sound.getnframes()))
        position = 0
        for index, (midi, duration) in enumerate(zip(expected, beats)):
            frames = round(duration * 60/225 * 22050)
            segment = samples[position+frames//2-512:position+frames//2+512]
            position += frames
            def energy(candidate):
                frequency = 440 * 2**((candidate-69)/12)
                real = sum(value*math.cos(2*math.pi*frequency*i/22050) for i, value in enumerate(segment))
                imag = sum(value*math.sin(2*math.pi*frequency*i/22050) for i, value in enumerate(segment))
                return real*real + imag*imag
            with self.subTest(note=index, midi=midi):
                self.assertEqual(max(range(midi-2, midi+3), key=energy), midi)
                self.assertGreater(max(abs(value) for value in segment), 3000)
        self.assertEqual(len(samples)-position, round(.6*22050))
        self.assertTrue(all(value == 0 for value in samples[position:]))

    def test_firmware_sound_provenance_and_lossless_conversion(self):
        folder = ASSETS/'sounds/nokia-5320'
        manifest = json.loads((folder/'provenance.json').read_text())
        self.assertEqual(manifest['sourceKind'], 'user-existing-firmware')
        self.assertIn('Proprietary', manifest['rights'])
        self.assertEqual(len(manifest['files']), 9)
        self.assertEqual(len(list(folder.glob('*.wav'))), 9)
        preset_manifest = json.loads((ASSETS/'presets/manifest.json').read_text())
        parts = []
        for part in preset_manifest['parts']:
            raw = (ASSETS/'presets'/part['name']).read_bytes()
            self.assertEqual(len(raw), part['bytes'])
            self.assertEqual(hashlib.sha256(raw).hexdigest(), part['sha256'])
            parts.append(raw)
        archive = b''.join(parts)
        self.assertEqual(hashlib.sha256(archive).hexdigest(), manifest['archiveSha256'])
        self.assertEqual(manifest['archiveSha256'], preset_manifest['sha256'])
        hashes = set()
        with zipfile.ZipFile(io.BytesIO(archive)) as source:
            for item in manifest['files']:
                with self.subTest(file=item['file']):
                    raw = (folder/item['file']).read_bytes()
                    original = source.read(item['sourceEntry'])
                    digest = hashlib.sha256(raw).hexdigest()
                    self.assertEqual(digest, item['sha256'])
                    self.assertEqual(hashlib.sha256(original).hexdigest(), item['originalSha256'])
                    hashes.add(digest)
                    with wave.open(io.BytesIO(raw)) as output, wave.open(io.BytesIO(original)) as input_audio:
                        self.assertEqual(output.getsampwidth(), 2)
                        self.assertEqual(output.getnchannels(), input_audio.getnchannels())
                        self.assertEqual(output.getframerate(), input_audio.getframerate())
                        self.assertEqual(output.getnframes(), input_audio.getnframes())
                        self.assertEqual(output.getnframes(), item['frames'])
                        self.assertLess(output.getnframes()/output.getframerate(), .5)
                        pcm = output.readframes(output.getnframes())
                        source_pcm = input_audio.readframes(input_audio.getnframes())
                        if input_audio.getsampwidth() == 1:
                            expanded = struct.pack('<'+'h'*len(source_pcm), *((v-128)<<8 for v in source_pcm))
                            self.assertEqual(pcm, expanded)
                        else:
                            self.assertEqual(raw, original)
                        self.assertTrue(any(pcm), 'Silent sound must not be catalogued')
        self.assertEqual(len(hashes), 9)

    @unittest.skipUnless(shutil.which('ffmpeg'), 'ffmpeg not installed; RIFF/PCM checks above still run')
    def test_every_effect_decodes_with_ffmpeg(self):
        for path in sorted((ASSETS/'sounds').rglob('*.wav')):
            with self.subTest(effect=path.name):
                result = subprocess.run(['ffmpeg', '-v', 'error', '-nostdin', '-i', str(path), '-f', 'null', '-'], capture_output=True, text=True, timeout=20)
                self.assertEqual(result.returncode, 0, result.stderr)
                self.assertEqual(result.stderr, '')


if __name__ == '__main__':
    unittest.main(verbosity=2)
