# 檔案: make_smoke_grenade_assets.py
# 目的: 自製煙霧彈的原創素材：物品貼圖 textures/item/smoke_grenade.png（灰白圓筒彈體）、TaCZ 第一人稱模型 geo_models/throwable/smoke_grenade_geo.json
#   （沿用破片手榴彈骨架與動畫，只換彈體外形）、物品模型 models/item/smoke_grenade.json，
#   以及煙團貼圖 textures/entity/smoke_cloud.png（384x128＝三張 128x128 的煙團，中心不透明、邊緣點狀鏤空）。
import json, os, sys
import numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from make_impact_grenade_assets import png, RES

def item_texture():
    # 參考 M18 煙霧彈：深綠色圓筒、白字標示（粗白條代替字）、白色環帶、橄欖色引信與保險桿
    N = 256; H = N // 2
    rng = np.random.default_rng(7)
    img = np.zeros((N, N, 4)); img[..., 3] = 255
    yy, xx = np.mgrid[0:H, 0:H]
    def noise(scale, amp):
        g = rng.standard_normal((H // scale + 2, H // scale + 2))
        return np.kron(g, np.ones((scale, scale)))[:H, :H] * amp
    shade = 1.0 + 0.10 * np.cos(yy / H * np.pi) + noise(4, 0.03) + noise(16, 0.04) + rng.standard_normal((H, H)) * 0.015
    col = np.array([36.0, 104.0, 52.0])[None, None, :] * shade[..., None]
    # 兩行「文字」：粗白條與間隔的方塊，像 M18／SMOKE 的標示
    for y0, y1, step in ((20, 44, 18), (54, 74, 14)):
        for x0 in range(14, H - 14, step):
            col[y0:y1, x0:x0 + step - 5] = [232, 236, 232]
    col[96:104, :] = [236, 236, 232]                      # 細白帶
    col[106:122, :] = [236, 236, 232]                      # 寬白帶
    img[:H, :H, :3] = np.clip(col, 0, 255)
    m = np.array([92.0, 98.0, 50.0])[None, None, :] + noise(6, 3)[..., None] + rng.standard_normal((H, H, 1)) * 2
    img[:H, H:, :3] = np.clip(m, 0, 255)
    c = np.array([236.0, 236.0, 232.0])[None, None, :] * (1.0 + noise(6, 0.015)[..., None])
    img[H:, :H, :3] = np.clip(c, 0, 255)
    img[H:, H:, :3] = 0; img[H:, H:, 3] = 0
    png(os.path.join(RES, 'textures', 'item', 'smoke_grenade.png'), N, N, [[tuple(int(v) for v in img[y, x]) for x in range(N)] for y in range(N)])

A, B, C = (0, 0), (128, 0), (0, 128)
PARTS = [
    ('body',  [-2.7, 1.0, -2.7], [2.7, 9.2, 2.7], A),        # 圓筒本體（綠色、白字）
    ('lid',   [-2.5, 9.2, -2.5], [2.5, 9.9, 2.5], B),        # 頂蓋
    ('fuze',  [-1.3, 9.9, -1.3], [1.3, 11.2, 1.3], B),       # 引信座
    ('lever', [2.8, 2.6, -1.0], [3.4, 10.8, 1.0], B),        # 保險桿
    ('hook',  [1.0, 10.4, -1.0], [3.4, 11.2, 1.0], B),       # 保險桿上端
]
def geo():
    g = json.load(open(os.path.join(RES, 'geo_models', 'throwable', 'frag_grenade_geo.json')))
    G = g['minecraft:geometry'][0]; G['description']['identifier'] = 'geometry.pg_smoke_grenade'
    def cube(a, b, reg):
        f = {'uv': list(reg), 'uv_size': [128, 128]}
        return {'origin': a, 'size': [round(b[i] - a[i], 3) for i in range(3)], 'uv': {k: dict(f) for k in ('north', 'east', 'south', 'west', 'up', 'down')}}
    for b in G['bones']:
        if b['name'] == 'base': b['cubes'] = [cube(p[1], p[2], p[3]) for p in PARTS]
    json.dump(g, open(os.path.join(RES, 'geo_models', 'throwable', 'smoke_grenade_geo.json'), 'w'), indent=1)

def model():
    def box(a, b, uv): return {'from': [a[0] + 8, a[1], a[2] + 8], 'to': [b[0] + 8, b[1], b[2] + 8], 'faces': {k: {'uv': {A: [0, 0, 8, 8], B: [8, 0, 16, 8], C: [0, 8, 8, 16]}[uv], 'texture': '#item'} for k in ('north', 'east', 'south', 'west', 'up', 'down')}}
    els = [box(p[1], p[2], p[3]) for p in PARTS]
    m = {'texture_size': [256, 256], 'textures': {'item': 'provinggrounds:item/smoke_grenade', 'particle': 'provinggrounds:item/smoke_grenade'}, 'elements': els,
         'display': json.load(open(os.path.join(RES, 'models', 'item', 'frag_grenade.json')))['display']}
    json.dump(m, open(os.path.join(RES, 'models', 'item', 'smoke_grenade.json'), 'w', encoding='utf-8'), indent=2)

def cloud():
    T = 128; rng = np.random.default_rng(2026)
    out = np.zeros((T, T * 3, 4), dtype=np.uint8)
    yy, xx = np.mgrid[0:T, 0:T]
    for tile in range(3):
        def noise(scale, amp):
            g = rng.standard_normal((T // scale + 3, T // scale + 3))
            return np.kron(g, np.ones((scale, scale)))[:T, :T] * amp
        cx, cy = T / 2 + rng.uniform(-4, 4), T / 2 + rng.uniform(-4, 4)
        r = np.hypot(xx - cx, yy - cy) / (T / 2)
        r = r * (1.0 + noise(16, 0.10) + noise(8, 0.05))                   # 邊界起伏成團狀
        cells = (xx // 2, yy // 2)                                          # 2px 一格的點狀鏤空
        dither = np.random.default_rng(100 + tile).random((T // 2 + 1, T // 2 + 1))[cells[1], cells[0]]
        edge = np.clip((r - 0.70) / 0.25, 0, 1)                             # 0.7 以內全實心，只有最外緣（0.7～0.95）才逐漸變稀疏
        alpha = np.where(r >= 0.95, 0, np.where(dither > edge, 255, 0)).astype(np.uint8)
        light = 0.92 + 0.10 * (1 - (yy / T)) - 0.10 * np.clip(r, 0, 1) + noise(6, 0.025) + noise(20, 0.035)
        gray = np.clip(188 * light, 0, 255)
        for c in range(3):
            out[:, tile * T:(tile + 1) * T, c] = np.clip(gray + (0, 1, 4)[c], 0, 255).astype(np.uint8)
        out[:, tile * T:(tile + 1) * T, 3] = alpha
    os.makedirs(os.path.join(RES, 'textures', 'entity'), exist_ok=True)
    png(os.path.join(RES, 'textures', 'entity', 'smoke_cloud.png'), T * 3, T, [[tuple(int(v) for v in out[y, x]) for x in range(T * 3)] for y in range(T)])

if __name__ == '__main__':
    item_texture(); geo(); model(); cloud()
