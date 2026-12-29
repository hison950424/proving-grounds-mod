"""電梯（第 28 批）素材：平台板、樓層面板、呼叫按鈕、滑門（第 32 批）的貼圖、模型、blockstate、掉落表。原創、16x16。用法：cd tools; py make_elevator_assets.py"""
import os
from make_castle_assets import save, js, base, RES

def plate():
    a, _ = base((66, 72, 80), 3, 11); a[[0, 15], :, :3] -= 18; a[:, [0, 15], :3] -= 18; return a

def edge():
    a, _ = base((58, 62, 70), 2, 12)
    for x in range(16):
        for y in range(16): a[y, x, :3] = (222, 178, 40) if ((x + y) // 4) % 2 else (40, 42, 46)
    return a

def screen():
    a, _ = base((16, 26, 34), 1, 13); a[[0, 15], :, :3] = (120, 128, 138); a[:, [0, 15], :3] = (120, 128, 138); return a

def door(seam):
    # 一片門板；seam＝門縫在貼圖的哪一欄
    a, _ = base((150, 160, 172), 2, 14); a[:, 4, :3] -= 12; a[:, 11, :3] -= 12; a[:, seam, :3] = (52, 58, 66)
    return a

tex = lambda n: 'provinggrounds:block/' + n
def cube(f, t, faces): return {'from': f, 'to': t, 'faces': {k: {'texture': '#' + v} for k, v in faces.items()}}
def allf(v, **kw): return {**{k: v for k in ('north', 'south', 'east', 'west', 'up', 'down')}, **kw}
M = os.path.join(RES, 'models', 'block'); I = os.path.join(RES, 'models', 'item'); D = os.path.join(RES, '..', '..', 'data', 'provinggrounds', 'loot_tables', 'blocks')

if __name__ == '__main__':
    save('elevator_plate', plate()); save('elevator_edge', edge()); save('elevator_screen', screen())
    js(os.path.join(M, 'elevator_platform.json'), {'textures': {'particle': tex('elevator_top'), 'top': tex('elevator_top'), 'edge': tex('elevator_edge'), 'plate': tex('elevator_plate')},
        'elements': [cube([0, 0, 0], [16, 4, 16], allf('edge', up='top', down='plate'))]})
    js(os.path.join(M, 'elevator_panel.json'), {'textures': {'particle': tex('elevator_plate'), 'plate': tex('elevator_plate'), 'screen': tex('elevator_screen')},
        'elements': [cube([7, 0, .4], [9, 15.2, 1.6], allf('plate')), cube([4.5, 15.2, .3], [11.5, 23.2, 2.3], allf('plate', south='screen'))]})
    js(os.path.join(M, 'elevator_button.json'), {'textures': {'particle': tex('elevator_plate'), 'plate': tex('elevator_plate'), 'screen': tex('elevator_screen')},
        'elements': [cube([4, 3, 0], [12, 14, 2], allf('plate')), cube([5, 10, 1.9], [11, 13.4, 2.05], allf('screen')), cube([6, 5, 2], [10, 9, 2.5], allf('plate', south='screen'))]})
    js(os.path.join(I, 'elevator_button.json'), {'parent': 'provinggrounds:block/elevator_button', 'display': {
        'gui': {'rotation': [20, 25, 0], 'translation': [0, 0, 0], 'scale': [1.1, 1.1, 1.1]}, 'fixed': {'scale': [1, 1, 1]},
        'ground': {'translation': [0, 2, 0], 'scale': [.5, .5, .5]}, 'firstperson_righthand': {'rotation': [0, 45, 0], 'scale': [.5, .5, .5]},
        'thirdperson_righthand': {'rotation': [75, 45, 0], 'translation': [0, 2.5, 0], 'scale': [.4, .4, .4]}}})
    js(os.path.join(RES, 'blockstates', 'elevator_button.json'), {'variants': {'facing=' + f: {'model': 'provinggrounds:block/elevator_button', **({'y': r} if r else {})}
        for f, r in (('south', 0), ('west', 90), ('north', 180), ('east', 270))}})
    js(os.path.join(D, 'elevator_button.json'), {'type': 'minecraft:block', 'pools': [{'rolls': 1, 'entries': [{'type': 'minecraft:item', 'name': 'provinggrounds:elevator_button'}],
        'conditions': [{'condition': 'minecraft:survives_explosion'}]}]})
    # 滑門：模型朝北（走道在北），門板貼南側（井道側）；從走道看左手邊是 +x
    save('elevator_door_left', door(0)); save('elevator_door_right', door(15))
    def leaf(x0, x1, left):
        t = '#left' if left else '#right'; e = '#edge'
        # 北面貼圖的 u 從 +x 往 -x；南面相反，所以南面左右互換才會讓門縫留在同一側
        u = lambda a, b: [16 - b, 0, 16 - a, 16]
        return {'from': [x0, 0, 13.2], 'to': [x1, 16, 15.6], 'faces': {
            'north': {'texture': '#right' if left else '#left', 'uv': u(x0, x1)}, 'south': {'texture': t, 'uv': [x0, 0, x1, 16]},
            'east': {'texture': e}, 'west': {'texture': e}, 'up': {'texture': e}, 'down': {'texture': e}}}
    T = {'particle': tex('elevator_plate'), 'edge': tex('elevator_plate'), 'left': tex('elevator_door_left'), 'right': tex('elevator_door_right')}
    HT = {**T, 'left': tex('elevator_door_half_left'), 'right': tex('elevator_door_half_right')}
    save('elevator_door_half_left', door(8)); save('elevator_door_half_right', door(7))
    for n, t, els in (('left', T, [leaf(0, 16, True)]), ('right', T, [leaf(0, 16, False)]), ('half_left', HT, [leaf(8, 16, True)]), ('half_right', HT, [leaf(0, 8, False)]),
                      ('both', HT, [leaf(8, 16, True), leaf(0, 8, False)])):
        js(os.path.join(M, 'elevator_door_' + n + '.json'), {'textures': t, 'elements': els})
    js(os.path.join(I, 'elevator_door.json'), {'parent': 'provinggrounds:block/elevator_door_both', 'display': {
        'gui': {'rotation': [20, 25, 0], 'scale': [.8, .8, .8]}, 'fixed': {'scale': [.8, .8, .8]}, 'ground': {'translation': [0, 2, 0], 'scale': [.4, .4, .4]},
        'firstperson_righthand': {'rotation': [0, 45, 0], 'scale': [.4, .4, .4]}, 'thirdperson_righthand': {'rotation': [75, 45, 0], 'translation': [0, 2.5, 0], 'scale': [.35, .35, .35]}}})
    js(os.path.join(RES, 'blockstates', 'elevator_door.json'), {'variants': {'facing=%s,leaf=%s' % (f, l): {'model': 'provinggrounds:block/elevator_door_' + l, **({'y': r} if r else {})}
        for f, r in (('north', 0), ('east', 90), ('south', 180), ('west', 270)) for l in ('left', 'right', 'both')}})
    js(os.path.join(D, 'elevator_door.json'), {'type': 'minecraft:block', 'pools': [{'rolls': 1, 'entries': [{'type': 'minecraft:item', 'name': 'provinggrounds:elevator_door'}],
        'conditions': [{'condition': 'minecraft:survives_explosion'}]}]})
