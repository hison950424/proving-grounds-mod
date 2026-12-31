"""電梯（第 28 批）素材：平台板、樓層面板、呼叫按鈕、滑門（第 32 批）的貼圖、模型、blockstate、掉落表。原創、16x16。用法：cd tools; py make_elevator_assets.py"""
import os
from make_castle_assets import save, js, base, RES
from make_impact_grenade_assets import png
import numpy as np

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

# 門板在方塊內的深度（像素，模型朝北：z 越大越靠井道）。舊：13.2～15.6（離牆面只差 0.4）；新：往牆內縮 2 像素。
# ElevatorDoorBlock 的碰撞／子彈形狀（11～14）與 Lifts.doorway 防夾範圍都要與這裡一致。
LEAF_Z0, LEAF_Z1, LEAF_TOP, LEAF_INSET = 11.2, 13.6, 15.98, 0.02

tex = lambda n: 'provinggrounds:block/' + n
def cube(f, t, faces): return {'from': f, 'to': t, 'faces': {k: {'texture': '#' + v} for k, v in faces.items()}}
def allf(v, **kw): return {**{k: v for k in ('north', 'south', 'east', 'west', 'up', 'down')}, **kw}
M = os.path.join(RES, 'models', 'block'); I = os.path.join(RES, 'models', 'item'); D = os.path.join(RES, '..', '..', 'data', 'provinggrounds', 'loot_tables', 'blocks')

# ── 車廂面板版面（像素；與 lift/LiftPanel.java 一致）──
PW, PH = 15, 30
HEADER = (2, 26, 13, 29)
def floor_rect(i): c, r = i % 3, i // 3; return (2 + c * 4, 6 + r * 4, 5 + c * 4, 9 + r * 4)
OPEN_R, CLOSE_R = (2, 1, 7, 4), (8, 1, 13, 4)
ICON_OPEN = ['.X.X.', 'X.W.X', '.X.X.']    # <|>
ICON_CLOSE = ['X...X', '.XWX.', 'X...X']   # >|<

def face_pixels():
    """回傳 32x16 的 RGBA（列由上往下）；面板只佔左上 15x30。"""
    a = np.zeros((32, 16, 4)); a[..., 3] = 0
    rng = np.random.default_rng(31)
    def put(x, yb, c):  # x：左起像素，yb：由下往上的像素
        a[PH - 1 - yb, x, :3] = c; a[PH - 1 - yb, x, 3] = 255
    for x in range(PW):
        for y in range(PH):
            n = rng.normal(0, 2.5); put(x, y, np.array((62, 66, 74)) + n)
    for x in range(PW):                                   # 面板外緣：上、左亮，下、右暗
        put(x, PH - 1, (104, 110, 120)); put(x, 0, (36, 38, 44))
    for y in range(PH):
        put(0, y, (96, 102, 112)); put(PW - 1, y, (40, 42, 48))
    x0, y0, x1, y1 = HEADER                                # 樓層顯示窗：深色底、周圍一圈暗
    for x in range(x0 - 1, x1 + 1):
        for y in range(y0 - 1, y1 + 1):
            inner = x0 <= x < x1 and y0 <= y < y1
            put(x, y, (10, 18, 24) if inner else (34, 36, 42))
    def button(r, icon=None):
        x0, y0, x1, y1 = r
        for x in range(x0, x1):
            for y in range(y0, y1):
                c = (56, 62, 70)
                if y == y1 - 1 or x == x0: c = (94, 102, 114)
                if y == y0 or x == x1 - 1: c = (28, 30, 36)
                if y == y1 - 1 and x == x1 - 1 or y == y0 and x == x0: c = (56, 62, 70)
                put(x, y, c)
        if icon:
            for row, line in enumerate(icon):
                for col, ch in enumerate(line):
                    if ch != '.': put(x0 + col, y1 - 1 - row, (150, 160, 172) if ch == 'W' else (196, 204, 214))
    for i in range(15): button(floor_rect(i))
    button(OPEN_R, ICON_OPEN); button(CLOSE_R, ICON_CLOSE)
    return a

def save_panel_face():
    d = os.path.join(RES, 'textures', 'block'); os.makedirs(d, exist_ok=True)
    png(os.path.join(d, 'elevator_panel_face.png'), 16, 32, np.clip(np.rint(face_pixels()), 0, 255).astype(int).tolist())

DIG = {'0': '111101101101111', '1': '010110010010111', '2': '111001111100111', '3': '111001111001111', '4': '101101111001001',
       '5': '111100111001111', '6': '111100111101111', '7': '111001001001001', '8': '111101111101111', '9': '111101111001111',
       'F': '111100110100100', 'U': '101101101101111'}

def preview():
    """build/elevator-preview/ 的預覽圖：面板（含樓層、亮燈、游標示範）與門板剖面（新舊對照）。"""
    out = os.path.join(RES, '..', '..', '..', '..', '..', 'build', 'elevator-preview'); os.makedirs(out, exist_ok=True)
    S = 16
    face = face_pixels()
    W, H = 3 * (PW + 3) * S, (PH + 2) * S
    img = np.zeros((H, W, 3)); img[:] = (30, 34, 40)
    def blit(ox, oy):  # 把面板貼圖放大畫在 (ox, oy)
        for y in range(PH):
            for x in range(PW): img[oy + y * S:oy + (y + 1) * S, ox + x * S:ox + (x + 1) * S] = face[y, x, :3]
    def rect(ox, oy, r, col, alpha):
        x0, y0, x1, y1 = r
        ys, ye = oy + (PH - y1) * S, oy + (PH - y0) * S
        xs, xe = ox + x0 * S, ox + x1 * S
        img[ys:ye, xs:xe] = img[ys:ye, xs:xe] * (1 - alpha) + np.array(col) * alpha
    def text(ox, oy, r, s, col):
        cw = 5; tw = len(s) * 3 * cw + (len(s) - 1) * cw; th = 5 * cw
        cx = ox + (r[0] + r[2]) / 2 * S; cy = oy + (PH - (r[1] + r[3]) / 2) * S
        x = int(cx - tw / 2)
        for ch in s:
            bits = DIG[ch]
            for k, b in enumerate(bits):
                if b == '1':
                    yy = int(cy - th / 2) + (k // 3) * cw; xx = x + (k % 3) * cw
                    img[yy:yy + cw, xx:xx + cw] = col
            x += 4 * cw
    def draw(ox, oy, floors, lit, here, hover, header):
        blit(ox, oy)
        for i in range(15):
            r = floor_rect(i)
            if i < floors:
                if i in lit: rect(ox, oy, r, (255, 190, 40), .55)
                if i == here: rect(ox, oy, r, (60, 255, 110), .5)
                text(ox, oy, r, str(i + 1), (255, 255, 255) if i not in lit and i != here else (20, 20, 20))
        if hover is not None: rect(ox, oy, hover, (255, 255, 255), .35)
        text(ox, oy, HEADER, header, (124, 240, 255))
    draw(S, S, 12, {6}, 2, floor_rect(8), '3')
    draw((PW + 4) * S, S, 15, set(), 14, OPEN_R, '15')
    draw((2 * PW + 7) * S, S, 5, {1, 3}, 0, None, '1')
    png(os.path.join(out, 'elevator_panel.png'), W, H, np.clip(img, 0, 255).astype(int).tolist() if False else [[(*map(int, np.clip(img[y, x], 0, 255)), 255) for x in range(W)] for y in range(H)])

    # 門板剖面（俯視）：牆｜門格×2｜牆，走道在上、井道（車廂）在下；橘色是門板，灰色是牆。
    K = 5; cell = 16 * K
    def section(zs, ze, opens):
        Wd, Hd = 4 * cell + 8 * K, cell + 8 * K
        d = np.zeros((Hd, Wd, 3)); d[:] = (24, 28, 34)
        ox, oy = 4 * K, 4 * K
        for cx in (0, 3): d[oy:oy + cell, ox + cx * cell:ox + (cx + 1) * cell] = (122, 126, 134)       # 兩側牆
        d[oy + cell - 1:oy + cell + 4 * K // 5 + 1, ox:ox + 4 * cell] = d[oy + cell - 1:oy + cell + 4 * K // 5 + 1, ox:ox + 4 * cell]
        for k in range(2):  # 兩片門板，各蓋一格；開的程度 opens（0～1）滑向外側
            x0 = ox + (1 + k) * cell + int(round((-1 if k == 0 else 1) * opens * cell))
            y0, y1 = oy + int(zs * K), oy + int(ze * K)
            blend = d[y0:y1, x0:x0 + cell]
            d[y0:y1, x0:x0 + cell] = blend * .25 + np.array((240, 150, 40)) * .75
        for cx in (0, 3):  # 牆再畫一次邊線，看得出門板鑽進牆裡
            d[oy:oy + cell, ox + cx * cell:ox + cx * cell + 2] = (60, 64, 72)
        d[oy + cell:oy + cell + 3, ox:ox + 4 * cell] = (90, 200, 120)   # 井道側的牆面線
        return d
    rows = []
    for zs, ze in ((13.2, 15.6), (LEAF_Z0, LEAF_Z1)):
        rows.append(np.concatenate([section(zs, ze, o) for o in (0, .5, 1)], axis=1))
    sheet = np.concatenate([rows[0], np.zeros((10, rows[0].shape[1], 3)) + 12, rows[1]], axis=0)
    Hs, Ws = sheet.shape[:2]
    png(os.path.join(out, 'elevator_door_section.png'), Ws, Hs, [[(*map(int, np.clip(sheet[y, x], 0, 255)), 255) for x in range(Ws)] for y in range(Hs)])

if __name__ == '__main__':
    save('elevator_plate', plate()); save('elevator_edge', edge()); save('elevator_screen', screen())
    js(os.path.join(M, 'elevator_platform.json'), {'textures': {'particle': tex('elevator_top'), 'top': tex('elevator_top'), 'edge': tex('elevator_edge'), 'plate': tex('elevator_plate')},
        'elements': [cube([0, 0, 0], [16, 4, 16], allf('edge', up='top', down='plate'))]})
    # 車廂大面板：15x30 像素、厚 1.5，背貼牆（模型靠北牆、面朝南）。版面（按鈕位置）與 lift/LiftPanel.java 一致。
    save_panel_face()
    js(os.path.join(M, 'elevator_panel.json'), {'textures': {'particle': tex('elevator_plate'), 'plate': tex('elevator_plate'), 'face': tex('elevator_panel_face')},
        'elements': [{'from': [.5, 0, 0], 'to': [15.5, 30, 1.5], 'faces': {
            'south': {'texture': '#face', 'uv': [0, 0, 15, 15]},  # 貼圖 16x32：uv 橫向 1 單位＝1 像素、縱向 1 單位＝2 像素
            **{k: {'texture': '#plate'} for k in ('north', 'east', 'west', 'up', 'down')}}}]})
    preview()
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
        u = lambda a, b: [round(16 - b, 3), 0, round(16 - a, 3), 16]
        return {'from': [x0, 0, LEAF_Z0], 'to': [x1, LEAF_TOP, LEAF_Z1], 'faces': {
            'north': {'texture': '#right' if left else '#left', 'uv': u(x0, x1)}, 'south': {'texture': t, 'uv': [x0, 0, x1, 16]},
            'east': {'texture': e}, 'west': {'texture': e}, 'up': {'texture': e}, 'down': {'texture': e}}}
    T = {'particle': tex('elevator_plate'), 'edge': tex('elevator_plate'), 'left': tex('elevator_door_left'), 'right': tex('elevator_door_right')}
    HT = {**T, 'left': tex('elevator_door_half_left'), 'right': tex('elevator_door_half_right')}
    save('elevator_door_half_left', door(8)); save('elevator_door_half_right', door(7))
    E = LEAF_INSET  # 牆側那一端內縮一點點，才不會跟牆的側面共面閃爍（開門時門板就是從這裡鑽進牆）
    for n, t, els in (('left', T, [leaf(0, 16 - E, True)]), ('right', T, [leaf(E, 16, False)]), ('half_left', HT, [leaf(8, 16 - E, True)]), ('half_right', HT, [leaf(E, 8, False)]),
                      ('both', HT, [leaf(8, 16 - E, True), leaf(E, 8, False)])):
        js(os.path.join(M, 'elevator_door_' + n + '.json'), {'textures': t, 'elements': els})
    js(os.path.join(I, 'elevator_door.json'), {'parent': 'provinggrounds:block/elevator_door_both', 'display': {
        'gui': {'rotation': [20, 25, 0], 'scale': [.8, .8, .8]}, 'fixed': {'scale': [.8, .8, .8]}, 'ground': {'translation': [0, 2, 0], 'scale': [.4, .4, .4]},
        'firstperson_righthand': {'rotation': [0, 45, 0], 'scale': [.4, .4, .4]}, 'thirdperson_righthand': {'rotation': [75, 45, 0], 'translation': [0, 2.5, 0], 'scale': [.35, .35, .35]}}})
    js(os.path.join(RES, 'blockstates', 'elevator_door.json'), {'variants': {'facing=%s,leaf=%s' % (f, l): {'model': 'provinggrounds:block/elevator_door_' + l, **({'y': r} if r else {})}
        for f, r in (('north', 0), ('east', 90), ('south', 180), ('west', 270)) for l in ('left', 'right', 'both')}})
    js(os.path.join(D, 'elevator_door.json'), {'type': 'minecraft:block', 'pools': [{'rolls': 1, 'entries': [{'type': 'minecraft:item', 'name': 'provinggrounds:elevator_door'}],
        'conditions': [{'condition': 'minecraft:survives_explosion'}]}]})
