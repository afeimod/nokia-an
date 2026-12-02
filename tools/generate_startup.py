#!/usr/bin/env python3
"""Generate a quiet monophonic rendition of the familiar Gran Vals phrase.

No sampled Nokia audio is included. Replace the generated WAV with your own
licensed recording if you want a specific handset's original sound.
"""
from pathlib import Path
import math
import struct
import wave

RATE = 22050
# E5 D5 F#4 G#4 | C#5 B4 D4 E4 | B4 A4 C#4 E4 A4
PHRASE = [(76,.14),(74,.14),(66,.28),(68,.28),(73,.14),(71,.14),
          (62,.28),(64,.28),(71,.14),(69,.14),(61,.28),(64,.28),(69,.56)]

def generate(destination):
    samples = []
    for midi, duration in PHRASE:
        count = int(RATE * duration)
        freq = 440 * 2 ** ((midi - 69) / 12)
        for index in range(count):
            t = index / RATE
            envelope = min(1, t/.012) * min(1, (duration-t)/.035)
            samples.append(int(6500 * envelope * math.sin(2*math.pi*freq*t)))
        samples.extend([0] * int(RATE * .025))
    destination.parent.mkdir(parents=True, exist_ok=True)
    with wave.open(str(destination), 'wb') as output:
        output.setnchannels(1)
        output.setsampwidth(2)
        output.setframerate(RATE)
        output.writeframes(struct.pack('<' + 'h' * len(samples), *samples))

if __name__ == '__main__':
    generate(Path(__file__).resolve().parents[1] / 'app/src/main/assets/audio/startup.wav')
