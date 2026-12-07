#!/usr/bin/env python3
"""
Proving Grounds (v0.51.0) Original DSP Sound Synthesizer.
Generates 100% original, zero-copyright, Mono 44100 Hz Ogg Vorbis (.ogg) audio assets:
- 8 distinct firearm firing signatures + suppressed + dry fire + attachment equip/detach + laser toggle
- Dual-track reloads, ADS in/out, fire mode selector, body & headshot hitmarkers
- Tactical UI button click & deny (replacing vanilla MC UI/Noteblock sounds)
- Throwables (pin, throw, frag, molotov, flashbang, smoke)
- Armor battery & EvoShield break / upgrade
- Tactical movement (wall slide, wall jump, dive, ledge climb) & tactical glass shatter
"""

import math
import os
import shutil
import struct
import subprocess
import sys
import tempfile
import wave
from pathlib import Path

# Support optional local scratch pydeps when running from agent environment
_SCRATCH_PYDEPS = Path(
    r"C:\Users\assas\.gemini\antigravity\brain\beee76df-3f18-4b28-b06c-377cd7b188f8\scratch\pydeps"
)
if _SCRATCH_PYDEPS.exists() and str(_SCRATCH_PYDEPS) not in sys.path:
    sys.path.insert(0, str(_SCRATCH_PYDEPS))

import numpy as np

SR = 44100
ROOT = Path(__file__).resolve().parent.parent
SOUNDS_DIR = ROOT / "src" / "main" / "resources" / "assets" / "provinggrounds" / "sounds"
RNG = np.random.default_rng(20261207)


def find_ffmpeg() -> str:
    env_bin = os.environ.get("FFMPEG_BIN")
    if env_bin and Path(env_bin).is_file():
        return env_bin
    which = shutil.which("ffmpeg")
    if which:
        return which
    try:
        import imageio_ffmpeg
        return imageio_ffmpeg.get_ffmpeg_exe()
    except Exception as exc:
        raise RuntimeError("ffmpeg executable not found on PATH or via imageio_ffmpeg") from exc


FFMPEG_EXE = find_ffmpeg()


def butter_biquad(samples: np.ndarray, mode: str, freq: float, q: float = 0.707) -> np.ndarray:
    """Pure numpy/python biquad IIR filter (lowpass / highpass / bandpass) avoiding scipy dependency."""
    w0 = 2.0 * math.pi * max(20.0, min(SR * 0.45, freq)) / SR
    cos_w0 = math.cos(w0)
    sin_w0 = math.sin(w0)
    alpha = sin_w0 / (2.0 * max(0.1, q))
    if mode == "lowpass":
        b0 = (1.0 - cos_w0) * 0.5
        b1 = 1.0 - cos_w0
        b2 = (1.0 - cos_w0) * 0.5
    elif mode == "highpass":
        b0 = (1.0 + cos_w0) * 0.5
        b1 = -(1.0 + cos_w0)
        b2 = (1.0 + cos_w0) * 0.5
    elif mode == "bandpass":
        b0 = alpha
        b1 = 0.0
        b2 = -alpha
    else:
        raise ValueError(mode)
    a0 = 1.0 + alpha
    a1 = -2.0 * cos_w0
    a2 = 1.0 - alpha
    b0 /= a0; b1 /= a0; b2 /= a0; a1 /= a0; a2 /= a0
    out = np.empty_like(samples, dtype=np.float64)
    x1 = x2 = y1 = y2 = 0.0
    for i, x0 in enumerate(samples):
        y0 = b0 * x0 + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        out[i] = y0
        x2, x1 = x1, x0
        y2, y1 = y1, y0
    return out


def fft_bandpass(x: np.ndarray, f_lo: float, f_hi: float) -> np.ndarray:
    """Zero-phase FFT brickwall+cosine-taper bandpass filter (fast for long noise arrays)."""
    n = len(x)
    freqs = np.fft.rfftfreq(n, 1.0 / SR)
    spec = np.fft.rfft(x)
    lo_w = max(10.0, f_lo * 0.25)
    hi_w = max(50.0, f_hi * 0.25)
    mask = np.ones_like(freqs)
    lo_m = (freqs < f_lo) & (freqs >= (f_lo - lo_w))
    mask[freqs < (f_lo - lo_w)] = 0.0
    mask[lo_m] = 0.5 * (1.0 - np.cos(math.pi * (freqs[lo_m] - (f_lo - lo_w)) / lo_w))
    hi_m = (freqs > f_hi) & (freqs <= (f_hi + hi_w))
    mask[freqs > (f_hi + hi_w)] = 0.0
    mask[hi_m] = 0.5 * (1.0 + np.cos(math.pi * (freqs[hi_m] - f_hi) / hi_w))
    return np.fft.irfft(spec * mask, n=n)


def room_tail(x: np.ndarray, decay: float = 0.28, taps: tuple[tuple[int, float], ...] = ((1103, 0.35), (2111, 0.26), (3499, 0.19), (5113, 0.13), (7307, 0.08))) -> np.ndarray:
    """Multi-tap early reflections + Schroeder diffuse tail for outdoor tactical space."""
    extra = int(SR * decay)
    out = np.zeros(len(x) + extra, dtype=np.float64)
    out[: len(x)] += x
    wet = fft_bandpass(x, 180.0, 3200.0)
    for d, g in taps:
        if d < len(out):
            end = min(len(out), d + len(wet))
            out[d:end] += wet[: end - d] * g
    # Smooth fade-out tail
    fade_len = min(int(SR * 0.06), len(out))
    out[-fade_len:] *= np.linspace(1.0, 0.0, fade_len)
    return out


def env_exp(n: int, attack_s: float, decay_s: float) -> np.ndarray:
    t = np.arange(n, dtype=np.float64) / SR
    att = np.minimum(1.0, t / max(1e-4, attack_s))
    return att * np.exp(-t / max(1e-4, decay_s))


def noise(n: int) -> np.ndarray:
    return RNG.standard_normal(n)


def swept_sine(n: int, f_start: float, f_end: float, tau_s: float) -> np.ndarray:
    t = np.arange(n, dtype=np.float64) / SR
    freq_t = f_end + (f_start - f_end) * np.exp(-t / max(1e-4, tau_s))
    phase = 2.0 * math.pi * np.cumsum(freq_t) / SR
    return np.sin(phase)


def place(buf: np.ndarray, offset_s: float, clip: np.ndarray, gain: float = 1.0) -> None:
    idx = int(round(offset_s * SR))
    if idx < 0 or idx >= len(buf):
        return
    end = min(len(buf), idx + len(clip))
    buf[idx:end] += clip[: end - idx] * gain


def master_and_write(rel_path: str, samples: np.ndarray, peak: float = 0.90, drive: float = 1.4) -> None:
    arr = np.asarray(samples, dtype=np.float64)
    arr -= np.mean(arr)
    # Soft analog-style tanh saturation for punch without harsh digital clipping
    if drive > 0:
        arr = np.tanh(arr * drive) / math.tanh(drive)
    mx = float(np.max(np.abs(arr))) if len(arr) else 0.0
    if mx > 1e-8:
        arr = arr * (peak / mx)
    # Short fade-in / fade-out to avoid click boundaries
    fi = min(64, len(arr) // 4)
    fo = min(440, len(arr) // 3)
    if fi > 1:
        arr[:fi] *= np.linspace(0.0, 1.0, fi)
    if fo > 1:
        arr[-fo:] *= np.linspace(1.0, 0.0, fo)

    pcm = np.clip(arr * 32767.0, -32767.0, 32767.0).astype("<i2")
    out_ogg = SOUNDS_DIR / rel_path
    out_ogg.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(suffix=".wav", delete=False) as tf:
        wav_path = tf.name
    try:
        with wave.open(wav_path, "wb") as wf:
            wf.setnchannels(1)
            wf.setsampwidth(2)
            wf.setframerate(SR)
            wf.writeframes(pcm.tobytes())
        cmd = [
            FFMPEG_EXE, "-y", "-hide_banner", "-loglevel", "error",
            "-i", wav_path,
            "-ac", "1", "-ar", str(SR),
            "-c:a", "libvorbis", "-q:a", "5",
            str(out_ogg),
        ]
        subprocess.run(cmd, check=True)
    finally:
        if os.path.exists(wav_path):
            os.remove(wav_path)


def synth_gunshot(
    dur_s: float,
    sub_f0: float,
    sub_f1: float,
    sub_decay: float,
    body_band: tuple[float, float],
    crack_band: tuple[float, float],
    body_decay: float,
    crack_decay: float,
    mech_freq: float = 0.0,
    mech_delay: float = 0.014,
    tail_s: float = 0.25,
    sub_gain: float = 0.9,
    body_gain: float = 0.85,
    crack_gain: float = 0.95,
    post_mech: tuple[float, float, float] | None = None,
) -> np.ndarray:
    n = int(SR * dur_s)
    buf = np.zeros(n, dtype=np.float64)
    # 1. Subsonic chest-punch wave
    sub = swept_sine(n, sub_f0, sub_f1, 0.018) * env_exp(n, 0.0008, sub_decay)
    buf += sub * sub_gain
    # 2. Propellant gas mid-body blast
    body = fft_bandpass(noise(n), body_band[0], body_band[1]) * env_exp(n, 0.0012, body_decay)
    buf += body * body_gain
    # 3. Supersonic ballistic whip / crack
    crack = fft_bandpass(noise(n), crack_band[0], crack_band[1]) * env_exp(n, 0.0004, crack_decay)
    buf += crack * crack_gain
    # 4. Metallic receiver / bolt carrier harmonic ping
    if mech_freq > 0:
        mn = int(SR * 0.09)
        mt = np.arange(mn, dtype=np.float64) / SR
        ping = (np.sin(2.0 * math.pi * mech_freq * mt) * 0.6 + np.sin(2.0 * math.pi * mech_freq * 1.73 * mt) * 0.4)
        ping = (ping + fft_bandpass(noise(mn), 2200, 6500) * 0.35) * np.exp(-mt / 0.018)
        place(buf, mech_delay, ping, 0.32)
    # 5. Optional bolt/pump action cycle after shot (AWM / M870)
    if post_mech is not None:
        delay_s, mf1, mf2 = post_mech
        cn = int(SR * 0.08)
        ct = np.arange(cn, dtype=np.float64) / SR
        c1 = (np.sin(2.0 * math.pi * mf1 * ct) + fft_bandpass(noise(cn), 2600, 7200) * 0.6) * np.exp(-ct / 0.011)
        c2 = (np.sin(2.0 * math.pi * mf2 * ct) + fft_bandpass(noise(cn), 1900, 5800) * 0.6) * np.exp(-ct / 0.014)
        place(buf, delay_s, c1, 0.28)
        place(buf, delay_s + 0.085, c2, 0.34)
    return room_tail(buf, decay=tail_s)


def click_burst(dur_s: float, f1: float, f2: float = 0.0, noise_band=(2400.0, 8200.0), decay_s: float = 0.014) -> np.ndarray:
    n = int(SR * dur_s)
    t = np.arange(n, dtype=np.float64) / SR
    sig = np.sin(2.0 * math.pi * f1 * t) * 0.7
    if f2 > 0:
        sig += np.sin(2.0 * math.pi * f2 * t) * 0.45
    sig += fft_bandpass(noise(n), noise_band[0], noise_band[1]) * 0.55
    return sig * env_exp(n, 0.0005, decay_s)


def generate_all() -> None:
    # 1. Eight individual weapon fire signatures + category fallbacks
    m4a1 = synth_gunshot(0.32, 240, 68, 0.045, (320, 1800), (2200, 7500), 0.055, 0.022, mech_freq=620, tail_s=0.28)
    akm = synth_gunshot(0.36, 210, 54, 0.058, (220, 1250), (1500, 5800), 0.072, 0.028, mech_freq=1140, sub_gain=1.15, tail_s=0.32)
    mp5 = synth_gunshot(0.24, 290, 85, 0.035, (420, 2100), (2400, 7200), 0.040, 0.016, mech_freq=760, tail_s=0.18)
    vector = synth_gunshot(0.19, 340, 96, 0.028, (500, 2600), (2800, 8500), 0.032, 0.013, mech_freq=1420, sub_gain=0.80, tail_s=0.14)
    mk14 = synth_gunshot(0.45, 190, 48, 0.072, (240, 1500), (2600, 8800), 0.085, 0.032, mech_freq=920, crack_gain=1.15, tail_s=0.42)
    awm = synth_gunshot(0.75, 165, 36, 0.120, (140, 1100), (1900, 7800), 0.150, 0.055, mech_freq=540, sub_gain=1.35, tail_s=0.68, post_mech=(0.44, 2150, 1480))
    m870 = synth_gunshot(0.62, 180, 42, 0.095, (160, 1400), (1600, 6800), 0.115, 0.042, mech_freq=480, body_gain=1.15, tail_s=0.45, post_mech=(0.33, 1320, 980))
    glock19 = synth_gunshot(0.24, 310, 88, 0.034, (450, 2300), (2500, 7900), 0.038, 0.016, mech_freq=1680, tail_s=0.19)

    master_and_write("weapon/m4a1_fire.ogg", m4a1, peak=0.92, drive=1.8)
    master_and_write("weapon/akm_fire.ogg", akm, peak=0.94, drive=2.0)
    master_and_write("weapon/mp5_fire.ogg", mp5, peak=0.88, drive=1.6)
    master_and_write("weapon/vector_fire.ogg", vector, peak=0.86, drive=1.5)
    master_and_write("weapon/mk14_fire.ogg", mk14, peak=0.94, drive=1.9)
    master_and_write("weapon/awm_fire.ogg", awm, peak=0.96, drive=2.1)
    master_and_write("weapon/m870_fire.ogg", m870, peak=0.95, drive=2.0)
    master_and_write("weapon/glock19_fire.ogg", glock19, peak=0.89, drive=1.6)

    # Category fallback sounds (keeps backward compatibility)
    master_and_write("weapon/rifle_fire1.ogg", m4a1, peak=0.92, drive=1.8)
    master_and_write("weapon/rifle_fire2.ogg", akm, peak=0.93, drive=1.9)
    master_and_write("weapon/smg_fire1.ogg", mp5, peak=0.88, drive=1.6)
    master_and_write("weapon/smg_fire2.ogg", vector, peak=0.86, drive=1.5)
    master_and_write("weapon/sniper_fire.ogg", awm, peak=0.96, drive=2.1)
    master_and_write("weapon/dmr_fire.ogg", mk14, peak=0.94, drive=1.9)
    master_and_write("weapon/shotgun_fire.ogg", m870, peak=0.95, drive=2.0)
    master_and_write("weapon/pistol_fire.ogg", glock19, peak=0.89, drive=1.6)

    # Suppressed & dry fire
    sup_n = int(SR * 0.22)
    sup = (
        swept_sine(sup_n, 240, 75, 0.015) * env_exp(sup_n, 0.001, 0.024) * 0.65
        + fft_bandpass(noise(sup_n), 900, 4200) * env_exp(sup_n, 0.001, 0.032) * 0.55
    )
    place(sup, 0.006, click_burst(0.05, 1950, 3100, (3200, 7600), 0.009), 0.55)
    master_and_write("weapon/suppressed_fire.ogg", room_tail(sup, 0.14), peak=0.84, drive=1.3)

    dry = np.zeros(int(SR * 0.14), dtype=np.float64)
    place(dry, 0.002, click_burst(0.05, 3200, 4800, (3800, 9000), 0.008), 0.9)
    place(dry, 0.019, click_burst(0.05, 2100, 0, (2500, 6200), 0.010), 0.55)
    master_and_write("weapon/dry_fire.ogg", dry, peak=0.82, drive=1.1)

    # Laser sight micro-switch toggle, fire mode, attach equip/detach
    laser = np.zeros(int(SR * 0.11), dtype=np.float64)
    place(laser, 0.001, click_burst(0.035, 3900, 5600, (4200, 9800), 0.006), 0.95)
    place(laser, 0.034, click_burst(0.035, 2900, 4400, (3200, 8200), 0.007), 0.65)
    master_and_write("weapon/laser_toggle.ogg", laser, peak=0.84, drive=1.1)

    fmode = np.zeros(int(SR * 0.12), dtype=np.float64)
    place(fmode, 0.002, click_burst(0.04, 2400, 3850, (2800, 7500), 0.009), 0.9)
    place(fmode, 0.030, click_burst(0.04, 3400, 5100, (3500, 8400), 0.007), 0.65)
    master_and_write("weapon/fire_mode.ogg", fmode, peak=0.84, drive=1.2)

    eq = np.zeros(int(SR * 0.24), dtype=np.float64)
    place(eq, 0.005, click_burst(0.06, 980, 1780, (1400, 4500), 0.016), 0.7)
    place(eq, 0.075, click_burst(0.07, 2300, 3600, (2800, 7600), 0.012), 0.95)
    master_and_write("weapon/attach_equip.ogg", eq, peak=0.85, drive=1.2)

    dt = np.zeros(int(SR * 0.20), dtype=np.float64)
    place(dt, 0.005, click_burst(0.05, 2700, 4100, (3000, 7800), 0.010), 0.85)
    place(dt, 0.065, click_burst(0.06, 780, 1280, (1000, 3400), 0.016), 0.70)
    master_and_write("weapon/attach_detach.ogg", dt, peak=0.84, drive=1.2)

    # Multi-band metallic mechanical reload & press-check synthesis (Mono 44.1kHz, zero cartoon sweeps)
    def steel_transient(dur: float, modes: list[tuple[float, float, float]], gain: float = 1.0) -> np.ndarray:
        """Short steel-on-steel impulse transient + damped metallic bandpass modes (1..3ms click attack)."""
        n = max(64, int(SR * dur))
        t = np.arange(n, dtype=np.float64) / SR
        out = np.zeros(n, dtype=np.float64)
        # Dry sub-3ms steel striker impact click
        imp_n = min(n, int(SR * 0.0035))
        out[:imp_n] += np.tanh(noise(imp_n) * 2.2) * np.exp(-np.arange(imp_n) / (SR * 0.0009)) * 0.85
        for freq, q_val, amp in modes:
            # Excite metallic bandpass resonance with broadband noise + micro impact
            exc = noise(n) * np.exp(-t / 0.006)
            mode = fft_bandpass(exc, max(80.0, freq * (1.0 - 0.5 / q_val)), min(18000.0, freq * (1.0 + 0.5 / q_val)))
            ring = np.sin(2.0 * math.pi * freq * t) * np.exp(-t / (0.012 + 0.004 * (2000.0 / max(200.0, freq)))) * 0.25
            out += (mode * 3.2 + ring) * amp
        return out * gain

    def slide_friction(dur: float, f_lo: float, f_hi: float, gritty_hz: float = 55.0) -> np.ndarray:
        """Machined steel/polymer guide rail sliding friction noise with surface texture AM."""
        n = max(64, int(SR * dur))
        t = np.arange(n, dtype=np.float64) / SR
        base = fft_bandpass(noise(n), f_lo, f_hi)
        grit = 0.68 + 0.32 * np.sin(2.0 * math.pi * gritty_hz * t)
        env = np.sin(math.pi * (t / max(0.001, dur))) ** 0.7
        return base * grit * env

    # Tactical reload: mag_out catch + slide-out -> tight mag_in insertion + double steel lock clack
    rt = np.zeros(int(SR * 0.64), dtype=np.float64)
    # mag_out (0.015s): sharp polymer/steel catch button + magazine drop rail rub
    place(rt, 0.015, steel_transient(0.055, [(2450, 6.0, 0.7), (4600, 7.0, 0.65), (7800, 5.0, 0.4)], 0.9), 0.90)
    place(rt, 0.045, slide_friction(0.11, 1200, 4100, 65.0), 0.55)
    # mag_in (0.34s): tight grip magwell insertion + double steel mag-catch lockup impulse
    place(rt, 0.320, slide_friction(0.11, 950, 3200, 72.0), 0.62)
    place(rt, 0.415, steel_transient(0.065, [(1850, 5.5, 0.85), (3650, 7.5, 0.75), (6400, 6.0, 0.5)], 1.05), 0.96)
    place(rt, 0.436, steel_transient(0.055, [(2750, 6.5, 0.75), (5100, 8.0, 0.65), (8400, 6.0, 0.45)], 0.95), 0.88)
    master_and_write("weapon/reload_tactical.ogg", room_tail(rt, 0.14), peak=0.89, drive=1.25)

    # Empty reload: mag eject -> firm mag insert lock -> brisk slide release / recoil spring return battery clack
    re = np.zeros(int(SR * 0.86), dtype=np.float64)
    # mag_out
    place(re, 0.015, steel_transient(0.055, [(2550, 6.0, 0.75), (4900, 7.0, 0.65), (8100, 5.5, 0.4)], 0.95), 0.92)
    place(re, 0.038, slide_friction(0.095, 1300, 4500, 78.0), 0.52)
    # mag_in + double lock clack
    place(re, 0.245, slide_friction(0.105, 900, 3400, 68.0), 0.60)
    place(re, 0.335, steel_transient(0.065, [(1780, 5.5, 0.90), (3550, 7.0, 0.75), (6200, 6.0, 0.45)], 1.05), 0.96)
    place(re, 0.354, steel_transient(0.055, [(2820, 7.0, 0.75), (5250, 8.0, 0.65), (8600, 6.0, 0.45)], 0.92), 0.85)
    # slide_release / slide_rack: slide-stop crisp snap + recoil spring rail zip + heavy steel lockup impact
    place(re, 0.545, steel_transient(0.045, [(3400, 6.5, 0.75), (6100, 7.5, 0.65), (9200, 5.5, 0.4)], 0.95), 0.92)
    place(re, 0.565, slide_friction(0.085, 2000, 7400, 95.0), 0.65)
    place(re, 0.635, steel_transient(0.085, [(520, 4.0, 0.95), (1450, 5.5, 0.85), (3100, 7.0, 0.80), (5900, 6.0, 0.55)], 1.15), 1.0)
    master_and_write("weapon/reload_empty.ogg", room_tail(re, 0.16), peak=0.91, drive=1.35)

    # Complete lockup (forced chamber/bolt cycle finish)
    rc = np.zeros(int(SR * 0.24), dtype=np.float64)
    place(rc, 0.006, slide_friction(0.065, 1800, 6800, 88.0), 0.58)
    place(rc, 0.062, steel_transient(0.075, [(580, 4.2, 0.85), (1950, 6.0, 0.82), (4200, 7.2, 0.68), (7400, 5.5, 0.42)], 1.05), 0.95)
    master_and_write("weapon/reload_complete.ogg", room_tail(rc, 0.12), peak=0.88, drive=1.25)

    # Press check (I key): quarter slide pull + recoil spring micro creak -> brief inspect pause -> crisp lockup snap
    pc = np.zeros(int(SR * 0.56), dtype=np.float64)
    place(pc, 0.015, steel_transient(0.045, [(2400, 6.0, 0.55), (5200, 7.5, 0.45)], 0.75), 0.72)
    place(pc, 0.045, slide_friction(0.140, 1900, 6400, 72.0), 0.52)
    place(pc, 0.365, slide_friction(0.055, 2200, 7000, 86.0), 0.48)
    place(pc, 0.415, steel_transient(0.075, [(640, 4.5, 0.80), (2250, 6.5, 0.82), (4700, 7.5, 0.65), (8100, 5.5, 0.4)], 1.0), 0.94)
    master_and_write("weapon/press_check.ogg", room_tail(pc, 0.12), peak=0.87, drive=1.20)

    # ADS & Hitmarkers
    ads_in = fft_bandpass(noise(int(SR * 0.14)), 400, 2200) * env_exp(int(SR * 0.14), 0.008, 0.035) * 0.55
    place(ads_in, 0.02, click_burst(0.04, 2100, 3400, (2500, 6000), 0.008), 0.55)
    master_and_write("weapon/ads_in.ogg", ads_in, peak=0.72, drive=1.1)

    ads_out = fft_bandpass(noise(int(SR * 0.13)), 320, 1800) * env_exp(int(SR * 0.13), 0.006, 0.030) * 0.50
    place(ads_out, 0.01, click_burst(0.035, 1650, 2600, (2000, 5000), 0.007), 0.45)
    master_and_write("weapon/ads_out.ogg", ads_out, peak=0.70, drive=1.1)

    hb = np.zeros(int(SR * 0.11), dtype=np.float64)
    place(hb, 0.001, click_burst(0.05, 1150, 2400, (1600, 5400), 0.012), 0.95)
    master_and_write("weapon/hit_body.ogg", hb, peak=0.86, drive=1.2)

    hh = np.zeros(int(SR * 0.16), dtype=np.float64)
    place(hh, 0.001, click_burst(0.06, 2650, 4450, (3200, 9600), 0.018), 0.98)
    place(hh, 0.022, click_burst(0.07, 3600, 5400, (4200, 10500), 0.022), 0.72)
    master_and_write("weapon/hit_headshot.ogg", hh, peak=0.90, drive=1.3)

    # Metallic brass shell casing clink on impact
    sc = np.zeros(int(SR * 0.14), dtype=np.float64)
    st_t = np.arange(int(SR * 0.08), dtype=np.float64) / SR
    ring1 = (
        np.sin(2 * math.pi * 4320 * st_t) * 0.55
        + np.sin(2 * math.pi * 6480 * st_t) * 0.35
        + np.sin(2 * math.pi * 8910 * st_t) * 0.20
    ) * env_exp(len(st_t), 0.0005, 0.024)
    place(sc, 0.001, ring1, 0.90)
    place(sc, 0.048, ring1 * 0.42, 0.70)
    master_and_write("weapon/shell_clink.ogg", sc, peak=0.76, drive=1.05)

    # 2. Tactical UI Sounds (eliminates UI_BUTTON_CLICK & NOTE_BLOCK_BASS)
    ui_click = np.zeros(int(SR * 0.075), dtype=np.float64)
    place(ui_click, 0.001, click_burst(0.04, 1950, 3450, (2400, 7400), 0.008), 0.9)
    master_and_write("ui/button_click.ogg", ui_click, peak=0.78, drive=1.1)

    ui_deny = np.zeros(int(SR * 0.18), dtype=np.float64)
    t_d = np.arange(int(SR * 0.065), dtype=np.float64) / SR
    p1 = (np.sin(2.0 * math.pi * 175 * t_d) + 0.5 * np.sin(2.0 * math.pi * 350 * t_d)) * env_exp(len(t_d), 0.003, 0.028)
    p2 = (np.sin(2.0 * math.pi * 135 * t_d) + 0.5 * np.sin(2.0 * math.pi * 270 * t_d)) * env_exp(len(t_d), 0.003, 0.032)
    place(ui_deny, 0.002, p1, 0.85)
    place(ui_deny, 0.075, p2, 0.90)
    master_and_write("ui/button_deny.ogg", ui_deny, peak=0.78, drive=1.2)

    # 3. Throwables (eliminating all 7 vanilla event sounds)
    pin = np.zeros(int(SR * 0.20), dtype=np.float64)
    place(pin, 0.005, click_burst(0.07, 3550, 5800, (3800, 10500), 0.015), 0.92)
    place(pin, 0.072, click_burst(0.06, 2600, 4100, (2800, 7800), 0.010), 0.70)
    master_and_write("throwable/pin_pull.ogg", pin, peak=0.84, drive=1.1)

    th_n = int(SR * 0.24)
    th_env = env_exp(th_n, 0.028, 0.065)
    th = fft_bandpass(noise(th_n), 280, 1650) * th_env
    master_and_write("throwable/throw.ogg", th, peak=0.82, drive=1.1)

    frag_n = int(SR * 1.10)
    frag = (
        swept_sine(frag_n, 140, 32, 0.045) * env_exp(frag_n, 0.002, 0.22) * 1.25
        + fft_bandpass(noise(frag_n), 85, 950) * env_exp(frag_n, 0.001, 0.28) * 1.05
        + fft_bandpass(noise(frag_n), 1400, 7200) * env_exp(frag_n, 0.0005, 0.11) * 0.75
    )
    master_and_write("throwable/frag_explode.ogg", room_tail(frag, 0.55), peak=0.96, drive=2.2)

    mol_n = int(SR * 0.65)
    mol = fft_bandpass(noise(mol_n), 3200, 10500) * env_exp(mol_n, 0.001, 0.06) * 0.85
    for k in range(8):
        place(mol, 0.005 + k * 0.018, click_burst(0.04, 3800 + k * 380, 6200, (4200, 11000), 0.009), 0.55)
    place(mol, 0.02, fft_bandpass(noise(int(SR * 0.52)), 160, 1200) * env_exp(int(SR * 0.52), 0.025, 0.22), 0.90)
    master_and_write("throwable/molotov_break.ogg", room_tail(mol, 0.25), peak=0.90, drive=1.5)

    fl_n = int(SR * 0.95)
    fl_t = np.arange(fl_n, dtype=np.float64) / SR
    fl = (
        swept_sine(fl_n, 320, 65, 0.018) * env_exp(fl_n, 0.0008, 0.08) * 1.1
        + fft_bandpass(noise(fl_n), 1800, 8800) * env_exp(fl_n, 0.0005, 0.05) * 0.95
        + np.sin(2.0 * math.pi * 3350 * fl_t) * np.exp(-fl_t / 0.34) * 0.22
    )
    master_and_write("throwable/flash_explode.ogg", room_tail(fl, 0.35), peak=0.93, drive=1.8)

    smk_d = fft_bandpass(noise(int(SR * 1.25)), 1100, 6200) * env_exp(int(SR * 1.25), 0.03, 0.46)
    place(smk_d, 0.0, click_burst(0.05, 2100, 3800, (2400, 7400), 0.012), 0.65)
    master_and_write("throwable/smoke_deploy.ogg", smk_d, peak=0.86, drive=1.2)

    smk_e = fft_bandpass(noise(int(SR * 0.70)), 800, 4200) * env_exp(int(SR * 0.70), 0.05, 0.28)
    master_and_write("throwable/smoke_end.ogg", smk_e, peak=0.72, drive=1.0)

    # 4. Armor Battery & EvoShield (eliminating all 5 vanilla event sounds)
    bs_n = int(SR * 0.30)
    bs = swept_sine(bs_n, 280, 920, 0.14) * env_exp(bs_n, 0.01, 0.15) * 0.7
    place(bs, 0.005, click_burst(0.05, 1700, 2900, (2000, 6400), 0.010), 0.6)
    master_and_write("armor/battery_start.ogg", bs, peak=0.80, drive=1.1)

    bc_n = int(SR * 0.45)
    bc_t = np.arange(bc_n, dtype=np.float64) / SR
    bc = (np.sin(2 * math.pi * 240 * bc_t) * 0.55 + np.sin(2 * math.pi * 480 * bc_t) * 0.35 + np.sin(2 * math.pi * 720 * bc_t) * 0.20)
    bc *= (0.7 + 0.3 * np.sin(2 * math.pi * 7.5 * bc_t)) * env_exp(bc_n, 0.04, 0.25)
    master_and_write("armor/battery_charge.ogg", bc, peak=0.72, drive=1.0)

    bcomp = np.zeros(int(SR * 0.38), dtype=np.float64)
    tc1 = np.arange(int(SR * 0.16), dtype=np.float64) / SR
    bcomp_a = (np.sin(2 * math.pi * 660 * tc1) + 0.35 * np.sin(2 * math.pi * 1320 * tc1)) * env_exp(len(tc1), 0.004, 0.065)
    bcomp_b = (np.sin(2 * math.pi * 990 * tc1) + 0.35 * np.sin(2 * math.pi * 1980 * tc1)) * env_exp(len(tc1), 0.004, 0.095)
    place(bcomp, 0.005, bcomp_a, 0.8)
    place(bcomp, 0.095, bcomp_b, 0.95)
    master_and_write("armor/battery_complete.ogg", bcomp, peak=0.84, drive=1.1)

    sb_n = int(SR * 0.45)
    sb = (
        swept_sine(sb_n, 980, 140, 0.09) * env_exp(sb_n, 0.002, 0.14) * 0.8
        + fft_bandpass(noise(sb_n), 2400, 9400) * env_exp(sb_n, 0.001, 0.09) * 0.9
    )
    for k in range(5):
        place(sb, k * 0.015, click_burst(0.05, 3200 + k * 450, 5600, (3600, 10200), 0.011), 0.6)
    master_and_write("armor/shield_break.ogg", room_tail(sb, 0.20), peak=0.90, drive=1.5)

    evo = np.zeros(int(SR * 0.55), dtype=np.float64)
    notes = [523.25, 659.25, 783.99, 1046.5]
    nt = np.arange(int(SR * 0.18), dtype=np.float64) / SR
    for i, freq in enumerate(notes):
        tone = (np.sin(2 * math.pi * freq * nt) + 0.3 * np.sin(2 * math.pi * freq * 2 * nt)) * env_exp(len(nt), 0.004, 0.085)
        place(evo, i * 0.065, tone, 0.75)
    master_and_write("armor/evo_upgrade.ogg", evo, peak=0.86, drive=1.1)

    # 5. Movement & Tactical Glass (eliminating all 5 vanilla event sounds)
    ws = fft_bandpass(noise(int(SR * 0.24)), 350, 2600) * env_exp(int(SR * 0.24), 0.015, 0.095)
    master_and_write("movement/wall_slide.ogg", ws, peak=0.76, drive=1.1)

    wj_n = int(SR * 0.22)
    wj = swept_sine(wj_n, 175, 55, 0.03) * env_exp(wj_n, 0.003, 0.05) * 0.8 + fft_bandpass(noise(wj_n), 400, 2200) * env_exp(wj_n, 0.01, 0.06) * 0.6
    master_and_write("movement/wall_jump.ogg", wj, peak=0.82, drive=1.2)

    dv_n = int(SR * 0.28)
    dv = swept_sine(dv_n, 140, 46, 0.04) * env_exp(dv_n, 0.004, 0.07) * 0.9 + fft_bandpass(noise(dv_n), 280, 1700) * env_exp(dv_n, 0.01, 0.09) * 0.7
    master_and_write("movement/dive.ogg", dv, peak=0.84, drive=1.3)

    lc = np.zeros(int(SR * 0.20), dtype=np.float64)
    place(lc, 0.005, click_burst(0.06, 360, 740, (450, 1900), 0.018), 0.85)
    place(lc, 0.070, click_burst(0.05, 520, 960, (600, 2400), 0.015), 0.70)
    master_and_write("movement/ledge_climb.ogg", lc, peak=0.80, drive=1.2)

    gl = np.zeros(int(SR * 0.42), dtype=np.float64)
    for k in range(10):
        f = 2800 + k * 520 + (k % 3) * 210
        place(gl, k * 0.014, click_burst(0.06, f, f * 1.41, (3000, 11500), 0.016), 0.75 - k * 0.05)
    place(gl, 0.0, fft_bandpass(noise(int(SR * 0.22)), 2600, 10800) * env_exp(int(SR * 0.22), 0.001, 0.065), 0.7)
    master_and_write("glass/shatter.ogg", room_tail(gl, 0.22), peak=0.90, drive=1.3)

    print("Generated all Proving Grounds Mono 44100 Hz .ogg audio assets cleanly.")


if __name__ == "__main__":
    generate_all()
