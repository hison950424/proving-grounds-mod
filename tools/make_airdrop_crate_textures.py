# 檔案: make_airdrop_crate_textures.py
# 目的: 第 24 批：空投箱重新設計（3×3×3 格）。亮紅箱身＋黃黑警示斜紋＋深色鋼框與綁帶（原創，無十字、不像醫療箱，也不是軍綠）。
#   像素密度比照 TaCZ（每格 16 像素）：3 格寬 ＝ 每面 48x48。
#   輸出：textures/block/crate_airdrop_(top|side|bottom).png（48x48）、
#         textures/block/crate_airdrop_item_(top|side|bottom).png（16x16，物品欄用的 1 格小方塊，由大圖縮小）
#   與預覽圖 build/airdrop-preview/airdrop_preview.png（放大的三面與等角 3×3×3 方塊，供離線檢視，不進資源包）。
# 用法: py tools/make_airdrop_crate_textures.py
import os, sys
import numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from make_impact_grenade_assets import png, RES

OUT = os.path.join(RES, 'textures', 'block')
PREVIEW = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'build', 'airdrop-preview')
N = 48

def hexc(h): return np.array([int(h[i:i + 2], 16) for i in (1, 3, 5)], float)

S_DARK, S_MID, S_LIGHT, S_HI, RIVET = hexc('#1B1E23'), hexc('#2E333A'), hexc('#4B525C'), hexc('#7C8591'), hexc('#B4BBC5')
R_BASE, R_LIGHT, R_HI, R_DARK, R_SHADE = hexc('#D3201F'), hexc('#EC4540'), hexc('#FF7A6B'), hexc('#9E1414'), hexc('#650B0D')
Y_BASE, Y_DARK, K_BLACK = hexc('#FFC818'), hexc('#C99A0B'), hexc('#1A1A1C')

def blank(): return np.zeros((N, N, 3), float)

def rect(img, x0, y0, x1, y1, c):  # 含端點
    img[y0:y1 + 1, x0:x1 + 1] = c

def bevel(img, x0, y0, x1, y1, base, light, dark):
    rect(img, x0, y0, x1, y1, base)
    img[y0, x0:x1 + 1] = light; img[y0:y1 + 1, x0] = light
    img[y1, x0:x1 + 1] = dark;  img[y0:y1 + 1, x1] = dark

def rivet(img, x, y):
    img[y, x] = RIVET; img[y, x + 1] = S_HI; img[y + 1, x] = S_HI; img[y + 1, x + 1] = S_DARK

def hazard(img, x0, y0, x1, y1, period=8, flip=False):
    """黃黑斜紋（45 度），上下各 1 像素的深色邊。"""
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            t = ((x + y) if not flip else (x - y)) % period
            img[y, x] = Y_BASE if t < period // 2 else K_BLACK
    img[y0, x0:x1 + 1] = Y_DARK; img[y1, x0:x1 + 1] = S_DARK

def frame(img, lit=True):
    """外圈 3 像素鋼框：最外暗、中間亮浮雕、內側暗線；四角與邊上有鉚釘。"""
    for i in range(N):
        for k in range(3):
            img[k, i] = S_DARK if k == 0 else (S_HI if lit and k == 1 else S_LIGHT)
            img[N - 1 - k, i] = S_DARK if k == 0 else (S_MID if k == 1 else S_LIGHT)
            img[i, k] = S_DARK if k == 0 else (S_LIGHT if k == 1 else S_MID)
            img[i, N - 1 - k] = S_DARK if k == 0 else (S_MID if k == 1 else S_LIGHT)
    for (x, y) in ((4, 4), (N - 6, 4), (4, N - 6), (N - 6, N - 6)):
        rivet(img, x, y)
    for p in (12, 23, 34):
        rivet(img, p, 1); rivet(img, p, N - 3)
        rivet(img, 1, p); rivet(img, N - 3, p)
    return img

def strap_v(img, x0, width=4, rivets=(9, 23, 37)):
    """垂直鋼帶（綁帶）。"""
    bevel(img, x0, 3, x0 + width - 1, N - 4, S_MID, S_LIGHT, S_DARK)
    img[3:N - 3, x0 + 1] = S_HI * 0.8 + S_LIGHT * 0.2
    for y in rivets:
        rivet(img, x0 + 1, y)

def strap_h(img, y0, height=4, rivets=(9, 23, 37)):
    bevel(img, 3, y0, N - 4, y0 + height - 1, S_MID, S_LIGHT, S_DARK)
    img[y0 + 1, 3:N - 3] = S_HI * 0.8 + S_LIGHT * 0.2
    for x in rivets:
        rivet(img, x, y0 + 1)

def brushed(img, seed, amp=0.03, wear=True):
    """金屬拉絲＋底部汙漬漸層＋少量邊角刮痕（掉漆露出鋼色）。"""
    rng = np.random.default_rng(seed)
    out = img.copy()
    rows = rng.standard_normal(N) * amp
    grain = rng.standard_normal((N, N)) * (amp * 0.6)
    for y in range(N):
        out[y] = out[y] * (1.0 + rows[y] + grain[y][:, None])
    if wear:
        for y in range(N):
            out[y] *= 1.0 - 0.10 * (y / N) ** 2   # 下方稍暗（汙垢）
        for _ in range(26):
            x, y = int(rng.integers(5, N - 8)), int(rng.integers(5, N - 8))
            ln = int(rng.integers(2, 6))
            if rng.random() < 0.5:
                if out[y, x, 0] > 150 and out[y, x, 1] < 100:   # 只在紅漆上刮
                    out[y, x:x + ln] = S_LIGHT
            else:
                if out[y, x, 0] > 150 and out[y, x, 1] < 100:
                    out[y:y + ln, x] = S_LIGHT
    return out

def side():
    img = blank()
    bevel(img, 3, 3, N - 4, N - 4, R_BASE, R_LIGHT, R_DARK)
    # 面板壓紋筋（上亮下暗）
    for y in (11, 36):
        img[y, 5:N - 5] = R_HI; img[y + 1, 5:N - 5] = R_SHADE
    # 上下兩塊小面板的內凹框
    for (y0, y1) in ((14, 18), (29, 34)):
        for x0, x1 in ((6, 12), (20, 28), (36, 41)):
            img[y0, x0:x1 + 1] = R_SHADE; img[y1, x0:x1 + 1] = R_LIGHT
            img[y0:y1 + 1, x0] = R_SHADE; img[y0:y1 + 1, x1] = R_LIGHT
    # 中央黃黑警示帶（先畫，鋼帶疊在上面）
    rect(img, 3, 19, N - 4, 19, S_DARK); rect(img, 3, 28, N - 4, 28, S_DARK)
    hazard(img, 3, 20, N - 4, 27, 8)
    strap_v(img, 14); strap_v(img, 30)
    frame(img)
    return brushed(img, 31)

def top():
    img = blank()
    bevel(img, 3, 3, N - 4, N - 4, R_BASE, R_LIGHT, R_DARK)
    # 警示斜紋外環（寬 6）
    hazard(img, 5, 5, N - 6, 10, 8)
    hazard(img, 5, N - 11, N - 6, N - 6, 8)
    for y in range(11, N - 11):
        for x in list(range(5, 11)) + list(range(N - 11, N - 5)):
            t = (x + y) % 8
            img[y, x] = Y_BASE if t < 4 else K_BLACK
    img[11:N - 11, 5] = Y_DARK
    # 兩條鋼帶橫跨蓋子
    strap_v(img, 14); strap_v(img, 30)
    # 中央維修艙口板（鋼）
    bevel(img, 16, 16, 31, 31, S_MID, S_LIGHT, S_DARK)
    bevel(img, 18, 18, 29, 29, S_DARK, S_MID, S_DARK)
    for (x, y) in ((17, 17), (29, 17), (17, 29), (29, 29)):
        rivet(img, x - 1 if x > 20 else x, y - 1 if y > 20 else y)
    # 艙口把手
    rect(img, 21, 22, 26, 22, S_HI); rect(img, 21, 25, 26, 25, S_DARK); rect(img, 21, 23, 21, 24, S_LIGHT); rect(img, 26, 23, 26, 24, S_DARK)
    rect(img, 22, 23, 25, 24, S_MID)
    frame(img)
    return brushed(img, 32)

def bottom():
    img = blank()
    bevel(img, 3, 3, N - 4, N - 4, S_MID, S_LIGHT, S_DARK)
    for p in (15, 31):
        rect(img, p, 3, p + 1, N - 4, S_DARK); rect(img, 3, p, N - 4, p + 1, S_DARK)
        img[3:N - 3, p + 2] = S_LIGHT
    for cx in (9, 23, 38):
        for cy in (9, 23, 38):
            rivet(img, cx, cy)
    frame(img, lit=False)
    return brushed(img, 33, wear=False)

def to_px(arr):
    h, w = arr.shape[:2]
    return [[tuple(int(max(0, min(255, round(v)))) for v in arr[y, x]) + (255,) for x in range(w)] for y in range(h)]

def downscale(arr, k=3):
    """48→16：每 3x3 取平均（物品欄小方塊用）。"""
    n = arr.shape[0] // k
    return arr.reshape(n, k, n, k, 3).mean(axis=(1, 3))

def save(name, arr):
    png(os.path.join(OUT, name + '.png'), arr.shape[1], arr.shape[0], to_px(arr))

def iso(top_t, side_l, side_r, S=3.0):
    """等角 3×3×3 方塊預覽（最近鄰取樣）。貼圖 48x48 對應整面。"""
    W, H = int(N * S * 2) + 16, int(N * S * 2 + N * S) + 16
    canvas = np.full((H, W, 3), 38, np.uint8)
    ox, oy = W // 2, 8
    dx, dy = S, S * 0.5
    def face(tex, origin, u, v, shade):
        det = u[0] * v[1] - u[1] * v[0]
        for sy in range(H):
            for sx in range(W):
                px, py_ = sx - origin[0], sy - origin[1]
                tx = (px * v[1] - py_ * v[0]) / det
                ty = (u[0] * py_ - u[1] * px) / det
                if 0 <= tx < N and 0 <= ty < N:
                    canvas[sy, sx] = np.clip(tex[int(ty), int(tx)] * shade, 0, 255)
    face(top_t, (ox, oy), (dx, dy), (-dx, dy), 1.0)
    face(side_l, (ox - N * dx, oy + N * dy), (dx, dy), (0, S), 0.80)
    face(side_r, (ox, oy + 2 * N * dy), (dx, -dy), (0, S), 0.62)
    return canvas

def main():
    os.makedirs(OUT, exist_ok=True); os.makedirs(PREVIEW, exist_ok=True)
    t, s, b = top(), side(), bottom()
    save('crate_airdrop_top', t); save('crate_airdrop_side', s); save('crate_airdrop_bottom', b)
    save('crate_airdrop_item_top', downscale(t)); save('crate_airdrop_item_side', downscale(s)); save('crate_airdrop_item_bottom', downscale(b))
    K = 4
    up = lambda a: np.clip(a, 0, 255).astype(np.uint8).repeat(K, 0).repeat(K, 1)
    row1 = np.concatenate([np.full((N * K, 8, 3), 38, np.uint8)] + sum(([up(a), np.full((N * K, 8, 3), 38, np.uint8)] for a in (t, s, b)), []), 1)
    row2 = iso(t, s, s)
    w = max(row1.shape[1], row2.shape[1])
    pad = lambda a: np.concatenate([a, np.full((a.shape[0], w - a.shape[1], 3), 38, np.uint8)], 1)
    full = np.concatenate([pad(row1), pad(row2)], 0)
    path = os.path.join(PREVIEW, 'airdrop_preview.png')
    png(path, full.shape[1], full.shape[0], to_px(full.astype(float)))
    print('ok', path)

if __name__ == '__main__':
    main()
