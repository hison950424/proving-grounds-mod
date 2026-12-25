# 檔案: make_armor_break_sounds.py
# 目的: 重做「護甲破壞」兩個音檔（原創合成，不取樣），要在槍聲裡聽得出來：
#   armor/break_self.ogg   自己的護甲被打爆：玻璃爆裂＋金屬脆響＋短低頻衝擊，尾巴有一聲往下掉的「裂」。
#   armor/shield_break.ogg 打爆敵人的護甲：更亮、更短的「叮」＋碎片閃光往上衝，跟自己破甲明顯不同。
#   做法：能量集中在 2～9 kHz（槍聲主要在低中頻，高頻脆響才穿得出來）；用 tanh 軟削波推高平均響度再正規化到峰值 0.97。
#   單聲道（遊戲裡才有方向感）、44.1 kHz；固定亂數種子。
# 用法: py tools/make_armor_break_sounds.py tools/bin/ffmpeg.exe
import os, subprocess, sys, tempfile
import numpy as np
from scipy.signal import butter, sosfilt
import soundfile as sf

SR = 44100
BASE = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'src', 'main', 'resources', 'assets', 'provinggrounds', 'sounds', 'armor')


def band(x, lo, hi):
    return sosfilt(butter(3, [lo, min(hi, 20000)], btype='band', fs=SR, output='sos'), x)


def env(t, attack, decay):
    return np.minimum(1.0, t / attack) * np.exp(-t / decay)


def grains(rng, n, count, t0max, lo, hi, lenr, amp0, tau):
    out = np.zeros(n)
    for _ in range(count):
        start = rng.exponential(t0max / 3)
        if start > t0max:
            continue
        i0 = int(start * SR)
        length = int(rng.uniform(*lenr) * SR)
        seg = rng.standard_normal(length + 128)
        c = rng.uniform(lo, hi)
        seg = band(seg, c * 0.75, c * 1.3)[64:64 + length]
        seg *= np.exp(-np.arange(length) / (length * 0.3))
        end = min(n, i0 + length)
        out[i0:end] += rng.uniform(0.5, 1.0) * amp0 * np.exp(-start / tau) * seg[:end - i0]
    return out


def finish(out, drive):
    n = len(out)
    out = np.tanh(out * drive)
    out *= np.clip((n - np.arange(n)) / (0.05 * SR), 0, 1)
    out *= 0.97 / np.max(np.abs(out))
    return out


def self_break():
    rng = np.random.default_rng(20261226)
    n = int(SR * 0.9)
    t = np.arange(n) / SR
    out = np.zeros(n)
    f = 70 + 110 * np.exp(-t / 0.03)
    out += 0.7 * np.sin(2 * np.pi * np.cumsum(f) / SR) * env(t, 0.002, 0.07)          # 低頻衝擊
    out += 1.3 * band(rng.standard_normal(n), 2500, 11000) * env(t, 0.0003, 0.012)    # 玻璃爆點
    for fr, dec, amp in [(2350, 0.32, 0.5), (3700, 0.26, 0.5), (5300, 0.20, 0.42), (7100, 0.14, 0.32)]:
        out += amp * np.sin(2 * np.pi * fr * t + rng.uniform(0, 6.28)) * env(t, 0.0008, dec)  # 金屬脆響
    out += grains(rng, n, 160, 0.5, 2500, 9000, (0.003, 0.016), 1.1, 0.22)             # 碎片
    # 尾巴一聲往下掉的「裂」
    fc = 4200 * np.exp(-t / 0.18)
    out += 0.4 * np.sin(2 * np.pi * np.cumsum(fc + 600) / SR) * env(t - 0.12, 0.004, 0.12) * (t > 0.12)
    return finish(out, 2.6)


def enemy_break():
    rng = np.random.default_rng(20261227)
    n = int(SR * 0.6)
    t = np.arange(n) / SR
    out = np.zeros(n)
    out += 1.2 * band(rng.standard_normal(n), 3500, 12000) * env(t, 0.0003, 0.008)    # 亮爆點
    for fr, dec, amp in [(4200, 0.30, 0.6), (5600, 0.24, 0.5), (7800, 0.18, 0.42), (9800, 0.12, 0.3)]:
        out += amp * np.sin(2 * np.pi * fr * t + rng.uniform(0, 6.28)) * env(t, 0.0006, dec)  # 高音「叮」
    out += grains(rng, n, 110, 0.32, 4000, 11000, (0.002, 0.010), 1.0, 0.14)
    rise = 3000 + 6000 * np.minimum(1, t / 0.2)                                          # 往上衝的閃光
    out += 0.3 * np.sin(2 * np.pi * np.cumsum(rise) / SR) * env(t - 0.03, 0.004, 0.09) * (t > 0.03)
    return finish(out, 2.4)


ffmpeg = sys.argv[1] if len(sys.argv) > 1 else 'ffmpeg'
for name, data in [('break_self', self_break()), ('shield_break', enemy_break())]:
    rms = float(np.sqrt(np.mean(data ** 2)))
    with tempfile.TemporaryDirectory() as d:
        wav = os.path.join(d, name + '.wav')
        sf.write(wav, data, SR, subtype='PCM_16')
        out = os.path.normpath(os.path.join(BASE, name + '.ogg'))
        subprocess.run([ffmpeg, '-y', '-loglevel', 'error', '-i', wav, '-ac', '1', '-c:a', 'libvorbis', '-q:a', '6', out], check=True)
    print('已輸出', out, '峰值 0.97 RMS %.3f' % rms)
