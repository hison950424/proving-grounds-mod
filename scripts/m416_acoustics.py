#!/usr/bin/env python3
"""
檔案: m416_acoustics.py
目的: M416（5.56mm 步槍）開火、SOCOM556 消音開火與換彈音效。沿用 glock_acoustics.py 的 scipy＋pedalboard 管線
      （本檔必須安裝 numpy、scipy、pedalboard；壓 Ogg Vorbis 用 glock_acoustics.write_ogg，需要 ffmpeg）。

產出（src/main/resources/assets/provinggrounds/sounds/weapon/）：
  m416_fire.ogg              HK416（5.56×45mm 短行程活塞）三層物理聲學開火聲：
                               1. 0~8ms   超音速音爆瞬態（N 波＋2.5k~6kHz 撕裂）
                               2. 5~45ms  120~450Hz 飽滿槍口火藥爆轟
                               3. 18~42ms 短行程活塞撞擊與槍機組閉鎖（高阻尼鋼件，42ms 前收乾、不留彈簧尾音，700RPM 顆粒分明）
                             再經 pedalboard 壓縮＋限幅，疊上高阻尼地形 IR 反射尾音（乾聲前 60ms ⊛ 程式生成 IR，空氣吸收低通）。
  m416_fire_suppressed.ogg   裝 SOCOM556：火藥爆轟大幅衰減，保留高壓氣流嘶聲與清楚的鋼鐵槍機往復撞擊，尾音更短更暗；
                             超音速音爆仍在（5.56 是超音速彈）但較小。
  m416_reload_tactical.ogg   換彈四段（對齊 generate_gun_models.py 的 lg_reload_clip 時間軸）：
  m416_reload_empty.ogg        退匣 → magwell_scrape（插匣鎖定前 45ms、20ms 低音量鋼邊輕刮）→ 插匣鎖定
                               → （空倉）Bolt Catch Slap：拍擊低頻瞬態，15ms 後槍機高速復進閉鎖的雙層清脆鋼鐵撞擊。
                             這些間隔都是「動畫秒數」（與動畫一起被重量放慢）。
  m416_reload_{tactical,empty}_{out,pouch,insert,lock[,bolt]}.ogg
                             2026-12：同一條時間軸切成逐段音效，本人客戶端依第一人稱換彈動畫的關鍵幀進度逐段觸發
                             （ClientGunAnim，嚴格聲畫同步）；完整檔只給旁人聽。新增 pouch（從彈匣袋抽新匣）補上退匣到插匣之間的空白。
  2026-12 開火重塑：130~420Hz 火藥爆轟加重加長、超音速音爆更尖，空間反射尾音延長到約 1.2 秒自然衰減（不再停火瞬間死寂）。

換彈音效的播放音高：伺服器以 WeaponHandling.actionSoundPitch(重量) 播放，M416 重量 1.35 → 音高 0.741，
Minecraft 的音高同時放慢播放速度。所以動作時間點直接寫「動畫秒數」（遊戲裡換彈時間也乘了 1.35，剛好對齊），
而所有頻率乘 K＝1/音高、所有物理衰減時間除以 K，玩家實際聽到的音色與阻尼才是設計值（下文一律寫「聽到的」數值）。

換彈禁止玻璃單頻聲：全部是寬頻噪音（Butterworth、Q≈0.7，無共鳴峰）＋急衰減，沒有任何正弦振盪器或掃頻。

外部素材：raw_audio/import.json 啟用中的 m416_* 目標由 scripts/import_foley.py 產生，這裡不覆蓋。

執行： py scripts/m416_acoustics.py           （全部，跳過 import.json 啟用中的目標）
       py scripts/m416_acoustics.py --skip m416_fire
"""

import json
import sys
from fractions import Fraction
from pathlib import Path

import numpy as np
import scipy.signal as sps
import pedalboard as pb

sys.path.insert(0, str(Path(__file__).resolve().parent))
import glock_acoustics as ga  # noqa: E402

SR = ga.SR
SEED = 20261210
METRICS_FILE = ga.ROOT / "assets_src" / "m416_audio_metrics.json"
CUES_FILE = ga.ROOT / "assets_src" / "m416_audio_cues.json"

# ---------------------------------------------------------------- 時間軸（與動畫一致）
WEIGHT = 1.35                                   # data/provinggrounds/weapons/m416.json animation_profile.weight_factor
PLAYBACK_PITCH = max(0.6, min(1.4, 1.0 / WEIGHT))   # WeaponHandling.actionSoundPitch
K = 1.0 / PLAYBACK_PITCH                        # 頻率預先 ×K、物理衰減 ÷K

RELOAD_LENGTHS = {"m416_reload_tactical": 2.20, "m416_reload_empty": 2.80}   # lg_reload_clip 的 L
# 從彈匣袋抽新匣的進度比例（動畫：左手到 LG_POCKET 抓匣，新匣在 feed＝0.37L／0.36L 出現前 0.22 秒）；
# 與 ui/ClientGunAnim.M416_POUCH_TACTICAL／_EMPTY 相同
POUCH_RATIO = {"m416_reload_tactical": 0.27, "m416_reload_empty": 0.28}
SEGMENT_PREROLL = 0.004                         # 每段音效比關鍵幀早 4ms 開始（保住瞬態起音）
# 進度比例：gun/ReloadTimeline（MAG_RELEASE、MAG_INSERT_*、MAG_SLAP、SLIDE_SLAM）
_INSERT = {"m416_reload_tactical": 0.65 / 1.30, "m416_reload_empty": 1.00 / 1.90}
MAG_LOCK_RATIO = 0.64
BOLT_CATCH_RATIO = 0.858
BOLT_HOME_DELAY = 0.015                         # 拍卡榫後 15ms 槍機復進閉鎖（使用者規格）
SCRAPE_LEAD = 0.045                             # magwell_scrape 在插匣鎖定聲前 45ms
MAGWELL_DWELL = 0.045                           # 動畫：碰到井口外緣的頓點 45ms


def _cues(name: str) -> dict:
    L = RELOAD_LENGTHS[name]
    lock = MAG_LOCK_RATIO * L
    c = {"mag_release": round(0.10 * L, 4), "pouch": round(POUCH_RATIO[name] * L, 4),
         "magwell_contact": round(_INSERT[name] * L, 4),
         "magwell_scrape": round(lock - SCRAPE_LEAD, 4), "mag_lock": round(lock, 4)}
    if name == "m416_reload_empty":
        c["bolt_catch_slap"] = round(BOLT_CATCH_RATIO * L, 4)
        c["bolt_home"] = round(BOLT_CATCH_RATIO * L + BOLT_HOME_DELAY, 4)
    return c


M416_CUES = {name: _cues(name) for name in RELOAD_LENGTHS}
FIRE_LENGTHS = {"m416_fire": 1.250, "m416_fire_suppressed": 0.320}
# import_foley.py 用：這些目標的素材要先依播放音高預先加速（K 倍），播放時才回到原本速度與音色
PLAYBACK_COMP = {"m416_reload_tactical": K, "m416_reload_empty": K}
TARGETS = tuple(FIRE_LENGTHS) + tuple(RELOAD_LENGTHS)

# ---------------------------------------------------------------- 開火規格
RPM = 700
SHOT_INTERVAL = 60.0 / RPM                      # 85.7ms：主聲波與機械層要在下一發前收掉
BLAST_END = 0.045
CRACK_END = 0.008                               # 超音速音爆 0~8ms
BOOM_WINDOW = (0.005, 0.045)                    # 火藥爆轟 5~45ms
MECH_WINDOW = (0.018, 0.042)                    # 活塞與槍機閉鎖 18~42ms
PISTON_AT = 0.018                               # 短行程活塞推桿撞槍機框
BOLT_LOCK_AT = 0.031                            # 槍機組閉鎖（緊實高阻尼）
TAIL_START = 0.040
TAIL_RATIO = {"m416_fire": 0.50, "m416_fire_suppressed": 0.26}   # 空間層初始峰值／主聲波峰值（消音後地形回聲小很多）
TAIL_TAU = {"m416_fire": 0.260, "m416_fire_suppressed": 0.050}   # 2026-12：未消音尾音拉長成自然衰減的空間迴響
TAIL_END = {"m416_fire": 1.230, "m416_fire_suppressed": 0.300}
TAIL_FADE = {"m416_fire": 0.300, "m416_fire_suppressed": 0.025}  # 尾端淡出長度（長尾音慢慢淡掉，不硬切）
TAIL_HEAD_HP = {"m416_fire": 220.0, "m416_fire_suppressed": 900.0}  # 回授進空間層的高通：未消音保留爆轟低頻的迴響厚度
TAIL_AIR = {"m416_fire": (5200.0, 300.0), "m416_fire_suppressed": (4800.0, 600.0)}
BOOM_BAND = (130.0, 420.0)                      # 2026-12 使用者規格：飽滿火藥爆轟 130~420Hz
BOOM_TAU = {"m416_fire": 0.014, "m416_fire_suppressed": 0.011}
IR_EARLY = ((0.040, 1.00), (0.0531, 0.82), (0.0697, 0.70), (0.0907, 0.60), (0.1163, 0.50), (0.1471, 0.41),
            (0.1849, 0.33), (0.2297, 0.26), (0.2819, 0.20), (0.3407, 0.15), (0.4073, 0.10), (0.4801, 0.06))
DIFFUSE_BAND = {"m416_fire": (200.0, 2600.0), "m416_fire_suppressed": (250.0, 6000.0)}   # 未消音迴響偏暗、偏厚
IR_DIFFUSE_GAIN = {"m416_fire": 0.07, "m416_fire_suppressed": 0.03}                         # 太大會讓尾音帶音高感（同 Glock 的經驗）
PB_COMPRESSOR = {"threshold_db": -16.0, "ratio": 4.0, "attack_ms": 3.0, "release_ms": 60.0}
PB_MAKEUP_DB = 4.0
PB_LIMITER = {"threshold_db": -1.0, "release_ms": 40.0}
FIRE_PEAK = {"m416_fire": 0.95, "m416_fire_suppressed": 0.80}

# ---------------------------------------------------------------- 換彈規格（全部是「聽到的」數值）
FOLEY_HIGHPASS_HZ = 700.0                       # 三級串接高通：去掉塑膠悶響
FOLEY_SCOOP = (300.0, -12.0)
# 鋼件餘震：非諧波、±12% 寬頻帶噪音，時間常數 ≤ 9ms，撞擊後 45ms 收乾
STEEL_BANDS = ((2210.0, 1.00, 0.0090), (2930.0, 0.90, 0.0075), (3870.0, 0.72, 0.0062), (4950.0, 0.52, 0.0050))
STEEL_TAIL_RATIO = 0.28
HIT_END = 0.045
SCRAPE_DUR = 0.020                              # magwell_scrape：20ms、低音量、1.8k~5.2kHz
SCRAPE_GAIN = 0.12
FOLEY_PEAK = 0.86


# ---------------------------------------------------------------- 基本元件（numpy）
def n_of(sec: float) -> int:
    return max(1, int(round(sec * SR)))


def sos_band(lo: float, hi: float, order: int = 1):
    hi = min(hi, SR * 0.45)
    return sps.butter(order, (lo, hi), btype="bandpass", fs=SR, output="sos")


def bandnoise(rng, n: int, lo: float, hi: float, order: int = 1) -> np.ndarray:
    return sps.sosfilt(sos_band(lo, hi, order), rng.standard_normal(n))


def norm(x: np.ndarray, peak: float = 1.0) -> np.ndarray:
    m = float(np.max(np.abs(x))) if len(x) else 0.0
    return x * (peak / m) if m > 1e-12 else x


def env(n: int, attack: float, tau: float, end: float | None = None, fade: float = 0.002) -> np.ndarray:
    t = np.arange(n) / SR
    e = (1.0 - np.exp(-t / max(attack, 1e-6))) * np.exp(-t / tau)
    if end is not None:
        e *= np.clip((end - t) / fade, 0.0, 1.0)
    return e


def place(buf: np.ndarray, at: float, clip: np.ndarray, gain: float = 1.0) -> None:
    s = int(round(at * SR))
    lo, hi = max(0, -s), min(len(clip), len(buf) - s)
    if hi > lo:
        buf[s + lo: s + hi] += clip[lo:hi] * gain


def hard_clip(x: np.ndarray, drive: float) -> np.ndarray:
    return np.clip(norm(x) * drive, -1.0, 1.0)


def pink(rng, n: int) -> np.ndarray:
    """粉紅噪音（Paul Kellet 三極點近似，用 lfilter 實作）。"""
    w = rng.standard_normal(n)
    return (sps.lfilter([0.0990460], [1, -0.99765], w) + sps.lfilter([0.2965164], [1, -0.96300], w)
            + sps.lfilter([1.0526913], [1, -0.57000], w) + w * 0.1848)


def gliding_lowpass(x: np.ndarray, start: float, end: float, f0: float, f1: float) -> np.ndarray:
    return np.asarray(ga.gliding_lowpass(x.tolist(), start, end, f0, f1))


def burst(rng, lo: float, hi: float, attack: float, tau: float, order: int = 1) -> np.ndarray:
    """一段限頻噪音＋指數急衰減（5 個時間常數長）。Butterworth 濾波沒有共鳴峰。"""
    n = n_of(tau * 5.0 + attack)
    return norm(bandnoise(rng, n, lo, hi, order) * env(n, attack, tau, tau * 5.0 + attack, tau))


# ---------------------------------------------------------------- 開火：第 1 層 膛口爆壓
def delayed(x: np.ndarray, sec: float) -> np.ndarray:
    k = n_of(sec)
    return np.concatenate([np.zeros(k), x[:-k]]) if k > 0 else x


def layer_blast(rng, n: int, suppressed: bool, name: str = "m416_fire") -> dict:
    """回傳 {'crack','boom','hiss'}：
    crack  0~8ms：5.56 超音速 N 波（0.45ms 線性正→負壓）＋2.5k~6kHz 寬頻撕裂（硬削波後再限頻）
    boom   5~45ms：120~450Hz 槍口火藥爆轟（粉紅噪音硬削波，4 階限頻，無共鳴峰）
    hiss   消音器才有：1.5k~8kHz 高壓氣流嘶聲（擋板間洩壓），約 60ms"""
    nw = np.zeros(n)
    k = n_of(0.00045)
    nw[:k] = np.linspace(1.0, -1.0, k)          # 理想 N 波：瞬間正壓 → 線性降到負壓 → 回零
    tear = bandnoise(rng, n, 2500.0, 6000.0, 1)
    tear = norm(tear * env(n, 0.00002, 0.0022, CRACK_END, 0.002))
    crack = hard_clip(2.0 * nw + tear, 4.5)
    crack = sps.sosfilt(sos_band(2500.0, 6000.0, 1), crack)
    crack *= np.clip((CRACK_END - np.arange(n) / SR) / 0.0015, 0.0, 1.0)
    crack = norm(crack)

    start, end = BOOM_WINDOW
    boom = sps.sosfilt(sos_band(*BOOM_BAND, 2), pink(rng, n)) * env(n, 0.0012, BOOM_TAU[name], end - start, 0.010)
    boom = norm(delayed(sps.sosfilt(sos_band(*BOOM_BAND, 2), hard_clip(boom, 2.6)), start))

    out = {"crack": crack, "boom": boom}
    if suppressed:                              # SOCOM556：爆轟被擋板吃掉，剩高壓氣流從擋板間洩出的嘶聲
        hiss = bandnoise(rng, n, 1500.0, 8000.0, 1) * env(n, 0.0010, 0.018, 0.065, 0.015)
        out["hiss"] = norm(delayed(hiss, 0.002))
    return out


# ---------------------------------------------------------------- 開火：第 2 層 機械
def steel_click(rng, bright: float = 1.0, size: float = 1.0, body: float = 0.35, k: float = 1.0) -> np.ndarray:
    """鋼對鋼卡榫瞬態（寬頻噪音，五段頻帶）。k＝播放音高補償（換彈用）。"""
    out = np.zeros(n_of(0.032 * size / k))
    b = bright * k
    for lo, hi, a, tau, g in ((1400, 2200, 0.0002, 0.0030 * size, body), (2200, 3400, 0.0001, 0.0040 * size, 1.00),
                              (3400, 4700, 0.00008, 0.0030 * size, 0.90), (4700, 5900, 0.00005, 0.0022 * size, 0.70),
                              (5900, 8200, 0.00003, 0.0012, 0.28)):
        place(out, 0.0, burst(rng, lo * b, hi * b, a / k, tau / k), g)
    return norm(out)


def steel_latch(rng, buf, at, gain, second=0.005, k=1.0, **hit) -> None:
    """機械咬合＝兩下相隔數毫秒的鋼件瞬態（喀噠），第二下較小。"""
    place(buf, at, steel_click(rng, k=k, **hit), gain)
    place(buf, at + second / k, steel_click(rng, k=k, **{**hit, "size": hit.get("size", 1.0) * 0.6}), gain * 0.55)


def scrape(rng, dur: float, lo: float, hi: float, grains: float = 600.0) -> np.ndarray:
    """不規則顆粒摩擦（導軌、彈匣井、緩衝簧），不是固定頻率的抖音。"""
    n = n_of(dur)
    x = bandnoise(rng, n, lo, min(hi, SR * 0.45), 1)
    steps = max(2, int(dur * grains))
    marks = np.abs(rng.standard_normal(steps + 1))
    grain = np.interp(np.arange(n) / n * steps, np.arange(steps + 1), marks)
    return norm(x * grain * np.sin(np.pi * np.arange(n) / n) ** 0.6)


def layer_mechanism(rng, n: int) -> np.ndarray:
    """HK416 短行程活塞：18ms 活塞推桿撞槍機框（短促厚實，帶一點 900~2000Hz 機匣本體）→ 31ms 槍機組閉鎖
    （最亮、最緊）。全部高阻尼鋼件瞬態，沒有緩衝簧擦聲，42ms 前收乾，700RPM 連射顆粒分明。"""
    out = np.zeros(n)
    place(out, PISTON_AT, burst(rng, 900.0, 2000.0, 0.0002, 0.0028), 0.40)
    steel_latch(rng, out, PISTON_AT, 0.80, 0.0025, bright=0.95, size=0.42, body=0.50)
    steel_latch(rng, out, BOLT_LOCK_AT, 1.00, 0.0022, bright=1.10, size=0.40)
    out *= np.clip((MECH_WINDOW[1] - np.arange(n) / SR) / 0.002, 0.0, 1.0)
    return norm(out)


# ---------------------------------------------------------------- 開火：第 3 層 空間
def space_ir(rng, n: int, tau: float, name: str = "m416_fire") -> np.ndarray:
    ir = np.zeros(n)
    for i, (delay, gain) in enumerate(IR_EARLY):
        d = delay + (0.0 if i == 0 else rng.uniform(-0.0003, 0.0003))
        j = int(round(d * SR))
        if j < n:
            ir[j] += gain * (1.0 if i == 0 else rng.choice((-1.0, 1.0)))
        if i > 0:                                   # 地形散射：每道反射再抹成 2~4ms 的稀疏噪音簇，打散梳狀濾波的音高
            m = n_of(0.002 + 0.002 * i / len(IR_EARLY))
            cluster = rng.standard_normal(m) * np.exp(-np.arange(m) / m * 3.0) * gain * 0.35
            hi = min(n, j + 1 + m)
            if hi > j + 1:
                ir[j + 1: hi] += cluster[: hi - j - 1]
    t = np.arange(n) / SR - TAIL_START
    diffuse = bandnoise(rng, n, *DIFFUSE_BAND[name], 2)
    diffuse *= np.where(t < 0.0, 0.0, (1.0 - np.exp(-np.maximum(t, 0.0) / 0.003)) * np.exp(-np.maximum(t, 0.0) / tau))
    diffuse *= IR_DIFFUSE_GAIN[name] / max(1e-12, float(np.max(np.abs(diffuse))))
    return ir + diffuse


def layer_space(rng, head: np.ndarray, n: int, name: str) -> np.ndarray:
    tau, end = TAIL_TAU[name], TAIL_END[name]
    head = sps.sosfilt(sps.butter(2, TAIL_HEAD_HP[name], btype="highpass", fs=SR, output="sos"), head)
    wet = sps.fftconvolve(head, space_ir(rng, n, tau, name))[:n]
    t = np.arange(n) / SR
    wet[t < TAIL_START] = 0.0
    tt = np.maximum(t - TAIL_START, 0.0)
    wet *= np.minimum(1.0, tt / 0.003) * np.exp(-tt / (tau * 1.6))
    wet *= np.clip((end - t) / TAIL_FADE[name], 0.0, 1.0)
    f0, f1 = TAIL_AIR[name]
    return norm(gliding_lowpass(wet, TAIL_START, end, f0, f1))


def pb_impact(x: np.ndarray) -> np.ndarray:
    board = pb.Pedalboard([pb.Compressor(**PB_COMPRESSOR), pb.Gain(gain_db=PB_MAKEUP_DB), pb.Limiter(**PB_LIMITER)])
    return board(norm(x).astype(np.float32)[np.newaxis, :], SR, reset=True)[0].astype(np.float64)


SHOT_MIX = {
    "m416_fire": {"crack": 1.15, "boom": 0.72, "hiss": 0.0, "mech": 1.45},
    "m416_fire_suppressed": {"crack": 0.45, "boom": 0.12, "hiss": 0.80, "mech": 0.95},
}


def fire(name: str) -> tuple:
    """回傳 (成品, 分層)。主聲波（爆壓＋機械）硬削波→壓縮限幅；空間層在母帶後依主聲波峰值固定比例疊入。"""
    suppressed = name.endswith("suppressed")
    rng = np.random.default_rng(SEED + (7 if suppressed else 0))
    n = n_of(FIRE_LENGTHS[name])
    layers = layer_blast(rng, n, suppressed, name)
    layers["mech"] = layer_mechanism(rng, n)
    mix = SHOT_MIX[name]
    body = sum(layers[k] * mix[k] for k in ("boom", "hiss", "mech") if k in layers)
    main = 0.95 * hard_clip(body, 1.6) + 1.4 * layers["crack"] * mix["crack"]
    if suppressed:
        main = sps.sosfilt(sps.butter(2, 6500.0, btype="lowpass", fs=SR, output="sos"), main)
    main = sps.sosfilt(sps.butter(2, 45.0, btype="highpass", fs=SR, output="sos"), hard_clip(main, 2.2))
    main = pb_impact(main)
    head = main.copy()
    head[n_of(0.060):] = 0.0
    tail = layer_space(rng, head, n, name)
    layers["space"] = tail
    layers["dry"] = main / max(1e-9, float(np.max(np.abs(main))))
    peak = float(np.max(np.abs(main)))
    out = main + tail * TAIL_RATIO[name] * peak
    fade = n_of(0.010)
    out[-fade:] *= np.linspace(1.0, 0.0, fade)
    return norm(out, FIRE_PEAK[name]), layers


# ---------------------------------------------------------------- 換彈四段
def foley_filter(x: np.ndarray) -> np.ndarray:
    for _ in range(3):
        x = sps.sosfilt(sps.butter(2, FOLEY_HIGHPASS_HZ * K, btype="highpass", fs=SR, output="sos"), x)
    b = ga.biquad_coeffs("peaking", FOLEY_SCOOP[0] * K, 0.7, FOLEY_SCOOP[1])
    return sps.lfilter([b[0], b[1], b[2]], [1.0, b[3], b[4]], x)


def steel_ring(rng, bright: float = 1.0) -> np.ndarray:
    """高阻尼鋼件餘震：四組非諧波 ±12% 窄帶噪音，2ms 長起、≤9ms 時間常數，45ms（聽到的）前淡出到零。"""
    n = n_of(HIT_END / K)
    out = np.zeros(n)
    t = np.arange(n) / SR
    for center, gain, tau in STEEL_BANDS:
        f = center * bright * K
        x = bandnoise(rng, n, f * 0.88, f * 1.12, 1)
        out += norm(x * (1.0 - np.exp(-t / (0.002 / K))) * np.exp(-t / (tau / K))) * gain
    out *= np.clip((HIT_END / K - t) / (0.008 / K), 0.0, 1.0)
    return norm(out)


def magwell_scrape(rng) -> np.ndarray:
    """彈匣前緣側面輕刮井口外緣：1.8k~5.2kHz 顆粒噪音，2ms 長起、5ms 時間常數，20ms 內收乾。"""
    x = scrape(rng, SCRAPE_DUR / K, 1800.0 * K, 5200.0 * K, 900.0 * K)
    t = np.arange(len(x)) / SR
    e = (1.0 - np.exp(-t / (0.002 / K))) * np.exp(-t / (0.005 / K)) * np.clip((SCRAPE_DUR / K - t) / (0.004 / K), 0.0, 1.0)
    return norm(x * e)


def palm_slap(rng) -> np.ndarray:
    """掌心拍卡榫的低頻瞬態：聽到 150~900Hz 的限頻噪音，τ 4ms（皮肉拍擊，不是鼓聲）；
    在去悶響濾波之後才疊入，所以只有這一下有低頻。"""
    return burst(rng, 150.0 * K, 900.0 * K, 0.0004 / K, 0.0040 / K, 2)


def reload_foley(name: str) -> tuple:
    """回傳 (乾聲, 要掛餘震的撞擊 [(秒, 亮度)], 分段 {名稱: 秒})。"""
    rng = np.random.default_rng(SEED + 100 + list(RELOAD_LENGTHS).index(name))
    cue = M416_CUES[name]
    buf = np.zeros(n_of(RELOAD_LENGTHS[name]))
    rings = []
    # 1. 退匣：按彈匣卡榫（喀噠）→ 鋁製彈匣沿井壁滑出 → 離開井口輕碰
    at = cue["mag_release"]
    steel_latch(rng, buf, at, 0.45, 0.006, k=K, size=0.9, bright=0.95)
    place(buf, at + 0.022, scrape(rng, 0.120, 1900.0 * K, 5600.0 * K, 650.0), 0.20)
    steel_latch(rng, buf, at + 0.160, 0.34, 0.006, k=K, size=0.7, bright=1.02)
    rings += [(at, 0.95), (at + 0.160, 1.02)]
    # 1b. 從彈匣袋抽新匣（填補退匣到插匣之間的空白）：袋口尼龍摩擦 → 匣身碰到袋扣一下 → 拉出時匣內彈簧輕響
    pouch = cue["pouch"]
    place(buf, pouch, scrape(rng, 0.140, 1700.0 * K, 6200.0 * K, 420.0), 0.16)
    steel_latch(rng, buf, pouch + 0.090, 0.30, 0.007, k=K, size=0.65, bright=0.88, body=0.30)
    place(buf, pouch + 0.150, scrape(rng, 0.060, 2400.0 * K, 6600.0 * K, 900.0), 0.09)
    rings.append((pouch + 0.090, 0.88))
    # 2. 新匣碰井口外緣（動畫頓點，輕刮微音）→ 沿井壁滑入 → magwell_scrape：鎖定前 45ms 側緣輕刮井口鋼邊
    contact = cue["magwell_contact"]
    place(buf, contact, scrape(rng, 0.014, 2000.0 * K, 5200.0 * K, 900.0), 0.15)
    lock = cue["mag_lock"]
    run = max(0.05, cue["magwell_scrape"] - (contact + MAGWELL_DWELL) - 0.004)
    place(buf, contact + MAGWELL_DWELL, scrape(rng, run, 2000.0 * K, 5800.0 * K, 700.0), 0.10)
    place(buf, cue["magwell_scrape"], magwell_scrape(rng), SCRAPE_GAIN)
    # 3. 插匣鎖定：彈匣頂到底（最重的一下，帶一點鋁件中頻）→ 8ms 後彈匣卡榫咬合
    place(buf, lock, burst(rng, 900.0 * K, 2200.0 * K, 0.0002 / K, 0.0042 / K), 0.38)
    steel_latch(rng, buf, lock, 1.00, 0.0045, k=K, size=1.25, body=0.55, bright=0.92)
    steel_latch(rng, buf, lock + 0.008 / K, 0.55, 0.004, k=K, size=0.7, bright=1.06)
    rings.append((lock, 0.92))
    # 4. Bolt Catch Slap（空倉）：掌心拍卡榫（低頻瞬態在 reload() 去悶響之後疊入）＋卡榫片輕響
    #    → 15ms 後槍機高速復進閉鎖：雙層清脆鋼鐵撞擊（槍機頭入膛 → 槍機框到位），2k~5kHz 為主
    if "bolt_catch_slap" in cue:
        slap = cue["bolt_catch_slap"]
        place(buf, slap, steel_click(rng, bright=1.0, size=0.45, body=0.2, k=K), 0.22)
        home = cue["bolt_home"]
        steel_latch(rng, buf, home, 1.20, 0.0025, k=K, size=0.95, bright=0.90, body=0.45)
        steel_latch(rng, buf, home + 0.007 / K, 0.80, 0.0025, k=K, size=0.80, bright=1.00, body=0.35)
        rings.append((home, 0.95))
    return buf, rings


def peak_in(x: np.ndarray, a: float, b: float) -> float:
    seg = x[int(SR * a): int(SR * b)]
    return float(np.max(np.abs(seg))) if len(seg) else 0.0


def reload(name: str) -> tuple:
    """乾聲去悶響、硬削波；鋼件餘震依「該次撞擊削波後峰值 × STEEL_TAIL_RATIO」疊入。"""
    dry, rings = reload_foley(name)
    x0 = hard_clip(foley_filter(dry), 2.4)
    rng = np.random.default_rng(SEED + 400)
    x = x0.copy()
    start = 0.012 / K
    for at, bright in rings:
        ring = steel_ring(rng, bright)
        late = float(np.max(np.abs(ring[n_of(start):])))
        place(x, at, ring, STEEL_TAIL_RATIO * peak_in(x0, at, at + 0.008 / K) / max(1e-9, late))
    x = foley_filter(x)
    cue = M416_CUES[name]
    if "bolt_catch_slap" in cue:              # 拍擊低頻瞬態：唯一刻意保留的低頻，峰值約為閉鎖聲的 55%
        slap = palm_slap(np.random.default_rng(SEED + 500))
        place(x, cue["bolt_catch_slap"], slap, 0.55 * peak_in(x, cue["bolt_home"], cue["bolt_home"] + 0.010))
    fade = n_of(0.010)
    x[-fade:] *= np.linspace(1.0, 0.0, fade)
    return norm(x), [at for at, _ in rings]


# ---------------------------------------------------------------- 量測（頻段一律換算成玩家聽到的 Hz）
def share(x: np.ndarray, lo: float, hi: float, k: float = 1.0) -> float:
    n = 1 << max(0, int(np.ceil(np.log2(max(1, len(x))))))
    power = np.abs(np.fft.rfft(x, n)) ** 2
    freqs = np.arange(len(power)) * SR / n / k
    return round(float(power[(freqs >= lo) & (freqs < hi)].sum() / max(power.sum(), 1e-20)), 4)


def centroid(x: np.ndarray, k: float = 1.0) -> float:
    n = 1 << max(0, int(np.ceil(np.log2(max(1, len(x))))))
    power = np.abs(np.fft.rfft(x, n)) ** 2
    freqs = np.arange(len(power)) * SR / n / k
    return round(float((freqs * power).sum() / max(power.sum(), 1e-20)), 1)


def tonality(x: np.ndarray) -> float:
    """哨音指標（定義同 glock_acoustics.tonality）：響亮音框裡 600Hz 以上單一窄峰佔能量的最大比例。"""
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
        kk = np.arange(low, size // 2 - 1)
        worst = max(worst, float((power[kk - 1] + power[kk] + power[kk + 1]).max() / power.sum()))
    return round(worst, 4)


def win(x: np.ndarray, a: float, b: float) -> np.ndarray:
    seg = x[int(SR * a): int(SR * b)]
    return seg if len(seg) else np.zeros(1)


def rms(x: np.ndarray) -> float:
    return float(np.sqrt(np.mean(x * x)))


def span_ms(x: np.ndarray, floor: float = 0.05) -> list:
    on = np.nonzero(np.abs(x) >= np.max(np.abs(x)) * floor)[0]
    return [round(on[0] / SR * 1000.0, 2), round(on[-1] / SR * 1000.0, 2)] if len(on) else [0.0, 0.0]


def fire_metrics(x: np.ndarray, layers: dict) -> dict:
    peak = float(np.max(np.abs(x)))
    head = rms(win(x, 0.0, 0.060))
    return {
        "length_s": round(len(x) / SR, 4),
        "attack_ms": round(float(np.argmax(np.abs(x) >= peak * 0.7)) / SR * 1000.0, 3),
        "tonality": tonality(x),
        "rms_first_60ms": round(head, 4),
        "share_above_2000": share(x, 2000, SR / 2),
        "blast_share_55_160": share(win(x, 0.0, BLAST_END), 55, 160),
        "blast_share_1500_10000": share(win(x, 0.0, BLAST_END), 1500, 10000),
        "crack_share_2500_6000": share(win(x, 0.0, CRACK_END), 2500, 6000),
        "boom_share_120_450": share(win(x, *BOOM_WINDOW), 120, 450),
        "mech_share_2000_6000": share(win(x, *MECH_WINDOW), 2000, 6000),
        "peak_after_mech_db": round(20.0 * np.log10(max(1e-6, peak_in(layers["mech"], MECH_WINDOW[1], MECH_WINDOW[1] + 0.03))
                                                    / max(1e-9, float(np.max(np.abs(layers["mech"]))))), 2),
        "head_share_1500_10000": share(win(x, 0.0, 0.012), 1500, 10000),
        "peak_after_interval_db": round(20.0 * np.log10(max(1e-6, peak_in(layers["dry"], SHOT_INTERVAL, SHOT_INTERVAL + 0.02))), 2),
        "tail_rms_700_800_db": round(20.0 * np.log10(max(1e-9, rms(win(x, 0.70, 0.80))) / head), 2),
        "tail_rms_last_50ms_db": round(20.0 * np.log10(max(1e-9, rms(win(x, len(x) / SR - 0.05, len(x) / SR))) / head), 2),
        "tail_rms_150_250_db": round(20.0 * np.log10(max(1e-9, rms(win(x, 0.15, 0.25))) / head), 2),
        "tail_rms_400_500_db": round(20.0 * np.log10(max(1e-9, rms(win(x, 0.40, 0.50))) / head), 2),
        "tail_centroid_80_160_hz": centroid(win(x, 0.08, 0.16)),
        "tail_centroid_200_300_hz": centroid(win(x, 0.20, 0.30)),
        "layers": {k: {"span_ms": span_ms(v)} for k, v in layers.items()},
    }


def longest_silence(x: np.ndarray, floor_db: float = -40.0) -> float:
    """最長的「幾乎沒聲音」區間（秒，10ms 窗峰值低於整條峰值 floor_db）。"""
    peak = float(np.max(np.abs(x)))
    hop = n_of(0.010)
    quiet = [float(np.max(np.abs(x[i:i + hop]))) < peak * 10 ** (floor_db / 20.0) for i in range(0, len(x) - hop, hop)]
    best = run = 0
    for q in quiet:
        run = run + 1 if q else 0
        best = max(best, run)
    return round(best * 0.010, 3)


def reload_segments(name: str) -> list:
    """切段：[(後綴, 起點秒, 終點秒)]，起點＝關鍵幀前 SEGMENT_PREROLL；每段到下一段起點為止。"""
    c = M416_CUES[name]
    marks = [("out", c["mag_release"]), ("pouch", c["pouch"]), ("insert", c["magwell_contact"]), ("lock", c["mag_lock"])]
    if "bolt_catch_slap" in c:
        marks.append(("bolt", c["bolt_catch_slap"]))
    starts = [max(0.0, at - SEGMENT_PREROLL) for _, at in marks]
    ends = starts[1:] + [RELOAD_LENGTHS[name]]
    return [(suffix, a, b) for (suffix, _), a, b in zip(marks, starts, ends)]


def write_segments(name: str, x: np.ndarray) -> dict:
    """逐段寫 ogg，保留段與段之間的相對音量（以整條的峰值為準）。"""
    full = float(np.max(np.abs(x)))
    out = {}
    for suffix, a, b in reload_segments(name):
        seg = x[n_of(a): n_of(b)].copy()
        if len(seg) == 0:
            continue
        fade = min(len(seg) // 3, n_of(0.010))
        if fade > 0:
            seg[-fade:] *= np.linspace(1.0, 0.0, fade)
        rel = float(np.max(np.abs(seg))) / max(1e-9, full)
        info = ga.write_ogg(f"{name}_{suffix}", seg.tolist(), max(0.02, FOLEY_PEAK * rel), fade_out_s=0.004)
        out[suffix] = {"start_s": round(a, 4), "end_s": round(b, 4), "ratio": round((a + SEGMENT_PREROLL) / RELOAD_LENGTHS[name], 4),
                       "relative_peak": round(rel, 4), **info}
    return out


def reload_metrics(x: np.ndarray, name: str, hits: list) -> dict:
    cue = M416_CUES[name]
    peak = float(np.max(np.abs(x)))
    ratios = [peak_in(x, at + 0.012 / K, at + 0.040 / K) / max(1e-9, peak_in(x, at, at + 0.008 / K)) for at in hits]
    m = {
        "length_s": round(len(x) / SR, 4),
        "playback_pitch": round(PLAYBACK_PITCH, 4),
        "tonality": tonality(x),
        "share_100_450": share(x, 100, 450, K),
        "share_350_950": share(x, 350, 950, K),
        "share_2200_5800": share(x, 2200, 5800, K),
        "steel_tail_ratio_max": round(max(ratios), 4),
        "scrape_peak_ratio": round(peak_in(x, cue["magwell_scrape"], cue["magwell_scrape"] + SCRAPE_DUR / K) / peak, 4),
        "lock_peak_ratio": round(peak_in(x, cue["mag_lock"], cue["mag_lock"] + 0.012) / peak, 4),
        "release_peak_ratio": round(peak_in(x, cue["mag_release"], cue["mag_release"] + 0.012) / peak, 4),
        "pouch_peak_ratio": round(peak_in(x, cue["pouch"], cue["pouch"] + 0.200) / peak, 4),
        "contact_peak_ratio": round(peak_in(x, cue["magwell_contact"], cue["magwell_contact"] + 0.016) / peak, 4),
        "longest_silence_s": longest_silence(x),
        "centroid_lock_hz": centroid(win(x, cue["mag_lock"], cue["mag_lock"] + 0.045 / K), K),
    }
    if "bolt_catch_slap" in cue:
        home = cue["bolt_home"]
        m["slap_share_150_900"] = share(win(x, cue["bolt_catch_slap"], home), 150, 900, K)
        m["bolt_share_2000_5000"] = share(win(x, home, home + 0.030 / K), 2000, 5000, K)
        m["bolt_home_peak_ratio"] = round(peak_in(x, home, home + 0.012) / peak, 4)
        m["centroid_bolt_hz"] = centroid(win(x, home, home + 0.045 / K), K)
    else:                                         # 戰術換彈：鎖定之後安靜，沒有放槍機聲
        rest = win(x, cue["mag_lock"] + 0.100, len(x) / SR)
        m["after_lock_peak_db"] = round(20.0 * np.log10(max(1e-6, float(np.max(np.abs(rest)))) / peak), 2)
    return m


# ---------------------------------------------------------------- 主程式
def resample_for_playback(x: np.ndarray, k: float) -> np.ndarray:
    """外部素材預先加速 k 倍（音高同時升高），遊戲以 1/k 音高播放時回到原速原音色。"""
    if abs(k - 1.0) < 1e-6:
        return x
    r = Fraction(1.0 / k).limit_denominator(200)
    return sps.resample_poly(x, r.numerator, r.denominator)


def import_targets() -> set:
    return {t for t in ga.import_targets() if t in TARGETS}


def generate(skip: set | None = None) -> dict:
    skip = import_targets() if skip is None else set(skip)
    old = json.loads(METRICS_FILE.read_text(encoding="utf-8")) if METRICS_FILE.is_file() else {}
    metrics = {"pipeline": "pedalboard", "playback_pitch_reload": round(PLAYBACK_PITCH, 4)}
    for name in FIRE_LENGTHS:
        if name in skip:
            metrics[name] = old.get(name, {})
            print(f"Skipped {name}.ogg")
            continue
        x, layers = fire(name)
        info = ga.write_ogg(name, x.tolist(), FIRE_PEAK[name], fade_out_s=0.004)
        metrics[name] = {**fire_metrics(x, layers), **info}
        print(f"Generated {name}.ogg")
    for name in RELOAD_LENGTHS:
        if name in skip:
            metrics[name] = old.get(name, {})
            print(f"Skipped {name}.ogg")
            continue
        x, hits = reload(name)
        info = ga.write_ogg(name, x.tolist(), FOLEY_PEAK, fade_out_s=0.004)
        metrics[name] = {**reload_metrics(x, name, hits), **info, "segments": write_segments(name, x)}
        print(f"Generated {name}.ogg")
    METRICS_FILE.write_text(json.dumps(metrics, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    CUES_FILE.write_text(json.dumps({"playback_pitch": round(PLAYBACK_PITCH, 4), "lengths": RELOAD_LENGTHS,
                                     "cues": M416_CUES}, indent=2) + "\n", encoding="utf-8")
    return metrics


if __name__ == "__main__":
    extra = set()
    if "--skip" in sys.argv and sys.argv.index("--skip") + 1 < len(sys.argv):
        extra = {s.strip() for s in sys.argv[sys.argv.index("--skip") + 1].split(",") if s.strip()}
    result = generate(import_targets() | extra)
    for key in TARGETS:
        m = {k: v for k, v in result.get(key, {}).items() if k != "layers"}
        print(key, m)
