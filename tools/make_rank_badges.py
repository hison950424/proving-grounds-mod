"""段位勳章（第 31 批）：6 段位各 STEPS 小階＋戰神 1 款，96x96 像素、原創。同段位同外形與主色，每升一階裝飾更多。
用法：py tools/make_rank_badges.py
輸出：assets/provinggrounds/textures/gui/rank/<段位>_<小階>.png，預覽圖 build/rank-preview/rank_badges.png"""
import os, math
import numpy as np
from make_impact_grenade_assets import png, RES

N = 96
CX, CY = 48.0, 43.0
YY, XX = np.mgrid[0:N, 0:N] + 0.5
LIGHT = np.array((-0.55, -0.83))

def ramp(*hexes):
    return [tuple(int(h[i:i + 2], 16) for i in (0, 2, 4)) for h in hexes]

# 每段 7 階色：最暗（描邊）→ 最亮（高光）
METAL = {
    'bronze':   ramp('24110b', '4a2415', '743c1f', '9c5a2d', 'c47c42', 'e6a766', 'ffdca6'),
    'silver':   ramp('14181f', '343c49', '566171', '7f8b9b', 'a9b4c1', 'd1d9e1', 'fbfdff'),
    'gold':     ramp('2a1705', '5f380a', '935f10', 'c98c1a', 'eeb732', 'ffdc66', 'fff7c4'),
    'platinum': ramp('06201f', '0f4545', '1b7070', '32a09b', '5fcdc2', 'a0eee0', 'edfffa'),
    'diamond':  ramp('0a1238', '1b2c73', '2b4fb4', '3f7ee6', '6cb1ff', 'aedbff', 'f4fcff'),
    'master':   ramp('1b0730', '3d1268', '66229e', '9438d2', 'bf66f0', 'e2a3ff', 'fdeaff'),
    'legend':   ramp('2a0509', '5d0a14', '960f1d', 'cf2028', 'f24a37', 'ff8c5a', 'ffe0b0'),
}
DARK = {  # 盾心底色
    'bronze': ramp('1a0d09', '2d1810', '3b2117', '4a2b1d', '5b3625', '6d4430', '80543c'),
    'silver': ramp('0d1016', '1b212b', '262e3a', '323c4a', '404b5b', '505d6e', '647284'),
    'gold': ramp('1c1208', '33200b', '46300f', '5a3f14', '70501a', '876322', 'a07a2c'),
    'platinum': ramp('04130f', '082624', '0c3735', '114a47', '185e59', '22756e', '308d84'),
    'diamond': ramp('060a20', '0e1744', '14225f', '1b307c', '24409a', '3054b8', '4270d4'),
    'master': ramp('10041e', '210a3a', '301052', '40186c', '522288', '682fa4', '8242c0'),
    'legend': ramp('180306', '2e060b', '430911', '5a0d17', '73131d', '8f1c24', 'aa2a2c'),
}
GEM = {
    'bronze': ramp('3a0d08', '7c1f12', 'c0421f', 'f07a35', 'ffc27a', 'fff0d0'),
    'silver': ramp('0d2540', '1f4f84', '3a86c8', '74bdf0', 'bfe6ff', 'ffffff'),
    'gold': ramp('4a0610', '920f22', 'd8263a', 'ff6060', 'ffb0a0', 'fff0ea'),
    'platinum': ramp('3a2a04', '80600a', 'd0a41c', 'ffd84e', 'fff0a4', 'ffffee'),
    'diamond': ramp('06304a', '0c6a94', '1fb0d8', '6ae6ff', 'c0f8ff', 'ffffff'),
    'master': ramp('4a0436', '96106c', 'e02ea0', 'ff76cc', 'ffc0ea', 'fff2fb'),
    'legend': ramp('4a1c02', '9c4a06', 'ee8c12', 'ffc83c', 'fff092', 'ffffee'),
}
TRIM = METAL['gold']

class Canvas:
    def __init__(self): self.a = np.zeros((N, N, 4))
    def put(self, mask, rgb, alpha=255):
        k = alpha / 255.0
        rgb = np.asarray(rgb, float)
        src = rgb if rgb.ndim == 3 else np.broadcast_to(rgb, (N, N, 3))
        under = self.a[..., 3:4] / 255.0
        out = k + under * (1 - k)
        col = (src * k + self.a[..., :3] * under * (1 - k)) / np.maximum(out, 1e-6)
        self.a[mask, :3] = col[mask]; self.a[mask, 3] = (out * 255)[mask][:, 0]

def poly_field(pts):
    """回傳（是否在內、到邊的距離、最近邊的外法線）。"""
    p = np.asarray(pts, float); q = np.roll(p, -1, 0)
    inside = np.zeros((N, N), bool); best = np.full((N, N), 1e9); nx = np.zeros((N, N)); ny = np.zeros((N, N))
    area = np.sum(p[:, 0] * q[:, 1] - q[:, 0] * p[:, 1]); s = 1 if area > 0 else -1
    for (x0, y0), (x1, y1) in zip(p, q):
        if y0 != y1:
            c = ((y0 > YY) != (y1 > YY)) & (XX < (x1 - x0) * (YY - y0) / (y1 - y0) + x0); inside ^= c
        ex, ey = x1 - x0, y1 - y0; l2 = ex * ex + ey * ey
        if l2 == 0: continue
        t = np.clip(((XX - x0) * ex + (YY - y0) * ey) / l2, 0, 1)
        d = np.hypot(XX - x0 - t * ex, YY - y0 - t * ey); m = d < best
        l = math.sqrt(l2); best = np.where(m, d, best); nx = np.where(m, s * ey / l, nx); ny = np.where(m, -s * ex / l, ny)
    return inside, best, nx, ny

def grow(m):
    o = m.copy(); o[1:] |= m[:-1]; o[:-1] |= m[1:]; o[:, 1:] |= m[:, :-1]; o[:, :-1] |= m[:, 1:]; return o

def part(c, pts, r, bevel=3.0, flat=0.5, depth=0.42, slope=0.10, outline=True):
    """一片有斜邊的金屬／寶石板：斜邊依左上光源明暗，中間平面由上往下略暗；顏色只取色階裡的顏色。"""
    m, d, nx, ny = poly_field(pts)
    if not m.any(): return m
    if outline: c.put(grow(m) & ~m, r[0])
    lit = nx * LIGHT[0] + ny * LIGHT[1]
    ys = YY[m]; y0, y1 = ys.min(), ys.max() + 1e-6
    v = np.where(d < bevel, flat + depth * lit, flat + slope * (1 - 2 * (YY - y0) / (y1 - y0)))
    i = np.clip(np.floor(v * 6) + 1, 1, 6).astype(int)
    c.put(m, np.array(r, float)[i]); return m

def half(pts, cx=CX, cy=CY, k=1.0):
    """右半邊（由上中到下中）鏡射成整個輪廓。"""
    r = [(cx + x * k, cy + y * k) for x, y in pts]
    return r + [(2 * cx - x, y) for x, y in reversed(r) if abs(x - cx) > 1e-6]

def both(c, pts, r, **kw):
    part(c, pts, r, **kw); part(c, [(2 * CX - x, y) for x, y in reversed(pts)], r, **kw)

def gem(c, x, y, w, h, g, outline=True):
    """小寶石：四個切面加一點高光。"""
    u, v = (XX - x) / w, (YY - y) / h
    m = np.abs(u) + np.abs(v) <= 1.0
    if outline: c.put(grow(m) & ~m, g[0])
    for cond, i in ((((u < 0) & (v < 0)), 4), (((u >= 0) & (v < 0)), 3), (((u < 0) & (v >= 0)), 2), (((u >= 0) & (v >= 0)), 1)): c.put(m & cond, g[i])
    if w >= 3: c.put(np.abs(u) + np.abs(v) <= 0.42, g[3])
    c.put(m & (np.floor(XX) == math.floor(x - w * .3)) & (np.floor(YY) == math.floor(y - h * .3)), g[5])

def blade(ox, oy, ang, length, width, tip=0.62, back=0.0):
    """從根部往外的一片羽毛／尖刺（角度 0＝正右、90＝正上）。"""
    a = math.radians(ang); dx, dy = math.cos(a), -math.sin(a); px, py = -dy, dx
    f = lambda t, s: (ox + dx * length * t + px * width * s, oy + dy * length * t + py * width * s)
    return [f(0, -.35), f(tip * .55, -.55 - back), f(1, 0), f(tip, .5), f(0, .35)]

def wings(c, r, n, length, a0=8, a1=62, ox=13, oy=0, width=8, shrink=.86, curve=0.0, tip=.62):
    """n 根羽毛的翅膀，上面的最長；由下往上疊。"""
    for i in range(n):
        t = i / max(1, n - 1); ang = a0 + (a1 - a0) * t
        l = length * (shrink ** (n - 1 - i)); y = CY + oy + 9 - 13 * t
        both(c, blade(CX + ox, y, ang, l, width, tip, curve), r, bevel=1.6, flat=.45 + .10 * t, depth=.40)

def rays(c, col, n, r1, alpha, r0=10, w=2.6, off=0.0):
    ang = np.arctan2(YY - CY, XX - CX) + math.pi + math.radians(off); rad = np.hypot(XX - CX, YY - CY)
    seg = 2 * math.pi / n; d = np.abs((ang + seg / 2) % seg - seg / 2)
    odd = (np.floor((ang + seg / 2) / seg).astype(int) % 2) == 1
    lim = np.where(odd, r1 * .82, r1)
    c.put((rad > r0) & (rad < lim) & (d * rad < w * (1 - rad / lim) + .35), col, alpha)

def halo(c, r, rad, thick=2.2, gaps=0, cy=CY):
    d = np.hypot(XX - CX, YY - cy); m = np.abs(d - rad) < thick / 2
    if gaps:
        a = (np.degrees(np.arctan2(YY - cy, XX - CX)) + 360 / gaps / 2 + 90) % (360 / gaps); m &= (a > 9) & (a < 360 / gaps - 9)
    c.put(grow(m) & ~m, r[0])
    lit = ((XX - CX) * LIGHT[0] + (YY - cy) * LIGHT[1]) / np.maximum(d, 1)
    c.put(m, np.array(r, float)[np.clip(np.floor((.55 + .4 * lit) * 6) + 1, 1, 6).astype(int)])

def laurel(c, r, n, rad=29, a0=-66, step=17, size=11.0, width=5.0):
    """兩側桂枝：沿弧線一對一對往上長，葉尖朝生長方向。"""
    for i in range(n):
        a = math.radians(a0 + step * i); x, y = CX + rad * math.cos(a), CY - rad * math.sin(a)
        for k in (32, -30): both(c, blade(x, y, math.degrees(a) + 90 + k * -1, size * (1 if k > 0 else .85), width, .5), r, bevel=1.5, flat=.56, depth=.38)
        gem(c, x, y, 1.6, 1.6, r[1:], outline=False); gem(c, 2 * CX - x, y, 1.6, 1.6, r[1:], outline=False)

def crown(c, r, g, pts, y, w=12, h=9):
    """頂上的冠：3 或 5 個尖，尖端鑲寶石。"""
    xs = np.linspace(-w, w, pts); top = [(x, y - h + abs(x) / w * 3.0) for x in xs]; line = [(CX - w + 1, y + 4)]
    for i, (x, ty) in enumerate(top):
        line.append((CX + x, ty))
        if i < pts - 1: line.append((CX + (x + xs[i + 1]) / 2, y - 1))
    part(c, line + [(CX + w - 1, y + 4)], r, bevel=1.6, flat=.58, depth=.34)
    for x, ty in top: gem(c, CX + x, ty, 2.1, 2.1, g)

def glow(c, col, size):
    """整個勳章外圍的光邊（分層、不模糊）。"""
    base = c.a[..., 3] > 128; ring = base
    out = Canvas(); prev = base
    for i in range(size):
        ring = grow(prev) if i % 2 == 0 else grow(prev) | shift_diag(prev)
        out.put(ring & ~prev, col, [210, 130, 80, 45, 24][i]); prev = ring
    m = ~base & (out.a[..., 3] > c.a[..., 3]); c.a[m] = out.a[m]

def shift_diag(m):
    o = m.copy(); o[1:, 1:] |= m[:-1, :-1]; o[:-1, :-1] |= m[1:, 1:]; o[1:, :-1] |= m[:-1, 1:]; o[:-1, 1:] |= m[1:, :-1]; return o

def pips(c, n, g, y=82.0):
    """底部一排寶石＝小階數，一眼看得出是第幾階。"""
    gap = 8.0 if n <= 7 else 7.4
    for i in range(n):
        x = (i - (n - 1) / 2) * gap; gem(c, CX + x, y - (x / 30) ** 2 * 6, 3.1, 4.1, g)

CORE = {  # 右半輪廓：每個段位固定一種外形
    'bronze':   [(0, -20), (9, -17), (19, -20), (19, 3), (12, 15), (0, 24)],
    'silver':   [(0, -25), (21, -13), (21, 11), (0, 24)],
    'gold':     [(0, -26), (7, -18), (19, -20), (17, -6), (23, 1), (16, 11), (12, 20), (0, 26)],
    'platinum': [(0, -28), (8, -15), (23, -18), (18, 4), (10, 16), (0, 28)],
    'diamond':  [(0, -21), (14, -21), (25, -7), (0, 28)],
    'master':   [(0, -29), (6, -16), (16, -23), (25, -10), (18, 3), (21, 14), (9, 17), (0, 29)],
}

def core(c, t, trim):
    r = METAL[t]; pts = CORE[t]
    part(c, half(pts), r, bevel=4.2, flat=.5, depth=.46)
    if trim: part(c, half(pts, k=.86), TRIM if t != 'gold' else METAL['silver'], bevel=1.6, flat=.68, depth=.3)
    part(c, half(pts, k=.70), DARK[t], bevel=2.2, flat=.42, depth=-.34, slope=.16)

# ── 中央圖案（每段位一種）──
def bullet(c, r):
    part(c, half([(0, -13), (3, -9), (5, -3), (5, -1)] + [(0, -1)]), r, bevel=1.8, flat=.62)
    part(c, half([(0, 1), (5, 1), (5, 11), (0, 11)]), r, bevel=1.8, flat=.46)
    part(c, half([(0, 12), (6, 12), (6, 14), (0, 14)]), r, bevel=1, flat=.66)

def crosshair(c, r):
    halo(c, r, 9, 2.4)
    for x0, y0, x1, y1 in ((-1, -14, 1, -5), (-1, 5, 1, 14), (-14, -1, -5, 1), (5, -1, 14, 1)):
        part(c, [(CX + x0, CY + y0), (CX + x1, CY + y0), (CX + x1, CY + y1), (CX + x0, CY + y1)], r, bevel=.6, flat=.75, depth=.2)
    gem(c, CX, CY, 2.6, 2.6, GEM['silver'])

def star(c, r):
    for i in range(5):  # 每個角左右兩個切面
        a = math.radians(90 + i * 72); p = lambda ang, d: (CX + d * math.cos(ang), CY + 1 - d * math.sin(ang))
        for s, f in ((1, .82), (-1, .34)):
            part(c, [(CX, CY + 1), p(a, 14.5), p(a + s * math.radians(36), 6)], r, bevel=0, flat=f + (.08 if i in (0, 1) else -.04), slope=.03, outline=False)

def bolt(c, r):
    for dy, f in ((-8, .74), (1, .6), (10, .46)):
        part(c, half([(0, dy - 5), (10, dy + 1 - 4), (10, dy + 2), (0, dy + 1)], k=.95), r, bevel=1.4, flat=f, depth=.3)

def brilliant(c, r):
    P = lambda x, y: (CX + x, CY + y - 1)
    for pts, f in (([(-7, -11), (0, -11), (-5, -4)], .88), ([(0, -11), (7, -11), (5, -4)], .66), ([(-5, -4), (0, -11), (5, -4)], .97),
                   ([(-7, -11), (-5, -4), (-13, -4)], .72), ([(7, -11), (13, -4), (5, -4)], .48), ([(-13, -4), (-5, -4), (0, 14)], .60),
                   ([(-5, -4), (5, -4), (0, 14)], .78), ([(5, -4), (13, -4), (0, 14)], .32)):
        part(c, [P(*p) for p in pts], r, bevel=0, flat=f, slope=.02, outline=False)

def sword(c, r):
    part(c, half([(0, -19), (3, -14), (3, 6), (0, 6)]), METAL['silver'], bevel=1.6, flat=.66, depth=.3)
    part(c, half([(0, 6), (9, 4), (10, 7), (3, 9), (0, 9)]), TRIM, bevel=1.3, flat=.6)
    part(c, half([(0, 9), (1.6, 9), (1.6, 16), (0, 16)]), r, bevel=.8, flat=.5)
    gem(c, CX, CY + 7.5, 2.6, 2.6, GEM['master'])

EMBLEM = {'bronze': bullet, 'silver': crosshair, 'gold': star, 'platinum': bolt, 'diamond': brilliant, 'master': sword}

# ── 每小階的裝飾（由少到多）。w＝羽數 l＝羽長 w2＝第二層羽 cr＝冠尖數 lr＝桂葉 ra＝光芒 gl＝光邊 tr＝內框 sg＝肩部寶石 ha＝底部金桂枝 ──
def L(**k): return k
LEVELS = {
    'bronze': [L(), L(tr=1), L(tr=1, sg=1), L(tr=1, sg=1, w=2, l=20), L(tr=1, sg=1, w=3, l=25, cr=3, gl=2)],
    'silver': [L(w=1, l=17), L(w=2, l=22), L(w=2, l=22, tr=1, sg=1), L(w=3, l=26, tr=1, sg=1, cr=3), L(w=4, l=30, tr=1, sg=1, cr=3, gl=3)],
    'gold': [L(lr=3), L(lr=5), L(lr=5, tr=1), L(lr=6, tr=1, sg=1, cr=3), L(lr=7, tr=1, sg=1, cr=5, ra=16), L(lr=7, tr=1, sg=1, cr=5, ra=24, w=2, l=32, gl=3)],
    'platinum': [L(w=2, l=20), L(w=3, l=24), L(w=3, l=24, tr=1), L(w=3, l=28, tr=1, sg=1), L(w=4, l=30, tr=1, sg=1, cr=3),
                 L(w=4, l=32, tr=1, sg=1, cr=3, w2=3, gl=2), L(w=5, l=34, tr=1, sg=1, cr=5, w2=4, ra=16, gl=4)],
    'diamond': [L(w=2, l=20), L(w=3, l=24), L(w=3, l=24, tr=1), L(w=4, l=28, tr=1), L(w=4, l=28, tr=1, sg=1, cr=3), L(w=4, l=31, tr=1, sg=1, cr=3, w2=3),
                L(w=5, l=34, tr=1, sg=1, cr=5, w2=3, gl=2), L(w=5, l=36, tr=1, sg=1, cr=5, w2=4, ha=1, ra=16, gl=4)],
    'master': [L(w=3, l=22), L(w=3, l=27), L(w=4, l=28, tr=1), L(w=4, l=30, tr=1, sg=1), L(w=5, l=32, tr=1, sg=1), L(w=5, l=33, tr=1, sg=1, cr=3),
               L(w=5, l=34, tr=1, sg=1, cr=5, w2=4), L(w=6, l=36, tr=1, sg=1, cr=5, w2=4, ha=1, gl=3), L(w=6, l=38, tr=1, sg=1, cr=5, w2=5, ha=1, ra=24, gl=5)],
}
STEPS = 5  # 每段幾小階（要和 RankLevel.STEPS 一致）；從上面的裝飾清單平均挑，第一與最後一定保留
LEVELS = {t: [v[round(i * (len(v) - 1) / (STEPS - 1))] for i in range(STEPS)] for t, v in LEVELS.items()}
WING = {  # 各段位的羽翼造型
    'bronze': dict(a0=0, a1=34, width=8, shrink=.80, tip=.7), 'silver': dict(a0=-6, a1=42, width=8, shrink=.82, tip=.75),
    'gold': dict(a0=24, a1=52, width=7, shrink=.86), 'platinum': dict(a0=-12, a1=52, width=8, shrink=.84, tip=.45),
    'diamond': dict(a0=-20, a1=56, width=8, shrink=.88, tip=.35), 'master': dict(a0=-22, a1=60, width=9, shrink=.90, tip=.72, curve=.25),
}
SHOULDER = {'bronze': (15, -14), 'silver': (17.5, -10), 'gold': (15.5, -15.5), 'platinum': (18.5, -13), 'diamond': (18.5, -10), 'master': (18.5, -13)}
CROWN_Y = {'bronze': -20, 'silver': -23, 'gold': -23, 'platinum': -23, 'diamond': -23, 'master': -25}

def badge(t, lv):
    k = LEVELS[t][lv - 1]; c = Canvas(); r, g = METAL[t], GEM[t]
    if k.get('ra'): rays(c, r[5], k['ra'], 39, 150)
    if k.get('w2'): wings(c, DARK[t] if t != 'diamond' else METAL['silver'], k['w2'], k['l'] * 1.02, **{**WING[t], 'a0': WING[t]['a0'] + 14, 'a1': WING[t]['a1'] + 16})
    if k.get('w'): wings(c, r, k['w'], k['l'], **WING[t])
    if k.get('lr'): laurel(c, r, k['lr'])
    if k.get('ha'): laurel(c, TRIM, 3, rad=31, a0=-74, step=17, size=10)
    core(c, t, k.get('tr'))
    if k.get('cr'): crown(c, TRIM if t != 'gold' else r, g, k['cr'], CY + CROWN_Y[t], w=8 if k['cr'] == 3 else 12)
    EMBLEM[t](c, r)
    if k.get('sg'):
        x, y = SHOULDER[t]; gem(c, CX - x, CY + y, 3, 3.6, g); gem(c, CX + x, CY + y, 3, 3.6, g)
    pips(c, lv, g)
    if k.get('gl'): glow(c, r[5], k['gl'])
    return c.a

def legend():
    """戰神：烈焰羽翼＋戰盔＋交叉雙劍，只有一款。"""
    c = Canvas(); r, g = METAL['legend'], GEM['legend']
    rays(c, g[3], 32, 39, 170)
    wings(c, DARK['legend'], 6, 34, a0=-10, a1=74, width=9, shrink=.96, tip=.7, curve=.25)
    wings(c, r, 6, 33, a0=-24, a1=58, width=9, shrink=.94, tip=.72, curve=.25)
    wings(c, TRIM, 3, 22, a0=-14, a1=40, width=6, shrink=.88, tip=.6)
    for s in (1, -1):  # 交叉雙劍（劍尖朝上往外）
        a = math.radians(90 - s * 47); d = np.array((math.cos(a), -math.sin(a))); p = np.array((-d[1], d[0])); o = np.array((CX - s * 27, CY + 27.0))
        f = lambda u, v: tuple(o + d * u + p * v)
        part(c, [f(8, -2.8), f(72, -2.8), f(80, 0), f(72, 2.8), f(8, 2.8)], METAL['silver'], bevel=1.6, flat=.62, depth=.32)
        part(c, [f(5, -7), f(9, -7), f(9, 7), f(5, 7)], TRIM, bevel=1.3, flat=.58); part(c, [f(-3, -1.8), f(5, -1.8), f(5, 1.8), f(-3, 1.8)], r, bevel=1, flat=.45)
    # 盔纓
    part(c, half([(0, -37), (5, -35), (8, -26), (5, -14), (0, -14)]), r, bevel=2.4, flat=.58)
    # 盔體、護頰、T 形面縫
    part(c, half([(0, -25), (10, -22), (17, -13), (19, -1), (18, 12), (13, 24), (6, 28), (3, 20), (0, 18)]), TRIM, bevel=4, flat=.52, depth=.46)
    part(c, half([(0, -8), (4, -6), (14, -8), (13, 0), (5, 2), (3.4, 6), (3.4, 21), (0, 19)]), DARK['legend'], bevel=1.4, flat=.12, depth=-.2, slope=.05)
    part(c, half([(0, -25), (3, -23), (3, -9), (0, -4)]), r, bevel=1.4, flat=.6)
    for s in (-1, 1):  # 盔裡發光的眼睛
        m, *_ = poly_field([(CX + s * 5, CY - 3.4), (CX + s * 11, CY - 5.6), (CX + s * 10.4, CY - 2), (CX + s * 6, CY - .6)]); c.put(m, g[4])
    gem(c, CX, CY - 15, 3.2, 4.2, g)
    for x in (13.5,): gem(c, CX - x, CY + 11, 2.4, 3, GEM['gold']); gem(c, CX + x, CY + 11, 2.4, 3, GEM['gold'])
    for i in range(5): gem(c, CX + (i - 2) * 9, 82 - abs(i - 2) ** 2 * .9, 4.2 if i == 2 else 3.2, 5.6 if i == 2 else 4.2, g)
    glow(c, r[5], 5); return c.a

def main():
    out = os.path.join(RES, 'textures', 'gui', 'rank'); os.makedirs(out, exist_ok=True)
    imgs = {(t, i + 1): badge(t, i + 1) for t in LEVELS for i in range(len(LEVELS[t]))}; imgs[('legend', 1)] = legend()
    for f in os.listdir(out):
        if f.endswith('.png'): os.remove(os.path.join(out, f))
    for (t, i), a in imgs.items(): png(os.path.join(out, f'{t}_{i}.png'), N, N, np.clip(np.rint(a), 0, 255).astype(int).tolist())
    assert len({a.tobytes() for a in imgs.values()}) == len(imgs) == 6 * STEPS + 1
    prev = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'build', 'rank-preview'); os.makedirs(prev, exist_ok=True)
    k, pad = 2, 8; cell = N * k + pad; tiers = [*LEVELS, 'legend']
    big = np.zeros((cell * 7 + pad, cell * STEPS + pad, 4)); big[...] = (30, 33, 40, 255)
    for (t, i), a in imgs.items():
        y, x = tiers.index(t) * cell + pad, (i - 1) * cell + pad; s = a.repeat(k, 0).repeat(k, 1); al = s[..., 3:] / 255
        big[y:y + N * k, x:x + N * k, :3] = s[..., :3] * al + big[y:y + N * k, x:x + N * k, :3] * (1 - al)
    png(os.path.join(prev, 'rank_badges.png'), big.shape[1], big.shape[0], np.rint(big).astype(int).tolist()); print(len(imgs), 'badges')

if __name__ == '__main__': main()
