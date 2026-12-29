"""山吹城（機關城，第 27 批）方塊素材：貼圖、模型、blockstate、標籤。原創、16x16。用法：py tools/make_castle_assets.py"""
import json, os
import numpy as np
from make_impact_grenade_assets import png, RES

N = 16
DATA = os.path.join(RES, '..', '..', 'data', 'minecraft', 'tags')

def save(name, img):
    d = os.path.join(RES, 'textures', 'block'); os.makedirs(d, exist_ok=True)
    png(os.path.join(d, name + '.png'), N, N, np.clip(np.rint(img), 0, 255).astype(int).tolist())

def js(path, obj):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, 'w', encoding='utf-8', newline='\n') as f: json.dump(obj, f, ensure_ascii=False, indent=2); f.write('\n')

def base(rgb, noise, seed):
    r = np.random.default_rng(seed); a = np.zeros((N, N, 4)); a[..., 3] = 255
    a[..., :3] = np.array(rgb) + r.normal(0, noise, (N, N, 1)); return a, r

def rock():
    a, r = base((112, 108, 102), 5, 1)
    for y in range(N): a[y, :, :3] += 9 * np.sin(y * 1.18 + np.sin(np.arange(N) * 2 * np.pi / N))[:, None]
    for x, y0, l in ((3, 1, 6), (9, 6, 7), (13, 0, 5), (6, 11, 4)): a[y0:y0 + l, x, :3] -= 26
    return a

def wall():
    a, _ = base((134, 130, 122), 6, 2)
    r = np.random.default_rng(7); pts = np.array([(gx * 5.33 + 2.6 + (gy % 2) * 2.6, gy * 4 + 2) for gx in range(3) for gy in range(4)]) + r.uniform(-.9, .9, (12, 2)); pts %= N; shade = r.normal(0, 11, 12)
    for y in range(N):
        for x in range(N):
            d = np.abs(pts - (x + .5, y + .5)); d = np.minimum(d, N - d); d = np.hypot(d[:, 0], d[:, 1]); o = np.argsort(d)
            a[y, x, :3] += shade[o[0]]
            if d[o[1]] - d[o[0]] < .9: a[y, x, :3] = (74, 71, 67)
    return a

def plaster():
    a, _ = base((232, 228, 216), 2.5, 3); a[15, :, :3] -= 14; return a

def gate():
    a, _ = base((92, 60, 36), 4, 4)
    for x in (0, 4, 8, 12): a[:, x, :3] -= 28
    for y in (2, 3, 12, 13): a[y, :, :3] = (58, 58, 64)
    for y in (2, 12):
        for x in (2, 6, 10, 14): a[y, x, :3] = (164, 160, 150)
    return a

def deck():
    a, _ = base((150, 92, 52), 5, 5)
    for y in (0, 4, 8, 12): a[y, :, :3] -= 34
    for y, x in ((2, 1), (2, 14), (6, 1), (6, 14), (10, 1), (10, 14), (14, 1), (14, 14)): a[y, x, :3] = (70, 62, 56)
    return a

def leaves():
    a, r = base((236, 184, 44), 0, 6); a[..., :3] += r.choice([-34, -14, 0, 14], (N, N, 1)); a[r.random((N, N)) < .16] = 0; return a

def flower():
    a = np.zeros((N, N, 4))
    def dot(x, y, c): a[y, x] = (*c, 255)
    for x0, top, lean in ((4, 5, 0), (8, 2, 0), (11, 6, 1)):
        for y in range(top, 16): dot(min(15, x0 + (lean if y < 10 else 0)), y, (74, 118, 46))
        for y in range(top + 3, 15, 3): dot(x0 - 1, y, (96, 146, 58)); dot(x0 + 1, y + 1 if y < 15 else y, (96, 146, 58))
    for x, y in ((4, 4), (8, 2), (12, 5), (6, 8), (10, 9), (3, 9)):
        for dx, dy in ((0, 0), (1, 0), (-1, 0), (0, 1), (0, -1)): dot(x + dx, y + dy, (250, 190, 30) if dx or dy else (226, 130, 20))
    return a

def lamp(c):
    a, _ = base((66, 64, 68), 3, 8); a[4:12, 4:12, :3] = c; a[4:12, 4, :3] = a[4, 4:12, :3] = np.array(c) * .6; a[6:8, 6:8, :3] = np.minimum(255, np.array(c) + 60); return a

for name, f in (('gorge_rock', rock), ('castle_wall', wall), ('castle_plaster', plaster), ('castle_gate', gate), ('gorge_bridge_deck', deck),
                ('ginkgo_leaves', leaves), ('yamabuki_flower', flower)): save(name, f())
COL = {'open': (70, 210, 90), 'closed': (224, 62, 48), 'cooldown': (240, 190, 50)}
for k, c in COL.items(): save('mechanism_console_' + k, lamp(c))

P = 'provinggrounds:block/'
bs = lambda n: os.path.join(RES, 'blockstates', n + '.json')
bm = lambda n: os.path.join(RES, 'models', 'block', n + '.json')
im = lambda n: os.path.join(RES, 'models', 'item', n + '.json')
for n in ('gorge_rock', 'castle_wall', 'castle_plaster', 'castle_gate', 'gorge_bridge_deck', 'ginkgo_leaves'):
    m = {'parent': 'minecraft:block/cube_all', 'textures': {'all': P + n}}
    if n == 'ginkgo_leaves': m['render_type'] = 'minecraft:cutout_mipped'
    js(bs(n), {'variants': {'': {'model': P + n}}}); js(bm(n), m); js(im(n), {'parent': P + n})
n = 'yamabuki_flower'
js(bs(n), {'variants': {'': {'model': P + n}}})
js(bm(n), {'parent': 'minecraft:block/cross', 'render_type': 'minecraft:cutout', 'textures': {'cross': P + n}})
js(im(n), {'parent': 'minecraft:item/generated', 'textures': {'layer0': P + n}})

def box(a, b, t, rot=None):
    e = {'from': a, 'to': b, 'faces': {f: {'texture': t} for f in ('north', 'south', 'east', 'west', 'up', 'down')}}
    if rot: e['rotation'] = rot
    return e
for k in COL:
    angle = {'open': -22.5, 'closed': 22.5, 'cooldown': 0}[k]
    js(bm('mechanism_console_' + k), {'parent': 'minecraft:block/block', 'textures': {'particle': P + 'castle_wall', 's': P + 'castle_wall', 'l': P + 'mechanism_console_' + k, 'w': P + 'castle_gate'},
        'elements': [box([2, 0, 2], [14, 10, 14], '#s'), box([1, 10, 1], [15, 13, 15], '#l'),
                     box([7, 12, 7], [9, 21, 9], '#w', {'origin': [8, 12, 8], 'axis': 'x', 'angle': angle})]})
js(bs('mechanism_console'), {'variants': {'state=' + k: {'model': P + 'mechanism_console_' + k} for k in COL}})
js(im('mechanism_console'), {'parent': P + 'mechanism_console_open'})
for kind in ('blocks', 'items'):
    js(os.path.join(DATA, kind, 'leaves.json'), {'replace': False, 'values': ['provinggrounds:ginkgo_leaves']})
    js(os.path.join(DATA, kind, 'small_flowers.json'), {'replace': False, 'values': ['provinggrounds:yamabuki_flower']})

big = np.zeros((N * 8, N * 8 * 10, 4), int)  # 預覽
import zlib, struct
def read(p):
    d = open(p, 'rb').read(); i = d.index(b'IDAT'); l = struct.unpack('>I', d[i-4:i])[0]
    return np.frombuffer(zlib.decompress(d[i+4:i+4+l]), np.uint8).reshape(N, 1 + N * 4)[:, 1:].reshape(N, N, 4)
for i, t in enumerate(['gorge_rock', 'castle_wall', 'castle_plaster', 'castle_gate', 'gorge_bridge_deck', 'ginkgo_leaves', 'yamabuki_flower'] + ['mechanism_console_' + k for k in COL]):
    big[:, i * 128:(i + 1) * 128] = read(os.path.join(RES, 'textures', 'block', t + '.png')).repeat(8, 0).repeat(8, 1)
out = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'build', 'castle-preview'); os.makedirs(out, exist_ok=True)
png(os.path.join(out, 'castle_blocks.png'), big.shape[1], big.shape[0], big.tolist())
