# 檔案: make_shield_break_sound.py
# 目的: 用程式合成原創的「護盾破裂」音效（不取樣任何錄音、不使用原版音效），輸出 armor/shield_break.ogg。
#   四層疊加：
#     1. 重擊：0.12 秒的低頻下滑正弦（150→55 Hz）＋極短的噪音爆點，給「被打穿」的力道；
#     2. 金屬裂響：4 個不諧和泛音（約 1.2、1.9、3.1、4.6 kHz）各自衰減 0.15～0.35 秒，像護甲板斷開；
#     3. 碎片：約 70 顆 3～9 kHz 的短促帶通噪音顆粒，密度與音量隨時間遞減（0～0.45 秒），像能量盾碎成片；
#     4. 尾巴：一小段高頻漸弱的嘶聲收尾。
#   全程固定亂數種子，重跑結果一致。44.1 kHz 單聲道，再用 ffmpeg 轉成 .ogg。
# 用法: py tools/make_shield_break_sound.py tools/bin/ffmpeg.exe
import os, subprocess, sys, tempfile
import numpy as np
from scipy.signal import butter, sosfilt
import soundfile as sf

SR = 44100
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'src', 'main', 'resources',
                   'assets', 'provinggrounds', 'sounds', 'armor', 'shield_break.ogg')
rng = np.random.default_rng(20261224)
N = int(SR * 0.85)
t = np.arange(N) / SR


def band(x, lo, hi):
    return sosfilt(butter(3, [lo, hi], btype='band', fs=SR, output='sos'), x)


def env(x, attack, decay):
    return np.minimum(1.0, x / attack) * np.exp(-x / decay)


out = np.zeros(N)

# 1. 重擊
f = 55 + 95 * np.exp(-t / 0.035)
phase = 2 * np.pi * np.cumsum(f) / SR
out += 0.85 * np.sin(phase) * env(t, 0.002, 0.05)
click = band(rng.standard_normal(N), 1500, 9000) * env(t, 0.0004, 0.008)
out += 0.9 * click

# 2. 金屬裂響
for freq, dec, amp in [(1180, 0.30, 0.30), (1890, 0.22, 0.26), (3120, 0.17, 0.22), (4600, 0.12, 0.16)]:
    ph = rng.uniform(0, 2 * np.pi)
    out += amp * np.sin(2 * np.pi * freq * t * (1 + 0.012 * np.exp(-t / 0.05)) + ph) * env(t, 0.001, dec)

# 3. 碎片顆粒
for _ in range(70):
    start = rng.exponential(0.14)
    if start > 0.45:
        continue
    i0 = int(start * SR)
    length = int(rng.uniform(0.004, 0.018) * SR)
    seg = rng.standard_normal(length)
    c = rng.uniform(3000, 8500)
    seg = band(np.pad(seg, (64, 64)), c * 0.8, min(c * 1.25, 20000))[64:64 + length]
    seg *= np.exp(-np.arange(length) / (length * 0.3))
    amp = rng.uniform(0.25, 0.7) * np.exp(-start / 0.2)
    end = min(N, i0 + length)
    out[i0:end] += amp * seg[:end - i0]

# 4. 尾巴
hiss = band(rng.standard_normal(N), 5000, 12000)
out += 0.12 * hiss * env(t, 0.02, 0.18)

# 收尾淡出、正規化
fade = np.clip((N - np.arange(N)) / (0.06 * SR), 0, 1)
out *= fade
out *= 0.9 / np.max(np.abs(out))

ffmpeg = sys.argv[1] if len(sys.argv) > 1 else 'ffmpeg'
with tempfile.TemporaryDirectory() as d:
    wav = os.path.join(d, 'sb.wav')
    sf.write(wav, out, SR, subtype='PCM_16')
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    subprocess.run([ffmpeg, '-y', '-loglevel', 'error', '-i', wav, '-c:a', 'libvorbis', '-q:a', '5', OUT], check=True)
print('已輸出', os.path.normpath(OUT))
