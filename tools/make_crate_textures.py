# 檔案: make_crate_textures.py
# 目的: 第 21 批：物資箱外觀統一。所有分級（低／中／高）共用同一組「亮橘箱身＋深色金屬框」貼圖（原創），
#   空投箱改紅白（與橘色一般箱一眼區分）。像素密度比照 TaCZ（方塊每面 16x16，TaCZ 的 ammo_storage 也是 4/64 UV＝16 像素）。
#   輸出：textures/block/crate_orange_(top|top_open|side|bottom).png、crate_airdrop_(top|side|bottom).png
#   以及預覽圖 build/crate-preview/crate_preview.png（放大的六面與等角方塊，供離線檢視，不進資源包）。
# 用法: py tools/make_crate_textures.py
import os, sys
import numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from make_impact_grenade_assets import png, RES

OUT = os.path.join(RES, 'textures', 'block')
PREVIEW = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'build', 'crate-preview')

def hexc(h): return np.array([int(h[i:i + 2], 16) for i in (1, 3, 5)], float)

# 金屬框
F_DARK, F_MID, F_LIGHT, F_HI, RIVET = hexc('#1E2126'), hexc('#2F343B'), hexc('#4A515A'), hexc('#6F7782'), hexc('#A4ABB5')
# 橘色箱身
O_BASE, O_LIGHT, O_HI, O_DARK, O_SHADE = hexc('#F07A10'), hexc('#FF9A33'), hexc('#FFB866'), hexc('#C95A06'), hexc('#8F3F04')
# 紅白（空投）
R_BASE, R_LIGHT, R_DARK, R_SHADE = hexc('#C81E28'), hexc('#E5434B'), hexc('#9A141C'), hexc('#6A0C12')
W_BASE, W_DARK = hexc('#F1F1EC'), hexc('#BDBDB6')
INNER, INNER_DARK = hexc('#17191C'), hexc('#0C0D0F')

def blank(): return np.zeros((16, 16, 3), float)

def brushed(img, seed, amp=0.035):
    """金屬拉絲：每列一個微小的亮度偏移＋極少量雜點，不破壞色塊邊界。"""
    rng = np.random.default_rng(seed)
    rows = rng.standard_normal(16) * amp
    grain = rng.standard_normal((16, 16)) * (amp * 0.5)
    out = img.copy()
    for y in range(16):
        out[y] = out[y] * (1.0 + rows[y] + grain[y][:, None])
    return out

def frame(img, lit=True):
    """外圈 2 像素金屬框：最外一圈暗、內側一圈亮（浮雕），四角有鉚釘。"""
    for i in range(16):
        for (x, y) in ((i, 0), (i, 15), (0, i), (15, i)): img[y, x] = F_DARK
    for i in range(1, 15):
        img[1, i] = F_HI if lit else F_LIGHT   # 上緣受光
        img[i, 1] = F_LIGHT                    # 左緣
        img[14, i] = F_MID                     # 下緣背光
        img[i, 14] = F_MID                     # 右緣
    img[1, 1] = F_HI; img[14, 14] = F_DARK
    for (x, y) in ((2, 2), (13, 2), (2, 13), (13, 13)):
        img[y, x] = RIVET
    return img

def panel(img, base, light, dark, x0=2, y0=2, x1=13, y1=13):
    """內部面板：左上受光、右下背光的簡單斜面。"""
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            c = base
            if y == y0 or x == x0: c = light
            elif y == y1 or x == x1: c = dark
            img[y, x] = c
    return img

def orange_side():
    img = blank(); panel(img, O_BASE, O_LIGHT, O_DARK)
    # 兩道壓紋筋（上亮下暗）
    for y, x0, x1 in ((4, 3, 12), (11, 3, 12)):
        for x in range(x0, x1 + 1): img[y, x] = O_HI; img[y + 1, x] = O_SHADE
    # 中央鎖扣板（深色金屬）＋鎖孔
    for y in range(6, 10):
        for x in range(5, 11): img[y, x] = F_MID
    for x in range(5, 11): img[6, x] = F_LIGHT; img[9, x] = F_DARK
    for y in range(6, 10): img[y, 5] = F_LIGHT; img[y, 10] = F_DARK
    img[7, 7] = RIVET; img[7, 8] = RIVET; img[8, 7] = F_DARK; img[8, 8] = F_DARK
    # 左右各一個把手凹槽
    for y in (7, 8): img[y, 3] = O_SHADE; img[y, 12] = O_SHADE
    frame(img)
    return brushed(img, 11)

def orange_top(open_=False):
    img = blank()
    if not open_:
        panel(img, O_BASE, O_LIGHT, O_DARK)
        # 一條深色金屬束帶橫跨蓋子，中央鎖扣
        for y in range(6, 10):
            for x in range(2, 14):
                img[y, x] = F_MID
        for x in range(2, 14): img[6, x] = F_LIGHT; img[9, x] = F_DARK
        img[7, 6:10] = F_DARK; img[8, 6:10] = F_DARK
        img[7, 6] = RIVET; img[7, 9] = RIVET
        for x in (3, 12): img[7, x] = O_SHADE; img[8, x] = O_SHADE
    else:
        # 打開：看得見深色內部，邊緣一圈亮橘內緣
        panel(img, INNER, F_MID, INNER_DARK)
        for i in range(2, 14):
            img[2, i] = O_LIGHT; img[i, 2] = O_BASE; img[13, i] = O_SHADE; img[i, 13] = O_SHADE
        for y in range(3, 13):
            for x in range(3, 13):
                t = (y - 3) / 9.0
                img[y, x] = INNER * (1.0 - 0.45 * t) + INNER_DARK * (0.45 * t)
        img[4:6, 4:12] = hexc('#26292E')  # 內壁反光
    frame(img)
    return brushed(img, 12 if not open_ else 13)

def orange_bottom():
    img = blank(); panel(img, F_MID, F_LIGHT, F_DARK)
    for i in range(3, 13): img[7, i] = F_DARK; img[8, i] = F_LIGHT; img[i, 7] = F_DARK; img[i, 8] = F_LIGHT
    frame(img, lit=False)
    return brushed(img, 14)

def air_side():
    img = blank(); panel(img, R_BASE, R_LIGHT, R_DARK)
    # 中央白色方塊補給標誌（白底紅十字）
    for y in range(4, 12):
        for x in range(4, 12): img[y, x] = W_BASE
    for i in range(4, 12): img[11, i] = W_DARK; img[i, 11] = W_DARK
    for y in range(5, 11):
        for x in (7, 8): img[y, x] = R_BASE
    for x in range(5, 11):
        for y in (7, 8): img[y, x] = R_BASE
    frame(img)
    return brushed(img, 21)

def air_top():
    img = blank(); panel(img, R_BASE, R_LIGHT, R_DARK)
    # 白色圓環內十字（俯視的補給標記）
    cx = cy = 7.5
    for y in range(2, 14):
        for x in range(2, 14):
            d = ((x - cx) ** 2 + (y - cy) ** 2) ** 0.5
            if 4.0 <= d <= 5.2: img[y, x] = W_BASE
    for i in range(5, 11):
        img[i, 7] = W_BASE; img[i, 8] = W_BASE; img[7, i] = W_BASE; img[8, i] = W_BASE
    frame(img)
    return brushed(img, 22)

def air_bottom():
    img = blank(); panel(img, F_MID, F_LIGHT, F_DARK)
    for i in range(3, 13): img[i, i] = R_DARK; img[i, 15 - i] = R_DARK
    frame(img, lit=False)
    return brushed(img, 23)

def save(name, img):
    px = [[tuple(int(max(0, min(255, round(v)))) for v in img[y, x]) + (255,) for x in range(16)] for y in range(16)]
    png(os.path.join(OUT, name + '.png'), 16, 16, px)
    return px

def up(px, k):
    return np.array([[px[y][x][:3] for x in range(16)] for y in range(16)], np.uint8).repeat(k, 0).repeat(k, 1)

def iso(top, side_l, side_r, S=12):
    """等角方塊預覽：對每個螢幕像素反推各面的貼圖座標（最近鄰取樣，不留縫）。"""
    W, H = 16 * S * 2 + 16, 16 * S * 2 + 16 * S + 16
    canvas = np.full((H, W, 3), 38, np.uint8)
    ox, oy = W // 2, 8
    dx, dy = float(S), S * 0.5
    def face(tex, origin, u, v, shade):
        det = u[0] * v[1] - u[1] * v[0]
        for sy in range(H):
            for sx in range(W):
                px, py_ = sx - origin[0], sy - origin[1]
                tx = (px * v[1] - py_ * v[0]) / det
                ty = (u[0] * py_ - u[1] * px) / det
                if 0 <= tx < 16 and 0 <= ty < 16:
                    canvas[sy, sx] = np.clip(tex[int(ty), int(tx)] * shade, 0, 255)
    face(top, (ox, oy), (dx, dy), (-dx, dy), 1.0)
    face(side_l, (ox - 16 * dx, oy + 16 * dy), (dx, dy), (0, S), 0.80)
    face(side_r, (ox, oy + 32 * dy), (dx, -dy), (0, S), 0.62)
    return canvas

def main():
    os.makedirs(OUT, exist_ok=True); os.makedirs(PREVIEW, exist_ok=True)
    tex = {
        'crate_orange_side': save('crate_orange_side', orange_side()),
        'crate_orange_top': save('crate_orange_top', orange_top(False)),
        'crate_orange_top_open': save('crate_orange_top_open', orange_top(True)),
        'crate_orange_bottom': save('crate_orange_bottom', orange_bottom()),
        'crate_airdrop_side': save('crate_airdrop_side', air_side()),
        'crate_airdrop_top': save('crate_airdrop_top', air_top()),
        'crate_airdrop_bottom': save('crate_airdrop_bottom', air_bottom()),
    }
    K = 10
    names = ['crate_orange_top', 'crate_orange_top_open', 'crate_orange_side', 'crate_orange_bottom', 'crate_airdrop_top', 'crate_airdrop_side', 'crate_airdrop_bottom']
    sheet = np.full((16 * K + 16, len(names) * (16 * K + 8) + 8, 3), 38, np.uint8)
    for i, n in enumerate(names):
        x0 = 8 + i * (16 * K + 8)
        sheet[8:8 + 16 * K, x0:x0 + 16 * K] = up(tex[n], K)
    sheet = np.concatenate([sheet, np.full((16, sheet.shape[1], 3), 38, np.uint8)], 0)
    iso_o = iso(up(tex['crate_orange_top'], 1).astype(float), up(tex['crate_orange_side'], 1).astype(float), up(tex['crate_orange_side'], 1).astype(float))
    iso_a = iso(up(tex['crate_airdrop_top'], 1).astype(float), up(tex['crate_airdrop_side'], 1).astype(float), up(tex['crate_airdrop_side'], 1).astype(float))
    row2 = np.concatenate([iso_o, iso_a], 1)
    w = max(sheet.shape[1], row2.shape[1])
    pad = lambda a: np.concatenate([a, np.full((a.shape[0], w - a.shape[1], 3), 38, np.uint8)], 1)
    full = np.concatenate([pad(sheet), pad(row2)], 0)
    png(os.path.join(PREVIEW, 'crate_preview.png'), full.shape[1], full.shape[0], [[tuple(int(c) for c in full[y, x]) + (255,) for x in range(full.shape[1])] for y in range(full.shape[0])])
    print('ok', os.path.join(PREVIEW, 'crate_preview.png'))

if __name__ == '__main__':
    main()
