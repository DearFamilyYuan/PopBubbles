# Pop Bubbles

A gentle bubble-popping toy designed for kids under 5 — nothing can go
wrong, and a built-in 10-minute timer with a friendly voice reminder helps
parents wind down screen time.

Pure Kotlin, custom `View` rendering, zero third-party dependencies, no
network access.

Colorful bubbles drift up the screen. Poke them with a finger to pop them:
every pop gives a juicy "boing", a burst of confetti particles and a little
vibration. There are no bombs, no lives and no game over — random mashing
still feels great.

## Features

- Pure Android framework APIs + Kotlin stdlib — no Jetpack, no libraries
- Custom `View` game loop driven by `Choreographer` (bubbles, pop rings,
  confetti particles, floating numbers)
- Four kinds of bubbles (animals are the star: 55% of all spawns, and the
  first bubble batch always contains one):
  - **normal** — bright soap bubbles, 8-color palette
  - **shadow** — dark and faster, but just as safe to pop
  - **animal** — 10 recognizable cartoon faces (cat, dog, duck, sheep, cow,
    pig, chicken, horse, bird, frog), each with its own fixed body color,
    ears/beak/snout features and a synthesized animal sound when popped
  - **number** — big numerals 1–10; popping one shows the numeral floating
    away and speaks the number aloud from bundled voice clips — resource
    qualifiers pick the language (`res/raw` = English one…ten,
    `res/raw-zh` = 中文 一…十), with no device TTS engine involved; a
    pitched pop is the fallback when a clip is unavailable
- Built for small hands: huge bubbles, popping registers on any tap or drag,
  and the hit box extends well past the visible circle, so mis-pokes still
  pop
- 10-minute sessions: when time is up the game stops on its own and a
  friendly bilingual (en/zh) voice reminder repeats every 10 seconds, so
  kids willingly put the phone down and parents don't have to negotiate
- Sound effects:
  - `pop/cheer.wav` are synthesized by `scripts/gen_sounds.py`
    (pure-Python, stdlib only — regenerate any time)
  - the ten animal sounds are **real recordings**, fetched and normalized
    (mono 44.1 kHz, silence-trimmed, peak −1.5 dBFS, capped at 3 s) by
    `scripts/fetch_animal_sounds.py` — see the SOURCES table there and the
    credits below
  - `num_1…num_10.wav` are spoken-number clips generated with edge-tts
    (child voices `zh-CN-XiaoyiNeural` for `res/raw-zh/`, `en-US-AnaNeural`
    for `res/raw/`) by `scripts/gen_numbers.py` — chosen by the locale
    resource rule instead of the (unreliable) device TTS engine
  - the two short `timer_notice*.wav` voice prompts were produced with a
    TTS tool
- Immersive fullscreen, portrait-only, survives rotation / dark-mode /
  resize without resetting the game; back key swallowed, no exit button
- minSdk 21 / targetSdk 33

## Building

Open the project in Android Studio (Hedgehog or newer) and run, or build from
the command line with the included Gradle wrapper (JDK 17+):

```bash
./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/PopBubbles-debug.apk
```

No prebuilt APK? Download the signed release from the
[Releases](https://github.com/DearFamilyYuan/PopBubbles/releases) page and
sideload it — no build environment needed.

Install on a device:

```bash
adb install -r app/build/outputs/apk/debug/PopBubbles-debug.apk
```

### Release signing (optional)

Release builds are unsigned unless you provide a keystore. Copy the template
and fill in your own values — both files are git-ignored:

```bash
cp keystore.properties.example keystore.properties
```

```properties
RELEASE_STORE_FILE=keystore/your.keystore
RELEASE_STORE_PASSWORD=...
RELEASE_KEY_ALIAS=...
RELEASE_KEY_PASSWORD=...
```

## Project layout

```
app/src/main/java/com/alair/popbubbles/
  GameView.kt        # game loop, bubble physics, rendering, pop feedback
  MainActivity.kt    # fullscreen host + reminder-notice playback
  SplashActivity.kt  # brief "Created By Alair" splash
app/src/main/res/raw/       # English sound effects + number voices (wav)
app/src/main/res/raw-zh/    # Chinese number voices (wav, zh* locales)
scripts/gen_sounds.py   # regenerates pop/cheer wav files (synth)
scripts/fetch_animal_sounds.py  # downloads + normalizes the 10 animal recordings
scripts/gen_numbers.py  # regenerates the 20 spoken-number clips (edge-tts)
```

## Sound credits

The ten animal sounds are real recordings (all free for commercial use):

| Sound | Recording | Source | License |
|---|---|---|---|
| `meow.wav` | Sweet kitty meow | [Mixkit #93](https://mixkit.co/free-sound-effects/animals/) | Mixkit License |
| `bark.wav` | Dog barking twice | [Mixkit #1](https://mixkit.co/free-sound-effects/animals/) | Mixkit License |
| `quack.wav` | single quack from a duck | [freesound 418509](https://freesound.org/people/Mikes-MultiMedia/sounds/418509/) (via [Puki](https://github.com/TomSadeh/puki)) | CC0 |
| `baa.wav` | Sheep sounds | [Mixkit #1741](https://mixkit.co/free-sound-effects/animals/) | Mixkit License |
| `moo.wav` | Cow single moo | [Mixkit #1747](https://mixkit.co/free-sound-effects/animals/) | Mixkit License |
| `oink.wav` | Pig grunting | [Mixkit #3](https://mixkit.co/free-sound-effects/animals/) | Mixkit License |
| `cluck.wav` | Chickens clucking short | [Mixkit #1772](https://mixkit.co/free-sound-effects/animals/) | Mixkit License |
| `neigh.wav` | Stallion horse neigh | [Mixkit #1762](https://mixkit.co/free-sound-effects/animals/) | Mixkit License |
| `chirp.wav` | Little bird calling chirp | [Mixkit #23](https://mixkit.co/free-sound-effects/animals/) | Mixkit License |
| `croak.wav` | Frog croaking sound effect | [freesound 354132](https://freesound.org/people/betterchinese/sounds/354132/) | CC0 |

`pop.wav`, `cheer.wav`, the `timer_notice*.wav` prompts and the
`num_*.wav` spoken numbers are not covered by this table. They are
script-synthesized or generated with `edge-tts` (Microsoft online voices,
see the scripts in `scripts/` to regenerate) and are included as-is in this
free, non-commercial kids' toy.

## License

[MIT](LICENSE)
