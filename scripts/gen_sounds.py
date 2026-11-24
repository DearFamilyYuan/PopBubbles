#!/usr/bin/env python3
"""Generate short synth sound effects for Pop Bubbles (stdlib only).

Engine: source-filter synthesis - a harmonic glottal-style source
(1/f^tilt rolloff) shaped by per-species formant resonators, plus
pre-filtered noise layers, then a 9 kHz low-pass and peak normalization
so nothing ever clips. This is what makes the ten animal calls sound
recognizable instead of buzzy/static-y.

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

# ---------------------------------------------------------------- helpers

def write_wav(name, samples):
    with wave.open(os.path.join(OUT, name), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(b"".join(struct.pack("<h", max(-32767, min(32767, int(s * 32767)))) for s in samples))

def _white(n, seed):
    out = []
    s = seed
    for _ in range(n):
        s = (1103515245 * s + 12345) & 0x7FFFFFFF
        out.append((s / 0x3FFFFFFF) - 1.0)
    return out

def _lp(x, fc):
    """One-pole low-pass (run twice in finish() for a steeper slope)."""
    a = 1.0 - math.exp(-2.0 * math.pi * fc / SR)
    y = []
    z = 0.0
    for v in x:
        z += a * (v - z)
        y.append(z)
    return y

def _hp(x, fc):
    low = _lp(x, fc)
    return [a - b for a, b in zip(x, low)]

def _rms(x):
    return math.sqrt(sum(v * v for v in x) / max(1, len(x)))

def _resp(f, ff, bw):
    x = f / ff
    q = ff / max(bw, 1.0)
    den = (1.0 - x * x) ** 2 + (x / q) ** 2
    return 1.0 / math.sqrt(max(den, 1e-12))

def formant_gain(f, ff, bw):
    """Two-pole resonator magnitude, peak-normalized to 1.0 at ff."""
    return _resp(f, ff, bw) / _resp(ff, ff, bw)

def synth(dur, f0_curve, formants, tilt=1.3, kmax_limit=60):
    """Additive source-filter synthesis.

    f0_curve(t_seconds) -> fundamental Hz (may sweep/vibrate).
    formants: list of (center_Hz, bandwidth_Hz) vocal-tract resonators.
    Harmonic amplitudes follow 1/k^tilt (glottal rolloff) and are
    re-weighted by the formant response at each harmonic's frequency,
    evaluated per 64-sample block so sweeps move through formants.
    """
    n = int(SR * dur)
    f0 = [f0_curve(i / SR) for i in range(n)]
    phase = []
    acc = 0.0
    for f in f0:
        acc += 2.0 * math.pi * f / SR
        phase.append(acc)
    kmax = min(kmax_limit, max(1, int(11000.0 / max(max(f0), 1.0))))
    out = [0.0] * n
    block = 64
    for k in range(1, kmax + 1):
        src = 1.0 / (k ** tilt)
        i = 0
        while i < n:
            fk = k * f0[i]
            g = src * (0.12 + sum(formant_gain(fk, ff, bw) for ff, bw in formants))
            end = min(i + block, n)
            for j in range(i, end):
                out[j] += g * math.sin(k * phase[j])
            i = end
    return out

def mix_noise(x, level, lp_fc, hp_fc, env, seed):
    """Add noise shaped by low/high-pass filters, at `level` relative to
    the current signal RMS; env(t_seconds) shapes it over time."""
    n = len(x)
    w = _white(n, seed)
    if lp_fc:
        w = _lp(_lp(w, lp_fc), lp_fc)
    if hp_fc:
        w = _hp(w, hp_fc)
    g = (_rms(x) or 1.0) * level / (_rms(w) or 1.0)
    for i in range(n):
        x[i] += w[i] * g * env(i / SR)

def place(dst, src, at_sec):
    off = int(at_sec * SR)
    for i, v in enumerate(src):
        j = off + i
        if 0 <= j < len(dst):
            dst[j] += v

def finish(x, target=0.84, lp_fc=9000.0):
    """De-harsh: 9 kHz low-pass x2, then peak-normalize to -1.5 dBFS."""
    x = _lp(_lp(x, lp_fc), lp_fc)
    peak = max(abs(v) for v in x) or 1.0
    g = target / peak
    return [v * g for v in x]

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

def meow_snd(dur=0.60):
    """Cat: pitch glide up then a long falling tail, vibrato, breathy end."""
    def f0(t):
        u = t / dur
        f = 700 + 260 * math.sin(math.pi * min(u / 0.75, 1.0))
        if u > 0.35:
            f *= 1 - 0.30 * (u - 0.35) / 0.65
        f *= 1 + 0.035 * (0.3 + u) * math.sin(2 * math.pi * 6.5 * t)
        return f
    x = synth(dur, f0, [(850, 120), (1700, 180), (2900, 250)], tilt=1.35)
    n = len(x)

    def env(t):
        u = t / dur
        return 0.03 + 0.14 * max(0.0, (u - 0.55) / 0.45)
    mix_noise(x, 1.0, 6000, 1200, env, seed=11)
    for i in range(n):
        x[i] *= math.sin(math.pi * (i / n)) ** 1.2
    return finish(x)

def bark_snd():
    """Dog: two punchy woofs - low pulse burst with a shaped noise edge."""
    out = [0.0] * int(SR * 0.38)
    for at, base in ((0.0, 270.0), (0.15, 230.0)):
        seg = 0.12

        def f0(t, base=base):
            return base * (1 + 0.6 * math.exp(-t * 35))
        x = synth(seg, f0, [(550, 150), (1200, 250), (2600, 350)], tilt=1.25)
        for i in range(len(x)):
            t = i / SR
            x[i] *= math.exp(-t * 26) * (1 - math.exp(-t * 600))
        mix_noise(x, 0.6, 4500, 400,
                  lambda t: math.exp(-t * 30) * (1 - math.exp(-t * 800)), seed=21)
        place(out, x, at)
    return finish(out)

def quack_snd():
    """Duck: two raspy quacks - nasal narrow formant, falling pitch."""
    out = [0.0] * int(SR * 0.35)
    for at in (0.0, 0.13):
        seg = 0.10

        def f0(t):
            return 350 * (1 - 0.40 * (t / seg))
        x = synth(seg, f0, [(950, 130), (2100, 300), (3400, 450)], tilt=1.1)
        for i in range(len(x)):
            t = i / SR
            x[i] *= math.exp(-t * 13) * (1 - math.exp(-t * 500))
        mix_noise(x, 0.15, 6000, 800, lambda t: math.exp(-t * 40), seed=33)
        place(out, x, at)
    return finish(out)

def baa_snd(dur=0.50):
    """Sheep: buzzy bleat with fast, pronounced vibrato."""
    def f0(t):
        u = t / dur
        return 400 * (1 - 0.16 * u) * (1 + 0.09 * math.sin(2 * math.pi * 9 * t))
    x = synth(dur, f0, [(780, 130), (1350, 180), (2600, 260)], tilt=1.4)
    for i in range(len(x)):
        x[i] *= math.sin(math.pi * (i / len(x))) ** 1.1
    mix_noise(x, 0.05, 7000, 500, lambda t: 1.0, seed=44)
    return finish(x)

def moo_snd(dur=0.85):
    """Cow: long low bellow, slow downward slide + gentle roughness."""
    def f0(t):
        u = t / dur
        return 155 * (1 - 0.28 * u) * (1 + 0.02 * math.sin(2 * math.pi * 5 * t))
    x = synth(dur, f0, [(380, 90), (900, 120), (1600, 200)], tilt=1.6, kmax_limit=50)
    for i in range(len(x)):
        t = i / SR
        u = t / dur
        env = min(u / 0.12, 1.0) * (1 - u) ** 0.8
        rough = 1 + 0.15 * math.sin(2 * math.pi * 25 * t)
        x[i] *= env * rough
    mix_noise(x, 0.06, 5000, 300, lambda t: 1.0, seed=55)
    return finish(x)

def oink_snd():
    """Pig: two nasal grunts with a noise attack (snort)."""
    out = [0.0] * int(SR * 0.42)
    for at in (0.0, 0.17):
        seg = 0.12

        def f0(t):
            return 190 * (1 + 0.30 * math.sin(math.pi * (t / seg)))
        x = synth(seg, f0, [(480, 100), (1400, 200), (2700, 350)], tilt=1.45)
        for i in range(len(x)):
            t = i / SR
            x[i] *= math.exp(-t * 17) * (1 - math.exp(-t * 500))
        mix_noise(x, 0.5, 5000, 700,
                  lambda t: math.exp(-t * 55) * (1 - math.exp(-t * 700)), seed=66)
        place(out, x, at)
    return finish(out)

def cluck_snd():
    """Chicken: three quick falling pecks with a noise click attack."""
    out = [0.0] * int(SR * 0.34)
    for at in (0.0, 0.09, 0.18):
        seg = 0.07

        def f0(t):
            return 1000 * (1 - 0.45 * (t / seg))
        x = synth(seg, f0, [(900, 200), (2400, 400), (4000, 600)], tilt=1.0)
        for i in range(len(x)):
            t = i / SR
            x[i] *= math.exp(-t * 32) * (1 - math.exp(-t * 900))
        mix_noise(x, 0.4, 8000, 1500, lambda t: math.exp(-t * 70), seed=77)
        place(out, x, at)
    return finish(out)

def neigh_snd(dur=0.65):
    """Horse: descending whinny with fluttering tremolo + closing snort."""
    def f0(t):
        return 880 * (1 - 0.55 * (t / dur))
    x = synth(dur, f0, [(800, 150), (1600, 250), (2800, 320)], tilt=1.15)
    for i in range(len(x)):
        t = i / SR
        u = t / dur
        trem = 1 + 0.35 * math.sin(2 * math.pi * (13 - 6 * u) * t)
        env = math.sin(math.pi * min(u / 0.9, 1.0)) ** 0.9
        x[i] *= trem * env

    def snort_env(t):
        return max(0.0, (t - 0.50) / 0.15) if t > 0.50 else 0.0
    mix_noise(x, 0.35, 5000, 600, snort_env, seed=88)
    return finish(x)

def chirp_snd():
    """Bird: three rapid upward whistle tweets."""
    out = [0.0] * int(SR * 0.36)
    for at in (0.0, 0.11, 0.22):
        seg = 0.08

        def f0(t):
            u = t / seg
            return (2200 + 1400 * u) * (1 + 0.02 * math.sin(2 * math.pi * 18 * t))
        x = synth(seg, f0, [(3000, 700)], tilt=1.0, kmax_limit=6)
        for i in range(len(x)):
            x[i] *= math.sin(math.pi * (i / len(x))) ** 0.7
        place(out, x, at)
    return finish(out)

def croak_snd():
    """Frog: two guttural croaks - low pulse + heavily gated noise."""
    out = [0.0] * int(SR * 0.48)
    for at in (0.0, 0.20):
        seg = 0.15

        def f0(t):
            return 140 * (1 + 0.15 * math.sin(math.pi * (t / seg)))
        x = synth(seg, f0, [(400, 150), (1100, 300), (2400, 500)], tilt=1.5)
        for i in range(len(x)):
            t = i / SR
            x[i] *= math.exp(-t * 11) * (1 - math.exp(-t * 300))
        mix_noise(x, 0.7, 3500, 250,
                  lambda t: math.exp(-t * 10) * (0.55 + 0.45 * math.sin(2 * math.pi * 30 * t)),
                  seed=99)
        place(out, x, at)
    return finish(out)

# ---------------------------------------------------------------- main

ANIMALS = [
    ("meow", meow_snd), ("bark", bark_snd), ("quack", quack_snd),
    ("baa", baa_snd), ("moo", moo_snd), ("oink", oink_snd),
    ("cluck", cluck_snd), ("neigh", neigh_snd), ("chirp", chirp_snd),
    ("croak", croak_snd),
]

def _report(name):
    with wave.open(os.path.join(OUT, name + ".wav")) as w:
        n = w.getnframes()
        frames = struct.unpack("<%dh" % n, w.readframes(n))
    peak = max(abs(v) for v in frames)
    clipped = sum(1 for v in frames if abs(v) >= 32000)
    hf = sum((frames[i] - frames[i - 1]) ** 2 for i in range(1, n)) / \
        max(1, sum(v * v for v in frames))
    print(f"  {name:6s} peak={peak:5d} clipped={clipped} hf_ratio={hf:.3f}")
    return clipped == 0 and peak <= 28000

os.makedirs(OUT, exist_ok=True)
write_wav("pop.wav", pop())
write_wav("cheer.wav", cheer())
ok = True
for name, fn in ANIMALS:
    write_wav(name + ".wav", fn())
    ok = _report(name) and ok
print("wrote:", sorted(os.listdir(OUT)))
print("validation:", "PASS" if ok else "FAIL")
