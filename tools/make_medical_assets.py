# 檔案: make_medical_assets.py
# 目的: 自製醫療用品（0.89.5）的原創素材：繃帶（小）與針頭（大）。
#   物品圖示 textures/item/medical_bandage.png、medical_syringe.png（32x32）、
#   TaCZ 第一人稱模型貼圖 textures/item/medical_atlas.png（64x64，每 16x16 一種材質）、
#   骨架沿用進化核心（手臂骨架相同）只換 base 骨的方塊：geo_models/item/medical_bandage_geo.json、medical_syringe_geo.json，
#   物品模型 models/item/medical_bandage.json、medical_syringe.json。不使用任何 TaCZ／lrtactical 素材。
import json, os, sys
import numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from make_impact_grenade_assets import png, RES

REG = {'beige': (0, 0), 'top': (16, 0), 'metal': (32, 0), 'strap': (48, 0), 'plastic': (0, 16), 'fluid': (16, 16), 'rubber': (32, 16)}

def atlas():
    rng = np.random.default_rng(89)
    img = np.zeros((64, 64, 4), dtype=float); img[..., 3] = 255
    def fill(name, fn):
        x0, y0 = REG[name]
        for y in range(16):
            for x in range(16):
                img[y0 + y, x0 + x, :3] = fn(x, y)
    n = lambda a: rng.standard_normal() * a
    # 膚色彈性繃帶：橫向織紋
    fill('beige', lambda x, y: np.array([222.0, 184.0, 150.0]) * (1.0 + (0.045 if y % 2 else -0.03) + n(0.02)))
    # 頂面：由外往內的螺旋（以到中心的距離做環）
    fill('top', lambda x, y: np.array([236.0, 202.0, 170.0]) * (1.0 + (0.05 if int(((x - 7.5) ** 2 + (y - 7.5) ** 2) ** 0.5 * 1.3) % 2 else -0.03) + n(0.015)))
    fill('metal', lambda x, y: np.array([196.0, 200.0, 206.0]) * (1.0 + (0.12 if x < 2 or y < 2 else (-0.15 if x > 13 or y > 13 else 0)) + n(0.015)))
    fill('strap', lambda x, y: np.array([176.0, 150.0, 140.0]) * (1.0 + (0.04 if x % 2 else -0.03) + n(0.02)))
    fill('plastic', lambda x, y: np.array([222.0, 232.0, 238.0]) * (1.0 + (0.05 if x < 2 else (-0.08 if x > 13 else 0)) + n(0.015)))
    fill('fluid', lambda x, y: np.array([196.0, 36.0, 48.0]) * (1.0 + (0.18 if x < 3 else (-0.12 if x > 12 else 0)) + n(0.02)))
    fill('rubber', lambda x, y: np.array([48.0, 50.0, 56.0]) * (1.0 + n(0.03)))
    img = np.clip(img, 0, 255)
    png(os.path.join(RES, 'textures', 'item', 'medical_atlas.png'), 64, 64, [[tuple(int(v) for v in img[y, x]) for x in range(64)] for y in range(64)])

def cube(origin, size, reg, rot=None):
    f = {'uv': list(REG[reg]), 'uv_size': [16, 16]}
    c = {'origin': [round(v, 3) for v in origin], 'size': [round(v, 3) for v in size], 'uv': {k: dict(f) for k in ('north', 'east', 'south', 'west', 'up', 'down')}}
    if rot: c['pivot'] = [0, 6, 0]; c['rotation'] = rot
    return c

def bandage_cubes():
    out = []
    # 直立圓柱（八角近似）：兩個方柱相差 45 度；頂面疊薄片當螺旋頂
    out.append(cube([-2.5, 2.5, -2.5], [5, 7, 5], 'beige'))
    out.append(cube([-2.5, 2.52, -2.5], [5, 6.96, 5], 'beige', [0, 45, 0]))
    out.append(cube([-1.9, 9.5, -1.9], [3.8, 0.05, 3.8], 'top'))
    for z in (-1, 1):
        zz = 2.62 if z > 0 else -2.82
        for y in (4.4, 7.0):
            out.append(cube([-1.9, y, zz], [3.8, 0.8, 0.2], 'strap'))      # 鬆緊帶
            out.append(cube([-0.9, y - 0.25, zz + (0.2 if z > 0 else -0.15)], [1.6, 1.3, 0.15], 'metal'))  # 金屬扣夾
    return out

def syringe_split():
    """針頭拆成三個骨：base（針、座、筒環、凸緣）、fluid（藥液，往下縮）、plunger（推桿與壓盤，往下推）。"""
    k = 0.8
    def sc(a, sz, reg): return cube([v * k for v in a], [v * k for v in sz], reg)
    base = [sc([-0.2, 0.0, -0.2], [0.4, 2.6, 0.4], 'metal'), sc([-0.7, 2.6, -0.7], [1.4, 0.9, 1.4], 'plastic'),
            sc([-1.3, 3.5, -1.3], [2.6, 0.7, 2.6], 'plastic'), sc([-1.3, 9.4, -1.3], [2.6, 0.7, 2.6], 'plastic'),
            sc([-2.6, 9.7, -0.5], [5.2, 0.6, 1.0], 'plastic')]
    fluid = {'name': 'fluid', 'parent': 'grenade', 'pivot': [0, 4.2 * k, 0], 'cubes': [sc([-1.05, 4.2, -1.05], [2.1, 5.2, 2.1], 'fluid')]}
    plunger = {'name': 'plunger', 'parent': 'grenade', 'pivot': [0, 6, 0],
               'cubes': [sc([-0.45, 10.3, -0.45], [0.9, 3.2, 0.9], 'rubber'), sc([-1.6, 13.5, -1.6], [3.2, 0.6, 3.2], 'plastic')]}
    return base, [fluid, plunger]

def syringe_cubes():
    parts = [
        ([-0.2, 0.0, -0.2], [0.4, 2.6, 0.4], 'metal'),      # 針頭
        ([-0.7, 2.6, -0.7], [1.4, 0.9, 1.4], 'plastic'),    # 針座
        ([-1.3, 3.5, -1.3], [2.6, 0.7, 2.6], 'plastic'),    # 筒身下環
        ([-1.05, 4.2, -1.05], [2.1, 5.2, 2.1], 'fluid'),    # 藥液
        ([-1.3, 9.4, -1.3], [2.6, 0.7, 2.6], 'plastic'),    # 筒身上環
        ([-2.6, 9.7, -0.5], [5.2, 0.6, 1.0], 'plastic'),    # 手指凸緣
        ([-0.45, 10.3, -0.45], [0.9, 3.2, 0.9], 'rubber'),  # 推桿
        ([-1.6, 13.5, -1.6], [3.2, 0.6, 3.2], 'plastic'),   # 壓盤
    ]
    s = 0.8
    return [cube([a[0] * s, a[1] * s, a[2] * s], [b * s for b in sz], r) for a, sz, r in parts]

def geo(name, ident, cubes, extra=None):
    g = json.load(open(os.path.join(RES, 'geo_models', 'item', 'evolution_core_geo.json')))
    G = g['minecraft:geometry'][0]
    G['description']['identifier'] = ident
    G['description']['texture_width'] = 64; G['description']['texture_height'] = 64
    for b in G['bones']:
        if b['name'] == 'base': b['cubes'] = cubes
    for e in (extra or []): G['bones'].append(e)
    json.dump(g, open(os.path.join(RES, 'geo_models', 'item', name + '_geo.json'), 'w'), indent=1)

# ---- 物品圖示（32x32）----
def px_canvas():
    return np.zeros((32, 32, 4), dtype=float)

def put(img, x, y, c):
    if 0 <= x < 32 and 0 <= y < 32: img[y, x] = (c[0], c[1], c[2], 255)

def rect(img, x0, y0, x1, y1, c):
    for y in range(y0, y1):
        for x in range(x0, x1): put(img, x, y, c)

def save_icon(img, name):
    png(os.path.join(RES, 'textures', 'item', name + '.png'), 32, 32, [[tuple(int(v) for v in img[y, x]) for x in range(32)] for y in range(32)])

def bandage_icon():
    img = px_canvas(); ol = (96, 64, 48)
    body, hi, dk = (222, 184, 150), (236, 202, 170), (190, 150, 120)
    rect(img, 9, 8, 24, 28, ol); rect(img, 10, 9, 23, 27, body)
    for y in range(10, 27, 2): rect(img, 10, y, 23, y + 1, dk if y % 4 == 0 else (230, 194, 160))
    rect(img, 10, 9, 12, 27, hi); rect(img, 21, 9, 23, 27, dk)
    for y in range(4, 9):  # 頂面橢圓
        w = [6, 8, 8, 8, 7][y - 4]
        rect(img, 16 - w, y, 16 + w + 1 - 1, y + 1, ol if y in (4,) else hi)
    rect(img, 9, 7, 24, 9, ol); rect(img, 10, 7, 23, 8, hi)
    for y0 in (13, 21):  # 金屬扣夾
        rect(img, 13, y0, 20, y0 + 1, (150, 120, 112)); rect(img, 12, y0 - 2, 15, y0 + 3, ol); rect(img, 13, y0 - 1, 14, y0 + 2, (205, 210, 216))
    return img

def syringe_icon():
    img = px_canvas(); ol = (50, 52, 60)
    # u：沿針筒軸（0 針尖 ~ 30 壓盤），v：垂直軸；45 度斜放（針尖在左下）
    for y in range(32):
        for x in range(32):
            u = (x - (31 - y)) / 1.414 + 15  # 沿軸座標
            v = (x + (31 - y) - 31) / 1.414  # 垂直座標
            c = None
            if 0 <= u < 6 and abs(v) < 0.8: c = (205, 210, 216)
            elif 6 <= u < 8 and abs(v) < 1.8: c = (222, 232, 238)
            elif 8 <= u < 9.5 and abs(v) < 3.2: c = (222, 232, 238)
            elif 9.5 <= u < 20 and abs(v) < 2.6: c = (196, 36, 48) if abs(v) < 2.0 else ol
            elif 20 <= u < 21.5 and abs(v) < 3.2: c = (222, 232, 238)
            elif 21.5 <= u < 22.5 and abs(v) < 6.2: c = (222, 232, 238)
            elif 22.5 <= u < 27 and abs(v) < 0.9: c = (48, 50, 56)
            elif 27 <= u < 28.5 and abs(v) < 3.8: c = (222, 232, 238)
            if c: img[y, x] = (*c, 255)
    # 描邊
    out = img.copy()
    for y in range(32):
        for x in range(32):
            if img[y, x, 3] == 0:
                for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                    xx, yy = x + dx, y + dy
                    if 0 <= xx < 32 and 0 <= yy < 32 and img[yy, xx, 3] > 0: out[y, x] = (*ol, 255)
    return out

def animations():
    """沿用電池的雙手動作（舉到胸前往內壓），另外加上物品自己的動作：繃帶捲轉三圈、針筒推桿推到底且藥液減少；進度結束物品縮到 0。"""
    src = json.load(open(os.path.join(RES, 'animations', 'item', 'battery.animation.json')))
    for name, extra in (('medical_bandage', {'base': {'rotation': {'0.0': [0, 0, 0], '0.9': [0, 1080, 0]}}}),
                        ('medical_syringe', {'plunger': {'position': {'0.0': [0, 0, 0], '0.2': [0, 0, 0], '0.85': [0, -3.9, 0]}},
                                             'fluid': {'scale': {'0.0': [1, 1, 1], '0.2': [1, 1, 1], '0.85': [1, 0.04, 1]}}})):
        a = json.loads(json.dumps(src))
        a['animations']['use']['bones'].update(extra)
        json.dump(a, open(os.path.join(RES, 'animations', 'item', name + '.animation.json'), 'w'), indent=1)

def models():
    for n in ('medical_bandage', 'medical_syringe'):
        json.dump({'parent': 'minecraft:item/generated', 'textures': {'layer0': 'provinggrounds:item/' + n}},
                  open(os.path.join(RES, 'models', 'item', n + '.json'), 'w', encoding='utf-8'), indent=2)

if __name__ == '__main__':
    atlas()
    geo('medical_bandage', 'geometry.pg_medical_bandage', bandage_cubes())
    sbase, sextra = syringe_split()
    geo('medical_syringe', 'geometry.pg_medical_syringe', sbase, sextra)
    animations()
    save_icon(bandage_icon(), 'medical_bandage'); save_icon(syringe_icon(), 'medical_syringe')
    models()
