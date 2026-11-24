#!/usr/bin/env python3
"""Fetch real animal recordings and normalize them into res/raw.

The ten animal sounds are real recordings (see the SOURCES table for
exact origin and license); pop/cheer stay synthesized by gen_sounds.py.
Re-runnable: downloads are cached in .sound_cache/, output overwrites
app/src/main/res/raw/<name>.wav.

Requires: python3 stdlib + ffmpeg/ffprobe on PATH.
"""
import os, re, subprocess, sys, urllib.request

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
RAW = os.path.join(ROOT, "app", "src", "main", "res", "raw")
CACHE = os.path.join(ROOT, ".sound_cache")
UA = {"User-Agent": "Mozilla/5.0 (X11; Linux x86_64) PopBubbles-build/1.0"}

MIXKIT = "https://assets.mixkit.co/active_storage/sfx/{id}/{id}-preview.mp3"

# name -> (url, credit line, license)
SOURCES = {
    "meow":  (MIXKIT.format(id=93),   "Mixkit #93 Sweet kitty meow", "Mixkit License"),
    "bark":  (MIXKIT.format(id=1),    "Mixkit #1 Dog barking twice", "Mixkit License"),
    "quack": ("https://raw.githubusercontent.com/TomSadeh/puki/main/app/src/main/res/raw/voice_sound_duck_en.ogg",
              "Puki voice_sound_duck (origin: freesound 418509 single quack)", "CC0"),
    "baa":   (MIXKIT.format(id=1741), "Mixkit #1741 Sheep sounds", "Mixkit License"),
    "moo":   (MIXKIT.format(id=1747), "Mixkit #1747 Cow single moo", "Mixkit License"),
    "oink":  (MIXKIT.format(id=3),    "Mixkit #3 Pig grunting", "Mixkit License"),
    "cluck": (MIXKIT.format(id=1772), "Mixkit #1772 Chickens clucking short", "Mixkit License"),
    "neigh": (MIXKIT.format(id=1762), "Mixkit #1762 Stallion horse neigh", "Mixkit License"),
    "chirp": (MIXKIT.format(id=23),   "Mixkit #23 Little bird calling chirp", "Mixkit License"),
    "croak": ("https://freesound.org/data/previews/354/354132_5462031-hq.mp3",
              "freesound #354132 Frog croaking sound effect", "CC0"),
}

MAX_DUR = 3.0
MIN_DUR = 0.2
TARGET_PEAK_DB = -1.5   # match the synthesized pop/cheer level
SILENCE_DB = "-45dB"


def run(cmd):
    p = subprocess.run(cmd, capture_output=True, text=True)
    if p.returncode != 0:
        sys.exit(f"FAILED: {' '.join(cmd)}\n{p.stderr[-2000:]}")
    return p


def download(name, url):
    os.makedirs(CACHE, exist_ok=True)
    ext = os.path.splitext(url.split("?")[0])[1] or ".mp3"
    path = os.path.join(CACHE, name + ext)
    if os.path.exists(path) and os.path.getsize(path) > 1000:
        return path
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=60) as r:
        data = r.read()
    with open(path, "wb") as f:
        f.write(data)
    print(f"  downloaded {name}: {len(data)} bytes")
    return path


def probe(cmd_args):
    """Return (duration, max_volume_db) for a render pass."""
    p = subprocess.run(cmd_args + ["-f", "null", "-"], capture_output=True, text=True)
    out = p.stderr
    if p.returncode != 0:
        sys.exit(f"FAILED: {' '.join(cmd_args)}\n{out[-2000:]}")
    m = re.search(r"Duration: (\d+):(\d+):(\d+\.\d+)", out)
    dur = int(m.group(1)) * 3600 + int(m.group(2)) * 60 + float(m.group(3))
    mv = re.search(r"max_volume: (-?\d+\.\d+) dB", out)
    peak = float(mv.group(1)) if mv else 0.0
    return dur, peak


def process(name, src_path, credit, license_):
    mono = os.path.join(CACHE, name + "_mono.wav")
    trim = os.path.join(CACHE, name + "_trim.wav")
    out = os.path.join(RAW, name + ".wav")

    # 1) downmix + sample rate
    run(["ffmpeg", "-y", "-i", src_path, "-ar", "44100", "-ac", "1", mono])

    # 2) trim leading/trailing silence (both ends), both channels already mono
    trim_af = (
        f"silenceremove=start_periods=1:start_duration=0:start_threshold={SILENCE_DB},"
        "areverse,"
        f"silenceremove=start_periods=1:start_duration=0:start_threshold={SILENCE_DB},"
        "areverse"
    )
    run(["ffmpeg", "-y", "-i", mono, "-af", trim_af, trim])

    dur, peak = probe(["ffmpeg", "-y", "-i", trim])
    if dur < MIN_DUR:  # trim went wrong: keep the untrimmed signal
        trim = mono
        dur, peak = probe(["ffmpeg", "-y", "-i", trim])
    src_for_fade = trim
    if dur > MAX_DUR:  # hard-cap long clips at the first MAX_DUR seconds
        capped = os.path.join(CACHE, name + "_cap.wav")
        run(["ffmpeg", "-y", "-i", trim, "-t", str(MAX_DUR), capped])
        src_for_fade = capped
        dur, peak = probe(["ffmpeg", "-y", "-i", capped])

    # 3) gain to target peak, tiny fades to avoid clicks
    gain = TARGET_PEAK_DB - peak
    fade_out_st = max(0.0, dur - 0.015)
    af = f"volume={gain:.2f}dB,afade=t=in:d=0.015,afade=t=out:st={fade_out_st:.3f}:d=0.015"
    run(["ffmpeg", "-y", "-i", src_for_fade, "-af", af, "-ar", "44100", "-ac", "1", out])

    # 4) validate the final file
    with __import__("wave").open(out) as w:
        n, sr = w.getnframes(), w.getframerate()
    final_dur = n / sr
    ok = MIN_DUR <= final_dur <= MAX_DUR + 0.05
    print(f"  {name:6s} dur={final_dur:.2f}s gain={gain:+.1f}dB -> {out} {'OK' if ok else 'FAIL'}")
    return ok


def main():
    os.makedirs(RAW, exist_ok=True)
    ok = True
    credits = []
    for name, (url, credit, lic) in SOURCES.items():
        print(f"[{name}] {credit} ({lic})")
        try:
            path = download(name, url)
            ok = process(name, path, credit, lic) and ok
        except Exception as e:
            ok = False
            print(f"  ERROR: {e}")
    print("\ncredits:")
    for name, (url, credit, lic) in SOURCES.items():
        print(f"  {name:6s} | {credit} | {lic} | {url}")
    print("validation:", "PASS" if ok else "FAIL")
    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()
