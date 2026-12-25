# 檔案: make_hit_sounds.py
# 目的: 合成原創的受擊音效（不取樣任何錄音），輸出到 assets/provinggrounds/sounds/armor/ 與 body/：
#   armor/hit_self（護甲被打：低沉甲片悶裂）、armor/hit_enemy（打中敵人護甲：高而短的清脆敲裂）、
#   armor/break_self（自己爆甲：最響，大片碎裂帶低頻衝擊）、body/hit_self（悶重撞擊）、body/hit_enemy（短促濕潤的「噗」）。
#   打爆敵人護甲沿用 armor/shield_break。固定亂數種子。
# 用法: py tools/make_hit_sounds.py tools/bin/ffmpeg.exe
import os, subprocess, sys, tempfile
import numpy as np
from scipy.signal import butter, sosfilt
import soundfile as sf

SR = 44100
BASE = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'src', 'main', 'resources', 'assets', 'provinggrounds', 'sounds')
rng = np.random.default_rng(20261225)


def band(x, lo, hi):
    return sosfilt(butter(3, [lo, hi], btype='band', fs=SR, output='sos'), x)


def low(x, hi):
    return sosfilt(butter(3, hi, btype='low', fs=SR, output='sos'), x)


def env(x, attack, decay):
    return np.minimum(1.0, x / attack) * np.exp(-x / decay)


def thump(t, f0, f1, tau, dec):
    f = f1 + (f0 - f1) * np.exp(-t / tau)
    return np.sin(2 * np.pi * np.cumsum(f) / SR) * env(t, 0.002, dec)


def mk(seconds):
    n = int(SR * seconds)
    return n, np.arange(n) / SR


def armor_hit_self():
    n, t = mk(0.22)
    o = 0.8 * thump(t, 180, 70, 0.03, 0.06)
    o += 0.7 * band(rng.standard_normal(n), 400, 2200) * env(t, 0.0005, 0.03)
    for fr, dec, amp in [(760, 0.07, 0.25), (1310, 0.05, 0.18)]:
        o += amp * np.sin(2 * np.pi * fr * t + rng.uniform(0, 6)) * env(t, 0.001, dec)
    return o


def armor_hit_enemy():
    n, t = mk(0.16)
    o = 0.8 * band(rng.standard_normal(n), 2500, 9000) * env(t, 0.0003, 0.012)
    for fr, dec, amp in [(2100, 0.05, 0.35), (3400, 0.035, 0.3), (5200, 0.025, 0.2)]:
        o += amp * np.sin(2 * np.pi * fr * t + rng.uniform(0, 6)) * env(t, 0.0005, dec)
    return o


def armor_break_self():
    n, t = mk(0.95)
    o = 1.0 * thump(t, 140, 40, 0.05, 0.18)
    o += 0.9 * band(rng.standard_normal(n), 1200, 9000) * env(t, 0.0004, 0.012)
    for fr, dec, amp in [(900, 0.4, 0.3), (1500, 0.3, 0.28), (2700, 0.22, 0.24), (4100, 0.16, 0.18)]:
        o += amp * np.sin(2 * np.pi * fr * t * (1 + 0.01 * np.exp(-t / 0.05)) + rng.uniform(0, 6)) * env(t, 0.001, dec)
    for _ in range(90):
        s = rng.exponential(0.16)
        if s > 0.6:
            continue
        i0 = int(s * SR)
        ln = int(rng.uniform(0.004, 0.02) * SR)
        c = rng.uniform(2500, 8500)
        seg = band(np.pad(rng.standard_normal(ln), (64, 64)), c * 0.8, min(c * 1.25, 20000))[64:64 + ln]
        seg *= np.exp(-np.arange(ln) / (ln * 0.3))
        e = min(n, i0 + ln)
        o[i0:e] += rng.uniform(0.25, 0.7) * np.exp(-s / 0.22) * seg[:e - i0]
    o += 0.1 * band(rng.standard_normal(n), 5000, 12000) * env(t, 0.02, 0.2)
    return o


def body_hit_self():
    n, t = mk(0.2)
    o = 0.9 * thump(t, 120, 55, 0.04, 0.07)
    o += 0.5 * low(rng.standard_normal(n), 900) * env(t, 0.001, 0.035)
    return o


def body_hit_enemy():
    n, t = mk(0.14)
    o = 0.8 * band(rng.standard_normal(n), 300, 1400) * env(t, 0.002, 0.025)
    o += 0.6 * thump(t, 260, 110, 0.02, 0.04)
    o += 0.3 * band(rng.standard_normal(n), 1500, 3500) * env(t, 0.004, 0.012)
    return o


ffmpeg = sys.argv[1] if len(sys.argv) > 1 else 'ffmpeg'
jobs = [('armor/hit_self', armor_hit_self()), ('armor/hit_enemy', armor_hit_enemy()), ('armor/break_self', armor_break_self()),
        ('body/hit_self', body_hit_self()), ('body/hit_enemy', body_hit_enemy())]
with tempfile.TemporaryDirectory() as d:
    for name, data in jobs:
        n = len(data)
        data = data * np.clip((n - np.arange(n)) / (0.03 * SR), 0, 1)
        data = data * 0.9 / np.max(np.abs(data))
        wav = os.path.join(d, 'x.wav')
        sf.write(wav, data, SR, subtype='PCM_16')
        out = os.path.join(BASE, name + '.ogg')
        os.makedirs(os.path.dirname(out), exist_ok=True)
        subprocess.run([ffmpeg, '-y', '-loglevel', 'error', '-i', wav, '-c:a', 'libvorbis', '-q:a', '5', out], check=True)
        print('已輸出', os.path.normpath(out))
