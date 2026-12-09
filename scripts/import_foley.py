#!/usr/bin/env python3
"""
檔案: import_foley.py
目的: 把外部錄製（或有授權）的 Foley 素材匯入成遊戲用的單聲道 .ogg，取代 glock_acoustics.py 的合成音。

流程（每個 target）：
  1. 讀 raw_audio/import.json 的 clips（只處理 enabled: true）。
  2. 每層素材用 soundfile 讀 .wav（其他格式或讀不到時改用 ffmpeg 解碼），混成單聲道、重採樣到 44100Hz。
  3. 找出撞擊瞬間（onset），對齊 glock_acoustics.FOLEY_CUES／m416_acoustics.M416_CUES 的動作時間點（開火用 start＝0 秒）；
     M416 換彈（m416_reload_*）遊戲裡以音高 0.741 播放，素材先預先加速 1.35 倍（onset_ms、trim_ms 照原素材填）；
     撞擊前最多留 20ms 前導（2ms 淡入），可用 trim_ms 截短。
  4. 母帶：4 階 Butterworth 低頻切除 → pedalboard 寬 Q 峰值 EQ（預設 3.5kHz、Q 0.6，涵蓋 2~5kHz 金屬清脆度）
     → 可選 4 階 7kHz 低通壓嘶聲 → 正規化到指定峰值。全部是寬頻濾波，不做任何窄帶或單頻增強。
  5. 經 glock_acoustics.write_ogg 壓成 Ogg Vorbis（單聲道 44100Hz，需要 ffmpeg），
     並把量測值（source: imported）合併寫進 assets_src/audio_metrics.json（M416 寫進 m416_audio_metrics.json）供測試檢查。

需要：numpy、scipy、soundfile、pedalboard（scripts/requirements-audio.txt）與 ffmpeg。
執行： py scripts/import_foley.py            （全部啟用中的 target）
       py scripts/import_foley.py --only reload_empty
       py scripts/import_foley.py --dry-run  （只量測、不寫檔）
匯入後再跑 glock_acoustics.py 不會覆蓋這些檔（generate() 會讀 import.json 跳過）。
"""

import json
import subprocess
import sys
from pathlib import Path

import numpy as np
import scipy.signal as sps
import soundfile as sf
import pedalboard as pb

sys.path.insert(0, str(Path(__file__).resolve().parent))
import glock_acoustics as ga  # noqa: E402
import m416_acoustics as m4  # noqa: E402

SR = ga.SR
RAW_DIR = ga.ROOT / "raw_audio"
PRE_ROLL_S = 0.020                 # 撞擊前最多保留的前導
FADE_IN_S = 0.002
FADE_OUT_S = 0.005
ONSET_RATIO = 0.30
FIRE_TARGETS = {ga.SAMPLE_FIRE: ga.SAMPLE_SHOT_S, **m4.FIRE_LENGTHS}


# ---------------------------------------------------------------- 讀檔
def load_mono(path: Path) -> np.ndarray:
    """讀成 44100Hz 單聲道 float64；soundfile 讀不了的格式交給 ffmpeg。"""
    try:
        data, rate = sf.read(str(path), dtype="float64", always_2d=True)
        mono = data.mean(axis=1)
    except RuntimeError:
        raw = subprocess.run([ga.find_ffmpeg(), "-v", "error", "-i", str(path), "-ac", "1", "-ar", str(SR),
                              "-f", "f32le", "-"], check=True, capture_output=True).stdout
        return np.frombuffer(raw, dtype="<f4").astype(np.float64)
    if rate != SR:
        g = np.gcd(int(rate), SR)
        mono = sps.resample_poly(mono, SR // g, int(rate) // g)
    return mono


def onset_index(x: np.ndarray) -> int:
    peak = np.max(np.abs(x))
    if peak <= 1e-9:
        raise ValueError("素材是靜音")
    return int(np.argmax(np.abs(x) >= peak * ONSET_RATIO))


def cue_time(target: str, cue: str) -> float:
    if cue == "start":
        return 0.0
    cues = m4.M416_CUES.get(target) or ga.FOLEY_CUES.get(target, {})
    if cue not in cues:
        raise KeyError(f"{target} 沒有動作時間點 {cue}（可用：start、{', '.join(cues)}）")
    return cues[cue]


def target_length(target: str) -> float:
    if target in FIRE_TARGETS:
        return FIRE_TARGETS[target]
    if target in ga.FOLEY_LENGTHS:
        return ga.FOLEY_LENGTHS[target]
    if target in m4.RELOAD_LENGTHS:
        return m4.RELOAD_LENGTHS[target]
    raise KeyError(f"不支援的 target：{target}")


def place_layer(buf: np.ndarray, target: str, layer: dict) -> None:
    comp = m4.PLAYBACK_COMP.get(target, 1.0)      # 遊戲播放音高的倒數：素材先加速，播放時才回到原速
    x = m4.resample_for_playback(load_mono(RAW_DIR / layer["file"]), comp)
    onset = int(round(layer["onset_ms"] / comp / 1000.0 * SR)) if layer.get("onset_ms") is not None else onset_index(x)
    start = max(0, onset - int(PRE_ROLL_S / comp * SR))
    end = len(x) if layer.get("trim_ms") is None else min(len(x), onset + int(layer["trim_ms"] / comp / 1000.0 * SR))
    clip = x[start:end].copy()
    if start > 0:                               # 被裁掉前段才需要淡入
        n = min(len(clip), int(FADE_IN_S * SR))
        clip[:n] *= np.linspace(0.0, 1.0, n)
    if end < len(x):
        n = min(len(clip), int(FADE_OUT_S * SR))
        clip[-n:] *= np.linspace(1.0, 0.0, n)
    clip *= 10.0 ** (layer.get("gain_db", 0.0) / 20.0)
    at = int(round(cue_time(target, layer["cue"]) * SR)) - (onset - start)
    lo = max(0, -at)
    hi = min(len(clip), len(buf) - at)
    if hi > lo:
        buf[at + lo: at + hi] += clip[lo:hi]


# ---------------------------------------------------------------- 母帶
def master(x: np.ndarray, cfg: dict, comp: float = 1.0) -> np.ndarray:
    """comp：素材已預先加速的倍率，濾波頻率跟著乘上去（玩家聽到的仍是設定值）。"""
    hp = sps.butter(4, cfg.get("highpass_hz", 250.0) * comp, btype="highpass", fs=SR, output="sos")
    x = sps.sosfilt(hp, x)
    p = cfg.get("presence", {})
    board = pb.Pedalboard([pb.PeakFilter(cutoff_frequency_hz=p.get("freq_hz", 3500.0) * comp,
                                         gain_db=p.get("gain_db", 4.0), q=p.get("q", 0.6))])
    x = board(x.astype(np.float32)[np.newaxis, :], SR, reset=True)[0].astype(np.float64)
    if cfg.get("lowpass_hz"):
        lp = sps.butter(4, min(cfg["lowpass_hz"] * comp, SR * 0.45), btype="lowpass", fs=SR, output="sos")
        x = sps.sosfilt(lp, x)
    peak = np.max(np.abs(x))
    return x / peak if peak > 1e-9 else x


# ---------------------------------------------------------------- 量測（定義與 glock_acoustics 相同，改用 numpy）
def share(x: np.ndarray, lo: float, hi: float) -> float:
    n = 1 << max(0, int(np.ceil(np.log2(max(1, len(x))))))
    power = np.abs(np.fft.rfft(x, n)) ** 2
    freqs = np.arange(len(power)) * SR / n
    return round(float(power[(freqs >= lo) & (freqs < hi)].sum() / max(power.sum(), 1e-20)), 4)


def centroid(x: np.ndarray) -> float:
    n = 1 << max(0, int(np.ceil(np.log2(max(1, len(x))))))
    power = np.abs(np.fft.rfft(x, n)) ** 2
    freqs = np.arange(len(power)) * SR / n
    return round(float((freqs * power).sum() / max(power.sum(), 1e-20)), 1)


def tonality(x: np.ndarray) -> float:
    size = 1024
    frames = [x[i:i + size] for i in range(0, len(x) - size + 1, size // 2)]
    if not frames:
        return 0.0
    energy = [float(np.sum(f * f)) for f in frames]
    hann = 0.5 - 0.5 * np.cos(2.0 * np.pi * np.arange(size) / size)
    low = int(600 * size / SR)
    worst = 0.0
    for f, e in zip(frames, energy):
        if e < max(energy) * 0.02:
            continue
        power = np.abs(np.fft.fft(f * hann)[:size // 2]) ** 2
        k = np.arange(low, size // 2 - 1)
        triple = power[k - 1] + power[k] + power[k + 1]
        worst = max(worst, float(triple.max() / power.sum()))
    return round(worst, 4)


def win(x: np.ndarray, a: float, b: float) -> np.ndarray:
    seg = x[int(SR * a): int(SR * b)]
    return seg if len(seg) else np.zeros(1)


def m416_metrics(target: str, x: np.ndarray) -> dict:
    """M416 匯入素材：頻段換算成玩家聽到的 Hz（m416_acoustics.share 的 k）。"""
    k = m4.PLAYBACK_COMP.get(target, 1.0)
    m = {"source": "imported", "length_s": round(len(x) / SR, 4), "tonality": tonality(x),
         "share_100_450": m4.share(x, 100, 450, k), "share_350_950": m4.share(x, 350, 950, k),
         "share_2200_5800": m4.share(x, 2200, 5800, k), "share_above_2000": m4.share(x, 2000, SR / 2, k)}
    if target in FIRE_TARGETS:
        peak = np.max(np.abs(x))
        m["attack_ms"] = round(float(np.argmax(np.abs(x) >= peak * 0.7)) / SR * 1000.0, 3)
        m["rms_first_60ms"] = round(float(np.sqrt(np.mean(win(x, 0.0, 0.060) ** 2))), 4)
    return m


def metrics_for(target: str, x: np.ndarray) -> dict:
    if target in m4.TARGETS:
        return m416_metrics(target, x)
    m = {"source": "imported", "length_s": round(len(x) / SR, 4), "tonality": tonality(x),
         "share_below_400": share(x, 0, 400), "share_100_450": share(x, 100, 450), "share_350_950": share(x, 350, 950),
         "share_2200_5800": share(x, 2200, 5800), "share_above_5800": share(x, 5800, SR / 2)}
    if target in FIRE_TARGETS:
        peak = np.max(np.abs(x))
        m["attack_ms"] = round(float(np.argmax(np.abs(x) >= peak * 0.7)) / SR * 1000.0, 3)
        m["share_above_2000"] = share(x, 2000, SR / 2)
        m["rms_first_60ms"] = round(float(np.sqrt(np.mean(win(x, 0.0, 0.060) ** 2))), 4)
        return m
    cue = ga.FOLEY_CUES[target]
    if "mag_slap" in cue:
        slap = cue["mag_slap"]
        m["centroid_mag_hz"] = centroid(win(x, slap, slap + 0.045))
        if "slide_slam" in cue:
            m["centroid_slide_hz"] = centroid(win(x, cue["slide_slam"], cue["slide_slam"] + 0.045))
        else:
            rest = win(x, slap + 0.100, len(x) / SR)
            m["after_slap_peak_db"] = round(20.0 * np.log10(max(1e-6, float(np.max(np.abs(rest)))) / np.max(np.abs(x))), 2)
    return m


# ---------------------------------------------------------------- 主程式
def import_clip(clip: dict, cfg: dict, dry_run: bool) -> dict:
    target = clip["target"]
    buf = np.zeros(int(round(target_length(target) * SR)))
    for layer in clip["layers"]:
        place_layer(buf, target, layer)
    x = master(buf, cfg, m4.PLAYBACK_COMP.get(target, 1.0))
    peak = cfg.get("peak", 0.92 if target in FIRE_TARGETS else 0.86)
    entry = metrics_for(target, x)
    entry["files"] = [layer["file"] for layer in clip["layers"]]
    if not dry_run:
        entry.update(ga.write_ogg(target, x.tolist(), peak))
    print(f"{'(dry-run) ' if dry_run else ''}Imported {target}.ogg: {entry}")
    return entry


def main(argv: list) -> None:
    cfg = json.loads(ga.IMPORT_FILE.read_text(encoding="utf-8"))
    only = argv[argv.index("--only") + 1] if "--only" in argv else None
    dry_run = "--dry-run" in argv
    clips = [c for c in cfg.get("clips", []) if c.get("enabled", False) and (only is None or c["target"] == only)]
    if not clips:
        print("沒有啟用中的匯入項目（raw_audio/import.json 的 enabled 要設成 true）。")
        return
    results = {c["target"]: import_clip(c, cfg, dry_run) for c in clips}
    if dry_run:
        return
    for path, keys in ((ga.METRICS_FILE, [t for t in results if t not in m4.TARGETS]),
                       (m4.METRICS_FILE, [t for t in results if t in m4.TARGETS])):
        if not keys:
            continue
        metrics = json.loads(path.read_text(encoding="utf-8")) if path.is_file() else {}
        metrics.update({t: results[t] for t in keys})
        path.write_text(json.dumps(metrics, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main(sys.argv[1:])
