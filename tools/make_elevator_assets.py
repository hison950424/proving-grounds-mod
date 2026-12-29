"""電梯（第 28 批）素材：平台板、樓層面板、呼叫按鈕的貼圖、模型、blockstate、掉落表。原創、16x16。用法：cd tools; py make_elevator_assets.py"""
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
