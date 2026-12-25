# 檔案: make_frag_grenade_assets.py
# 目的: 自製破片手榴彈（計畫書 44）的素材，全部原創合成，不取樣、不使用 lrtactical／TaCZ 的任何素材：
#   貼圖 textures/item/frag_grenade.png（16x16 橄欖綠彈體）、模型 models/item/frag_grenade.json（原版 JSON 方塊組合）、
#   音效 sounds/grenade/pin.ogg（拉環）、bounce.ogg（彈跳）、explode.ogg（爆炸，中高頻為主，避免重低音）。
# 用法: py tools/make_frag_grenade_assets.py <ffmpeg 絕對路徑>
import json, os, struct, subprocess, sys, tempfile, zlib
import numpy as np
from scipy.signal import butter, sosfilt
import soundfile as sf

SR = 44100
RES = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'src', 'main', 'resources', 'assets', 'provinggrounds')

def png(path, w, h, px):
    raw = b''.join(b'\x00' + bytes(sum((list(px[y][x]) for x in range(w)), [])) for y in range(h))
    def chunk(t, d): c = struct.pack('>I', len(d)) + t + d; return c + struct.pack('>I', zlib.crc32(t + d) & 0xffffffff)
    open(path, 'wb').write(b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', w, h, 8, 6, 0, 0, 0)) + chunk(b'IDAT', zlib.compress(raw, 9)) + chunk(b'IEND', b''))

def texture():
    """256x256（比照 TACZ 小型物件的貼圖解析度）。模型 UV 仍是 0～16 座標：A 區＝左上 128x128 彈體、B 區＝右上金屬、C 區＝左下暗溝。"""
    N = 256; H = N // 2
    rng = np.random.default_rng(44)
    img = np.zeros((N, N, 4)); img[..., 3] = 255
    yy, xx = np.mgrid[0:H, 0:H]
    def noise(scale, amp):
        g = rng.standard_normal((H // scale + 2, H // scale + 2))
        big = np.kron(g, np.ones((scale, scale)))[:H, :H]
        return big * amp
    # A：鳳梨紋塗裝彈體——每 32 px 一格，溝槽有斜面高光與陰影，上亮下暗營造圓度，加磨損與顆粒
    cell = 32; gw = 7
    fx, fy = xx % cell, yy % cell
    gx = np.minimum(fx, cell - 1 - fx); gy = np.minimum(fy, cell - 1 - fy)
    groove = (fx >= cell - gw) | (fy >= cell - gw)
    inner = np.minimum(np.where(fx >= cell - gw, cell - fx, fx + 99), np.where(fy >= cell - gw, cell - fy, fy + 99))
    bevel = np.zeros((H, H))
    bevel += np.where((fx < 4) | (fy < 4), 0.18, 0) * (~groove)          # 格子左上緣高光
    bevel -= np.where((fx >= cell - gw - 4) & (fx < cell - gw) | (fy >= cell - gw - 4) & (fy < cell - gw), 0.16, 0) * (~groove)  # 溝前陰影
    base = np.array([86.0, 100.0, 54.0])
    shade = 1.12 - 0.35 * (yy % cell) / cell * 0.0 + bevel
    shade = shade - np.where(groove, 0.62, 0)
    shade += noise(4, 0.035) + noise(16, 0.04) + rng.standard_normal((H, H)) * 0.018
    wear = (noise(8, 1.0) > 1.6) & ~groove                                  # 邊角磨損露出金屬
    col = base[None, None, :] * shade[..., None]
    col[wear] = col[wear] * 0.5 + np.array([120.0, 124.0, 120.0]) * 0.5
    img[:H, :H, :3] = col
    # B：拉絲不鏽鋼——水平拉絲、上下邊斜角高光、細刮痕
    streak = rng.standard_normal((H, 1)) * 0.05 + rng.standard_normal((H, H)) * 0.015
    grad = 0.95 + 0.25 * np.cos((yy / H) * np.pi * 2 - 0.6)
    edge = np.where((yy < 6) | (xx < 6), 0.22, 0) - np.where((yy >= H - 6) | (xx >= H - 6), 0.2, 0)
    m = (156 + 60 * (grad - 1) + 255 * (streak + edge))
    for _ in range(14):  # 刮痕
        y0 = rng.integers(0, H); x0 = rng.integers(0, H - 30); L = rng.integers(10, 30)
        m[y0, x0:x0 + L] += rng.choice([-28, 34])
    img[:H, H:, 0] = np.clip(m, 0, 255); img[:H, H:, 1] = np.clip(m + 3, 0, 255); img[:H, H:, 2] = np.clip(m + 9, 0, 255)
    # C：暗色槽帶（帶微弱金屬反光）
    c = 40 + noise(6, 3) + rng.standard_normal((H, H)) * 2 + 10 * (np.sin(yy / 5.0) > 0.7)
    img[H:, :H, 0] = np.clip(c * 0.95, 0, 255); img[H:, :H, 1] = np.clip(c * 1.1, 0, 255); img[H:, :H, 2] = np.clip(c * 0.7, 0, 255)
    img[H:, H:, :3] = 0; img[H:, H:, 3] = 0
    px = [[tuple(int(v) for v in img[y, x]) for x in range(N)] for y in range(N)]
    png(os.path.join(RES, 'textures', 'item', 'frag_grenade.png'), N, N, px)

def face(u0, v0, u1, v1): return {'uv': [u0, v0, u1, v1], 'texture': '#item'}

def box(a, b, uv):
    return {'from': a, 'to': b, 'faces': {k: face(*uv) for k in ('north', 'east', 'south', 'west', 'up', 'down')}}

BODY, METAL, DARK = [0, 0, 8, 8], [8, 0, 16, 8], [0, 8, 8, 16]

def model():
    els = []
    # 橢圓彈體（五層疊出鳳梨狀）
    for y0, y1, r in ((1.0, 2.0, 2.0), (2.0, 3.5, 3.0), (3.5, 6.5, 3.4), (6.5, 8.0, 3.0), (8.0, 9.0, 2.2)):
        els.append(box([8 - r, y0, 8 - r], [8 + r, y1, 8 + r], BODY))
    # 兩圈凸起的橫溝帶
    for y in (3.3, 6.3):
        els.append(box([4.5, y, 4.5], [11.5, y + 0.4, 11.5], DARK))
    els.append(box([6.6, 9.0, 6.6], [9.4, 11.0, 9.4], METAL))        # 引信座
    els.append(box([6.2, 10.6, 6.2], [10.2, 11.6, 9.8], METAL))      # 頂蓋
    els.append(box([9.6, 2.6, 7.3], [10.6, 11.4, 8.7], METAL))       # 保險桿（長彈片，貼著彈體側面往下）
    els.append(box([7.0, 11.6, 7.7], [7.4, 12.2, 8.3], METAL))       # 插銷
    # 拉環（四根細條拼成方環，掛在引信座左側）
    els.append(box([4.4, 10.0, 7.75], [7.0, 10.4, 8.25], METAL))
    els.append(box([4.4, 12.6, 7.75], [7.0, 13.0, 8.25], METAL))
    els.append(box([4.4, 10.0, 7.75], [4.8, 13.0, 8.25], METAL))
    els.append(box([6.6, 10.0, 7.75], [7.0, 13.0, 8.25], METAL))
    m = {'texture_size': [256, 256], 'textures': {'item': 'provinggrounds:item/frag_grenade', 'particle': 'provinggrounds:item/frag_grenade'}, 'elements': els,
         'display': {
             'thirdperson_righthand': {'rotation': [0, 0, 0], 'translation': [0, 2.5, 1], 'scale': [0.55, 0.55, 0.55]},
             'firstperson_righthand': {'rotation': [0, 0, 0], 'translation': [0, 0, 0], 'scale': [1, 1, 1]},  # 第一人稱由 ClientGrenadeHand 程式控制位置
             'firstperson_lefthand': {'rotation': [0, 0, 0], 'translation': [0, 0, 0], 'scale': [1, 1, 1]},
             'gui': {'rotation': [26, 225, 0], 'translation': [0, -0.5, 0], 'scale': [1.1, 1.1, 1.1]},
             'ground': {'rotation': [0, 0, 0], 'translation': [0, 2, 0], 'scale': [0.6, 0.6, 0.6]},
             'fixed': {'rotation': [0, 90, 0], 'translation': [0, 0, 0], 'scale': [0.9, 0.9, 0.9]}}}
    json.dump(m, open(os.path.join(RES, 'models', 'item', 'frag_grenade.json'), 'w', encoding='utf-8'), indent=2)

def band(x, lo, hi): return sosfilt(butter(3, [lo, min(hi, 20000)], btype='band', fs=SR, output='sos'), x)

def finish(x):
    x = np.tanh(x * 1.6); return x / np.max(np.abs(x)) * 0.97

def pin():
    rng = np.random.default_rng(1); n = int(0.28 * SR); t = np.arange(n) / SR
    x = band(rng.standard_normal(n), 2500, 9000) * np.exp(-t / 0.012) * 0.7
    x += np.sin(2 * np.pi * 3400 * t) * np.exp(-t / 0.05) * 0.5 * (t > 0.09)  # 拉環彈開的金屬叮
    x += band(rng.standard_normal(n), 3500, 12000) * np.exp(-np.clip(t - 0.09, 0, None) / 0.02) * 0.4 * (t > 0.09)
    return finish(x)

def bounce():
    rng = np.random.default_rng(2); n = int(0.22 * SR); t = np.arange(n) / SR
    x = band(rng.standard_normal(n), 1800, 7000) * np.exp(-t / 0.02)
    x += np.sin(2 * np.pi * 1900 * t) * np.exp(-t / 0.035) * 0.6
    return finish(x)

def explode():
    rng = np.random.default_rng(3); n = int(1.6 * SR); t = np.arange(n) / SR
    x = band(rng.standard_normal(n), 900, 9000) * np.exp(-t / 0.22)            # 主爆（中高頻）
    x += band(rng.standard_normal(n), 3000, 14000) * np.exp(-t / 0.05) * 1.2  # 前緣脆響
    x += band(rng.standard_normal(n), 600, 2500) * np.exp(-t / 0.7) * 0.35 * (t > 0.05)  # 殘響
    x[: int(0.003 * SR)] *= np.linspace(0, 1, int(0.003 * SR))
    return finish(x)

def write(ffmpeg, name, data):
    out = os.path.join(RES, 'sounds', 'grenade', name + '.ogg'); os.makedirs(os.path.dirname(out), exist_ok=True)
    with tempfile.TemporaryDirectory() as d:
        wav = os.path.join(d, name + '.wav'); sf.write(wav, data, SR)
        subprocess.run([ffmpeg, '-y', '-loglevel', 'error', '-i', wav, '-ac', '1', '-c:a', 'libvorbis', '-q:a', '6', out], check=True)

if __name__ == '__main__':
    ff = sys.argv[1] if len(sys.argv) > 1 else 'ffmpeg'
    texture(); model()
    write(ff, 'pin', pin()); write(ff, 'bounce', bounce())  # 爆炸音改用原版 TNT 爆炸聲（sounds.json 直接引用 minecraft 事件）
