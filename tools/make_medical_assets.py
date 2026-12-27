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

REG = {'beige': (0, 0), 'top': (16, 0), 'metal': (32, 0), 'strap': (48, 0), 'plastic': (0, 16), 'fluid': (16, 16), 'rubber': (32, 16), 'grad': (48, 16), 'hub': (0, 32), 'clip': (16, 32), 'wall': (32, 32)}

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
    # 0.89.5 之三：更寫實的材質（照使用者給的繃帶與針筒照片）
    # 繃帶：粗織紋（縱線＋橫向壓紋）、深淺不一的線頭
    fill('beige', lambda x, y: np.array([218.0, 176.0, 142.0]) * (1.0 + (0.10 if (x + (y // 3)) % 3 == 0 else (-0.07 if (x + y // 3) % 3 == 1 else 0.0)) + (0.06 if y % 4 == 0 else (-0.05 if y % 4 == 3 else 0.0)) + n(0.04)))
    fill('strap', lambda x, y: np.array([170.0, 140.0, 132.0]) * (1.0 + (0.08 if y % 3 == 0 else -0.05) + n(0.03)))
    # 金屬扣夾：銀色方框，中間一個黑色長孔，邊緣高光
    def clipfn(x, y):
        hole = 5 <= x <= 10 and 3 <= y <= 12
        if hole: return np.array([40.0, 36.0, 38.0])
        edge = x < 2 or y < 2
        return np.array([214.0, 218.0, 224.0]) * (1.08 if edge else (0.78 if (x > 13 or y > 13) else 1.0)) + n(2.5)
    fill('clip', clipfn)
    # 針筒壁（透明塑膠）：淡藍灰，兩側高光
    fill('wall', lambda x, y: np.array([206.0, 224.0, 234.0]) * (1.0 + (0.08 if x < 2 else (-0.1 if x > 13 else 0)) + n(0.012)))
    # 刻度面：淡藍灰底，右側黑色刻度線（短線每 2 格、長線每 4 格）、中間數字以細點表示
    def gradfn(x, y):
        c = np.array([206.0, 224.0, 234.0])
        if y % 2 == 0 and x >= 9: c = np.array([30.0, 34.0, 40.0]) if (y % 4 == 0 or x >= 11) else c
        if y % 4 == 0 and x >= 7: c = np.array([30.0, 34.0, 40.0])
        if x == 3 and y % 4 == 2: c = np.array([60.0, 66.0, 74.0])
        return c + n(1.5)
    fill('grad', gradfn)
    fill('hub', lambda x, y: np.array([232.0, 196.0, 200.0]) * (1.0 + (0.07 if x < 2 else (-0.1 if x > 13 else 0)) + n(0.012)))
    fill('rubber', lambda x, y: np.array([26.0, 28.0, 32.0]) * (1.0 + (0.5 if y < 2 else 0) + n(0.04)))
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
            out.append(cube([-1.6, y - 0.35, zz + (0.2 if z > 0 else -0.35)], [1.9, 1.5, 0.15], 'clip'))  # 方框金屬扣夾（中間有孔）
    return out

def syringe_split():
    """針筒：base（細針、針座、透明筒壁含刻度、凸緣）、fluid（藥液）、plunger（黑橡膠塞、十字推桿、壓盤，往下推）、cap（針帽）。"""
    k = 0.8
    def sc(a, sz, reg): return cube([v * k for v in a], [v * k for v in sz], reg)
    base = [sc([-0.15, 0.0, -0.15], [0.3, 3.4, 0.3], 'metal'),                 # 細針
            sc([-0.55, 3.4, -0.55], [1.1, 1.0, 1.1], 'hub'),                   # 針座（粉色）
            sc([-0.8, 4.4, -0.8], [1.6, 0.5, 1.6], 'metal'),                   # 接頭
            sc([-1.25, 4.9, -1.25], [0.3, 6.4, 2.5], 'wall'), sc([0.95, 4.9, -1.25], [0.3, 6.4, 2.5], 'wall'),   # 筒壁左右
            sc([-0.95, 4.9, -1.25], [1.9, 6.4, 0.3], 'wall'),                                        # 後壁
            sc([-0.95, 4.9, 0.95], [0.45, 6.4, 0.3], 'wall'), sc([0.5, 4.9, 0.95], [0.45, 6.4, 0.3], 'grad'),  # 前壁只留左右兩條（右條帶刻度），中間開窗看得到藥液
            sc([-0.95, 4.9, -0.95], [1.9, 0.5, 1.9], 'rubber'),                # 筒底橡膠圈
            sc([-2.6, 11.2, -0.6], [5.2, 0.5, 1.2], 'wall')]                   # 手指凸緣
    fluid = {'name': 'fluid', 'parent': 'grenade', 'pivot': [0, 5.4 * k, 0], 'cubes': [sc([-0.95, 5.4, -0.95], [1.9, 5.1, 1.9], 'fluid')]}
    plunger = {'name': 'plunger', 'parent': 'grenade', 'pivot': [0, 6, 0],
               'cubes': [sc([-0.95, 10.5, -0.95], [1.9, 0.9, 1.9], 'rubber'),    # 黑橡膠塞
                         sc([-0.25, 11.4, -0.9], [0.5, 4.8, 1.8], 'wall'), sc([-0.9, 11.4, -0.25], [1.8, 4.8, 0.5], 'wall'),  # 十字推桿
                         sc([-1.7, 16.2, -1.7], [3.4, 0.5, 3.4], 'wall')]}     # 壓盤
    cap = {'name': 'cap', 'parent': 'grenade', 'pivot': [0, 0, 0],
           'cubes': [sc([-0.6, -0.1, -0.6], [1.2, 3.7, 1.2], 'hub')]}          # 針帽（粉色）
    return base, [fluid, plunger, cap]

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
    g = json.load(open(os.path.join(RES, 'geo_models', 'throwable', 'frag_grenade_geo.json')))
    G = g['minecraft:geometry'][0]
    G['description']['identifier'] = ident
    G['description']['texture_width'] = 64; G['description']['texture_height'] = 64
    for b in G['bones']:
        if b['name'] == 'base': b['cubes'] = cubes
        if b['name'] == 'ring': b['cubes'] = []  # 破片手榴彈的插銷拉環不要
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
    """彈性繃帶捲：斜上視角的圓柱（頂面橢圓帶螺旋、側面依圓柱法線打光並有織紋），中段兩條鬆緊帶與方框金屬扣夾。"""
    import math
    img = px_canvas(); ol = (84, 56, 44)
    cx, rx, ry = 15.5, 10.5, 3.6        # 圓柱中心、半寬、頂面橢圓半高
    top_y, bot_y = 7.5, 25.0            # 頂面中心 y、底面中心 y
    for y in range(32):
        for x in range(32):
            dx = (x + 0.5 - cx) / rx
            if abs(dx) > 1: continue
            # 頂面橢圓
            ey = (y + 0.5 - top_y) / ry
            if dx * dx + ey * ey <= 1.0:
                r = math.sqrt(dx * dx + ey * ey)
                ring = int(r * 7.0) % 2
                shade = 1.08 if ring else 0.97
                c = (236 * shade, 204 * shade, 172 * shade)
                if r < 0.16: c = (120, 92, 76)                      # 中心孔
                img[y, x] = (*[min(255, int(v)) for v in c], 255); continue
            # 側面：上緣為頂面橢圓下半、下緣為底面橢圓下半
            top_edge = top_y + ry * math.sqrt(max(0.0, 1 - dx * dx))
            bot_edge = bot_y + ry * math.sqrt(max(0.0, 1 - dx * dx))
            if top_edge - 0.5 <= y + 0.5 <= bot_edge:
                lit = 1.0 - 0.38 * (dx + 1) / 2 + 0.10 * (1 - abs(dx - (-0.45)))   # 左亮右暗
                weave = 1.0 + (0.07 if (x + y // 2) % 3 == 0 else (-0.06 if (x + y // 2) % 3 == 1 else 0.0)) + (0.04 if y % 4 == 0 else 0)
                s = lit * weave
                img[y, x] = (min(255, int(222 * s)), min(255, int(182 * s)), min(255, int(148 * s)), 255)
    # 兩條鬆緊帶（含弧度）與方框金屬扣夾
    for by in (13, 19):
        for x in range(32):
            dx = (x + 0.5 - cx) / rx
            if abs(dx) > 1 or img[by, x, 3] == 0: continue
            yy = int(round(by + ry * math.sqrt(max(0.0, 1 - dx * dx)) - ry * 0.6))
            for k in (0, 1):
                if 0 <= yy + k < 32 and img[yy + k, x, 3] > 0:
                    sh = 1.0 - 0.3 * (dx + 1) / 2
                    img[yy + k, x] = (int(172 * sh), int(142 * sh), int(134 * sh), 255)
        # 扣夾：銀色方框＋黑色長孔，貼在正面偏左
        yc = int(round(by + ry * 0.55))
        rect(img, 12, yc - 1, 19, yc + 3, ol)
        rect(img, 13, yc, 18, yc + 2, (206, 212, 220))
        rect(img, 14, yc + 1, 17, yc + 2, (40, 36, 38))
        rect(img, 13, yc, 18, yc + 1, (236, 240, 244))
    # 外輪廓
    out = img.copy()
    for y in range(32):
        for x in range(32):
            if img[y, x, 3] == 0:
                for ddx, ddy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                    xx, yy2 = x + ddx, y + ddy
                    if 0 <= xx < 32 and 0 <= yy2 < 32 and img[yy2, xx, 3] > 0: out[y, x] = (*ol, 255)
    return out

def syringe_icon():
    img = px_canvas(); ol = (50, 52, 60)
    # u：沿針筒軸（0 針尖 ~ 30 壓盤），v：垂直軸；45 度斜放（針尖在左下）
    for y in range(32):
        for x in range(32):
            u = (x - (31 - y)) / 1.414 + 15  # 沿軸座標
            v = (x + (31 - y) - 31) / 1.414  # 垂直座標
            c = None
            if 0 <= u < 6 and abs(v) < 0.8: c = (205, 210, 216)
            elif 6 <= u < 8 and abs(v) < 1.8: c = (236, 168, 184)   # 粉色針座
            elif 8 <= u < 9.5 and abs(v) < 3.2: c = (222, 232, 238)
            elif 9.5 <= u < 20 and abs(v) < 2.6:
                if abs(v) >= 2.0: c = ol
                elif v > 1.1 and int(u) % 2 == 0: c = (40, 44, 52)                 # 刻度線
                elif v < -1.0: c = (232, 96, 104)                                  # 藥液高光
                else: c = (196, 36, 48)
            elif 20 <= u < 21.5 and abs(v) < 3.2: c = (222, 232, 238)
            elif 21.5 <= u < 22.5 and abs(v) < 6.2: c = (222, 232, 238)
            elif 20 <= u < 22.5 and abs(v) < 2.6: c = (40, 42, 48)                # 黑橡膠塞
            elif 22.5 <= u < 27 and abs(v) < 0.9: c = (206, 216, 224)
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

def models():
    for n in ('medical_bandage', 'medical_syringe'):
        json.dump({'parent': 'minecraft:item/generated', 'textures': {'layer0': 'provinggrounds:item/' + n}},
                  open(os.path.join(RES, 'models', 'item', n + '.json'), 'w', encoding='utf-8'), indent=2)

if __name__ == '__main__':
    atlas()
    geo('medical_bandage', 'geometry.pg_medical_bandage', bandage_cubes())
    sbase, sextra = syringe_split()
    geo('medical_syringe', 'geometry.pg_medical_syringe', sbase, sextra)
    save_icon(bandage_icon(), 'medical_bandage'); save_icon(syringe_icon(), 'medical_syringe')
    models()
    print('動畫請另外執行 tools/anim/mkmed2.py bandage／syringe（骨架與破片手榴彈相同，需要 arms.py 的手臂模型）')
