#!/usr/bin/env python3
"""
檔案: glock_acoustics.py
目的: Glock 17 開火與金屬操作音效。壓 Ogg Vorbis 需要 ffmpeg
      （依序找環境變數 FFMPEG_BIN、專案 tools/bin/ffmpeg.exe、PATH）。

母帶管線：有安裝 numpy＋scipy＋pedalboard（scripts/requirements-audio.txt）時，開火樣本 glock19_fire 改走
「pedalboard 壓縮→增益→限幅」加強衝擊感，尾音改用程式生成的零版權空間脈衝響應（IR）做 scipy 卷積；
沒裝時自動退回原本的純標準函式庫配方（兩者時序與音量規格相同，音色略有差異）。
換彈 Foley 仍是標準函式庫配方（寬 Q、沒有單頻正弦），兩種環境產出相同。

外部素材：raw_audio/import.json 列出的目標由 scripts/import_foley.py 產生，這裡 generate() 會跳過不覆蓋。

四層分軌合成：Punch（低頻衝擊）／Crack（高頻音爆）／Mechanic（鋼製機械）／Tail（空氣尾音），
混音總線依序經過三道 DSP：EQ 塑形 → 慢啟動壓縮器 → 磁帶飽和。
濾波器一律是因果（minimum-phase）biquad，不會在起爆前產生前震。

單獨執行： py scripts/glock_acoustics.py（只產生開鏡喀噠聲：加 --ads-tick-only；
           強制用舊的標準函式庫管線：加 --stdlib；另外跳過某些檔：--skip 名稱1,名稱2）
"""

import cmath
import json
import math
import os
import random
import shutil
import struct
import subprocess
import tempfile
import wave
from pathlib import Path

try:                                          # 選用：scipy＋pedalboard 母帶管線
    import numpy as np
    import scipy.signal as sps
    import pedalboard as pb
    HAVE_PEDALBOARD = True
except ImportError:                           # 沒裝就退回標準函式庫配方
    np = sps = pb = None
    HAVE_PEDALBOARD = False

SR = 44100
ROOT = Path(__file__).resolve().parent.parent
SOUNDS_DIR = ROOT / "src" / "main" / "resources" / "assets" / "provinggrounds" / "sounds"
CUES_FILE = ROOT / "assets_src" / "audio_cues.json"
METRICS_FILE = ROOT / "assets_src" / "audio_metrics.json"
IMPORT_FILE = ROOT / "raw_audio" / "import.json"
SEED = 20261208

# 事件時間（秒）必須與 generate_gun_models.py 的動畫關鍵幀、ReloadTimeline.java 一致
FOLEY_CUES = {
    "reload_tactical": {"mag_release": 0.13, "mag_insert": 0.65, "mag_slap": 0.832},
    "reload_empty": {"mag_release": 0.19, "mag_insert": 1.00, "mag_slap": 1.216, "slide_pull": 1.46, "slide_slam": 1.645},
    "reload_complete": {"slide_pull": 0.22, "slide_slam": 0.405},
    "equip": {"slide_pull": 0.38, "slide_slam": 0.565},
    "unload": {"mag_release": 0.26, "slide_pull": 0.80, "slide_slam": 0.92},
    "unload_mag": {"mag_release": 0.26},
}
# 插匣前導邊緣輕刮（magwell_scrape）：彈匣側緣先碰到井口邊緣，比插匣聲（mag_insert）早 45ms，
# 長 20ms（15～25ms）、低音量、高阻尼；與動畫的 MAG_INDEX_DWELL 頓點同時開始
MAGWELL_SCRAPE_LEAD = 0.045
MAGWELL_SCRAPE_DUR = 0.020
MAGWELL_SCRAPE_GAIN = 0.12
FOLEY_LENGTHS = {"reload_tactical": 1.10, "reload_empty": 1.80, "reload_complete": 0.56,
                 "equip": 0.74, "unload": 1.30, "unload_mag": 0.62}

# 三個開火變體：(名稱, 音高倍率, 音量倍率, 滑套後座秒, 復進閉鎖秒, 總長秒)
FIRE_VARIANTS = (
    ("glock19_fire", 1.00, 1.00, 0.022, 0.049, 0.116),
    ("glock19_fire_b", 0.97, 0.97, 0.025, 0.053, 0.124),
    ("glock19_fire_c", 1.03, 0.95, 0.019, 0.046, 0.108),
)


def find_ffmpeg() -> str:
    local = ROOT / "tools" / "bin" / "ffmpeg.exe"
    for candidate in (os.environ.get("FFMPEG_BIN"), str(local), shutil.which("ffmpeg")):
        if candidate and Path(candidate).is_file():
            return candidate
    raise RuntimeError("找不到 ffmpeg：請放到 tools/bin/ffmpeg.exe，或設定環境變數 FFMPEG_BIN")


# ---------------------------------------------------------------- 基本元件
class Synth:
    def __init__(self, seed: int):
        self.rng = random.Random(seed)

    def noise(self, n: int) -> list:
        gauss = self.rng.gauss
        return [gauss(0.0, 1.0) for _ in range(n)]


def samples(seconds: float) -> int:
    return max(1, int(round(seconds * SR)))


def biquad_coeffs(kind: str, freq: float, q: float = 0.707, gain_db: float = 0.0):
    """RBJ cookbook：lowpass／highpass／bandpass／peaking。"""
    w0 = 2.0 * math.pi * min(SR * 0.47, max(10.0, freq)) / SR
    cw, alpha = math.cos(w0), math.sin(w0) / (2.0 * q)
    if kind == "lowpass":
        b = [(1 - cw) / 2, 1 - cw, (1 - cw) / 2]
        a = [1 + alpha, -2 * cw, 1 - alpha]
    elif kind == "highpass":
        b = [(1 + cw) / 2, -(1 + cw), (1 + cw) / 2]
        a = [1 + alpha, -2 * cw, 1 - alpha]
    elif kind == "bandpass":
        b = [alpha, 0.0, -alpha]
        a = [1 + alpha, -2 * cw, 1 - alpha]
    elif kind == "peaking":
        amp = 10.0 ** (gain_db / 40.0)
        b = [1 + alpha * amp, -2 * cw, 1 - alpha * amp]
        a = [1 + alpha / amp, -2 * cw, 1 - alpha / amp]
    else:
        raise ValueError(kind)
    return b[0] / a[0], b[1] / a[0], b[2] / a[0], a[1] / a[0], a[2] / a[0]


def biquad(x: list, kind: str, freq: float, q: float = 0.707, gain_db: float = 0.0) -> list:
    b0, b1, b2, a1, a2 = biquad_coeffs(kind, freq, q, gain_db)
    out = [0.0] * len(x)
    x1 = x2 = y1 = y2 = 0.0
    for i, x0 in enumerate(x):
        y0 = b0 * x0 + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        out[i] = y0
        x2, x1 = x1, x0
        y2, y1 = y1, y0
    return out


def band(x: list, lo: float, hi: float, order: int = 2) -> list:
    for _ in range(order):
        x = biquad(biquad(x, "highpass", lo), "lowpass", hi)
    return x


def envelope(n: int, attack_s: float, decay_s: float, end_s: float | None = None, fade_s: float = 0.002) -> list:
    out = []
    for i in range(n):
        t = i / SR
        v = min(1.0, (i + 1) / max(1.0, attack_s * SR)) * math.exp(-t / decay_s)
        if end_s is not None:
            v *= min(1.0, max(0.0, (end_s - t) / fade_s))
        out.append(v)
    return out


def times(x: list, env: list) -> list:
    return [a * b for a, b in zip(x, env)]


def normalized(x: list, peak: float = 1.0) -> list:
    m = max((abs(v) for v in x), default=0.0)
    return [v * peak / m for v in x] if m > 1e-12 else list(x)


def place(buf: list, at_s: float, clip: list, gain: float = 1.0) -> None:
    start = int(round(at_s * SR))
    for i in range(max(0, -start), min(len(clip), len(buf) - start)):
        buf[start + i] += clip[i] * gain


# ---------------------------------------------------------------- 機械元件（Mechanic 層的原料）
def metal_hit(s: Synth, freqs, decay_s=0.006, noise_decay_s=0.0016, dur=0.04, ring=0.55) -> list:
    """鋼對鋼撞擊：寬頻瞬態＋數個不諧和高頻共振，阻尼極短、不留長鳴。"""
    n = samples(dur)
    out = times(band(s.noise(n), 3000.0, 11000.0, 1), envelope(n, 0.0001, noise_decay_s))
    out = normalized(out, 1.0)
    for i, f in enumerate(freqs):
        w = 2.0 * math.pi * f * (1.0 + 0.012 * s.rng.gauss(0.0, 1.0)) / SR
        phase = 2.0 * math.pi * s.rng.random()
        tau = decay_s / (1.0 + 0.35 * i)
        amp = ring / (1.0 + 0.25 * i)
        for k in range(n):
            out[k] += math.sin(w * k + phase) * math.exp(-k / SR / tau) * amp * min(1.0, (k + 1) / 8.0)
    return normalized(out)


def scrape(s: Synth, dur: float, lo: float, hi: float, grains: float = 420.0) -> list:
    """導軌／彈匣井摩擦：不規則顆粒，不是固定頻率的抖音。"""
    n = samples(dur)
    x = band(s.noise(n), lo, hi, 1)
    steps = max(2, int(dur * grains))
    marks = [abs(s.rng.gauss(0.0, 1.0)) for _ in range(steps + 1)]
    out = []
    for i in range(n):
        pos = i / n * steps
        k = int(pos)
        grain = marks[k] + (marks[k + 1] - marks[k]) * (pos - k)
        out.append(x[i] * grain * max(0.0, math.sin(math.pi * i / n)) ** 0.6)
    return normalized(out)


# ---------------------------------------------------------------- 開火四層
def layer_punch(s: Synth, n: int, pitch: float) -> list:
    """80~220Hz 火藥推進衝擊，45ms 內收掉。"""
    phase = 0.0
    out = []
    for i in range(n):
        t = i / SR
        freq = (90.0 + 120.0 * math.exp(-t / 0.010)) * pitch
        phase += 2.0 * math.pi * freq / SR
        out.append(math.sin(phase))
    rumble = normalized(band(s.noise(n), 80.0, 220.0, 1))
    out = [a + 0.35 * b for a, b in zip(out, rumble)]
    return normalized(times(out, envelope(n, 0.0006, 0.012, 0.045, 0.012)))


def layer_crack(s: Synth, n: int, pitch: float) -> list:
    """3k~12kHz 音爆：0.2ms 內到峰值，只活在前 12ms；沒有任何低通壓抑。"""
    body = band(s.noise(n), 3000.0 * pitch, 12000.0 * pitch, 2)
    out = normalized(times(body, envelope(n, 0.00005, 0.0048, 0.012, 0.004)))
    blast = samples(0.0003)                       # 膛口衝擊波：先正後負的陡峭脈衝
    for i in range(min(blast, n)):
        u = i / blast
        out[i] += 1.5 * (1.0 - 1.5 * u) if u < 0.5 else -1.3 * (1.0 - u)
    punchy = normalized(times(band(s.noise(n), 800.0, 2500.0, 1), envelope(n, 0.0001, 0.0055, 0.016, 0.005)))
    return normalized([a + 0.45 * b for a, b in zip(out, punchy)])


def layer_mechanic(s: Synth, n: int, pitch: float, rear_at: float, home_at: float) -> list:
    """18~55ms：滑套後座撞限位塊「鏗」、復進閉鎖「喀」。"""
    out = [0.0] * n
    place(out, rear_at, metal_hit(s, [4300 * pitch, 5900 * pitch, 7600 * pitch, 9600 * pitch], 0.0065, 0.0016, 0.026), 1.0)
    place(out, rear_at + 0.004, scrape(s, max(0.008, home_at - rear_at - 0.006), 4000.0, 9500.0, 700.0), 0.22)
    place(out, home_at, metal_hit(s, [4700 * pitch, 6800 * pitch, 9100 * pitch], 0.0055, 0.0016, 0.024), 0.88)
    return normalized(out)


def layer_tail(s: Synth, n: int, tail_s: float) -> list:
    """空氣擴散：高頻先衰減、低一些的殘留，tail_s 時收乾。"""
    bright = times(band(s.noise(n), 1500.0, 8000.0, 1), envelope(n, 0.003, 0.018))
    dull = times(band(s.noise(n), 600.0, 2400.0, 1), envelope(n, 0.008, 0.032))
    out = [a + 0.55 * b for a, b in zip(normalized(bright), normalized(dull))]
    fade = 0.022
    return normalized([v * min(1.0, max(0.0, (tail_s - i / SR) / fade)) for i, v in enumerate(out)])


SHOT_MIX = {"punch": 0.26, "crack": 1.00, "mechanic": 0.62, "tail": 0.20}


def shot_layers(s: Synth, pitch: float, rear_at: float, home_at: float, tail_s: float) -> dict:
    n = samples(tail_s)
    return {
        "punch": layer_punch(s, n, pitch),
        "crack": layer_crack(s, n, pitch),
        "mechanic": layer_mechanic(s, n, pitch, rear_at, home_at),
        "tail": layer_tail(s, n, tail_s),
    }


def mix(layers: dict, gains: dict) -> list:
    out = [0.0] * max(len(v) for v in layers.values())
    for name, x in layers.items():
        place(out, 0.0, x, gains[name])
    return out


# ---------------------------------------------------------------- 三道 DSP
def dsp_eq(x: list) -> list:
    """挖掉 300~500Hz 的紙箱／鼓聲，抬高 2k~5kHz 的金屬與穿透力。"""
    x = biquad(x, "peaking", 345.0, 1.8, -9.0)
    x = biquad(x, "peaking", 465.0, 1.8, -9.0)
    return biquad(x, "peaking", 3200.0, 0.8, 5.0)


def dsp_compressor(x: list, threshold_db=-20.0, ratio=4.0, attack_s=0.020, release_s=0.060) -> list:
    """慢啟動壓縮：增益衰減以 attack_s 的時間常數才追上，開頭的「啪／喀」原樣通過，只壓後面的主體。"""
    att = math.exp(-1.0 / (attack_s * SR))
    rel = math.exp(-1.0 / (release_s * SR))
    level = 0.0
    reduction = 0.0
    hold = math.exp(-1.0 / (0.004 * SR))       # 峰值偵測的短釋放，避免跟著波形抖動
    out = []
    for v in x:
        level = max(abs(v), level * hold)
        over = 20.0 * math.log10(max(level, 1e-9)) - threshold_db
        want = over * (1.0 - 1.0 / ratio) if over > 0.0 else 0.0
        coeff = att if want > reduction else rel
        reduction = coeff * reduction + (1.0 - coeff) * want
        out.append(v * 10.0 ** (-reduction / 20.0))
    return out


def dsp_saturate(x: list, drive: float = 2.2, bias: float = 0.08) -> list:
    """麥克風振膜／磁帶的非線性削波：不對稱 tanh，帶一點偶次泛音的顆粒感。"""
    base = math.tanh(drive * bias)
    scale = math.tanh(drive * (1.0 + bias)) - base
    return [(math.tanh(drive * (v + bias)) - base) / scale for v in x]


def process(x: list, drive: float) -> list:
    x = normalized(dsp_eq(x))
    x = normalized(dsp_compressor(x))
    x = dsp_saturate(x, drive)
    return biquad(x, "highpass", 45.0)       # 去掉不對稱飽和帶來的直流


# ---------------------------------------------------------------- 輸出與量測
def write_ogg(name: str, x: list, peak: float, fade_out_s: float = 0.006) -> dict:
    x = normalized(x, peak)
    fo = min(len(x) // 3, samples(fade_out_s))
    for i in range(fo):
        x[len(x) - 1 - i] *= i / fo
    pcm = struct.pack("<%dh" % len(x), *[max(-32767, min(32767, int(round(v * 32767.0)))) for v in x])
    out = SOUNDS_DIR / "weapon" / f"{name}.ogg"
    out.parent.mkdir(parents=True, exist_ok=True)
    ffmpeg = find_ffmpeg()
    with tempfile.TemporaryDirectory() as tmp:
        wav = os.path.join(tmp, "in.wav")
        with wave.open(wav, "wb") as wf:
            wf.setnchannels(1)
            wf.setsampwidth(2)
            wf.setframerate(SR)
            wf.writeframes(pcm)
        subprocess.run([ffmpeg, "-y", "-hide_banner", "-loglevel", "error", "-i", wav, "-ac", "1", "-ar", str(SR),
                        "-c:a", "libvorbis", "-q:a", "6", "-bitexact", "-map_metadata", "-1", str(out)], check=True)
    # 解碼回來量實際峰值，確認沒有爆音或靜音
    raw = subprocess.run([ffmpeg, "-v", "error", "-i", str(out), "-f", "f32le", "-"],
                         check=True, capture_output=True).stdout
    decoded = struct.unpack("<%df" % (len(raw) // 4), raw)
    return {"decoded_peak": round(max(abs(v) for v in decoded), 4),
            "decoded_rms": round(math.sqrt(sum(v * v for v in decoded) / len(decoded)), 4)}


def fft(x: list) -> list:
    n = 1
    while n < len(x):
        n *= 2
    a = [complex(v) for v in x] + [0j] * (n - len(x))
    j = 0
    for i in range(1, n):
        bit = n >> 1
        while j & bit:
            j ^= bit
            bit >>= 1
        j |= bit
        if i < j:
            a[i], a[j] = a[j], a[i]
    size = 2
    while size <= n:
        step = cmath.exp(-2j * math.pi / size)
        half = size // 2
        for start in range(0, n, size):
            w = 1 + 0j
            for k in range(start, start + half):
                t = a[k + half] * w
                a[k + half] = a[k] - t
                a[k] += t
                w *= step
        size *= 2
    return a


def spectrum_share(x: list, lo: float, hi: float) -> float:
    spec = fft(x)
    n = len(spec)
    total = inside = 0.0
    for k in range(n // 2 + 1):
        p = abs(spec[k]) ** 2
        total += p
        if lo <= k * SR / n < hi:
            inside += p
    return round(inside / max(total, 1e-20), 4)


def window(x: list, a: float, b: float) -> list:
    return x[int(SR * a): int(SR * b)] or [0.0]


def active_span_ms(x: list, floor: float = 0.05) -> list:
    peak = max(abs(v) for v in x)
    on = [i for i, v in enumerate(x) if abs(v) >= peak * floor]
    return [round(on[0] / SR * 1000.0, 2), round(on[-1] / SR * 1000.0, 2)]


def shot_metrics(x: list) -> dict:
    peak = max(abs(v) for v in x)
    head = window(x, 0.0, 0.012)
    hop = samples(0.005)
    env = [math.sqrt(sum(v * v for v in x[i:i + hop]) / hop) for i in range(0, len(x) - hop + 1, hop)]
    loud = [i for i, v in enumerate(env) if v > max(env) * 0.032]          # -30 dB
    return {
        "length_s": round(len(x) / SR, 4),
        "decay_30db_s": round((loud[-1] + 1) * 0.005, 4),
        "attack_ms": round(next(i for i, v in enumerate(x) if abs(v) >= peak * 0.7) / SR * 1000.0, 3),
        "head_share_800_2500": spectrum_share(head, 800, 2500),
        "head_share_3000_12000": spectrum_share(head, 3000, 12000),
        "slide_share_4000_10000": spectrum_share(window(x, 0.018, 0.058), 4000, 10000),
        "share_80_220": spectrum_share(x, 80, 220),
        "share_300_500": spectrum_share(x, 300, 500),
        "share_below_60": spectrum_share(x, 0, 60),
        "head_crest": round(max(abs(v) for v in head) / max(1e-9, math.sqrt(sum(v * v for v in head) / len(head))), 3),
        "head_to_tail_db": round(20.0 * math.log10(
            math.sqrt(sum(v * v for v in head) / len(head))
            / max(1e-9, math.sqrt(sum(v * v for v in x[-samples(0.03):]) / samples(0.03)))), 2),
    }


def layer_metrics(layers: dict) -> dict:
    bands = {"punch": (70, 220), "powder": (200, 800), "crack": (2500, 12000), "blast": (2500, 8000), "body": (700, 3200), "mechanic": (2200, 10000), "tail": (500, 8000)}
    return {name: {"span_ms": active_span_ms(x), "band_share": spectrum_share(x, *bands[name])}
            for name, x in layers.items()}


def gain_db_at(chain, freq: float) -> float:
    """以正弦波實測濾波鏈在某頻率的增益。"""
    x = [math.sin(2.0 * math.pi * freq * i / SR) for i in range(samples(0.25))]
    y = chain(x)
    tail = samples(0.1)
    return round(20.0 * math.log10(max(abs(v) for v in y[-tail:]) / max(abs(v) for v in x[-tail:])), 2)


def dsp_metrics() -> dict:
    tone = [0.9 * math.sin(2.0 * math.pi * 1000.0 * i / SR) for i in range(samples(0.2))]
    squashed = dsp_compressor(tone)

    def reduction(a: float, b: float) -> float:
        return round(20.0 * math.log10(max(map(abs, window(tone, a, b))) / max(map(abs, window(squashed, a, b)))), 2)

    return {
        "eq_gain_db_400": gain_db_at(dsp_eq, 400.0),
        "eq_gain_db_3200": gain_db_at(dsp_eq, 3200.0),
        "eq_gain_db_9000": gain_db_at(dsp_eq, 9000.0),
        "comp_reduction_db_first_2ms": reduction(0.0, 0.002),
        "comp_reduction_db_after_100ms": reduction(0.10, 0.12),
        "saturation_gain_ratio": round(dsp_saturate([0.2])[0] / 0.2, 3),   # >1 代表小訊號被抬起、峰值被削圓
    }


# ---------------------------------------------------------------- Foley（以 Mechanic 層為主體）
def foley_mag_release(s: Synth, buf: list, at: float) -> None:
    place(buf, at, metal_hit(s, [3300, 5100, 7600], 0.006), 0.85)                       # 卡榫按下
    place(buf, at + 0.011, metal_hit(s, [2700, 4400], 0.004, 0.001, 0.028), 0.40)
    place(buf, at + 0.018, scrape(s, 0.115, 1900.0, 7000.0), 0.30)                      # 彈匣沿井壁滑出
    place(buf, at + 0.128, metal_hit(s, [3900, 6800], 0.004, 0.001, 0.024), 0.24)


def foley_mag_seat(s: Synth, buf: list, insert_at: float, slap_at: float) -> None:
    place(buf, insert_at, metal_hit(s, [2600, 4100, 5700], 0.005), 0.50)                # 碰進彈匣井
    run = max(0.04, slap_at - insert_at - 0.016)
    place(buf, insert_at + 0.006, scrape(s, run, 1600.0, 6200.0, 300.0), 0.34)
    place(buf, slap_at, metal_hit(s, [2900, 4600, 6700, 8600], 0.006, 0.0022, 0.04), 1.00)  # 拍底板
    snap = samples(0.016)
    place(buf, slap_at, normalized(times(band(s.noise(snap), 1800.0, 5200.0, 1), envelope(snap, 0.0002, 0.0026))), 0.70)
    place(buf, slap_at + 0.008, metal_hit(s, [3700, 5500, 7900], 0.005, 0.0012, 0.03), 0.85)  # 卡榫咬合


def foley_slide_rack(s: Synth, buf: list, pull_at: float, slam_at: float) -> None:
    """雙段「喀—嚓」：捏住 → 後拉摩擦 → 拉到底「喀」→ 放手彈簧復進 → 撞回定位「嚓」。"""
    place(buf, pull_at - 0.006, metal_hit(s, [3600, 5600], 0.004, 0.001, 0.024), 0.36)
    place(buf, pull_at, scrape(s, 0.085, 2300.0, 7800.0, 520.0), 0.40)
    place(buf, pull_at + 0.088, metal_hit(s, [2900, 4300, 6200, 7900], 0.009), 0.85)
    spring = samples(0.04)
    w = 2.0 * math.pi * 3400.0 / SR
    place(buf, slam_at - 0.035, [math.sin(w * i + 5.0 * math.sin(i * 0.004)) * math.exp(-i / SR / 0.014)
                                 for i in range(spring)], 0.12)
    place(buf, slam_at - 0.030, scrape(s, 0.028, 2800.0, 8200.0, 900.0), 0.34)
    place(buf, slam_at, metal_hit(s, [3100, 4700, 6600, 8800], 0.008, 0.0018, 0.045), 1.00)
    place(buf, slam_at + 0.012, metal_hit(s, [2500, 3900], 0.006, 0.0012, 0.03), 0.40)


def foley_mix(s: Synth, name: str) -> list:
    cue = FOLEY_CUES[name]
    buf = [0.0] * samples(FOLEY_LENGTHS[name])
    if "mag_release" in cue:
        foley_mag_release(s, buf, cue["mag_release"])
    if "mag_slap" in cue:
        foley_mag_seat(s, buf, cue["mag_insert"], cue["mag_slap"])
    if "slide_pull" in cue:
        foley_slide_rack(s, buf, cue["slide_pull"], cue["slide_slam"])
    # Tail：每個撞擊後的少量空氣反射（兩個極短延遲）
    for delay, gain in ((0.0071, 0.10), (0.0133, 0.06)):
        d = samples(delay)
        buf = buf[:d] + [buf[i] + buf[i - d] * gain for i in range(d, len(buf))]
    return buf


def dry_fire_mix(s: Synth) -> list:
    """空倉扣擊：扳機釋放的小喀聲＋撞針打空的鋼質脆響。"""
    buf = [0.0] * samples(0.09)
    place(buf, 0.0, metal_hit(s, [3100, 5200], 0.003, 0.0008, 0.016), 0.45)
    place(buf, 0.021, metal_hit(s, [4200, 6100, 8400], 0.006, 0.0014, 0.04), 1.00)
    return buf


# ---------------------------------------------------------------- 試聽樣本（只套用在 glock19_fire 與全部 Foley 操作音）
# glock19_fire_b／_c、pistol_fire、dry_fire 仍沿用上面的舊配方，使用者確認後再整套改用這裡。
# 禁用事項（實機回報過的成因）：掃頻或調頻振盪器（啾啾雷射聲）、任何高頻孤立正弦脈衝（敲玻璃杯聲）、高 Q 帶通。
SAMPLE_FIRE = "glock19_fire"
SAMPLE_FOLEYS = tuple(FOLEY_CUES)
SAMPLE_SHOT_S = 0.440                         # 主聲波＋延長到 420ms 的空氣尾音，再留 20ms 收乾
SAMPLE_REAR_AT, SAMPLE_HOME_AT = 0.022, 0.045
SAMPLE_BLAST_END = 0.035                      # 初瞬爆炸感（胸腔衝擊＋火藥爆裂）只活在 0~35ms
SAMPLE_SHOT_MIX = {"punch": 0.55, "powder": 0.62, "crack": 1.00, "blast": 1.00, "body": 0.40, "mechanic": 0.60}
SAMPLE_TAIL_START, SAMPLE_TAIL_END = 0.040, 0.420
SAMPLE_TAIL_RATIO = 0.40                      # 尾音初始峰值＝主聲波峰值的 40%（規格 35%~45%）
SAMPLE_TAIL_TAU = 0.095                       # 自然指數衰減：420ms 時約比尾音起點低 35dB
# 換彈 Foley 第五版（清脆鋼鐵聲）：100~450Hz 悶響整段挖掉，能量集中在 2.2k~5.8kHz 的短促寬頻擦撞與卡榫瞬態；
# 每記撞擊連同餘震 45ms 內收乾（高阻尼），餘震是多組非諧波窄帶噪音，沒有任何正弦。
SAMPLE_STEEL_RATIO = 0.30                     # 鋼件餘震（撞擊後 12~40ms）峰值＝撞擊峰值的 30%
SAMPLE_STEEL_START, SAMPLE_STEEL_END = 0.012, 0.040
SAMPLE_HIT_END = 0.045                        # 一記撞擊（含餘震）最長 45ms 收乾
FOLEY_HIGHPASS_HZ = 900.0                     # 三級串接高通（6 階）：450Hz 約 -36dB、200Hz 以下幾乎全滅
FOLEY_SCOOP = (300.0, -12.0)                  # 再挖一刀 300Hz 中低頻（寬 Q 峰值等化，負增益）
FOLEY_BRIGHT_BAND = (2200.0, 5800.0)          # 能量要集中的頻段
# 非諧波鋼鐵共振頻帶（彼此不成整數比；每帶約 ±12% 寬的低 Q 噪音）：(中心 Hz, 增益, 衰減時間常數 秒)
FOLEY_STEEL_BANDS = ((2390.0, 1.00, 0.0085), (3170.0, 0.90, 0.0072), (4130.0, 0.75, 0.0060), (5260.0, 0.55, 0.0050))
# 非諧波鋼鐵共振頻帶（彼此不成整數比；每帶約 ±15% 寬的低 Q 噪音，不是正弦）
STEEL_BANDS = ((930.0, 1.00, 0.038), (1370.0, 0.85, 0.034), (1910.0, 0.70, 0.030), (2630.0, 0.55, 0.026))


def hard_clip(x: list, drive: float) -> list:
    """硬削波：先正規化再放大 drive 倍，超過 ±1 直接切平。"""
    return [max(-1.0, min(1.0, v * drive)) for v in normalized(x)]


def pink(s: Synth, n: int) -> list:
    """粉紅噪音（Paul Kellet 的三極點近似）。"""
    b0 = b1 = b2 = 0.0
    out = []
    for w in s.noise(n):
        b0 = 0.99765 * b0 + w * 0.0990460
        b1 = 0.96300 * b1 + w * 0.2965164
        b2 = 0.57000 * b2 + w * 1.0526913
        out.append(b0 + b1 + b2 + w * 0.1848)
    return out


def gliding_lowpass(x: list, start_s: float, end_s: float, f0: float, f1: float) -> list:
    """空氣吸收：截止頻率隨時間由 f0 等比滑到 f1 的兩極點低通（濾波器的參數在變，訊號本身沒有任何掃頻音）。"""
    out = []
    y1 = y2 = 0.0
    span = max(1e-6, end_s - start_s)
    for i, v in enumerate(x):
        u = min(1.0, max(0.0, (i / SR - start_s) / span))
        a = math.exp(-2.0 * math.pi * f0 * (f1 / f0) ** u / SR)
        y1 = (1.0 - a) * v + a * y1
        y2 = (1.0 - a) * y1 + a * y2
        out.append(y2)
    return out


def peak_in(x: list, a: float, b: float) -> float:
    return max((abs(v) for v in window(x, a, b)), default=0.0)


def thud(s: Synth, lo: float, hi: float, attack_s: float, decay_s: float, order: int = 2) -> list:
    """一段限頻噪音、指數急衰減。濾波器 Q 固定 0.707，沒有任何共鳴峰。"""
    n = samples(decay_s * 5.0)
    return normalized(times(band(s.noise(n), lo, hi, order), envelope(n, attack_s, decay_s, decay_s * 5.0, decay_s)))


def metal_polymer_hit(s: Synth, bright: float = 1.0, body: float = 1.0, edge: float = 0.6,
                      mid: float = 1.0, size: float = 1.0) -> list:
    """鋼件撞聚合物槍身：350~950Hz 的厚實本體＋中頻顆粒＋極短的接觸邊緣。全部是噪音，不含正弦。
    bright 整組上移頻段（滑套用），size 拉長或縮短衰減。"""
    out = [0.0] * samples(0.045 * size)
    place(out, 0.0, thud(s, 350.0 * bright, 950.0 * bright, 0.0004, 0.0062 * size), 0.85 * body)
    place(out, 0.0, thud(s, 1100.0 * bright, 2800.0 * bright, 0.0001, 0.0032 * size, 1), mid)
    place(out, 0.0, thud(s, 2800.0 * bright, 6000.0 * bright, 0.00005, 0.0012, 1), edge)
    return normalized(out)


def latch(s: Synth, buf: list, at: float, gain: float, second_s: float = 0.006, **hit) -> None:
    """一個機械咬合＝兩下相隔數毫秒的撞擊（喀噠）。"""
    place(buf, at, metal_polymer_hit(s, **hit), gain)
    place(buf, at + second_s, metal_polymer_hit(s, **{**hit, "size": hit.get("size", 1.0) * 0.7}), gain * 0.6)


def friction(s: Synth, buf: list, at: float, dur: float, gain: float, lo: float = 600.0, hi: float = 3200.0) -> None:
    """短促的寬頻金屬摩擦（顆粒噪音），接在撞擊前後。"""
    place(buf, at, scrape(s, dur, lo, hi, 600.0), gain)


def steel_click(s: Synth, bright: float = 1.0, size: float = 1.0, body: float = 0.35) -> list:
    """鋼對鋼卡榫瞬態：2.2k~5.8kHz 三段寬頻噪音極短包絡為主體，1.4k~2.2kHz 一點點撐住重量，
    5.8k~8kHz 一點邊緣。總長 ≤ 30ms，衰減時間常數 1.5~4ms。全部是噪音，沒有任何振盪器。"""
    out = [0.0] * samples(0.030 * size)
    b = bright
    place(out, 0.0, thud(s, 1400.0 * b, 2200.0 * b, 0.0002, 0.0030 * size, 1), body)
    place(out, 0.0, thud(s, 2200.0 * b, 3400.0 * b, 0.0001, 0.0040 * size, 1), 1.00)
    place(out, 0.0, thud(s, 3400.0 * b, 4700.0 * b, 0.00008, 0.0030 * size, 1), 0.90)
    place(out, 0.0, thud(s, 4700.0 * b, 5800.0 * b, 0.00005, 0.0022 * size, 1), 0.70)
    place(out, 0.0, thud(s, 5800.0 * b, 8000.0 * b, 0.00003, 0.0012, 1), 0.28)
    return normalized(out)


def steel_latch(s: Synth, buf: list, at: float, gain: float, second_s: float = 0.005, **hit) -> None:
    """機械咬合＝兩下相隔數毫秒的鋼件瞬態（喀噠），第二下較小較短。"""
    place(buf, at, steel_click(s, **hit), gain)
    place(buf, at + second_s, steel_click(s, **{**hit, "size": hit.get("size", 1.0) * 0.6}), gain * 0.55)


def steel_friction(s: Synth, buf: list, at: float, dur: float, gain: float,
                   lo: float = 2200.0, hi: float = 5800.0) -> None:
    """彈匣沿井壁／滑套沿導軌的鋼件擦刮：2.2k~5.8kHz 不規則顆粒噪音（多頻段摩擦，非單頻）。"""
    place(buf, at, scrape(s, dur, lo, hi, 700.0), gain)


def steel_tail(s: Synth, bright: float = 1.0) -> list:
    """高阻尼鋼件微震：四組非諧波窄帶噪音（2.4k~5.3kHz），2ms 長起、5~9ms 時間常數急衰減，
    再補一下 9ms 處的細微二次回彈；撞擊後 SAMPLE_HIT_END（45ms）前收乾。"""
    n = samples(SAMPLE_HIT_END)
    out = [0.0] * n
    for center, gain, tau in FOLEY_STEEL_BANDS:
        f = center * bright
        x = band(s.noise(n), f * 0.88, f * 1.12, 1)
        env = [(1.0 - math.exp(-i / SR / 0.002)) * math.exp(-i / SR / tau) for i in range(n)]
        place(out, 0.0, normalized(times(x, env)), gain)
    place(out, 0.009, thud(s, 2600.0 * bright, 5200.0 * bright, 0.0001, 0.0015, 1), 0.45)
    fade = 0.008
    out = [v * min(1.0, max(0.0, (SAMPLE_HIT_END - i / SR) / fade)) for i, v in enumerate(out)]
    return normalized(out)


def magwell_scrape(name: str) -> list:
    """聚合物彈匣唇對鋼製井口邊緣的極短輕刮：1.8k~5.2kHz 寬頻顆粒噪音（不是單頻、不是掃頻），
    2ms 長起、5ms 時間常數急衰減，20ms 內收乾。用獨立的亂數種子，不改動其他元件的聲音。"""
    s = Synth(SEED + sum(map(ord, name)))
    x = scrape(s, MAGWELL_SCRAPE_DUR, 1800.0, 5200.0, 900.0)
    n = len(x)
    fade = 0.004
    env = [(1.0 - math.exp(-i / SR / 0.002)) * math.exp(-i / SR / 0.005)
           * min(1.0, max(0.0, (MAGWELL_SCRAPE_DUR - i / SR) / fade)) for i in range(n)]
    return normalized(times(x, env))


def foley_filter(x: list) -> list:
    """去掉塑膠悶響：三級 900Hz 高通＋300Hz 寬挖。"""
    for _ in range(3):
        x = biquad(x, "highpass", FOLEY_HIGHPASS_HZ)
    return biquad(x, "peaking", FOLEY_SCOOP[0], 0.7, FOLEY_SCOOP[1])


def steel_ring(s: Synth, bright: float = 1.0) -> list:
    """鋼件高阻尼微震尾音：四組非諧波頻帶（900Hz~2.8kHz）的限頻噪音，撞擊後約 8ms 才長起來
    （撞擊本身蓋住前段），約 13ms 最大、之後各自以 26~38ms 的時間常數衰減；再疊兩下細微的二次機械回彈；
    撞擊後 95ms 收乾。全部是噪音，沒有單一頻率可以「ㄎㄧㄣ」。"""
    n = samples(SAMPLE_STEEL_END + 0.002)
    out = [0.0] * n
    for center, gain, tau in STEEL_BANDS:
        f = center * bright
        x = band(s.noise(n), f * 0.85, f * 1.15, 1)
        env = [(1.0 - math.exp(-i / SR / 0.008)) * math.exp(-i / SR / tau) for i in range(n)]
        place(out, 0.0, normalized(times(x, env)), gain)
    for at, gain in ((0.024, 0.55), (0.052, 0.30)):          # 二次回彈：卡榫與彈簧再碰兩下
        place(out, at, thud(s, 900.0 * bright, 2800.0 * bright, 0.0001, 0.0028, 1), gain)
    fade = 0.012
    out = [v * min(1.0, max(0.0, (SAMPLE_STEEL_END - i / SR) / fade)) for i, v in enumerate(out)]
    return normalized(out)


def sample_punch(s: Synth, n: int) -> list:
    """55~140Hz 胸腔衝擊：固定截止的限頻噪音與單一壓力脈衝，35ms 收掉；沒有任何振盪器或滑音。"""
    rumble = band(s.noise(n), 55.0, 140.0, 2)
    rumble = normalized(times(rumble, envelope(n, 0.0008, 0.012, SAMPLE_BLAST_END, 0.012)))
    pulse = [0.0] * n
    for i in range(min(n, samples(0.0045))):
        pulse[i] = math.sin(math.pi * i / samples(0.0045))          # 單一半波，不是週期訊號
    pulse = normalized(biquad(biquad(pulse, "lowpass", 140.0), "highpass", 55.0))
    return normalized(hard_clip([a + 1.2 * b for a, b in zip(rumble, pulse)], 1.8))


def sample_powder(s: Synth, n: int) -> list:
    """200~800Hz 火藥爆裂：粉紅噪音硬削波，給第一瞬間「炸開」的厚度，35ms 收掉。"""
    burst = times(band(pink(s, n), 200.0, 800.0, 2), envelope(n, 0.0003, 0.009, SAMPLE_BLAST_END, 0.010))
    return normalized(band(hard_clip(burst, 3.0), 200.0, 800.0, 1))


def sample_crack(s: Synth, n: int) -> list:
    """「啪」：狄拉克脈衝＋1.5k~9kHz 寬頻白噪音突發，硬削波做出空氣撕裂感；只活在前 12ms。"""
    burst = times(biquad(s.noise(n), "highpass", 1500.0), envelope(n, 0.00002, 0.0085, 0.012, 0.002))
    burst = normalized(burst)
    for i, v in enumerate((3.0, -2.4, 1.2, -0.6)):
        burst[i] += v
    clipped = hard_clip(burst, 5.0)
    return normalized(biquad(biquad(clipped, "highpass", 1500.0), "lowpass", 9000.0))


def sample_blast(s: Synth, n: int) -> list:
    """火藥引爆與破空：2.5k~8kHz 寬頻噪音硬削波，比 Crack 撐得久（約 45ms），無任何音高。"""
    burst = times(band(s.noise(n), 2500.0, 8000.0, 1), envelope(n, 0.0001, 0.018, 0.050, 0.014))
    return normalized(band(hard_clip(burst, 4.0), 2300.0, 8500.0, 1))


def sample_body(s: Synth, n: int) -> list:
    """「轟」：粉紅噪音突發硬削波，寬頻、無音高。"""
    burst = times(band(pink(s, n), 300.0, 5000.0, 1), envelope(n, 0.0004, 0.016, 0.070, 0.020))
    return normalized(hard_clip(burst, 3.5))


def sample_mechanic(s: Synth, n: int) -> list:
    """滑套兩記鋼鐵撞擊：後座到底與復進閉鎖。"""
    out = [0.0] * n
    latch(s, out, SAMPLE_REAR_AT, 1.00, 0.0025, bright=1.5, edge=0.6, size=0.45)
    latch(s, out, SAMPLE_HOME_AT, 0.85, 0.0020, bright=1.8, edge=0.6, size=0.40)
    return normalized(out)


def sample_tail(s: Synth, n: int, dry: list) -> list:
    """子彈破空與地形擴散（40~420ms）：爆震本體的多次不等距反射＋稀薄的粉紅噪音空氣聲，
    整體自然指數衰減，並以隨時間下滑的低通（6.5kHz → 700Hz）模擬空氣吸收高頻。"""
    out = [0.0] * n
    taps = ((0.040, 1.00), (0.0527, 0.86), (0.0689, 0.74), (0.0893, 0.66), (0.1137, 0.55), (0.1441, 0.45),
            (0.1789, 0.36), (0.2213, 0.27), (0.2689, 0.20), (0.3251, 0.14), (0.3797, 0.10))
    for delay, gain in taps:
        place(out, delay, dry, gain)
    air = [0.0] * n
    place(air, SAMPLE_TAIL_START, band(pink(s, n), 250.0, 6000.0, 1), 1.0)
    out = [a + 0.55 * b for a, b in zip(normalized(out), normalized(air))]
    env = []
    for i in range(n):
        t = i / SR - SAMPLE_TAIL_START
        if t < 0.0:
            env.append(0.0)
            continue
        fade = min(1.0, (SAMPLE_TAIL_END - SAMPLE_TAIL_START - t) / 0.020) if t > 0 else 0.0
        env.append(min(1.0, t / 0.003) * math.exp(-t / SAMPLE_TAIL_TAU) * max(0.0, fade))
    out = gliding_lowpass(times(out, env), SAMPLE_TAIL_START, SAMPLE_TAIL_END, 6500.0, 700.0)
    return normalized(out)


def sample_shot_layers(s: Synth) -> dict:
    n = samples(SAMPLE_SHOT_S)
    layers = {
        "punch": sample_punch(s, n),
        "powder": sample_powder(s, n),
        "crack": sample_crack(s, n),
        "blast": sample_blast(s, n),
        "body": sample_body(s, n),
        "mechanic": sample_mechanic(s, n),
    }
    dry = [0.0] * n
    for name in ("crack", "blast", "body", "powder"):
        place(dry, 0.0, layers[name], SAMPLE_SHOT_MIX[name])
    head = window(dry, 0.0, 0.060)
    layers["tail"] = convolution_tail(head, n) if USE_PEDALBOARD else sample_tail(s, n, head)
    return layers


def sample_shot_master(layers: dict) -> tuple:
    """主聲波：低中頻（胸腔衝擊＋火藥爆裂＋本體＋滑套）先硬削波，爆裂聲之後才疊上去（避免被低頻壓扁），
    再硬削一次拉高密度。尾音在削波之後才依主聲波峰值的固定比例疊入，比例不會被削波吃掉。
    回傳 (成品, 尾音實際佔主聲波峰值的比例)。"""
    high = ("crack", "blast")
    main_layers = {k: v for k, v in layers.items() if k not in high and k != "tail"}
    low = hard_clip(mix(main_layers, SAMPLE_SHOT_MIX), 1.6)
    out = [0.95 * a + 1.5 * b + 1.2 * c for a, b, c in zip(low, layers["crack"], layers["blast"])]
    main = biquad(biquad(hard_clip(out, 2.4), "highpass", 45.0), "highpass", 45.0)
    if USE_PEDALBOARD:                        # 壓縮限幅加強衝擊感（定義在檔尾 pedalboard 區塊）
        main = pb_impact(main)
    main_peak = max(abs(v) for v in main)
    tail = [v * SAMPLE_TAIL_RATIO * main_peak for v in layers["tail"]]
    return [a + b for a, b in zip(main, tail)], round(max(abs(v) for v in tail) / main_peak, 4)


def sample_foley_mix(s: Synth, name: str) -> tuple:
    """回傳 (撞擊與摩擦的乾聲, 要掛鋼件餘震的主要撞擊 [(秒, 亮度)])。第五版：全部改用鋼對鋼元件。"""
    cue = FOLEY_CUES[name]
    buf = [0.0] * samples(FOLEY_LENGTHS[name])
    rings = []
    if "mag_release" in cue:      # 按卡榫退彈匣：卡榫喀噠 → 彈匣沿井壁擦出 → 離井口輕碰
        at = cue["mag_release"]
        steel_latch(s, buf, at, 0.80, 0.006, size=0.9)
        steel_friction(s, buf, at + 0.020, 0.055, 0.20)
        steel_latch(s, buf, at + 0.128, 0.38, 0.006, size=0.7, bright=1.05)
        rings += [(at, 1.0), (at + 0.128, 1.05)]
    if "mag_slap" in cue:         # 插入新彈匣：側緣輕刮井口 → 碰到井口 → 擦入 → 拍到底（最重的一下）→ 卡榫咬合
        place(buf, cue["mag_insert"] - MAGWELL_SCRAPE_LEAD, magwell_scrape(name), MAGWELL_SCRAPE_GAIN)
        steel_latch(s, buf, cue["mag_insert"], 0.50, 0.005, size=0.8)
        run = max(0.04, cue["mag_slap"] - cue["mag_insert"] - 0.060)
        steel_friction(s, buf, cue["mag_insert"] + 0.028, run, 0.16)
        at = cue["mag_slap"]
        steel_latch(s, buf, at, 1.00, 0.0045, size=1.25, body=0.55, bright=0.96)
        steel_latch(s, buf, at + 0.019, 0.55, 0.004, size=0.7, bright=1.08)
        rings += [(cue["mag_insert"], 1.0), (at, 0.96)]
    if "slide_slam" in cue:       # 上膛／滑套釋放：整組再亮一些、邊緣更利
        pull, slam = cue["slide_pull"], cue["slide_slam"]
        steel = {"bright": 1.12, "body": 0.20}
        steel_latch(s, buf, pull, 0.36, 0.004, size=0.5, **steel)
        steel_friction(s, buf, pull + 0.012, 0.070, 0.20, 2600.0, 6200.0)
        steel_latch(s, buf, pull + 0.088, 0.84, 0.004, size=0.85, **steel)
        steel_friction(s, buf, slam - 0.024, 0.024, 0.22, 2800.0, 6400.0)
        steel_latch(s, buf, slam, 1.00, 0.0030, size=1.0, **steel)
        steel_latch(s, buf, slam + 0.020, 0.26, 0.004, size=0.6, **steel)
        rings += [(pull + 0.088, 1.12), (slam, 1.12)]
    return buf, rings


def sample_foley_master(s: Synth, name: str) -> tuple:
    """乾聲先去悶響、硬削波；鋼件餘震在削波之後依「該次撞擊的削波後峰值 × SAMPLE_STEEL_RATIO」疊入，
    比例不會被削波改掉。回傳 (成品, 主要撞擊時間)。"""
    dry, rings = sample_foley_mix(s, name)
    x0 = hard_clip(foley_filter(dry), 2.4)
    clips, gains = [], []
    for at, bright in rings:
        ring = steel_tail(s, bright)
        late = max(abs(v) for v in ring[samples(SAMPLE_STEEL_START):])
        clips.append(ring)
        gains.append(SAMPLE_STEEL_RATIO * peak_in(x0, at, at + 0.008) / late)
    hits = sorted(at for at, _ in rings)
    solo = {at for at in hits if not any(at < b <= at + SAMPLE_HIT_END for b in hits)}
    for _ in range(4):            # 以成品實測比例，迭代校正到目標
        x = list(x0)
        for (at, _), ring, g in zip(rings, clips, gains):
            place(x, at, ring, g)
        x = foley_filter(x)
        for i, (at, _) in enumerate(rings):
            if at in solo:
                r = peak_in(x, at + SAMPLE_STEEL_START, at + SAMPLE_STEEL_END) / max(1e-9, peak_in(x, at, at + 0.008))
                gains[i] *= min(1.6, max(0.6, SAMPLE_STEEL_RATIO / max(1e-6, r)))
    return normalized(x), sorted(solo)


def tonality(x: list) -> float:
    """哨音指標：把響亮的 23ms 音框逐一做頻譜，取 600Hz 以上單一窄峰（±1 格）佔該音框能量的最大比例。
    持續的單音接近 1，寬頻撞擊與噪音很低。"""
    size = 1024
    frames = [x[i:i + size] for i in range(0, len(x) - size + 1, size // 2)]
    energy = [sum(v * v for v in f) for f in frames]
    worst = 0.0
    for f, e in zip(frames, energy):
        if e < max(energy) * 0.02:
            continue
        hann = [v * (0.5 - 0.5 * math.cos(2.0 * math.pi * i / size)) for i, v in enumerate(f)]
        power = [abs(c) ** 2 for c in fft(hann)[:size // 2]]
        total = sum(power)
        low = int(600 * size / SR)
        worst = max(worst, max(sum(power[k - 1:k + 2]) for k in range(low, size // 2 - 1)) / total)
    return round(worst, 4)


def sample_shot_metrics(x: list) -> dict:
    rms = lambda seg: math.sqrt(sum(v * v for v in seg) / len(seg))
    return {
        **shot_metrics(x),
        "head_share_3500_10000": spectrum_share(window(x, 0.0, 0.012), 3500, 10000),
        "share_70_180": spectrum_share(x, 70, 180),
        "share_above_2000": spectrum_share(x, 2000, SR / 2),
        "rms_first_60ms": round(rms(window(x, 0.0, 0.060)), 4),
        "tonality": tonality(x),
        # 初瞬爆炸感（0~35ms）的三段頻帶
        "blast_share_55_140": spectrum_share(window(x, 0.0, SAMPLE_BLAST_END), 55, 140),
        "blast_share_200_800": spectrum_share(window(x, 0.0, SAMPLE_BLAST_END), 200, 800),
        "blast_share_1500_9000": spectrum_share(window(x, 0.0, SAMPLE_BLAST_END), 1500, 9000),
        # 尾音：60ms 之後主聲波已收，量到的就是尾音；高頻逐段變少＝空氣吸收
        "tail_rms_100_200_db": round(20.0 * math.log10(max(1e-9, rms(window(x, 0.10, 0.20)) / rms(window(x, 0.0, 0.060)))), 2),
        "tail_rms_300_400_db": round(20.0 * math.log10(max(1e-9, rms(window(x, 0.30, 0.40)) / rms(window(x, 0.0, 0.060)))), 2),
        "tail_centroid_80_160_hz": centroid(window(x, 0.08, 0.16)),
        "tail_centroid_280_400_hz": centroid(window(x, 0.28, 0.40)),
    }


def centroid(x: list) -> float:
    """頻譜重心（Hz）：數字越大聽起來越亮、音高感越高。"""
    spec = fft(x)
    n = len(spec)
    power = [abs(spec[k]) ** 2 for k in range(n // 2 + 1)]
    return round(sum(k * SR / n * p for k, p in enumerate(power)) / max(1e-20, sum(power)), 1)


def sample_foley_metrics(x: list, name: str, hits: list) -> dict:
    cue = FOLEY_CUES[name]
    peak = max(abs(v) for v in x)
    lo, hi = FOLEY_BRIGHT_BAND
    # 鋼件餘震：每次主要撞擊後 12~40ms 的峰值／撞擊本身 8ms 內的峰值；50~70ms 的殘量（含摩擦聲）
    ratios = [peak_in(x, at + SAMPLE_STEEL_START, at + SAMPLE_STEEL_END) / max(1e-9, peak_in(x, at, at + 0.008))
              for at in hits]
    decay = [20.0 * math.log10(max(1e-6, peak_in(x, at + 0.050, at + 0.070)) / max(1e-9, peak_in(x, at, at + 0.008)))
             for at in hits]
    ring = []
    for at in hits:
        ring += window(x, at + SAMPLE_STEEL_START, at + SAMPLE_STEEL_END)
    out = {
        "share_100_450": spectrum_share(x, 100, 450),
        "share_2200_5800": spectrum_share(x, lo, hi),
        "share_350_950": spectrum_share(x, 350, 950),
        "share_above_5800": spectrum_share(x, hi, SR / 2),
        "share_above_5000": spectrum_share(x, 5000, SR / 2),
        "tonality": tonality(x),
        "steel_tail_ratio_min": round(min(ratios), 4),
        "steel_tail_ratio_max": round(max(ratios), 4),
        "hit_decay_50_70ms_db_max": round(max(decay), 2),
        "steel_tail_share_2200_5800": spectrum_share(ring, lo, hi),
        "steel_tail_tonality": tonality(ring),
    }
    if "mag_slap" in cue:
        slap = cue["mag_slap"]
        out["centroid_mag_hz"] = centroid(window(x, slap, slap + 0.045))
        if "slide_slam" in cue:
            out["centroid_slide_hz"] = centroid(window(x, cue["slide_slam"], cue["slide_slam"] + 0.045))
        else:                      # 拍彈匣之後必須安靜：沒有任何上膛聲
            rest = window(x, slap + 0.100, len(x) / SR)
            out["after_slap_peak_db"] = round(20.0 * math.log10(max(1e-6, max(abs(v) for v in rest)) / peak), 2)
    return out


# ---------------------------------------------------------------- 開鏡瞬間金屬輕碰（glock19_ads_in）
# 瞄具座／背帶環的「喀噠」：15~25ms、高阻尼、能量集中 2.4k~4.8kHz，不含布料摩擦與悶響，無尾音。
ADS_TICK = "glock19_ads_in"
ADS_TICK_LEN_S = 0.022                        # 全長 22ms（含 4ms 收尾）
ADS_TICK_BAND = (2400.0, 4800.0)
ADS_TICK_PEAK_RATIO = 0.10                    # 峰值＝開火樣本峰值（0.92）的 10%（規格 8%~12%）
ADS_TICK_FIRE_PEAK = 0.92


def ads_tick_mix(s: Synth) -> list:
    """兩下極短鋼件瞬態（喀 → 4.5ms 後較小的噠），各自只有限頻噪音、1~2ms 時間常數急衰減，
    之後三級 2.4kHz 高通＋三級 4.8kHz 低通（Q 0.707，無共鳴峰）切掉頻段外能量。沒有任何振盪器。"""
    lo, hi = ADS_TICK_BAND
    n = samples(ADS_TICK_LEN_S)
    out = [0.0] * n
    for at, gain, tau, f_lo, f_hi in ((0.0, 1.00, 0.0018, 2600.0, 4200.0),
                                      (0.0045, 0.55, 0.0012, 3000.0, 4600.0)):
        m = samples(tau * 6.0)
        hit = times(band(s.noise(m), f_lo, f_hi, 1), envelope(m, 0.00005, tau, tau * 6.0, tau))
        place(out, at, normalized(hit), gain)
    for _ in range(3):
        out = biquad(biquad(out, "highpass", lo), "lowpass", hi)
    fade = 0.004                              # 收尾：最後 4ms 線性歸零，確保 22ms 內完全收乾
    end = ADS_TICK_LEN_S
    return [v * min(1.0, max(0.0, (end - i / SR) / fade)) for i, v in enumerate(out)]


def generate_ads_tick() -> dict:
    """只產生 glock19_ads_in.ogg，不碰其他任何音效檔與量測檔。"""
    x = ads_tick_mix(Synth(SEED + 300))
    peak = ADS_TICK_FIRE_PEAK * ADS_TICK_PEAK_RATIO
    info = write_ogg(ADS_TICK, x, peak, fade_out_s=0.002)
    lo, hi = ADS_TICK_BAND
    x = normalized(x)
    metrics = {"length_ms": round(len(x) / SR * 1000.0, 2), "active_span_ms": active_span_ms(x, 0.03),
               "share_2400_4800": spectrum_share(x, lo, hi), "share_below_1500": spectrum_share(x, 0, 1500),
               "peak_ratio_to_fire": round(info["decoded_peak"] / ADS_TICK_FIRE_PEAK, 4), **info}
    print(f"Generated {ADS_TICK}.ogg: {metrics}")
    return metrics


# ---------------------------------------------------------------- scipy＋pedalboard 母帶管線（選用）
# 只作用在開火樣本 glock19_fire：主聲波「壓縮 → 補償增益 → 限幅」把起爆後的主體推密、峰值鎖住；
# 尾音改成「乾聲前 60ms ⊛ 程式生成的空間脈衝響應」。IR 全部由固定種子的噪音與延遲線算出，零版權、不下載任何檔案。
USE_PEDALBOARD = HAVE_PEDALBOARD
PB_COMPRESSOR = {"threshold_db": -18.0, "ratio": 4.0, "attack_ms": 4.0, "release_ms": 70.0}  # 4ms 慢啟動：起爆瞬態先通過
PB_MAKEUP_DB = 5.0
PB_LIMITER = {"threshold_db": -1.0, "release_ms": 40.0}
IR_SEED = SEED + 500
# 早期反射（秒, 增益）：地面、牆面、遠處地形，不等距避免梳狀濾波的音高感
IR_EARLY = ((0.040, 1.00), (0.0527, 0.80), (0.0689, 0.66), (0.0893, 0.55), (0.1137, 0.44), (0.1441, 0.34),
            (0.1789, 0.26), (0.2213, 0.19), (0.2689, 0.13), (0.3251, 0.09), (0.3797, 0.06))
IR_DIFFUSE_GAIN = 0.02                        # 擴散殘響峰值（早期反射首記＝1）；調大會讓尾音帶音高感（實測 0.14 時哨音指標超標）
IR_DIFFUSE_BAND = (250.0, 6000.0)


def pb_impact(x: list) -> list:
    """pedalboard：Compressor → Gain → Limiter（加強開火衝擊感、把峰值鎖在 -1dBFS 內）。"""
    a = np.asarray(normalized(x), dtype=np.float32)[np.newaxis, :]
    board = pb.Pedalboard([pb.Compressor(**PB_COMPRESSOR), pb.Gain(gain_db=PB_MAKEUP_DB), pb.Limiter(**PB_LIMITER)])
    return board(a, SR, reset=True)[0].astype(float).tolist()


def space_ir(n: int) -> "np.ndarray":
    """程式生成的空間脈衝響應：40ms 起的不等距早期反射（隨機極性、±0.3ms 抖動）
    ＋寬頻擴散噪音（3ms 長起、SAMPLE_TAIL_TAU 指數衰減）。"""
    rng = np.random.default_rng(IR_SEED)
    ir = np.zeros(n)
    for delay, gain in IR_EARLY:
        jitter = 0.0 if delay == IR_EARLY[0][0] else rng.uniform(-0.0003, 0.0003)
        k = int(round((delay + jitter) * SR))
        if k < n:
            ir[k] += gain * (1.0 if delay == IR_EARLY[0][0] else rng.choice((-1.0, 1.0)))
    t = np.arange(n) / SR - SAMPLE_TAIL_START
    sos = sps.butter(2, IR_DIFFUSE_BAND, btype="bandpass", fs=SR, output="sos")
    diffuse = sps.sosfilt(sos, rng.standard_normal(n))
    env = np.where(t < 0.0, 0.0, (1.0 - np.exp(-np.maximum(t, 0.0) / 0.003)) * np.exp(-np.maximum(t, 0.0) / SAMPLE_TAIL_TAU))
    diffuse *= env
    diffuse *= IR_DIFFUSE_GAIN / max(1e-12, np.max(np.abs(diffuse)))
    return ir + diffuse


def convolution_tail(head: list, n: int) -> list:
    """尾音（40~420ms）：乾聲卷積空間 IR，再以 6.5kHz → 700Hz 下滑低通模擬空氣吸收、420ms 前收乾。"""
    wet = sps.fftconvolve(np.asarray(head, dtype=float), space_ir(n))[:n]
    t = np.arange(n) / SR
    wet[t < SAMPLE_TAIL_START] = 0.0
    wet *= np.clip((SAMPLE_TAIL_END - t) / 0.020, 0.0, 1.0)
    out = gliding_lowpass(wet.tolist(), SAMPLE_TAIL_START, SAMPLE_TAIL_END, 6500.0, 700.0)
    return normalized(out)


def import_targets() -> set:
    """raw_audio/import.json 裡啟用中的匯入目標：generate() 不可覆蓋這些 .ogg。"""
    if not IMPORT_FILE.is_file():
        return set()
    cfg = json.loads(IMPORT_FILE.read_text(encoding="utf-8"))
    return {c["target"] for c in cfg.get("clips", []) if c.get("enabled", False)}


# ---------------------------------------------------------------- 主程式
def generate(skip: set | None = None) -> dict:
    """重新產生全部 Glock 音效。skip（預設＝import.json 啟用中的匯入目標）裡的 .ogg 不寫入，量測值沿用舊檔。"""
    skip = import_targets() if skip is None else set(skip)
    old = json.loads(METRICS_FILE.read_text(encoding="utf-8")) if METRICS_FILE.is_file() else {}
    metrics = {"dsp": dsp_metrics(), "pipeline": "pedalboard" if USE_PEDALBOARD else "stdlib"}
    for index, (name, pitch, volume, rear_at, home_at, tail_s) in enumerate(FIRE_VARIANTS):
        s = Synth(SEED + index)
        layers = shot_layers(s, pitch, rear_at, home_at, tail_s)
        shot = process(mix(layers, SHOT_MIX), drive=2.2)
        shot = normalized(shot, 0.80 * volume)
        if name in skip:
            metrics[name] = old.get(name, {})
        else:
            info = write_ogg(name, shot, 0.80 * volume)
            metrics[name] = {**shot_metrics(shot), **info, "layers": layer_metrics(layers)}
        if index == 0 and "pistol_fire" not in skip:
            metrics["pistol_fire"] = write_ogg("pistol_fire", shot, 0.80)   # 其他手槍沿用舊配方
        if name == SAMPLE_FIRE and name not in skip:                        # 試聽樣本覆蓋舊檔
            layers = sample_shot_layers(Synth(SEED + index))
            shot, tail_ratio = sample_shot_master(layers)
            shot = normalized(shot, 0.92)
            info = write_ogg(name, shot, 0.92)
            metrics[name] = {**sample_shot_metrics(shot), **info, "tail_to_main_peak": tail_ratio,
                             "layers": layer_metrics(layers)}

    for index, name in enumerate(FOLEY_CUES):
        s = Synth(SEED + 100 + index)
        hits = []
        if name in skip:                      # 外部匯入素材：不覆蓋，量測值沿用 import_foley.py 寫的
            metrics[name] = old.get(name, {})
            print(f"Skipped {name}.ogg (imported)")
            continue
        if name in SAMPLE_FOLEYS:
            x, hits = sample_foley_master(s, name)
        else:
            x = normalized(process(foley_mix(s, name), drive=1.5))
        info = write_ogg(name, x, 0.86)
        entry = {"share_below_400": spectrum_share(x, 0, 400), "share_300_500": spectrum_share(x, 300, 500),
                 "share_2500_9000": spectrum_share(x, 2500, 9000),
                 "share_2200_7500": spectrum_share(x, 2200, 7500), **info}
        if "mag_slap" in FOLEY_CUES[name]:
            at = FOLEY_CUES[name]["mag_slap"]
            seg = window(x, at, at + 0.045)
            entry["slap_share_below_700"] = spectrum_share(seg, 0, 700)
            entry["slap_share_2500_9000"] = spectrum_share(seg, 2500, 9000)
        if name in SAMPLE_FOLEYS:
            entry.update(sample_foley_metrics(x, name, hits))
        metrics[name] = entry

    if "dry_fire" in skip:
        metrics["dry_fire"] = old.get("dry_fire", {})
    else:
        dry = normalized(process(dry_fire_mix(Synth(SEED + 200)), drive=1.4))
        metrics["dry_fire"] = {"share_2500_9000": spectrum_share(dry, 2500, 9000), **write_ogg("dry_fire", dry, 0.72)}
    for name in ("pistol_fire",):
        if name in skip:
            metrics[name] = old.get(name, {})

    METRICS_FILE.write_text(json.dumps(metrics, indent=2) + "\n", encoding="utf-8")
    CUES_FILE.write_text(json.dumps(FOLEY_CUES, indent=2) + "\n", encoding="utf-8")
    print(f"Generated Glock 17 fire variants, foley and dry fire ({metrics['pipeline']} pipeline; skipped: {sorted(skip)}).")
    return metrics


def parse_skip(argv: list) -> set | None:
    """--skip a,b,c 額外跳過；會與 import.json 的匯入目標合併。"""
    if "--skip" not in argv:
        return None
    extra = argv[argv.index("--skip") + 1] if argv.index("--skip") + 1 < len(argv) else ""
    return import_targets() | {x.strip() for x in extra.split(",") if x.strip()}


if __name__ == "__main__":
    import sys
    if "--stdlib" in sys.argv:            # 強制用舊的純標準函式庫管線
        USE_PEDALBOARD = False
    if "--ads-tick-only" in sys.argv:     # 只產生開鏡喀噠聲，其他 .ogg 完全不動
        generate_ads_tick()
    else:
        generate(parse_skip(sys.argv))
        if ADS_TICK not in import_targets():
            generate_ads_tick()
