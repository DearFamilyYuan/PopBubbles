#!/usr/bin/env python3
"""Generate short synth sound effects for Pop Bubbles (stdlib only).

Outputs into app/src/main/res/raw/:
  pop.wav    - juicy bubble pop (chirp)
  cheer.wav  - little arpeggio every 10 pops
  Animal sounds (10):
  meow.wav   - cat       bark.wav  - dog
  quack.wav  - duck      baa.wav   - sheep
  moo.wav    - cow       oink.wav  - pig
  cluck.wav  - chicken   neigh.wav - horse
  chirp.wav  - bird      croak.wav - frog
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

def _noise(seed):
    """Deterministic white-ish noise in [-1, 1]."""
    seed = (1103515245 * seed + 12345) & 0x7FFFFFFF
    return seed, (seed / 0x3FFFFFFF) - 1.0

# ---------------------------------------------------------------- basic fx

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

# ---------------------------------------------------------------- animals

def meow(dur=0.55):
    """Cat: rise-fall glide with a vibrato tail that tapers off."""
    n = int(SR * dur)
    out = []
    for i in range(n):
        t = i / SR
        u = t / dur
        # up for the first 40%, then a long falling tail
        f = 620 + 320 * math.sin(math.pi * min(u / 0.8, 1.0))
        if u > 0.4:
            f *= 1 - 0.25 * ((u - 0.4) / 0.6)
        # vibrato grows toward the tail
        f *= 1 + (0.01 + 0.05 * u) * math.sin(2 * math.pi * 7 * t)
        env = math.sin(math.pi * u) ** 1.2
        out.append(0.72 * env * math.sin(2 * math.pi * f * t))
    return out

def bark():
    """Dog: two short, punchy woofs with a barking noise edge."""
    out = []
    seed = 4242
    for gap_start, freq in ((0.0, 260), (0.15, 220)):
        n = int(SR * 0.11)
        start = int(SR * gap_start)
        while len(out) < start:
            out.append(0.0)
        for i in range(n):
            t = i / SR
            seed, noise = _noise(seed)
            # hard attack, quick decay = "wuf"
            env = math.exp(-t * 30) * (1 - math.exp(-t * 800))
            tone = math.sin(2 * math.pi * freq * (1 + 0.5 * math.exp(-t * 40)) * t)
            out.append(0.85 * env * (0.5 * noise + 0.5 * tone))
    while len(out) < int(SR * 0.38):
        out.append(0.0)
    return out

def quack():
    """Duck: two raspy quacks, odd-harmonic rasp with a falling pitch."""
    out = []
    for gap_start in (0.0, 0.13):
        n = int(SR * 0.10)
        start = int(SR * gap_start)
        while len(out) < start:
            out.append(0.0)
        for i in range(n):
            t = i / SR
            u = t / 0.10
            f = 340 * (1 - 0.4 * u)
            # odd harmonics only = nasal duck rasp
            v = (math.sin(2 * math.pi * f * t) +
                 0.7 * math.sin(2 * math.pi * 3 * f * t) +
                 0.5 * math.sin(2 * math.pi * 5 * f * t))
            env = math.exp(-t * 14) * (1 - math.exp(-t * 400))
            out.append(0.62 * env * v)
    while len(out) < int(SR * 0.35):
        out.append(0.0)
    return out

def baa(dur=0.50):
    """Sheep: buzzy bleat with fast, pronounced vibrato."""
    n = int(SR * dur)
    out = []
    for i in range(n):
        t = i / SR
        u = t / dur
        f = 400 * (1 - 0.18 * u) * (1 + 0.10 * math.sin(2 * math.pi * 9 * t))
        v = (math.sin(2 * math.pi * f * t) +
             0.55 * math.sin(2 * math.pi * 2 * f * t) +
             0.35 * math.sin(2 * math.pi * 3 * f * t))
        env = math.sin(math.pi * u) ** 1.1
        out.append(0.58 * env * v)
    return out

def moo(dur=0.85):
    """Cow: long low bellow that starts flat and slides down."""
    n = int(SR * dur)
    out = []
    for i in range(n):
        t = i / SR
        u = t / dur
        f = 175 * (1 - 0.28 * u)              # slow downward slide
        f *= 1 + 0.015 * math.sin(2 * math.pi * 5 * t)  # gentle wobble
        v = (math.sin(2 * math.pi * f * t) +
             0.6 * math.sin(2 * math.pi * 2 * f * t) +
             0.35 * math.sin(2 * math.pi * 3 * f * t))
        env = min(u / 0.15, 1.0) * (1 - u) ** 0.8
        out.append(0.7 * env * v)
    return out

def oink():
    """Pig: two short nasal grunts built from an odd-harmonic buzz."""
    out = []
    for gap_start in (0.0, 0.17):
        n = int(SR * 0.12)
        start = int(SR * gap_start)
        while len(out) < start:
            out.append(0.0)
        for i in range(n):
            t = i / SR
            u = t / 0.12
            f = 190 * (1 + 0.25 * math.sin(math.pi * u))  # snort up then down
            v = (math.sin(2 * math.pi * f * t) +
                 0.8 * math.sin(2 * math.pi * 3 * f * t) +
                 0.45 * math.sin(2 * math.pi * 5 * f * t))
            env = math.exp(-t * 18) * (1 - math.exp(-t * 500))
            out.append(0.6 * env * v)
    while len(out) < int(SR * 0.42):
        out.append(0.0)
    return out

def cluck():
    """Chicken: three quick high pecks (bok-bok-bok)."""
    out = []
    for gap_start in (0.0, 0.09, 0.18):
        n = int(SR * 0.07)
        start = int(SR * gap_start)
        while len(out) < start:
            out.append(0.0)
        for i in range(n):
            t = i / SR
            u = t / 0.07
            f = 950 * (1 - 0.45 * u)          # each peck falls in pitch
            v = (math.sin(2 * math.pi * f * t) +
                 0.5 * math.sin(2 * math.pi * 2 * f * t))
            env = math.exp(-t * 35) * (1 - math.exp(-t * 900))
            out.append(0.62 * env * v)
    while len(out) < int(SR * 0.34):
        out.append(0.0)
    return out

def neigh(dur=0.65):
    """Horse: descending whinny with a fast tremolo (fluttering lips)."""
    n = int(SR * dur)
    out = []
    for i in range(n):
        t = i / SR
        u = t / dur
        f = 900 * (1 - 0.55 * u)              # sweep down
        trem = 1 + 0.35 * math.sin(2 * math.pi * (11 - 4 * u) * t)  # flutter
        v = (math.sin(2 * math.pi * f * t) +
             0.45 * math.sin(2 * math.pi * 2 * f * t))
        env = math.sin(math.pi * min(u / 0.9, 1.0)) ** 0.9
        out.append(0.6 * env * trem * v)
    return out

def chirp():
    """Bird: three rapid upward tweets."""
    out = []
    for gap_start in (0.0, 0.11, 0.22):
        n = int(SR * 0.08)
        start = int(SR * gap_start)
        while len(out) < start:
            out.append(0.0)
        for i in range(n):
            t = i / SR
            u = t / 0.08
            f = 2200 + 1300 * u               # quick upward sweep = tweet
            env = math.sin(math.pi * u) ** 0.7
            out.append(0.5 * env * math.sin(2 * math.pi * f * t))
    while len(out) < int(SR * 0.36):
        out.append(0.0)
    return out

def croak():
    """Frog: two low, raspy croaks (tone + heavy noise)."""
    out = []
    seed = 777
    for gap_start in (0.0, 0.20):
        n = int(SR * 0.15)
        start = int(SR * gap_start)
        while len(out) < start:
            out.append(0.0)
        for i in range(n):
            t = i / SR
            seed, noise = _noise(seed)
            # gate the noise so it "rattles" like a frog throat
            rattle = 0.6 + 0.4 * math.sin(2 * math.pi * 30 * t)
            f = 150 * (1 + 0.15 * math.sin(math.pi * t / 0.15))
            env = math.exp(-t * 12) * (1 - math.exp(-t * 300))
            v = 0.55 * math.sin(2 * math.pi * f * t) + 0.65 * noise * rattle
            out.append(0.7 * env * v)
    while len(out) < int(SR * 0.48):
        out.append(0.0)
    return out

os.makedirs(OUT, exist_ok=True)
write_wav("pop.wav", pop())
write_wav("cheer.wav", cheer())
write_wav("meow.wav", meow())
write_wav("bark.wav", bark())
write_wav("quack.wav", quack())
write_wav("baa.wav", baa())
write_wav("moo.wav", moo())
write_wav("oink.wav", oink())
write_wav("cluck.wav", cluck())
write_wav("neigh.wav", neigh())
write_wav("chirp.wav", chirp())
write_wav("croak.wav", croak())
print("wrote:", sorted(os.listdir(OUT)))
