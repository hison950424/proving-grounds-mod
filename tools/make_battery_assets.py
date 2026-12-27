# 檔案: make_battery_assets.py
# 目的: 護甲電池外觀重做（0.89.5，原創設計）。小型＝方形低矮開放式電池（鋼灰框＋青色能量芯），
#   大型＝高圓桶（橄欖綠，八角桶身＋提把＋琥珀色能量窗），大型高度約為小型兩倍以上、形狀與色系都不同。
#   輸出：textures/item/armor_battery(.png／_high／_mid／_low)、armor_battery_large.png（64x64 圖集，每 16x16 一種材質）、
#   models/item/armor_battery*.json、armor_battery_large.json（物品模型，內含 display 與電量 overrides）。
#   TaCZ 第一人稱 geo 由 scratchpad 的 mkbattery.py 從這些物品模型轉出（geo_models/item/armor_battery*_geo.json）。
import json, os, sys
import numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from make_impact_grenade_assets import png, RES

REG = {'body': (0, 0), 'trim': (16, 0), 'dark': (32, 0), 'mesh': (48, 0), 'glow': (0, 16), 'core': (16, 16), 'handle': (32, 16), 'accent': (48, 16), 'label': (0, 32)}

def atlas(name, pal, glow):
    rng = np.random.default_rng(7)
    img = np.zeros((64, 64, 4)); img[..., 3] = 255
    def fill(reg, fn):
        x0, y0 = REG[reg]
        for y in range(16):
            for x in range(16): img[y0 + y, x0 + x, :3] = fn(x, y)
    n = lambda a: rng.standard_normal() * a
    c = lambda v: np.array(v, float)
    def panel(base, rivet=True):
        def f(x, y):
            s = 1.0 + (0.14 if x < 2 or y < 2 else (-0.18 if x > 13 or y > 13 else 0)) + n(0.02)
            if rivet and x in (3, 12) and y in (3, 12): s += 0.25
            return c(base) * s
        return f
    fill('body', panel(pal['body']))
    fill('trim', panel(pal['trim'], False))
    fill('dark', lambda x, y: c(pal['dark']) * (1.0 + (0.5 if y < 2 else 0) + n(0.04)))
    # 穿孔金屬網：每 4 格一個孔
    fill('mesh', lambda x, y: c((20, 22, 26)) if (x % 4 in (1, 2) and y % 4 in (1, 2)) else c(pal['trim']) * (1.0 + n(0.03)))
    # 能量管：中間亮、邊緣暗，橫向微光紋
    fill('glow', lambda x, y: c(glow) * (0.55 + 0.6 * (1 - abs(x - 7.5) / 8.0) + (0.08 if y % 4 == 0 else 0)) + n(2))
    fill('core', lambda x, y: np.minimum(c(glow) * 1.45 + 60, 255) + n(2))
    fill('handle', panel(pal['handle'], False))
    fill('accent', lambda x, y: c(pal['accent']) * (1.0 + (0.12 if x < 2 else (-0.15 if x > 13 else 0)) + n(0.02)))
    # 標籤面：深底＋亮色條紋＋小十字
    def label(x, y):
        if 6 <= y <= 9 and 3 <= x <= 12: return c(pal['accent'])
        return c(pal['body']) * 0.55 + n(2)
    fill('label', label)
    img = np.clip(img, 0, 255)
    png(os.path.join(RES, 'textures', 'item', name + '.png'), 64, 64, [[tuple(int(v) for v in img[y, x]) for x in range(64)] for y in range(64)])

def uvs(reg):
    x0, y0 = REG[reg]
    u = [x0 / 4, y0 / 4, (x0 + 16) / 4, (y0 + 16) / 4]
    return {f: {'uv': list(u), 'texture': '#item'} for f in ('north', 'east', 'south', 'west', 'up', 'down')}

def box(a, b, reg, rot=None):
    e = {'from': [round(v, 3) for v in a], 'to': [round(v, 3) for v in b], 'faces': uvs(reg)}
    if rot: e['rotation'] = {'angle': rot, 'axis': 'y', 'origin': [8, 0, 8]}
    return e

def small_elements():
    """小型：五格寬、六格高的低矮方形電池，四角立柱＋中央青色能量芯，開放可見。"""
    E = []
    E.append(box([5.0, 1.8, 5.0], [11.0, 2.6, 11.0], 'dark'))                 # 底板
    E.append(box([5.4, 2.6, 5.4], [10.6, 3.2, 10.6], 'mesh'))                 # 穿孔底座
    for x, z in ((5.4, 5.4), (9.8, 5.4), (5.4, 9.8), (9.8, 9.8)):             # 四根角柱
        E.append(box([x, 3.2, z], [x + 0.8, 7.0, z + 0.8], 'body'))
    E.append(box([6.6, 3.2, 6.6], [9.4, 6.8, 9.4], 'glow'))                   # 能量芯（外殼）
    E.append(box([7.2, 3.4, 7.2], [8.8, 6.6, 8.8], 'core'))                   # 能量芯（亮心）
    E.append(box([5.0, 7.0, 5.0], [11.0, 7.8, 11.0], 'trim'))                 # 頂蓋
    E.append(box([7.0, 7.8, 6.8], [9.0, 8.4, 9.2], 'dark'))                   # 頂部小提片
    E.append(box([5.5, 4.6, 5.0], [10.5, 5.4, 5.2], 'accent'))                # 前面橫標
    return E

def large_elements():
    """大型：十格寬、十四格高的八角圓桶，頂部提把，前面一條琥珀色能量窗。"""
    E = []
    E.append(box([3.2, 1.8, 3.2], [12.8, 2.8, 12.8], 'dark'))                 # 底座
    E.append(box([3.4, 2.8, 3.4], [12.6, 3.4, 12.6], 'mesh'))                 # 穿孔環
    E.append(box([3.7, 3.4, 3.7], [12.3, 12.0, 12.3], 'body'))                # 桶身（方）
    E.append(box([3.7, 3.4, 3.7], [12.3, 12.0, 12.3], 'body', 45))            # 桶身（轉 45 度成八角）
    E.append(box([3.5, 6.0, 3.5], [12.5, 6.6, 12.5], 'accent', 45))           # 腰帶
    E.append(box([3.5, 8.8, 3.5], [12.5, 9.4, 12.5], 'accent'))               # 腰帶
    E.append(box([6.3, 4.0, 12.28], [9.7, 10.8, 12.6], 'glow'))               # 能量窗
    E.append(box([7.0, 4.4, 12.3], [9.0, 10.4, 12.7], 'core'))                # 能量窗亮心
    E.append(box([3.4, 12.0, 3.4], [12.6, 12.8, 12.6], 'trim'))               # 肩部
    E.append(box([5.0, 12.8, 5.0], [11.0, 13.4, 11.0], 'dark'))               # 頂蓋
    E.append(box([5.2, 13.4, 7.2], [6.0, 15.2, 8.8], 'handle'))               # 提把立柱
    E.append(box([10.0, 13.4, 7.2], [10.8, 15.2, 8.8], 'handle'))
    E.append(box([5.2, 15.2, 7.2], [10.8, 16.0, 8.8], 'handle'))              # 提把橫桿
    return E

def model(path, elements, tex, base):
    d = json.load(open(os.path.join(RES, 'models', 'item', base + '.json')))
    d['texture_size'] = [64, 64]
    d['textures'] = {'item': 'provinggrounds:item/' + tex, 'particle': 'provinggrounds:item/' + tex}
    d['elements'] = elements
    json.dump(d, open(os.path.join(RES, 'models', 'item', path + '.json'), 'w', encoding='utf-8'), indent=2)

if __name__ == '__main__':
    steel = {'body': (92, 104, 116), 'trim': (150, 160, 170), 'dark': (40, 44, 52), 'handle': (120, 130, 140), 'accent': (60, 170, 190)}
    olive = {'body': (84, 98, 62), 'trim': (150, 142, 110), 'dark': (46, 50, 38), 'handle': (196, 120, 40), 'accent': (214, 142, 40)}
    atlas('armor_battery', steel, (40, 220, 240))
    atlas('armor_battery_high', steel, (70, 220, 200))
    atlas('armor_battery_mid', steel, (230, 200, 60))
    atlas('armor_battery_low', steel, (230, 70, 50))
    atlas('armor_battery_large', olive, (255, 170, 40))
    for n in ('armor_battery', 'armor_battery_high', 'armor_battery_mid', 'armor_battery_low'):
        model(n, small_elements(), n, n)
    model('armor_battery_large', large_elements(), 'armor_battery_large', 'armor_battery_large')
    print('ok：geo 請執行 scratchpad 的 mkbattery.py')
