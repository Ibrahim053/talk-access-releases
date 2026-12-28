"""Makes the short sounds of the reader, so that no sound file of somebody else is needed.

Usage: sounds.py folder
"""
import math
import os
import struct
import sys
import wave

RATE = 44100
# name: loudness, then parts of first frequency, last frequency and milliseconds
SOUNDS = {
    "focus": (0.2, (900, 900, 18)),
    "click": (0.35, (700, 1200, 35)),
    "edge": (0.35, (300, 220, 70)),
    "scroll": (0.25, (500, 800, 60)),
    "window": (0.25, (600, 600, 30), (900, 900, 45)),
}

folder = sys.argv[1]
os.makedirs(folder, exist_ok=True)
for name, (volume, *parts) in SOUNDS.items():
    samples = []
    for first, last, length in parts:
        count, phase = RATE * length // 1000, 0.0
        for i in range(count):
            phase += 2 * math.pi * (first + (last - first) * i / count) / RATE
            # A soft start and end, without a crack.
            shape = min(1, i / 60) * (1 - i / count)
            samples.append(int(32767 * volume * shape * math.sin(phase)))
    with wave.open(os.path.join(folder, name + ".wav"), "wb") as file:
        file.setnchannels(1)
        file.setsampwidth(2)
        file.setframerate(RATE)
        file.writeframes(struct.pack("<%dh" % len(samples), *samples))
