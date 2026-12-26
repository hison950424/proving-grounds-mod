# 檔案: make_fire_field_assets.py
# 目的: 燃燒彈火場的原創貼圖 textures/entity/fire_field.png：6 格（每格 128x64）橫排＝4 格火焰動畫、1 格地面橘色光暈、1 格火星。
#   火焰用「扭曲的分形雜訊」合成：縱向拉長的雜訊形成一條條捲曲的火舌，底部濃、往上變稀並分岔，
#   顏色由邊緣暗紅 → 橘 → 亮黃 → 核心近白。四格是同一團火往上流動的連續四個時間點（不同相位）。程式合成，固定亂數種子，不使用任何照片素材。
import os, sys
import numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from make_impact_grenade_assets import png, RES

TW, TH = 128, 64
rng = np.random.default_rng(20261227)
LAT = rng.random((64, 64))

def smooth(t): return t * t * (3 - 2 * t)

def vnoise(x, y):
    xi = np.floor(x).astype(int); yi = np.floor(y).astype(int)
    fx = smooth(x - xi); fy = smooth(y - yi)
    a = LAT[yi % 64, xi % 64]; b = LAT[yi % 64, (xi + 1) % 64]
    c = LAT[(yi + 1) % 64, xi % 64]; d = LAT[(yi + 1) % 64, (xi + 1) % 64]
    return (a * (1 - fx) + b * fx) * (1 - fy) + (c * (1 - fx) + d * fx) * fy

def fbm(x, y, octaves=4):
    s, amp, f = 0.0, 0.5, 1.0
    for _ in range(octaves):
        s = s + amp * vnoise(x * f, y * f); amp *= 0.5; f *= 2.0
    return s

def ramp(d):
    # d 0..1 → 顏色：暗紅、橘、亮黃、近白
    stops = [(0.0, (120, 14, 0)), (0.25, (225, 50, 4)), (0.5, (255, 125, 12)), (0.75, (255, 205, 70)), (1.0, (255, 245, 190))]
    out = np.zeros(d.shape + (3,))
    for (t0, c0), (t1, c1) in zip(stops, stops[1:]):
        m = (d >= t0) & (d <= t1)
        f = ((d - t0) / (t1 - t0))[m]
        for k in range(3): out[..., k][m] = c0[k] + (c1[k] - c0[k]) * f
    return out

def flame(frame):
    v, u = np.mgrid[0:TH, 0:TW]
    uu = u / TW; vv = 1.0 - v / TH                      # vv：0 底 → 1 頂
    t = frame * 0.9                                      # 往上流動的相位
    xs = uu * 9.0; ys = vv * 2.4 - t
    wx = (fbm(xs * 0.6 + 7.3, ys * 0.8 + 2.1) - 0.5) * 3.2   # 扭曲：火舌左右擺、捲曲
    wy = (fbm(xs * 0.6 + 1.7, ys * 0.8 + 9.4) - 0.5) * 1.6
    field = fbm(xs * 1.0 + wx, ys * 1.6 + wy)
    dens = field * 1.35 + 0.55 * (1 - vv) ** 1.5 - 0.64   # 底部濃、往上稀
    edge = smooth(np.clip(uu / 0.1, 0, 1)) * smooth(np.clip((1 - uu) / 0.1, 0, 1))   # 左右邊緣淡出，接得起來
    dens = dens * edge
    alpha = np.clip(dens / 0.12, 0, 1)
    core = np.clip(dens * 1.45, 0, 1) ** 1.15
    col = ramp(core)
    out = np.zeros((TH, TW, 4), np.uint8)
    out[..., :3] = np.clip(col, 0, 255).astype(np.uint8)
    out[..., 3] = (alpha * 255).astype(np.uint8)
    return out

def glow():
    v, u = np.mgrid[0:TH, 0:TW]
    r = np.hypot((u + .5) / TW - .5, (v + .5) / TH - .5) * 2
    a = np.clip(1 - r, 0, 1) ** 1.8
    out = np.zeros((TH, TW, 4), np.uint8)
    out[..., 0] = 255; out[..., 1] = 110; out[..., 2] = 20; out[..., 3] = (a * 255).astype(np.uint8)
    return out

def spark():
    v, u = np.mgrid[0:TH, 0:TW]
    r = np.hypot((u + .5) / TW - .5, (v + .5) / TH - .5) * 2
    a = np.clip(1 - r * 1.6, 0, 1) ** 1.2
    out = np.zeros((TH, TW, 4), np.uint8)
    out[..., 0] = 255; out[..., 1] = 215; out[..., 2] = 110; out[..., 3] = (a * 255).astype(np.uint8)
    return out

tiles = [flame(i) for i in range(4)] + [glow(), spark()]
sheet = np.concatenate(tiles, axis=1)
os.makedirs(os.path.join(RES, 'textures', 'entity'), exist_ok=True)
png(os.path.join(RES, 'textures', 'entity', 'fire_field.png'), TW * 6, TH, [[tuple(int(x) for x in sheet[y, xx]) for xx in range(TW * 6)] for y in range(TH)])
