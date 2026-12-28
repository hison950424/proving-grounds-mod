# 檔案: make_heal_pack_spawner_assets.py
# 目的: 補血包生成器方塊的貼圖與 json（原創）。頂面＝金屬底座＋發光紅十字、側面＝金屬板＋紅色燈條。
#   用法：py tools/make_heal_pack_spawner_assets.py
import json, os, sys
import numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from make_impact_grenade_assets import png

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'src', 'main', 'resources')
A = os.path.join(ROOT, 'assets', 'provinggrounds')
ID = 'heal_pack_spawner'

def base(seed):
    rng = np.random.default_rng(seed)
    img = np.zeros((16, 16, 4)); img[..., 3] = 255
    for y in range(16):
        for x in range(16):
            edge = min(x, y, 15 - x, 15 - y)
            v = 62 if edge == 0 else 104 if edge == 1 else 84
            img[y, x, :3] = np.array([v, v + 4, v + 10]) + rng.standard_normal() * 3
    for y, x in ((2, 2), (2, 13), (13, 2), (13, 13)): img[y, x, :3] = (150, 156, 166)
    return img

top = base(3)
for y in range(16):
    for x in range(16):
        d = max(abs(x - 7.5), abs(y - 7.5))
        cross = (6 <= x <= 9 and 3 <= y <= 12) or (6 <= y <= 9 and 3 <= x <= 12)
        if cross: top[y, x, :3] = (236, 60, 60) if d < 4 else (208, 40, 44)
side = base(5)
side[6:10, 2:14, :3] = (40, 14, 16)
side[7:9, 3:13, :3] = (228, 54, 56)
side[7, 3:13, :3] = (255, 120, 112)

def dump(path, obj):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, 'w', encoding='utf-8', newline='\n') as f: json.dump(obj, f, ensure_ascii=False, indent=2); f.write('\n')

for name, img in ((ID + '_top', top), (ID + '_side', side)):
    png(os.path.join(A, 'textures', 'block', name + '.png'), 16, 16, np.clip(img, 0, 255).astype(int).tolist())
dump(os.path.join(A, 'blockstates', ID + '.json'), {'variants': {'': {'model': f'provinggrounds:block/{ID}'}}})
dump(os.path.join(A, 'models', 'block', ID + '.json'), {'parent': 'minecraft:block/cube_bottom_top', 'textures': {
    'top': f'provinggrounds:block/{ID}_top', 'bottom': f'provinggrounds:block/{ID}_side', 'side': f'provinggrounds:block/{ID}_side'}})
dump(os.path.join(A, 'models', 'item', ID + '.json'), {'parent': f'provinggrounds:block/{ID}'})
dump(os.path.join(ROOT, 'data', 'provinggrounds', 'loot_tables', 'blocks', ID + '.json'), {'type': 'minecraft:block', 'pools': [{'rolls': 1,
    'entries': [{'type': 'minecraft:item', 'name': f'provinggrounds:{ID}'}], 'conditions': [{'condition': 'minecraft:survives_explosion'}]}]})
