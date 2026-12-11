"""Synthesize one earcon per category into assets/tones/<category>.wav.

Each category differs in timbre AND contour so it is recognisable without
listening closely:

    messages  marimba, two notes rising        (someone is talking to you)
    work      woodblock, knock-knock, flat     (mail / work tools)
    ai        glassy FM arpeggio, four up fast (an agent finished)
    money     small high bell, ting-ting flat  (payments, banks)
    travel    vibraphone, three notes falling  (trains, maps, bookings)
    life      one low warm bell                (shopping, health, home, admin)
    fun       two bubbly pitch-sweep pops      (social feeds, games)
    other     one soft kalimba pluck           (everything else)

A tone in local/tones/<category>.wav|.ogg replaces the generated one at build time.

Run: uv run --with numpy python tools/make_tones.py
"""

from __future__ import annotations

import wave
from pathlib import Path

import numpy as np

SR = 48_000
OUT = Path(__file__).resolve().parent.parent / "assets" / "tones"
# Reference: the stock "oi!" tone peaks at -0.5 dBFS with ~-12 LUFS momentary.
TARGET_RMS_DBFS = -15.0
PEAK_CEILING_DBFS = -1.0


def note(name: str) -> float:
    names = {"C": -9, "D": -7, "E": -5, "F": -4, "G": -2, "A": 0, "B": 2}
    semis = names[name[0]] + (1 if "#" in name else 0)
    octave = int(name[-1])
    return 440.0 * 2 ** ((semis + 12 * (octave - 4)) / 12)


def t_axis(dur: float) -> np.ndarray:
    return np.arange(int(dur * SR)) / SR


def attack(t: np.ndarray, ms: float = 3.0) -> np.ndarray:
    return np.clip(t / (ms / 1000), 0, 1)


def partials(f: float, dur: float, spec: list[tuple[float, float, float]]) -> np.ndarray:
    """spec: (frequency ratio, amplitude, decay time constant in s)."""
    t = t_axis(dur)
    y = sum(a * np.exp(-t / tau) * np.sin(2 * np.pi * f * r * t) for r, a, tau in spec)
    return y * attack(t)


def marimba(f: float, dur: float = 0.45) -> np.ndarray:
    return partials(f, dur, [(1, 1.0, 0.16), (3.93, 0.35, 0.035), (9.2, 0.08, 0.012)])


def vibraphone(f: float, dur: float = 0.7) -> np.ndarray:
    t = t_axis(dur)
    y = partials(f, dur, [(1, 1.0, 0.35), (4.0, 0.25, 0.06), (10.0, 0.05, 0.02)])
    return y * (1 + 0.18 * np.sin(2 * np.pi * 5.5 * t))  # motor tremolo


def bell(f: float, dur: float, tau: float) -> np.ndarray:
    return partials(
        f,
        dur,
        [
            (1, 1.0, tau),
            (2.0, 0.5, tau * 0.6),
            (2.76, 0.35, tau * 0.45),
            (5.4, 0.18, tau * 0.25),
            (8.93, 0.08, tau * 0.15),
        ],
    )


def kalimba(f: float, dur: float = 0.6) -> np.ndarray:
    return partials(f, dur, [(1, 1.0, 0.2), (5.95, 0.16, 0.025), (11.4, 0.04, 0.01)])


def woodblock(f: float, dur: float = 0.12) -> np.ndarray:
    t = t_axis(dur)
    rng = np.random.default_rng(7)
    click = rng.standard_normal(t.size) * np.exp(-t / 0.002) * 0.4
    body = np.sin(2 * np.pi * f * t) * np.exp(-t / 0.028) + 0.4 * np.sin(2 * np.pi * f * 2.3 * t) * np.exp(-t / 0.012)
    return (body + click) * attack(t, 0.5)


def fm_glass(f: float, dur: float = 0.5) -> np.ndarray:
    t = t_axis(dur)
    index = 2.2 * np.exp(-t / 0.05)
    y = np.sin(2 * np.pi * f * t + index * np.sin(2 * np.pi * f * 3.5 * t))
    return y * np.exp(-t / 0.14) * attack(t)


def pop(f0: float, f1: float, dur: float = 0.09) -> np.ndarray:
    t = t_axis(dur)
    freq = f0 * (f1 / f0) ** (t / dur)
    phase = 2 * np.pi * np.cumsum(freq) / SR
    env = np.sin(np.pi * np.clip(t / dur, 0, 1)) ** 1.5
    return np.sin(phase) * env


def sequence(events: list[tuple[float, np.ndarray, float]], tail: float = 0.05) -> np.ndarray:
    """events: (start s, signal, gain)."""
    end = max(s + len(x) / SR for s, x, _ in events) + tail
    out = np.zeros(int(end * SR))
    for start, x, gain in events:
        i = int(start * SR)
        out[i : i + len(x)] += gain * x
    return out


def normalize(y: np.ndarray) -> np.ndarray:
    y = y - y.mean()
    active = y[np.abs(y) > 0.05 * np.abs(y).max()]
    rms = np.sqrt(np.mean(active**2))
    y = y * (10 ** (TARGET_RMS_DBFS / 20) / rms)
    peak = np.abs(y).max()
    ceiling = 10 ** (PEAK_CEILING_DBFS / 20)
    if peak > ceiling:
        y = y * (ceiling / peak)
    fade = int(0.01 * SR)
    y[-fade:] *= np.linspace(1, 0, fade)
    return y


def write_wav(path: Path, y: np.ndarray) -> None:
    pcm = (np.clip(y, -1, 1) * 32767).astype("<i2")
    with wave.open(str(path), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(pcm.tobytes())


TONES = {
    "messages": lambda: sequence([(0.0, marimba(note("E6")), 0.9), (0.11, marimba(note("A6")), 1.0)]),
    "work": lambda: sequence([(0.0, woodblock(880), 1.0), (0.14, woodblock(880), 0.85)]),
    "ai": lambda: sequence(
        [(i * 0.06, fm_glass(note(n)), 0.7 + 0.1 * i) for i, n in enumerate(["C6", "E6", "G6", "C7"])]
    ),
    "money": lambda: sequence([(0.0, bell(note("C7"), 0.45, 0.12), 0.8), (0.09, bell(note("C7"), 0.6, 0.18), 1.0)]),
    "travel": lambda: sequence(
        [
            (0.0, vibraphone(note("G5")), 1.0),
            (0.16, vibraphone(note("E5")), 0.95),
            (0.32, vibraphone(note("C5"), 0.8), 0.9),
        ]
    ),
    "life": lambda: sequence([(0.0, bell(note("A4"), 0.95, 0.3), 1.0)]),
    "fun": lambda: sequence([(0.0, pop(450, 1300), 0.9), (0.1, pop(650, 1900), 1.0)]),
    "other": lambda: sequence([(0.0, kalimba(note("A5")), 1.0)]),
}


def main() -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    for name, make in TONES.items():
        y = normalize(make())
        write_wav(OUT / f"{name}.wav", y)
        print(f"{name:9s} {len(y) / SR:.2f}s peak={20 * np.log10(np.abs(y).max()):.1f}dBFS")


if __name__ == "__main__":
    main()
