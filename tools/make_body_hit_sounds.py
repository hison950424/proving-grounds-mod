# 檔案: make_body_hit_sounds.py
# 目的: 重做「打中身體」兩個音檔（原創合成），原本只有低頻悶響，被槍聲蓋掉：
#   body/hit_self.ogg   自己被打中身體：中頻的「啪」（1.5～4 kHz 爆點）疊低頻肉質撞擊，短而重，跟高頻玻璃感的破甲音不同。
#   body/hit_enemy.ogg  自己打中敵人身體：乾脆的雙音「嗒」（約 1.9 kHz 與 3.1 kHz 衰減很快的短音）＋一點中頻噪音，像命中提示，不像破甲的亮叮聲。
#   能量主要在 1.5～4 kHz（比破甲的 2～9 kHz 低、比原本低頻悶響高），tanh 軟削波推高響度後正規化到峰值 0.97。單聲道、44.1 kHz、固定亂數種子。
# 用法: py tools/make_body_hit_sounds.py <ffmpeg 絕對路徑>
import os, subprocess, sys, tempfile
import numpy as np
from scipy.signal import butter, sosfilt
import soundfile as sf

SR = 44100
BASE = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'src', 'main', 'resources', 'assets', 'provinggrounds', 'sounds', 'body')


def band(x, lo, hi):
    return sosfilt(butter(3, [lo, min(hi, 20000)], btype='band', fs=SR, output='sos'), x)


def env(t, attack, decay):
    return np.minimum(1.0, np.maximum(t, 0) / attack) * np.exp(-np.maximum(t, 0) / decay)


def finish(o, drive):
    n = len(o)
    o = np.tanh(o * drive)
    o *= np.clip((n - np.arange(n)) / (0.02 * SR), 0, 1)
    return o * 0.97 / np.max(np.abs(o))


def hit_self():
    rng = np.random.default_rng(20261228)
    n = int(SR * 0.22)
    t = np.arange(n) / SR
    f = 55 + 120 * np.exp(-t / 0.025)
    o = 0.8 * np.sin(2 * np.pi * np.cumsum(f) / SR) * env(t, 0.002, 0.06)               # 肉質撞擊
    o += 1.3 * band(rng.standard_normal(n), 1500, 4200) * env(t, 0.0004, 0.022)          # 中頻「啪」
    o += 0.6 * band(rng.standard_normal(n), 250, 800) * env(t, 0.001, 0.05)              # 悶的身體
    o += 0.5 * np.sin(2 * np.pi * 2200 * t) * env(t, 0.0005, 0.02)
    return finish(o, 2.8)


def hit_enemy():
    rng = np.random.default_rng(20261229)
    n = int(SR * 0.14)
    t = np.arange(n) / SR
    o = 1.0 * np.sin(2 * np.pi * 1900 * t) * env(t, 0.0003, 0.028)
    o += 0.9 * np.sin(2 * np.pi * 3100 * t) * env(t - 0.018, 0.0003, 0.022) * (t > 0.018)   # 第二個音，像「嗒—嗒」
    o += 0.6 * band(rng.standard_normal(n), 1200, 4000) * env(t, 0.0003, 0.012)
    o += 0.4 * np.sin(2 * np.pi * 140 * t) * env(t, 0.001, 0.03)                           # 一點低頻實感
    return finish(o, 2.6)


ffmpeg = sys.argv[1] if len(sys.argv) > 1 else 'ffmpeg'
for name, data in [('hit_self', hit_self()), ('hit_enemy', hit_enemy())]:
    rms = float(np.sqrt(np.mean(data ** 2)))
    with tempfile.TemporaryDirectory() as d:
        wav = os.path.join(d, name + '.wav')
        sf.write(wav, data, SR, subtype='PCM_16')
        out = os.path.normpath(os.path.join(BASE, name + '.ogg'))
        subprocess.run([ffmpeg, '-y', '-loglevel', 'error', '-i', wav, '-ac', '1', '-c:a', 'libvorbis', '-q:a', '6', out], check=True)
    print('已輸出', out, '峰值 0.97 RMS %.3f' % rms)
