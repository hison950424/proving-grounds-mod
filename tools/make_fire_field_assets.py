# 檔案: make_fire_field_assets.py
# 目的: 燃燒彈火場的原創貼圖 textures/entity/fire_field.png：6 格 64x64 橫排＝4 格火焰動畫（底寬頂尖、白黃核心、橘紅外緣、邊緣點狀鏤空）、
#   1 格地面橘色光暈（放射狀淡出）、1 格火星（小亮點）。程式合成，固定亂數種子。
import os, sys
import numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from make_impact_grenade_assets import png, RES

T = 64
def flame(seed):
    rng = np.random.default_rng(seed)
    yy, xx = np.mgrid[0:T, 0:T]
    ph = rng.uniform(0, 6.28, 3)
    t = (T - yy) / T                                 # 0 底 → 1 頂
    cx = T / 2 + 5 * np.sin(t * 5 + ph[0]) * t        # 火舌隨高度左右擺
    half = (T * 0.40) * np.clip(1 - t ** 1.6, 0, 1) * (0.85 + 0.15 * np.sin(t * 9 + ph[1]))
    d = np.abs(xx - cx) / np.maximum(half, 1e-3)
    inside = np.clip(1 - d, 0, 1)
    dither = rng.random((T, T))
    alpha = np.where(inside > 0.12 + 0.35 * dither * (t > 0.55), 1.0, 0.0) * np.clip(inside * 3.0, 0, 1)
    core = np.clip(inside * 1.4 - t * 0.9, 0, 1)      # 核心：靠近底部中央最亮
    r = np.clip(255 * (1.0 - 0.1 * t), 0, 255)
    g = np.clip(70 + 190 * core + 40 * (1 - t) * inside, 0, 255)
    b = np.clip(10 + 190 * core ** 2, 0, 255)
    out = np.zeros((T, T, 4), np.uint8)
    out[..., 0] = r; out[..., 1] = g; out[..., 2] = b; out[..., 3] = (alpha * 255).astype(np.uint8)
    return out

def glow():
    yy, xx = np.mgrid[0:T, 0:T]
    r = np.hypot(xx - T / 2 + .5, yy - T / 2 + .5) / (T / 2)
    a = np.clip(1 - r, 0, 1) ** 1.8
    out = np.zeros((T, T, 4), np.uint8)
    out[..., 0] = 255; out[..., 1] = 120; out[..., 2] = 24; out[..., 3] = (a * 255).astype(np.uint8)
    return out

def spark():
    yy, xx = np.mgrid[0:T, 0:T]
    r = np.hypot(xx - T / 2 + .5, yy - T / 2 + .5) / (T / 2)
    a = np.clip(1 - r * 1.6, 0, 1) ** 1.2
    out = np.zeros((T, T, 4), np.uint8)
    out[..., 0] = 255; out[..., 1] = 220; out[..., 2] = 120; out[..., 3] = (a * 255).astype(np.uint8)
    return out

tiles = [flame(s) for s in (3, 11, 29, 47)] + [glow(), spark()]
sheet = np.concatenate(tiles, axis=1)
os.makedirs(os.path.join(RES, 'textures', 'entity'), exist_ok=True)
png(os.path.join(RES, 'textures', 'entity', 'fire_field.png'), T * 6, T, [[tuple(int(v) for v in sheet[y, x]) for x in range(T * 6)] for y in range(T)])
