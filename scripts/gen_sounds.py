#!/usr/bin/env python3
"""Generate short synth sound effects for Pop Bubbles (stdlib only).

Outputs into app/src/main/res/raw/:
  pop.wav    - juicy bubble pop (chirp)
  cheer.wav  - little arpeggio every 10 pops
  meow.wav   - cat
  bark.wav   - dog (two woofs)
  quack.wav  - duck (two quacks)
  baa.wav    - sheep (vibrato buzz)
"""
import math, os, struct, wave

SR = 44100
OUT = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "res", "raw")

def write_wav(name, samples):
    with wave.open(os.path.join(OUT, name), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(b"".join(struct.pack("<h", max(-32767, min(32767, int(s * 32767)))) for s in samples))

def pop(freq=700, dur=0.16, decay=18):
    n = int(SR * dur)
    out = []
    for i in range(n):
        t = i / SR
        f = freq * (1 + 2.2 * math.exp(-t * 40))  # quick upward chirp = juicy pop
        env = math.exp(-t * decay)
        out.append(0.85 * env * math.sin(2 * math.pi * f * t))
    return out

def cheer(dur=0.5, decay=6):
    n = int(SR * dur)
    out = []
    for i in range(n):
        t = i / SR
        env = math.exp(-t * decay)
        v = (math.sin(2 * math.pi * 523 * t) +
             0.7 * math.sin(2 * math.pi * 659 * t) +
             0.6 * math.sin(2 * math.pi * 784 * t))
        out.append(0.4 * env * v)
    return out

def meow(dur=0.40):
    n = int(SR * dur)
    out = []
    for i in range(n):
        t = i / SR
        u = t / dur
        # rise then fall, like a real meow, with a touch of vibrato
        f = 650 + 260 * math.sin(math.pi * u)
        f *= 1 + 0.03 * math.sin(2 * math.pi * 6 * t)
        env = math.sin(math.pi * u) ** 1.4
        out.append(0.7 * env * math.sin(2 * math.pi * f * t))
    return out

def bark():
    """Two short woofs: noisy low tone bursts with a sharp attack."""
    out = []
    seed = 4242
    for gap_start, freq in ((0.0, 240), (0.16, 200)):
        n = int(SR * 0.12)
        start = int(SR * gap_start)
        while len(out) < start:
            out.append(0.0)
        for i in range(n):
            t = i / SR
            seed = (1103515245 * seed + 12345) & 0x7FFFFFFF
            noise = (seed / 0x3FFFFFFF) - 1.0
            env = math.exp(-t * 22) * (1 - math.exp(-t * 400))
            tone = math.sin(2 * math.pi * freq * (1 + 0.4 * math.exp(-t * 30)) * t)
            out.append(0.75 * env * (0.55 * noise + 0.45 * tone))
    while len(out) < int(SR * 0.40):
        out.append(0.0)
    return out

def quack():
    """Two duck quacks: falling square-ish tone with a harsh edge."""
    out = []
    for gap_start in (0.0, 0.13):
        n = int(SR * 0.10)
        start = int(SR * gap_start)
        while len(out) < start:
            out.append(0.0)
        for i in range(n):
            t = i / SR
            u = t / 0.10
            f = 330 * (1 - 0.35 * u)
            v = (math.sin(2 * math.pi * f * t) +
                 0.55 * math.sin(2 * math.pi * 2 * f * t) +
                 0.35 * math.sin(2 * math.pi * 3 * f * t))
            env = math.exp(-t * 16) * (1 - math.exp(-t * 300))
            out.append(0.6 * env * v)
    while len(out) < int(SR * 0.35):
        out.append(0.0)
    return out

def baa(dur=0.45):
    """Sheep bleat: buzzy tone with fast vibrato and a slow fade."""
    n = int(SR * dur)
    out = []
    for i in range(n):
        t = i / SR
        u = t / dur
        f = 400 * (1 - 0.15 * u) * (1 + 0.07 * math.sin(2 * math.pi * 7 * t))
        v = (math.sin(2 * math.pi * f * t) +
             0.5 * math.sin(2 * math.pi * 2 * f * t) +
             0.3 * math.sin(2 * math.pi * 3 * f * t))
        env = math.sin(math.pi * u) ** 1.1
        out.append(0.55 * env * v)
    return out

os.makedirs(OUT, exist_ok=True)
write_wav("pop.wav", pop())
write_wav("cheer.wav", cheer())
write_wav("meow.wav", meow())
write_wav("bark.wav", bark())
write_wav("quack.wav", quack())
write_wav("baa.wav", baa())
print("wrote:", sorted(os.listdir(OUT)))
