"""An original 120 bpm cue. All instruments and effects are synthesized here."""

import wave
import numpy as np


def soundtrack(path):
    rate = 48000
    mix = np.zeros((20 * rate, 2))
    rng = np.random.default_rng(318)
    tau = 2 * np.pi

    def add(start, v, pan=0):
        i = round(rate * start)
        dest = mix[i : i + len(v)]
        dest += v[: len(dest), None] * np.sqrt([1 - pan, 1 + pan])

    def note(start, midi, vol, d=0.3, pan=0, kind="keys"):
        t = np.arange(round(rate * d * 4)) / rate
        phase = tau * 440 * 2 ** ((midi - 69) / 12) * t
        if kind == "bass":
            v = np.sin(phase) + 0.22 * np.sin(2 * phase) + 0.09 * np.sin(3 * phase)
        else:
            v = np.sin(phase + 1.2 * np.exp(-22 * t) * np.sin(phase * 2))
            v += 0.28 * np.sin(phase * 2.005) * np.exp(-5 * t)
            v += 0.16 * np.sin(phase * 0.997)
        v *= (
            vol
            * np.exp(-t / d)
            * np.minimum(1, t * 240)
            * np.minimum(1, (4 * d - t) * 50)
        )
        add(start, v, pan)
        if kind == "keys":
            add(start + 0.1875, v * 0.18, -pan)
            add(start + 0.375, v * 0.09, pan)

    chords = [
        (38, [57, 61, 64, 66]),
        (45, [56, 59, 61, 64]),
        (40, [56, 59, 62, 66]),
        (42, [57, 61, 64, 68]),
    ]
    for bar in range(10):
        root, keys = chords[bar % 4 if bar < 8 else 9 - bar]
        base = bar * 2
        for j, k in enumerate(keys):
            note(base + 0.018 * j, k, 0.074, 0.64, (j - 1.5) * 0.38)
        if bar == 9:
            break
        for when, index in [(0, 1), (0.375, 2), (0.75, 3), (1.25, 2), (1.5, 0)]:
            if 4.8 <= base + when < 6 or 14.4 < base + when < 16:
                continue
            note(
                base + when, keys[index] + 12, 0.089, 0.135, 0.4 if index % 2 else -0.4
            )
        for when, octave in [(0, 0), (0.75, 12), (1.25, 0), (1.75, 7)]:
            if bar in (0, 7) and when:
                continue
            note(
                base + when, root + octave, 0.26, 0.19 if when == 0 else 0.10, 0, "bass"
            )
    for b in range(37):
        start = b * 0.5
        if b in (10, 11, 29, 30, 31):
            continue
        t = np.arange(14400) / rate
        if b % 2 == 0 or b in (5, 15, 21, 25, 33):
            add(
                start,
                0.52
                * np.sin(tau * (49 * t + 2.4 * (1 - np.exp(-43 * t))))
                * np.exp(-17 * t),
            )
        elif b > 3:
            clap = rng.normal(size=len(t))
            add(
                start,
                0.10
                * (clap + np.roll(clap, 2))
                * np.exp(-31 * t)
                * np.minimum(1, t * 500),
            )
        if 3 < b < 35:
            noise = np.diff(rng.normal(size=len(t) + 1))
            add(start + 0.25, 0.048 * noise * np.exp(-65 * t), 0.34)
            if b % 4 == 3:
                add(start + 0.385, 0.022 * noise * np.exp(-76 * t), -0.34)
    for start in (2.5, 5, 7.5, 10.5, 12.5, 14.5, 17):
        t = np.arange(24000) / rate
        air = np.convolve(rng.normal(size=len(t)), np.ones(14) / 14, "same")
        add(start - 0.24, air * 0.25 * np.exp(-(((t - 0.256) / 0.105) ** 2)), -0.22)
    for start in (0.38, 1.08, 1.78, 8.03, 11.03, 13.03, 14.93):
        t = np.arange(4800) / rate
        add(
            start,
            0.21
            * np.sin(tau * (390 * t + 4 * (1 - np.exp(-230 * t))))
            * np.exp(-58 * t),
        )
    for start, key in [
        (5.07, 83),
        (5.24, 88),
        (17.1, 76),
        (17.35, 81),
        (17.6, 85),
        (18, 90),
    ]:
        note(start, key, 0.155, 0.31)
    mix = np.tanh(mix * 1.45)
    mix[-24000:] *= np.linspace(1, 0, 24000)[:, None]
    with wave.open(str(path), "wb") as f:
        f.setparams((2, 2, rate, 0, "NONE", "NONE"))
        f.writeframes((mix * 30000).astype("<i2").tobytes())
