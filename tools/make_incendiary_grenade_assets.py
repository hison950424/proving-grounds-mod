# 檔案: make_incendiary_grenade_assets.py
# 目的: 自製燃燒彈（AN-M14 外型）的原創素材：物品貼圖、TaCZ 第一人稱模型（沿用破片手榴彈骨架與動畫，只換彈體）、物品模型。
import json, os, sys
import numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from make_impact_grenade_assets import png, RES

def item_texture():
    # 參考 AN-M14 燃燒彈：紅色圓筒、黑色標示字（粗黑條代替字）、灰色引信、黑色保險桿與銀色拉環
    N = 256; H = N // 2
    rng = np.random.default_rng(7)
    img = np.zeros((N, N, 4)); img[..., 3] = 255
    yy, xx = np.mgrid[0:H, 0:H]
    def noise(scale, amp):
        g = rng.standard_normal((H // scale + 2, H // scale + 2))
        return np.kron(g, np.ones((scale, scale)))[:H, :H] * amp
    shade = 1.0 + 0.10 * np.cos(yy / H * np.pi) + noise(4, 0.03) + noise(16, 0.04) + rng.standard_normal((H, H)) * 0.015
    col = np.array([196.0, 42.0, 30.0])[None, None, :] * shade[..., None]
    # 兩行「文字」：粗白條與間隔的方塊，像 M18／SMOKE 的標示
    for y0, y1, step in ((20, 44, 18), (54, 74, 14)):
        for x0 in range(14, H - 14, step):
            col[y0:y1, x0:x0 + step - 5] = [30, 28, 28]
    img[:H, :H, :3] = np.clip(col, 0, 255)
    m = np.array([128.0, 130.0, 134.0])[None, None, :] + noise(6, 3)[..., None] + rng.standard_normal((H, H, 1)) * 2
    img[:H, H:, :3] = np.clip(m, 0, 255)
    c = np.array([40.0, 40.0, 44.0])[None, None, :] * (1.0 + noise(6, 0.015)[..., None])
    img[H:, :H, :3] = np.clip(c, 0, 255)
    img[H:, H:, :3] = 0; img[H:, H:, 3] = 0
    png(os.path.join(RES, 'textures', 'item', 'incendiary_grenade.png'), N, N, [[tuple(int(v) for v in img[y, x]) for x in range(N)] for y in range(N)])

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
    G = g['minecraft:geometry'][0]; G['description']['identifier'] = 'geometry.pg_incendiary_grenade'
    def cube(a, b, reg):
        f = {'uv': list(reg), 'uv_size': [128, 128]}
        return {'origin': a, 'size': [round(b[i] - a[i], 3) for i in range(3)], 'uv': {k: dict(f) for k in ('north', 'east', 'south', 'west', 'up', 'down')}}
    for b in G['bones']:
        if b['name'] == 'base': b['cubes'] = [cube(p[1], p[2], p[3]) for p in PARTS]
    json.dump(g, open(os.path.join(RES, 'geo_models', 'throwable', 'incendiary_grenade_geo.json'), 'w'), indent=1)

def model():
    def box(a, b, uv): return {'from': [a[0] + 8, a[1], a[2] + 8], 'to': [b[0] + 8, b[1], b[2] + 8], 'faces': {k: {'uv': {A: [0, 0, 8, 8], B: [8, 0, 16, 8], C: [0, 8, 8, 16]}[uv], 'texture': '#item'} for k in ('north', 'east', 'south', 'west', 'up', 'down')}}
    els = [box(p[1], p[2], p[3]) for p in PARTS]
    m = {'texture_size': [256, 256], 'textures': {'item': 'provinggrounds:item/incendiary_grenade', 'particle': 'provinggrounds:item/incendiary_grenade'}, 'elements': els,
         'display': json.load(open(os.path.join(RES, 'models', 'item', 'frag_grenade.json')))['display']}
    json.dump(m, open(os.path.join(RES, 'models', 'item', 'incendiary_grenade.json'), 'w', encoding='utf-8'), indent=2)


if __name__ == '__main__':
    item_texture(); geo(); model()
