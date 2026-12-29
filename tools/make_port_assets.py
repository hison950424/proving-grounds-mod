"""鐵灣港城碼頭／貨輪與萬象大陸偵查氣球（第 29 批）素材：貼圖、模型、blockstate。原創，每格 16 像素。用法：py tools/make_port_assets.py"""
import json, os, zlib, struct
import numpy as np
from make_impact_grenade_assets import png, RES

def save(name, img):
    h, w = img.shape[:2]
    png(os.path.join(RES, 'textures', 'block', name + '.png'), w, h, np.clip(np.rint(img), 0, 255).astype(int).tolist()); TEX[name] = np.clip(img, 0, 255)
TEX = {}

def js(kind, name, obj):
    path = os.path.join(RES, *kind.split('/'), name + '.json')
    with open(path, 'w', encoding='utf-8', newline='\n') as f: json.dump(obj, f, ensure_ascii=False, indent=2); f.write('\n')

def base(rgb, noise, seed, n=16):
    r = np.random.default_rng(seed); a = np.zeros((n, n, 4)); a[..., 3] = 255
    a[..., :3] = np.array(rgb) + r.normal(0, noise, (n, n, 1)); return a, r

def plates(rgb, seed, rust=0):
    """焊接鋼板：上下左右接縫與鉚釘。"""
    a, r = base(rgb, 3, seed)
    a[0, :, :3] += 16; a[15, :, :3] -= 30; a[:, 15, :3] -= 18
    for x in (3, 11): a[2, x, :3] += 26; a[13, x, :3] -= 24
    for _ in range(rust):
        x, y, l = int(r.integers(0, 16)), int(r.integers(1, 10)), int(r.integers(2, 6)); a[y:y + l, x, :3] = a[y:y + l, x, :3] * .55 + np.array((120, 66, 34)) * .45
    return a

def concrete():
    a, r = base((148, 148, 144), 5, 1)
    a[15, :, :3] -= 26; a[:, 15, :3] -= 26; a[0, :, :3] += 10
    for _ in range(8): a[int(r.integers(1, 15)), int(r.integers(1, 15)), :3] -= 24
    return a

def steel():
    a, _ = base((226, 168, 34), 4, 2)
    a[:, 0, :3] = a[:, 15, :3] = (150, 106, 18); a[:, 1, :3] += 22
    for y in range(16):
        d = y if y < 8 else 15 - y
        for x in (3 + d, 12 - d): a[y, x, :3] = (118, 84, 18)
    return a

def lamp():
    a, _ = base((70, 74, 80), 3, 3); a[3:13, 3:13, :3] = (255, 240, 196); a[5:11, 5:11, :3] = (255, 252, 232); a[3, 3:13, :3] = a[3:13, 3, :3] = (214, 184, 120); return a

def deck():
    a, _ = base((92, 98, 102), 3, 4)
    for y in range(16):
        for x in range(16):
            if (x + y * 2) % 8 == 0 or (x * 2 - y) % 16 == 5: a[y, x, :3] += 24
    a[15, :, :3] -= 22; return a

def window():
    a = plates((226, 228, 224), 6); a[4:12, 2:14, :3] = (40, 62, 78); a[4:6, 3:13, :3] = (96, 138, 158)
    for k in range(3): a[7 + k, 9 - k, :3] = (128, 166, 184)
    a[3, 2:14, :3] = a[12, 2:14, :3] = (120, 124, 126); return a

def corr(rgb, seed):
    """貨櫃波浪板。"""
    a, _ = base(rgb, 3, seed)
    for x in range(16): a[:, x, :3] += (18, 6, -26, -6)[x % 4]
    a[0, :, :3] -= 30; a[15, :, :3] -= 44; return a

for n, i in (('port_concrete', concrete()), ('port_steel', steel()), ('port_lamp', lamp()), ('ship_hull_red', plates((150, 44, 36), 5, 5)),
             ('ship_hull_dark', plates((38, 54, 80), 7, 3)), ('ship_deck', deck()), ('ship_white', plates((226, 228, 224), 6)), ('ship_window', window()),
             ('cargo_red', corr((170, 52, 42), 8)), ('cargo_blue', corr((44, 92, 156), 9)), ('cargo_green', corr((56, 122, 74), 10)), ('cargo_supply', corr((228, 126, 30), 11))):
    save(n, i)
    js('blockstates', n, {'variants': {'': {'model': 'provinggrounds:block/' + n}}})
    js('models/block', n, {'parent': 'minecraft:block/cube_all', 'textures': {'all': 'provinggrounds:block/' + n}})
    js('models/item', n, {'parent': 'provinggrounds:block/' + n})

# ── 物資貨櫃 3×3×3（空投箱方塊的另一種外觀，48×48） ──
def cargo_side():
    a, _ = base((228, 126, 30), 3, 12, 48)
    for x in range(48): a[:, x, :3] += (18, 6, -26, -6)[x % 4]
    a[18:30, 3:45, :3] = (238, 234, 222)
    for y in range(20, 28):                       # 白帶中央的箭頭（往下＝卸貨點）
        w = max(0, 27 - y) if y > 22 else 2
        a[y, 24 - w:24 + w, :3] = (40, 54, 78)
    for x0 in (6, 34): a[21:27, x0:x0 + 8, :3] = (40, 54, 78); a[23, x0 + 1:x0 + 7, :3] = a[25, x0 + 1:x0 + 5, :3] = (238, 234, 222)
    return rim(a)

def rim(a):
    for i in range(3):
        c = np.array(((36, 42, 52), (108, 116, 128), (62, 70, 82))[i])
        a[i, i:48 - i, :3] = a[47 - i, i:48 - i, :3] = a[i:48 - i, i, :3] = a[i:48 - i, 47 - i, :3] = c
    for y in (0, 43):
        for x in (0, 43): a[y:y + 5, x:x + 5, :3] = (52, 60, 72); a[y + 1:y + 4, x + 1:x + 4, :3] = (150, 158, 168)
    return a

def cargo_top():
    a, _ = base((214, 116, 28), 3, 13, 48)
    for y in range(48): a[y, :, :3] += (14, 4, -20, -4)[y % 4]
    a[16:32, 16:32, :3] = (238, 234, 222); a[18:30, 18:30, :3] = (214, 116, 28); a[22:26, 14:34, :3] = a[14:34, 22:26, :3] = (62, 70, 82)
    return rim(a)

save('crate_cargo_side', cargo_side()); save('crate_cargo_top', cargo_top())
P = 'provinggrounds:block/'
face = lambda t, uv=None: {'texture': t, **({'uv': uv} if uv else {})}
full = [0, 0, 16, 16]
js('models/block', 'crate_cargo', {'textures': {'top': P + 'crate_cargo_top', 'bottom': P + 'crate_airdrop_bottom', 'side': P + 'crate_cargo_side', 'particle': P + 'crate_cargo_side'},
    'elements': [{'from': [-16] * 3, 'to': [32] * 3, 'faces': {f: face('#top' if f == 'up' else '#bottom' if f == 'down' else '#side', full) for f in ('north', 'south', 'east', 'west', 'up', 'down')}}]})
js('blockstates', 'crate_airdrop', {'variants': {f'cargo={c},open={o}': {'model': P + ('crate_cargo' if c == 'true' else 'crate_airdrop')} for c in ('false', 'true') for o in ('false', 'true')}})

# ── 偵查氣球 ──
def envelope():
    a, _ = base((238, 120, 36), 3, 14, 48)
    for x in range(48):
        if (x // 6) % 2: a[:, x, :3] = np.array((244, 236, 216)) + (a[:, x, :3] - (238, 120, 36))
        if x % 6 == 0: a[:, x, :3] -= 34
    a[22:26, :, :3] = np.array((52, 66, 88)) + (a[22:26, :, :3] - a[22:26, :, :3].mean((0, 1))) * .1
    a[:4, :, :3] -= 10; a[44:, :, :3] -= 30; return a

def basket():
    a, _ = base((146, 100, 54), 4, 15)
    for y in range(16):
        for x in range(16): a[y, x, :3] += 16 if (x // 2 + y // 2) % 2 else -14
    a[0:2, :, :3] = (92, 60, 32); return a

def panel(c):
    a, _ = base((74, 80, 88), 3, 16); a[0, :, :3] += 26; a[15, :, :3] -= 26
    a[4:12, 3:13, :3] = (24, 28, 34); a[6:10, 5:11, :3] = c; a[7, 6:8, :3] = np.minimum(255, np.array(c) + 70); return a

save('recon_balloon', envelope()); save('recon_balloon_basket', basket())
save('balloon_station_ready', panel((70, 214, 90))); save('balloon_station_busy', panel((224, 62, 48)))

def ebox(a, b, t, size=48):
    """每像素等大：貼圖取置中、和面同尺寸的部分。"""
    d = [b[i] - a[i] for i in range(3)]; k = 16 / size
    def uv(w, h, y1):
        u = (size - w) / 2; v = min(max((32 - y1) * size / 48, 0), size - h) if size == 48 else (size - h) / 2
        return [round(u * k, 3), round(v * k, 3), round((u + w) * k, 3), round((v + h) * k, 3)]
    return {'from': a, 'to': b, 'faces': {**{f: face(t, uv(d[0], d[1], b[1])) for f in ('north', 'south')}, **{f: face(t, uv(d[2], d[1], b[1])) for f in ('east', 'west')},
                                          **{f: face(t, uv(d[0], d[2], 32)) for f in ('up', 'down')}}}
c = lambda half, y0, y1, t, size=48: ebox([8 - half, y0, 8 - half], [8 + half, y1, 8 + half], t, size)
ropes = [ebox([8 + x - .5, -10, 8 + z - .5], [8 + x + .5, 1, 8 + z + .5], '#b', 16) for x in (-4, 4) for z in (-4, 4)]
js('models/block', 'recon_balloon', {'textures': {'e': P + 'recon_balloon', 'b': P + 'recon_balloon_basket', 'particle': P + 'recon_balloon'},
    'elements': [c(5, -16, -9, '#b', 16), *ropes, c(6, 0, 4, '#e'), c(12, 4, 9, '#e'), c(17, 9, 23, '#e'), c(13, 23, 28, '#e'), c(7, 28, 32, '#e')]})
for k in ('ready', 'busy'):
    el = [c(7, 0, 4, '#s', 16), c(5, 4, 12, '#p', 16)]
    if k == 'ready':
        el += [c(2, 13, 16, '#b', 16), c(3, 17, 19, '#e'), c(6, 19, 28, '#e'), c(4, 28, 30, '#e')] + [ebox([8 + x - .25, 11, 8 + z - .25], [8 + x + .25, 19, 8 + z + .25], '#b', 16) for x in (-2, 2) for z in (-2, 2)]
    js('models/block', 'balloon_station_' + k, {'parent': 'minecraft:block/block', 'textures': {'s': P + 'port_concrete', 'p': P + 'balloon_station_' + k, 'e': P + 'recon_balloon', 'b': P + 'recon_balloon_basket', 'particle': P + 'port_concrete'}, 'elements': el})
js('blockstates', 'balloon_station', {'variants': {'ready=true': {'model': P + 'balloon_station_ready'}, 'ready=false': {'model': P + 'balloon_station_busy'}}})
js('models/item', 'balloon_station', {'parent': P + 'balloon_station_ready'})

# 預覽
out = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'build', 'port-preview'); os.makedirs(out, exist_ok=True)
names = list(TEX); big = np.zeros((4 * 200, 5 * 200, 4), int); big[..., 3] = 255
for i, n in enumerate(names):
    t = TEX[n]; k = 192 // t.shape[0]; y, x = i // 5 * 200, i % 5 * 200; big[y:y + 192, x:x + 192] = t.repeat(k, 0).repeat(k, 1)
png(os.path.join(out, 'port_blocks.png'), big.shape[1], big.shape[0], big.tolist())
print(len(names), 'textures')
