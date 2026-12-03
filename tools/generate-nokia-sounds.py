#!/usr/bin/env python3
"""Generate short retro-phone prompts and a self-synthesized Nokia Tune PCM WAV.

ringtone.wav renders the familiar monophonic Gran Vals phrase (Francisco Tarrega,
measures 13-16), not any sampled Nokia recording. The remaining prompts and boot
arpeggio are original utility motifs. Existing audio/startup.wav and
video/nokia-startup.mp4 are untouched. Only Python's standard library is needed.

Historical score catalog and public-domain score identification:
https://cn.imslp.org/wiki/Gran_vals_(T%C3%A1rrega,_Francisco)
Boije collection; Valencia: Antich y Tena, plate A.y.T. 360, score #44650.
"""
from pathlib import Path
import hashlib
import json
import math
import struct
import wave

ROOT = Path(__file__).resolve().parents[1]
OUTPUT = ROOT / 'app/src/main/assets/sounds'
RATE = 22050
# Melody only, without a modern arrangement, MIDI file, soundfont, or sampled performance.
# E5 D5 F#4 G#4 | C#5 B4 D4 E4 | B4 A4 C#4 E4 | A4 (dotted half).
NOKIA_TUNE_NOTES = (76, 74, 66, 68, 73, 71, 62, 64, 71, 69, 61, 64, 69)
NOKIA_TUNE_BEATS = (.5, .5, 1, 1, .5, .5, 1, 1, .5, .5, 1, 1, 3)
NOKIA_TUNE_BPM = 225


def note(frequency, duration, level=.42, harmonic=.18):
    count = round(RATE * duration)
    values = []
    for index in range(count):
        time = index / RATE
        # Soft attack/release avoids clicks while retaining the early-phone electronic timbre.
        envelope = min(1, time/.004) * min(1, max(0, (count-1-index)/RATE)/.018)
        envelope *= 1 - .12 * (time / duration)
        fundamental = math.sin(2*math.pi*frequency*time)
        overtone = math.sin(2*math.pi*frequency*3*time)
        values.append(round(32767 * level * envelope * (fundamental+harmonic*overtone)/(1+harmonic)))
    return values


def silence(duration):
    return [0] * round(RATE*duration)


def motif(notes, gap=.018, level=.42):
    samples = []
    for frequency, duration in notes:
        samples.extend(note(frequency, duration, level))
        samples.extend(silence(gap))
    return samples


def nokia_tune():
    samples = []
    for midi, beats in zip(NOKIA_TUNE_NOTES, NOKIA_TUNE_BEATS):
        duration = beats * 60 / NOKIA_TUNE_BPM
        count = round(RATE * duration)
        articulated = note(440 * 2**((midi-69)/12), duration-.012, .40, .18)
        samples.extend(articulated)
        samples.extend([0] * (count-len(articulated)))
    return samples + silence(.600)


def generate():
    OUTPUT.mkdir(parents=True, exist_ok=True)
    sounds = {
        'move': note(1661.22, .038, .29, .12) + silence(.012),
        'confirm': motif([(1046.50, .055), (1567.98, .085)], gap=.008, level=.38),
        'back': motif([(1318.51, .045), (880.00, .065)], gap=.008, level=.34),
        'error': motif([(261.63, .090), (246.94, .100)], gap=.035, level=.38),
        'startup': motif([(523.25, .125), (659.25, .125), (783.99, .145), (1046.50, .260)], gap=.018, level=.40),
        'ringtone': nokia_tune(),
    }
    manifest = {'format': 'PCM signed 16-bit little-endian, mono, 22050 Hz',
                'source': 'Original deterministic procedural synthesis; no sampled handset recordings',
                'nokiaTune': True, 'generator': 'tools/generate-nokia-sounds.py',
                'nokiaTuneSource': {
                    'composer': 'Francisco Tarrega', 'composition': 'Gran Vals',
                    'measures': '13-16', 'historicalScore': 'Boije collection, Antich y Tena, plate A.y.T. 360 (IMSLP #44650)',
                    'catalogUrl': 'https://cn.imslp.org/wiki/Gran_vals_(T%C3%A1rrega,_Francisco)',
                    'notesMidi': NOKIA_TUNE_NOTES, 'quarterNoteBeats': NOKIA_TUNE_BEATS,
                    'tempoQuarterBpm': NOKIA_TUNE_BPM,
                    'performance': 'New procedural monophonic synthesis, not an original Nokia recording',
                }, 'effects': {}}
    for name, samples in sounds.items():
        assert samples[0] == samples[-1] == 0
        assert 0 < max(abs(value) for value in samples) < 32767
        path = OUTPUT / (name+'.wav')
        with wave.open(str(path), 'wb') as output:
            output.setnchannels(1)
            output.setsampwidth(2)
            output.setframerate(RATE)
            output.writeframes(struct.pack('<'+'h'*len(samples), *samples))
        manifest['effects'][name] = {'file': path.name, 'frames': len(samples),
                                    'seconds': round(len(samples)/RATE, 4),
                                    'sha256': hashlib.sha256(path.read_bytes()).hexdigest()}
    (OUTPUT/'catalog.json').write_text(json.dumps(manifest, ensure_ascii=False, indent=2)+'\n')
    for name, info in manifest['effects'].items():
        print(f'{name}: {info["seconds"]:.4f}s, {info["frames"]} frames')


if __name__ == '__main__':
    generate()
