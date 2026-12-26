# 檔案: make_impact_grenade_assets.py
# 目的: 瞬爆（撞擊式）手榴彈的原創素材：貼圖 textures/item/impact_grenade.png（256x256 黑色格紋彈體）、
#   TaCZ 第一人稱模型 geo_models/throwable/impact_grenade_geo.json（沿用破片手榴彈的骨架與動畫，只換彈體外形）、
#   物品模型 models/item/impact_grenade.json。外形參考 82-2 式（粗橢圓格紋彈體、寬領口、側邊彈片）。不使用任何 TaCZ／lrtactical 素材。
import json, os, struct, zlib
import numpy as np
RES = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'src', 'main', 'resources', 'assets', 'provinggrounds')

def png(path, w, h, px):
    raw = b''.join(b'\x00' + bytes(sum((list(px[y][x]) for x in range(w)), [])) for y in range(h))
    def chunk(t, d): c = struct.pack('>I', len(d)) + t + d; return c + struct.pack('>I', zlib.crc32(t + d) & 0xffffffff)
    open(path, 'wb').write(b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', w, h, 8, 6, 0, 0, 0)) + chunk(b'IDAT', zlib.compress(raw, 9)) + chunk(b'IEND', b''))

def texture():
    N = 256; H = N // 2
    rng = np.random.default_rng(82)
    img = np.zeros((N, N, 4)); img[..., 3] = 255
    yy, xx = np.mgrid[0:H, 0:H]
    def noise(scale, amp):
        g = rng.standard_normal((H // scale + 2, H // scale + 2))
        return np.kron(g, np.ones((scale, scale)))[:H, :H] * amp
    cell = 32; gw = 6
    fx, fy = xx % cell, yy % cell
    groove = (fx >= cell - gw) | (fy >= cell - gw)
    bevel = np.where((fx < 4) | (fy < 4), 0.22, 0) * (~groove)
    bevel -= np.where(((fx >= cell - gw - 4) & (fx < cell - gw)) | ((fy >= cell - gw - 4) & (fy < cell - gw)), 0.18, 0) * (~groove)
    shade = 1.0 + bevel - np.where(groove, 0.55, 0) + noise(4, 0.04) + noise(16, 0.05) + rng.standard_normal((H, H)) * 0.02
    col = np.array([46.0, 48.0, 52.0])[None, None, :] * shade[..., None]
    wear = (noise(8, 1.0) > 1.7) & ~groove
    col[wear] = col[wear] * 0.5 + np.array([110.0, 112.0, 116.0]) * 0.5
    img[:H, :H, :3] = col
    streak = rng.standard_normal((H, 1)) * 0.05 + rng.standard_normal((H, H)) * 0.015
    grad = 0.95 + 0.25 * np.cos((yy / H) * np.pi * 2 - 0.6)
    edge = np.where((yy < 6) | (xx < 6), 0.22, 0) - np.where((yy >= H - 6) | (xx >= H - 6), 0.2, 0)
    m = 118 + 55 * (grad - 1) + 255 * (streak + edge)   # 領口與彈片：偏暗的拉絲鋼，和破片手榴彈的亮鋼區分
    for _ in range(14):
        y0 = rng.integers(0, H); x0 = rng.integers(0, H - 30); L = rng.integers(10, 30)
        m[y0, x0:x0 + L] += rng.choice([-26, 30])
    img[:H, H:, 0] = np.clip(m, 0, 255); img[:H, H:, 1] = np.clip(m + 2, 0, 255); img[:H, H:, 2] = np.clip(m + 6, 0, 255)
    c = 30 + noise(6, 3) + rng.standard_normal((H, H)) * 2
    img[H:, :H, 0] = np.clip(c, 0, 255); img[H:, :H, 1] = np.clip(c * 1.03, 0, 255); img[H:, :H, 2] = np.clip(c * 1.1, 0, 255)
    img[H:, H:, :3] = 0; img[H:, H:, 3] = 0
    px = [[tuple(int(v) for v in img[y, x]) for x in range(N)] for y in range(N)]
    png(os.path.join(RES, 'textures', 'item', 'impact_grenade.png'), N, N, px)

# 彈體各層（y0, y1, 半寬）：比破片手榴彈更圓胖；環帶；領口；頂蓋；彈片
LAYERS = ((1.0, 2.0, 2.3), (2.0, 3.5, 3.4), (3.5, 6.5, 3.9), (6.5, 8.0, 3.4), (8.0, 8.6, 2.6))
BANDS = (3.3, 6.3)
COLLAR = (8.6, 10.4, 2.8)
A, B, C = (0, 0), (128, 0), (0, 128)

def geo():
    g = json.load(open(os.path.join(RES, 'geo_models', 'throwable', 'frag_grenade_geo.json')))
    G = g['minecraft:geometry'][0]
    G['description']['identifier'] = 'geometry.pg_impact_grenade'
    def cube(a, b, reg):
        f = {'uv': list(reg), 'uv_size': [128, 128]}
        return {'origin': a, 'size': [round(b[i] - a[i], 3) for i in range(3)], 'uv': {k: dict(f) for k in ('north', 'east', 'south', 'west', 'up', 'down')}}
    cs = []
    for y0, y1, r in LAYERS: cs.append(cube([-r, y0, -r], [r, y1, r], A))
    for y in BANDS: cs.append(cube([-4.0, y, -4.0], [4.0, y + 0.4, 4.0], C))
    y0, y1, r = COLLAR; cs.append(cube([-r, y0, -r], [r, y1, r], B))
    cs.append(cube([-1.3, 10.4, -1.3], [1.3, 11.3, 1.3], B))           # 頂蓋
    cs.append(cube([3.95, 2.4, -0.9], [4.45, 10.6, 0.9], B))           # 彈片
    cs.append(cube([1.0, 10.0, -0.9], [4.45, 10.6, 0.9], B))           # 彈片勾在領口上的鉤
    for b in G['bones']:
        if b['name'] == 'base': b['cubes'] = cs
    # 插銷環移到頂蓋側邊
    json.dump(g, open(os.path.join(RES, 'geo_models', 'throwable', 'impact_grenade_geo.json'), 'w'), indent=1)

def model():
    def face(u): return {'uv': u, 'texture': '#item'}
    def box(a, b, uv): return {'from': a, 'to': b, 'faces': {k: face(uv) for k in ('north', 'east', 'south', 'west', 'up', 'down')}}
    BODY, METAL, DARK = [0, 0, 8, 8], [8, 0, 16, 8], [0, 8, 8, 16]
    els = [box([8 - r, y0, 8 - r], [8 + r, y1, 8 + r], BODY) for y0, y1, r in LAYERS]
    els += [box([4.0, y, 4.0], [12.0, y + 0.4, 12.0], DARK) for y in BANDS]
    y0, y1, r = COLLAR; els.append(box([8 - r, y0, 8 - r], [8 + r, y1, 8 + r], METAL))
    els.append(box([6.7, 10.4, 6.7], [9.3, 11.3, 9.3], METAL))
    els.append(box([11.95, 2.4, 7.1], [12.45, 10.6, 8.9], METAL))
    els.append(box([9.0, 10.0, 7.1], [12.45, 10.6, 8.9], METAL))
    els.append(box([5.0, 10.6, 7.75], [7.0, 11.0, 8.25], METAL))
    els.append(box([4.4, 10.0, 7.75], [4.8, 11.0, 8.25], METAL))
    m = {'texture_size': [256, 256], 'textures': {'item': 'provinggrounds:item/impact_grenade', 'particle': 'provinggrounds:item/impact_grenade'}, 'elements': els,
         'display': json.load(open(os.path.join(RES, 'models', 'item', 'frag_grenade.json')))['display']}
    json.dump(m, open(os.path.join(RES, 'models', 'item', 'impact_grenade.json'), 'w', encoding='utf-8'), indent=2)

if __name__ == '__main__':
    texture(); geo(); model()
