"""Puts the short sounds of the reader into a folder. The main ones were chosen by the user and lie
as texts in the folder "sounds". The few others are made here.

Usage: sounds.py folder
"""
import base64
import math
import os
import random
import shutil
import struct
import subprocess
import sys
import wave
import zlib

RATE = 44100
# The recordings of the user lie in these files, from the first to the last one. For each sound:
# its name, its first sample and the number of samples.
CHOSEN = {
    ("01.txt", "03.txt"): [
        ("text", 0, 594), ("row", 1035, 1200), ("button", 2676, 1729), ("toggle", 4846, 831),
        ("dropdown", 6118, 678), ("link", 7237, 1539),
    ],
    ("04.txt", "10.txt"): [
        ("checkbox", 0, 4006), ("radio", 4447, 2996), ("edit", 7884, 5650),
        ("slider", 13975, 3776), ("tab", 18192, 3512), ("image", 22145, 6027),
        ("heading", 28613, 5191), ("click", 34245, 3175), ("done", 37861, 6777),
        ("window", 45079, 10761), ("dialog", 56281, 12287), ("popup", 69009, 3147),
        ("clock", 72597, 9554),
    ],
}
# Each sound is made of notes: start in ms, first and last frequency, length in ms, loudness and
# how it is made. "wood" is a short knock, "glass" rings, "air" is a soft breath.
SOUNDS = {
    "hold": [(0, 520, 780, 90, 0.34, "glass"), (60, 1040, 1040, 70, 0.22, "glass")],
    "edge": [(0, 190, 130, 95, 0.75, "wood"), (0, 380, 250, 45, 0.20, "wood")],
    "scroll": [(0, 900, 2600, 95, 0.30, "air"), (0, 620, 930, 85, 0.13, "glass")],
    "rotor": [(0, 2400, 2100, 12, 0.36, "wood"), (17, 1700, 1500, 14, 0.30, "wood")],
    "back": [(0, 1175, 1175, 70, 0.24, "glass"), (50, 784, 784, 110, 0.24, "glass")],
    "on": [(0, 587, 587, 70, 0.24, "glass"), (55, 880, 880, 70, 0.24, "glass"),
           (110, 1175, 1175, 140, 0.24, "glass")],
    "password": [(0, 1400, 1400, 24, 0.30, "wood"), (30, 1050, 1050, 24, 0.30, "wood")],
    "progress": [(0, 660, 660, 28, 0.22, "glass"), (34, 880, 880, 28, 0.22, "glass"),
                 (68, 1100, 1100, 45, 0.22, "glass")],
    "alert": [(0, 1319, 1319, 110, 0.24, "glass"), (90, 1760, 1760, 190, 0.24, "glass")],
    "copy": [(0, 1500, 1500, 20, 0.30, "wood"), (26, 1500, 1900, 40, 0.26, "glass")],
    "delete": [(0, 900, 420, 40, 0.34, "wood")],
    "key": [(0, 1250, 900, 11, 0.26, "wood")],
    "error": [(0, 330, 330, 80, 0.36, "wood"), (95, 262, 262, 130, 0.40, "wood")],
    # The bolt of a door: closed, open, and a soft bell when the screen comes on.
    "lock": [(0, 2300, 1500, 14, 0.55, "wood"), (38, 740, 420, 60, 0.75, "wood"),
             (38, 200, 150, 110, 0.60, "wood")],
    "unlock": [(0, 420, 760, 45, 0.60, "wood"), (42, 1500, 2300, 14, 0.50, "wood"),
               (60, 1047, 1047, 90, 0.34, "glass"), (120, 1568, 1568, 170, 0.34, "glass")],
    "wake": [(0, 784, 784, 90, 0.26, "glass"), (70, 1175, 1175, 160, 0.26, "glass")],
    "off": [(0, 1175, 1175, 70, 0.24, "glass"), (55, 880, 880, 70, 0.24, "glass"),
            (110, 587, 587, 150, 0.26, "glass")],
}
# How loud the overtones are.
TONES = {"wood": (1, 0.35, 0.12), "glass": (1, 0.0, 0.18, 0.05)}


def add(samples, note, dice):
    start, first, last, length, loud, kind = note
    offset, count = RATE * start // 1000, RATE * length // 1000
    samples.extend([0.0] * (offset + count - len(samples)))
    phase = low = band = 0.0
    for i in range(count):
        part = i / count
        frequency = first + (last - first) * part
        if kind == "air":
            # Noise through a filter that moves up.
            turn = 2 * math.sin(math.pi * frequency / RATE)
            low += turn * band
            band += turn * (dice.uniform(-1, 1) - low - 0.35 * band)
            value, shape = band, math.sin(math.pi * part) ** 2
        else:
            phase += 2 * math.pi * frequency / RATE
            value = sum(a * math.sin(phase * (n + 1)) for n, a in enumerate(TONES[kind]))
            # A soft start and end, without a crack.
            shape = min(1, i / 45) * math.exp(-5 * part) * min(1, (count - i) / 90)
        samples[offset + i] += loud * shape * value


def write(folder, name, data):
    with wave.open(os.path.join(folder, name + ".wav"), "wb") as file:
        file.setnchannels(1)
        file.setsampwidth(2)
        file.setframerate(RATE)
        file.writeframes(data)


def main(folder):
    os.makedirs(folder, exist_ok=True)
    here = os.path.join(os.path.dirname(os.path.abspath(__file__)), "sounds")
    if not shutil.which("ffmpeg"):
        subprocess.run("sudo apt-get update -qq; sudo apt-get install -y -qq ffmpeg > /dev/null",
                       shell=True, check=True)
    for (first, last), places in CHOSEN.items():
        names = [name for name in sorted(os.listdir(here)) if first <= name <= last]
        text = "".join(open(os.path.join(here, name)).read() for name in names)
        everything = subprocess.run(
            ["ffmpeg", "-v", "error", "-i", "-", "-ac", "1", "-ar", str(RATE), "-f", "s16le", "-"],
            input=zlib.decompress(base64.b64decode(text)), capture_output=True, check=True).stdout
        for name, start, length in places:
            write(folder, name, everything[2 * start:2 * (start + length)])
    for name, notes in SOUNDS.items():
        samples, dice = [], random.Random(7)
        for note in notes:
            add(samples, note, dice)
        top = max(abs(s) for s in samples)
        if top > 0.95:
            samples = [s * 0.95 / top for s in samples]
        write(folder, name, struct.pack("<%dh" % len(samples), *(int(32767 * s) for s in samples)))


main(sys.argv[1])
