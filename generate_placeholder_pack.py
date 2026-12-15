#!/usr/bin/env python3
"""
Blacklight: Ascension — Original Dark-Industrial Prototype-Inspired Placeholder BGM Pack Generator.

Generates 8 musically composed, stereo, bar-aligned seamless-looping dark industrial /
cinematic orchestral-synth tracks using NumPy + FFmpeg (CC0 / original procedural score),
packaged as a ready-to-drop-in Minecraft 1.21.1 Resource Pack so every dynamic mood slot
in BlacklightMusicDirector can be auditioned in-game immediately.
"""

from __future__ import annotations

import json
import math
import shutil
import subprocess
import sys
import tempfile
import wave
import zipfile
from pathlib import Path
import numpy as np

SR = 44100


def midi_to_hz(note: float) -> float:
    return 440.0 * (2.0 ** ((note - 69.0) / 12.0))


def one_pole_lowpass(x: np.ndarray, cutoff_hz: float) -> np.ndarray:
    """Fast vectorized FFT-domain smooth low-pass filter (zero-phase, clean rolloff)."""
    n = len(x)
    freqs = np.fft.rfftfreq(n, 1.0 / SR)
    # 2nd-order smooth Butterworth-like magnitude response
    ratio = freqs / max(20.0, cutoff_hz)
    resp = 1.0 / np.sqrt(1.0 + ratio ** 4)
    return np.fft.irfft(np.fft.rfft(x) * resp, n=n)


def bandpass(x: np.ndarray, lo_hz: float, hi_hz: float) -> np.ndarray:
    n = len(x)
    freqs = np.fft.rfftfreq(n, 1.0 / SR)
    lo = 1.0 / np.sqrt(1.0 + (max(10.0, lo_hz) / np.maximum(freqs, 1.0)) ** 4)
    hi = 1.0 / np.sqrt(1.0 + (freqs / max(40.0, hi_hz)) ** 4)
    return np.fft.irfft(np.fft.rfft(x) * lo * hi, n=n)


def add_stereo_reverb(left: np.ndarray, right: np.ndarray, wet: float = 0.28, decay: float = 0.48) -> tuple[np.ndarray, np.ndarray]:
    """Circular multi-tap stereo reverb so loop wrap-around stays 100% seamless."""
    taps_l = [0.043, 0.071, 0.113, 0.173, 0.251, 0.347]
    taps_r = [0.053, 0.083, 0.131, 0.197, 0.277, 0.379]
    out_l = left.copy()
    out_r = right.copy()
    for i, (dl, dr) in enumerate(zip(taps_l, taps_r)):
        g = wet * (decay ** i)
        sh_l = int(dl * SR) % len(left)
        sh_r = int(dr * SR) % len(right)
        out_l += g * np.roll(right if i % 2 else left, sh_l)
        out_r += g * np.roll(left if i % 2 else right, sh_r)
    return out_l, out_r


def saw_pad(t: np.ndarray, freq: float, detune_cents: float = 9.0, harmonics: int = 8) -> tuple[np.ndarray, np.ndarray]:
    """Lush detuned stereo cinematic dark string/synth pad (band-limited additive saw)."""
    ratio = 2.0 ** (detune_cents / 1200.0)
    f_l = freq * ratio
    f_r = freq / ratio
    sig_l = np.zeros_like(t)
    sig_r = np.zeros_like(t)
    for k in range(1, harmonics + 1):
        if f_l * k >= SR * 0.45:
            break
        amp = 1.0 / (k ** 1.15)
        phase_off = (k * 1.618) % (2.0 * math.pi)
        sig_l += amp * np.sin(2.0 * math.pi * f_l * k * t + phase_off)
        sig_r += amp * np.sin(2.0 * math.pi * f_r * k * t - phase_off)
    norm = 0.35
    return sig_l * norm, sig_r * norm


def render_chord_progression(
    total_samples: int,
    bar_samples: int,
    chords: list[list[int]],
    bars_per_chord: int,
    cutoff_hz: float,
    lfo_hz: float,
    detune: float = 10.0,
    harmonics: int = 9,
) -> tuple[np.ndarray, np.ndarray]:
    t = np.arange(total_samples, dtype=np.float64) / SR
    l = np.zeros(total_samples, dtype=np.float64)
    r = np.zeros(total_samples, dtype=np.float64)
    seg_len = bar_samples * bars_per_chord
    fade = min(int(0.35 * SR), seg_len // 4)

    for idx, chord in enumerate(chords):
        start = idx * seg_len
        end = min(total_samples, start + seg_len)
        if start >= total_samples:
            break
        ts = t[start:end]
        env = np.ones(end - start, dtype=np.float64)
        if fade > 0 and len(env) > 2 * fade:
            ramp = 0.5 - 0.5 * np.cos(np.linspace(0.0, math.pi, fade))
            env[:fade] *= ramp
            env[-fade:] *= ramp[::-1]
        for note in chord:
            pl, pr = saw_pad(ts, midi_to_hz(note), detune_cents=detune, harmonics=harmonics)
            l[start:end] += pl * env / len(chord)
            r[start:end] += pr * env / len(chord)

    swell = 0.72 + 0.28 * np.sin(2.0 * math.pi * lfo_hz * t)
    l = one_pole_lowpass(l, cutoff_hz) * swell
    r = one_pole_lowpass(r, cutoff_hz) * swell
    return l, r


def add_percussion_hit(buf_l: np.ndarray, buf_r: np.ndarray, start: int, kind: str, gain: float, pan: float = 0.0) -> None:
    rng = np.random.default_rng(start * 131 + len(kind) * 17)
    if kind == "kick":
        n = int(0.34 * SR)
        t = np.arange(n) / SR
        freq = 44.0 + 110.0 * np.exp(-t * 28.0)
        phase = 2.0 * math.pi * np.cumsum(freq) / SR
        sig = np.tanh(1.8 * np.sin(phase)) * np.exp(-t * 9.5)
    elif kind == "taiko":
        n = int(0.55 * SR)
        t = np.arange(n) / SR
        freq = 38.0 + 68.0 * np.exp(-t * 16.0)
        phase = 2.0 * math.pi * np.cumsum(freq) / SR
        noise = one_pole_lowpass(rng.standard_normal(n), 900.0) * np.exp(-t * 18.0) * 0.35
        sig = np.tanh(1.6 * (np.sin(phase) + noise)) * np.exp(-t * 5.2)
    elif kind == "snare":
        n = int(0.24 * SR)
        t = np.arange(n) / SR
        body = np.sin(2.0 * math.pi * (185.0 - 45.0 * t) * t) * np.exp(-t * 18.0)
        clang = np.sin(2.0 * math.pi * 620.0 * t) * 0.25 * np.exp(-t * 22.0)
        noise = bandpass(rng.standard_normal(n), 900.0, 6800.0) * np.exp(-t * 14.0)
        sig = np.tanh(1.7 * (body * 0.55 + clang + noise * 0.85))
    elif kind == "hat":
        n = int(0.085 * SR)
        t = np.arange(n) / SR
        sig = bandpass(rng.standard_normal(n), 5500.0, 13000.0) * np.exp(-t * 48.0) * 0.45
    elif kind == "heartbeat":
        n = int(0.28 * SR)
        t = np.arange(n) / SR
        freq = 36.0 + 30.0 * np.exp(-t * 20.0)
        phase = 2.0 * math.pi * np.cumsum(freq) / SR
        sig = np.sin(phase) * np.exp(-t * 12.0)
    elif kind == "anvil":
        n = int(0.45 * SR)
        t = np.arange(n) / SR
        ratios = [1.0, 1.47, 2.09, 2.86, 3.91]
        sig = sum(np.sin(2.0 * math.pi * 340.0 * r * t) / (i + 1) for i, r in enumerate(ratios))
        sig = np.tanh(sig * 0.6) * np.exp(-t * 8.5)
    else:
        return

    g_l = gain * math.sqrt(max(0.0, 0.5 * (1.0 - pan)))
    g_r = gain * math.sqrt(max(0.0, 0.5 * (1.0 + pan)))
    n_total = len(buf_l)
    idx = (start + np.arange(len(sig))) % n_total
    buf_l[idx] += sig * g_l
    buf_r[idx] += sig * g_r


def add_pluck_note(buf_l: np.ndarray, buf_r: np.ndarray, start: int, midi_note: int, dur_sec: float, gain: float,
                   bright: float = 2200.0, pan: float = 0.0, dist: float = 1.0) -> None:
    n = int(dur_sec * SR)
    t = np.arange(n) / SR
    f = midi_to_hz(midi_note)
    sig = (
        0.55 * np.sin(2.0 * math.pi * f * t)
        + 0.28 * np.sin(2.0 * math.pi * f * 2.0 * t + 0.4) * np.exp(-t * 3.0)
        + 0.16 * np.sin(2.0 * math.pi * f * 3.0 * t + 1.1) * np.exp(-t * 5.0)
        + 0.10 * np.sin(2.0 * math.pi * f * 4.0 * t) * np.exp(-t * 7.5)
    )
    attack = np.minimum(1.0, t / 0.012)
    decay = np.exp(-t * (2.6 / max(0.25, dur_sec)))
    sig = one_pole_lowpass(np.tanh(sig * dist) * attack * decay, bright)
    g_l = gain * math.sqrt(max(0.0, 0.5 * (1.0 - pan)))
    g_r = gain * math.sqrt(max(0.0, 0.5 * (1.0 + pan)))
    idx = (start + np.arange(n)) % len(buf_l)
    buf_l[idx] += sig * g_l
    buf_r[idx] += sig * g_r


def add_ostinato_bass(buf_l: np.ndarray, buf_r: np.ndarray, step_samples: int, pattern: list[int | None],
                      gain: float, bright: float = 780.0, drive: float = 2.2) -> None:
    n_total = len(buf_l)
    steps = n_total // step_samples
    dur_sec = (step_samples / SR) * 0.92
    for s in range(steps):
        note = pattern[s % len(pattern)]
        if note is None:
            continue
        add_pluck_note(buf_l, buf_r, s * step_samples, note, dur_sec, gain, bright=bright, pan=0.0, dist=drive)


def finalize_track(l: np.ndarray, r: np.ndarray) -> np.ndarray:
    # Subtle soft-clip mastering + peak guard (-1.2 dBFS)
    l = np.tanh(l * 0.92)
    r = np.tanh(r * 0.92)
    peak = max(float(np.max(np.abs(l))), float(np.max(np.abs(r))), 1e-6)
    scale = 0.88 / peak
    stereo = np.stack([l * scale, r * scale], axis=1)
    return np.clip(stereo * 32767.0, -32767, 32767).astype(np.int16)


def compose_city() -> np.ndarray:
    """76 BPM D minor — brooding Manhattan/Futian rooftop glide ambience."""
    bpm = 76.0
    beat = int(SR * 60.0 / bpm)
    bar = beat * 4
    total = bar * 16  # ~50.5s exact seamless loop
    chords = [
        [38, 50, 57, 62, 65],  # Dm
        [34, 46, 53, 57, 62],  # Bbmaj7
        [36, 48, 55, 60, 64],  # C
        [33, 45, 52, 57, 61],  # A7/sus tension
    ]
    l, r = render_chord_progression(total, bar, chords, 4, cutoff_hz=1100.0, lfo_hz=bpm / 60.0 / 8.0, detune=11.0, harmonics=8)

    # Sparse rain-washed glass motif (inspired by brooding dark urban melancholy)
    motif = [74, None, 72, None, 69, None, 65, 67, 69, None, 64, None, 62, None, None, None]
    half_beat = beat // 2
    for bar_i in range(16):
        if bar_i % 2 == 0:
            for step_i, note in enumerate(motif):
                if note is not None:
                    pos = bar_i * bar + step_i * half_beat
                    add_pluck_note(l, r, pos, note, 1.35, 0.22, bright=2400.0, pan=0.35 if step_i % 2 else -0.35, dist=1.0)
        # Subtle distant sub-pulse on beat 1
        add_percussion_hit(l, r, bar_i * bar, "heartbeat", 0.30, 0.0)
    l, r = add_stereo_reverb(l, r, wet=0.36, decay=0.55)
    return finalize_track(l, r)


def compose_red_zone() -> np.ndarray:
    """84 BPM C# Phrygian — ominous biohazard red-zone tension."""
    bpm = 84.0
    beat = int(SR * 60.0 / bpm)
    bar = beat * 4
    total = bar * 16  # ~45.7s
    chords = [
        [37, 49, 56, 61],  # C#5/m
        [38, 50, 56, 62],  # D/C# Phrygian clash
        [37, 49, 55, 60],  # eerie diminished shift
        [35, 47, 54, 61],  # B dark
    ]
    l, r = render_chord_progression(total, bar, chords, 4, cutoff_hz=920.0, lfo_hz=bpm / 60.0 / 4.0, detune=16.0, harmonics=10)

    # Slow ominous bass pulse & distant metallic clangs
    pulse = [37, None, 37, 38, None, 37, None, 35]
    add_ostinato_bass(l, r, beat // 2, pulse, gain=0.36, bright=520.0, drive=2.4)
    for b in range(16):
        add_percussion_hit(l, r, b * bar, "taiko", 0.42, 0.0)
        if b % 2 == 1:
            add_percussion_hit(l, r, b * bar + beat * 2, "anvil", 0.22, -0.4 if b % 4 == 1 else 0.4)
    l, r = add_stereo_reverb(l, r, wet=0.38, decay=0.56)
    return finalize_track(l, r)


def compose_stealth() -> np.ndarray:
    """96 BPM E minor — Blackwatch base infiltration heartbeat & surveillance pulse."""
    bpm = 96.0
    beat = int(SR * 60.0 / bpm)
    bar = beat * 4
    total = bar * 16  # 40.0s exact
    chords = [
        [40, 52, 59],
        [40, 52, 58],  # ominous tritone creep
        [36, 48, 55],
        [39, 51, 58],
    ]
    l, r = render_chord_progression(total, bar, chords, 4, cutoff_hz=720.0, lfo_hz=bpm / 60.0 / 2.0, detune=13.0, harmonics=6)

    # Tense cardiac double-thump + clockwork 16th stealth ticks
    sixteenth = beat // 4
    for b in range(16):
        base = b * bar
        add_percussion_hit(l, r, base, "heartbeat", 0.55, 0.0)
        add_percussion_hit(l, r, base + int(beat * 0.45), "heartbeat", 0.36, 0.0)
        add_percussion_hit(l, r, base + beat * 2, "heartbeat", 0.50, 0.0)
        for s in range(16):
            if s % 2 == 0 or s in (7, 15):
                add_percussion_hit(l, r, base + s * sixteenth, "hat", 0.16 if s % 4 == 0 else 0.09, -0.25 if s % 2 else 0.25)
    stealth_arp = [52, None, 55, None, 59, None, 58, None, 52, None, 54, None, 55, None, 51, None]
    for b in range(16):
        for s, note in enumerate(stealth_arp):
            if note is not None:
                add_pluck_note(l, r, b * bar + s * (beat // 4), note + (12 if b >= 8 else 0), 0.32, 0.15, bright=1400.0, pan=0.3 if s % 2 else -0.3, dist=1.3)
    l, r = add_stereo_reverb(l, r, wet=0.26, decay=0.45)
    return finalize_track(l, r)


def compose_hive() -> np.ndarray:
    """70 BPM F# minor/Locrian — organic throbbing biomass hive cavern."""
    bpm = 70.0
    beat = int(SR * 60.0 / bpm)
    bar = beat * 4
    total = bar * 12  # ~41.1s
    chords = [
        [30, 42, 48, 54, 57],  # F# dim/minor dark cluster
        [31, 43, 49, 55, 58],  # G chromatic tension
        [30, 42, 49, 54, 57],
    ]
    l, r = render_chord_progression(total, bar, chords, 4, cutoff_hz=680.0, lfo_hz=0.32, detune=22.0, harmonics=10)

    # Organic breathing sub-drone + subterranean wet thuds
    t = np.arange(total, dtype=np.float64) / SR
    drift = np.sin(2.0 * math.pi * 0.18 * t) * 1.2
    sub = np.sin(2.0 * math.pi * np.cumsum(46.25 + drift) / SR) * (0.28 + 0.14 * np.sin(2.0 * math.pi * 0.45 * t))
    l += sub
    r += sub
    for b in range(12):
        add_percussion_hit(l, r, b * bar, "taiko", 0.38, -0.15)
        add_percussion_hit(l, r, b * bar + beat * 2 + beat // 2, "heartbeat", 0.44, 0.15)
        if b % 3 == 2:
            add_pluck_note(l, r, b * bar + beat, 66, 2.2, 0.18, bright=1100.0, pan=0.45, dist=1.6)
            add_pluck_note(l, r, b * bar + beat * 2, 67, 2.0, 0.16, bright=1000.0, pan=-0.45, dist=1.6)
    l, r = add_stereo_reverb(l, r, wet=0.42, decay=0.58)
    return finalize_track(l, r)


def compose_alert_chase() -> np.ndarray:
    """132 BPM D minor — urgent Blackwatch pursuit & helicopter chase."""
    bpm = 132.0
    beat = int(SR * 60.0 / bpm)
    bar = beat * 4
    total = bar * 16  # ~29.1s tight high-energy seamless loop
    chords = [
        [38, 50, 57, 62],  # Dm
        [34, 46, 53, 58],  # Bb
        [36, 48, 55, 60],  # C
        [33, 45, 52, 57],  # A
    ]
    l, r = render_chord_progression(total, bar, chords, 4, cutoff_hz=1750.0, lfo_hz=bpm / 60.0, detune=12.0, harmonics=10)

    # Driving 16th-note industrial chase bassline
    bass_pat = [38, 38, 50, 38, 41, 38, 45, 41, 38, 38, 50, 38, 43, 41, 40, 38]
    add_ostinato_bass(l, r, beat // 4, bass_pat, gain=0.42, bright=1250.0, drive=2.8)

    # Punchy chase drum kit + slicing dark strings
    sixteenth = beat // 4
    for b in range(16):
        base = b * bar
        for k_pos in (0, 3, 6, 8, 11, 14):
            add_percussion_hit(l, r, base + k_pos * sixteenth, "kick", 0.56 if k_pos in (0, 8) else 0.36, 0.0)
        add_percussion_hit(l, r, base + 4 * sixteenth, "snare", 0.52, -0.08)
        add_percussion_hit(l, r, base + 12 * sixteenth, "snare", 0.56, 0.08)
        for s in range(16):
            add_percussion_hit(l, r, base + s * sixteenth, "hat", 0.22 if s % 2 == 0 else 0.12, 0.2 if s % 2 else -0.2)
        # Urgent upper string stabs on bars 8..15
        if b >= 8:
            stab_notes = [62, 65, 69, 65, 64, 67, 70, 69]
            for j, note in enumerate(stab_notes):
                add_pluck_note(l, r, base + j * (beat // 2), note, 0.24, 0.22, bright=2800.0, pan=0.35 if j % 2 else -0.35, dist=1.8)

    l, r = add_stereo_reverb(l, r, wet=0.20, decay=0.40)
    return finalize_track(l, r)


def compose_horde_war() -> np.ndarray:
    """122 BPM C minor — massive total outbreak war & RTS siege."""
    bpm = 122.0
    beat = int(SR * 60.0 / bpm)
    bar = beat * 4
    total = bar * 16  # ~31.5s
    chords = [
        [36, 48, 55, 60, 63],  # Cm
        [32, 44, 51, 56, 60],  # Ab
        [34, 46, 53, 58, 62],  # Bb
        [31, 43, 50, 55, 59],  # G power
    ]
    l, r = render_chord_progression(total, bar, chords, 4, cutoff_hz=2100.0, lfo_hz=bpm / 60.0 / 2.0, detune=14.0, harmonics=12)

    # Marching war ostinato + massive taiko & anvil battery
    eighth = beat // 2
    war_bass = [36, 36, 36, 43, 36, 36, 44, 43]
    add_ostinato_bass(l, r, eighth, war_bass, gain=0.45, bright=1100.0, drive=3.0)

    for b in range(16):
        base = b * bar
        add_percussion_hit(l, r, base, "taiko", 0.68, 0.0)
        add_percussion_hit(l, r, base + beat, "kick", 0.45, -0.1)
        add_percussion_hit(l, r, base + beat * 2, "taiko", 0.62, 0.0)
        add_percussion_hit(l, r, base + beat * 2, "anvil", 0.34, 0.35 if b % 2 == 0 else -0.35)
        add_percussion_hit(l, r, base + beat * 3, "snare", 0.54, 0.0)
        add_percussion_hit(l, r, base + beat * 3 + eighth, "snare", 0.38, 0.15)
        # War horn fifths on downbeats
        if b % 2 == 0:
            root = chords[(b // 4) % len(chords)][1]
            add_pluck_note(l, r, base, root + 12, 1.4, 0.30, bright=1800.0, pan=-0.25, dist=2.2)
            add_pluck_note(l, r, base, root + 19, 1.4, 0.26, bright=1800.0, pan=0.25, dist=2.2)

    l, r = add_stereo_reverb(l, r, wet=0.26, decay=0.46)
    return finalize_track(l, r)


def compose_boss() -> np.ndarray:
    """148 BPM C# Phrygian Dominant — ferocious Elizabeth Greene / Supreme Hunter boss theme."""
    bpm = 148.0
    beat = int(SR * 60.0 / bpm)
    bar = beat * 4
    total = bar * 20  # ~32.4s relentless apex battle loop
    chords = [
        [37, 49, 56, 61, 65],  # C# Phrygian Dom
        [38, 50, 57, 62, 65],  # D
        [35, 47, 54, 59, 62],  # B
        [37, 49, 55, 61, 64],  # C# tritone crunch
        [32, 44, 51, 56, 61],  # G# climax
    ]
    l, r = render_chord_progression(total, bar, chords, 4, cutoff_hz=2600.0, lfo_hz=bpm / 60.0, detune=15.0, harmonics=13)

    # Relentless shredded bass ostinato
    sixteenth = beat // 4
    boss_bass = [37, 37, 38, 37, 44, 37, 43, 38, 37, 37, 49, 37, 44, 43, 41, 38]
    add_ostinato_bass(l, r, sixteenth, boss_bass, gain=0.44, bright=1550.0, drive=3.4)

    # Double-kick industrial metal/orchestral drums + chaotic lead stabs
    lead_phrase = [61, 62, 65, 68, 67, 65, 62, 61, 73, 72, 68, 65, 67, 65, 62, 61]
    for b in range(20):
        base = b * bar
        for k_pos in (0, 2, 4, 6, 8, 10, 12, 14):
            add_percussion_hit(l, r, base + k_pos * sixteenth, "kick", 0.56 if k_pos % 4 == 0 else 0.34, 0.0)
        add_percussion_hit(l, r, base + 4 * sixteenth, "snare", 0.58, -0.1)
        add_percussion_hit(l, r, base + 12 * sixteenth, "snare", 0.62, 0.1)
        if b % 2 == 0:
            add_percussion_hit(l, r, base, "taiko", 0.55, 0.0)
            add_percussion_hit(l, r, base + 8 * sixteenth, "anvil", 0.36, 0.35 if b % 4 == 0 else -0.35)
        for s in range(16):
            add_percussion_hit(l, r, base + s * sixteenth, "hat", 0.20, 0.25 if s % 2 else -0.25)
        if b >= 4:
            for idx_n in range(8):
                note = lead_phrase[(b * 4 + idx_n) % len(lead_phrase)]
                add_pluck_note(l, r, base + idx_n * (beat // 2), note, 0.26, 0.24, bright=3200.0,
                               pan=0.4 if idx_n % 2 else -0.4, dist=2.6)

    l, r = add_stereo_reverb(l, r, wet=0.22, decay=0.42)
    return finalize_track(l, r)


def compose_menu() -> np.ndarray:
    """68 BPM D minor — iconic cold brooding Main Menu cello drone and distant synth pulse."""
    bpm = 68.0
    beat = int(SR * 60.0 / bpm)
    bar = beat * 4
    total = bar * 12  # ~42.3s seamless loop
    chords = [
        [38, 50, 57, 65],  # Dm
        [38, 50, 56, 64],  # Dm/G# moody tension
        [34, 46, 53, 62],  # Bbmaj7
        [33, 45, 52, 61],  # A7 unresolved
    ]
    l, r = render_chord_progression(total, bar, chords, 3, cutoff_hz=960.0, lfo_hz=bpm / 60.0 / 6.0, detune=14.0, harmonics=9)
    motif = [62, None, 65, None, 69, None, 68, None, 69, None, 65, None, 64, None, 62, None]
    for b in range(12):
        add_percussion_hit(l, r, b * bar, "taiko", 0.34, 0.0)
        if b % 2 == 0:
            for i, note in enumerate(motif):
                if note is not None:
                    add_pluck_note(l, r, b * bar + i * (beat // 2), note, 1.5, 0.20, bright=1900.0, pan=-0.3 if i % 2 else 0.3, dist=1.1)
    l, r = add_stereo_reverb(l, r, wet=0.40, decay=0.58)
    return finalize_track(l, r)


TRACKS = [
    ("menu", "music.menu", "menu_01", compose_menu),
    ("city", "music.explore.city", "city_01", compose_city),
    ("red_zone", "music.explore.red_zone", "red_zone_01", compose_red_zone),
    ("stealth", "music.stealth", "stealth_01", compose_stealth),
    ("hive", "music.hive", "hive_01", compose_hive),
    ("alert_chase", "music.alert_chase", "alert_chase_01", compose_alert_chase),
    ("horde_war", "music.horde_war", "horde_war_01", compose_horde_war),
    ("boss", "music.boss.greene", "boss_greene_01", compose_boss),
]


def write_wav_and_encode_ogg(samples_i16: np.ndarray, wav_path: Path, ogg_path: Path) -> None:
    wav_path.parent.mkdir(parents=True, exist_ok=True)
    ogg_path.parent.mkdir(parents=True, exist_ok=True)
    with wave.open(str(wav_path), "wb") as wf:
        wf.setnchannels(2)
        wf.setsampwidth(2)
        wf.setframerate(SR)
        wf.writeframes(samples_i16.tobytes())
    cmd = [
        "ffmpeg", "-y", "-hide_banner", "-loglevel", "error",
        "-i", str(wav_path),
        "-af", "loudnorm=I=-15:TP=-1.5:LRA=11",
        "-ar", "44100",
        "-ac", "2",
        "-c:a", "libvorbis", "-q:a", "5",
        str(ogg_path),
    ]
    res = subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8", errors="replace")
    if res.returncode != 0:
        raise RuntimeError(f"ffmpeg encode failed for {ogg_path.name}: {res.stderr.strip()}")


def main() -> int:
    if shutil.which("ffmpeg") is None:
        print("[ERROR] ffmpeg not found in PATH.", file=sys.stderr)
        return 2

    root = Path(__file__).resolve().parent
    out_zip = root / "output" / "Blacklight-DarkIndustrial-Placeholder-BGM.zip"
    out_zip.parent.mkdir(parents=True, exist_ok=True)

    sounds_json: dict[str, dict] = {}
    with tempfile.TemporaryDirectory(prefix="bl_placeholder_bgm_") as tmp:
        stage = Path(tmp) / "pack"
        wav_dir = Path(tmp) / "wav"
        for slot_id, event_key, stem, composer in TRACKS:
            print(f"[SYNTH] {slot_id:11s} -> {stem}.ogg ...", flush=True)
            pcm = composer()
            rel_sound = f"music/{slot_id}/{stem}"
            ogg_path = stage / "assets" / "blacklight" / "sounds" / "music" / slot_id / f"{stem}.ogg"
            write_wav_and_encode_ogg(pcm, wav_dir / f"{stem}.wav", ogg_path)
            sounds_json[event_key] = {
                "replace": True,
                "sounds": [
                    {
                        "name": f"blacklight:{rel_sound}",
                        "stream": True,
                        "volume": 1.0,
                    }
                ],
            }

        mcmeta = {
            "pack": {
                "pack_format": 34,
                "supported_formats": [15, 48],
                "description": "Blacklight: Ascension — Dark Industrial Placeholder BGM (8-Slot Dynamic Score)",
            }
        }
        (stage / "pack.mcmeta").write_text(json.dumps(mcmeta, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
        sounds_path = stage / "assets" / "blacklight" / "sounds.json"
        sounds_path.parent.mkdir(parents=True, exist_ok=True)
        sounds_path.write_text(json.dumps(sounds_json, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")

        with zipfile.ZipFile(out_zip, "w", compression=zipfile.ZIP_STORED) as zf:
            for item in sorted(stage.rglob("*")):
                if item.is_file():
                    zf.write(item, item.relative_to(stage).as_posix())

    size_mb = out_zip.stat().st_size / (1024 * 1024)
    print(f"[DONE] Built ready-to-play placeholder pack: {out_zip} ({size_mb:.2f} MB, 8/8 slots)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
