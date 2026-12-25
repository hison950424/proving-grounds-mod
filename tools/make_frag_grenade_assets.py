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
    rng = np.random.default_rng(44)
    px = [[(0, 0, 0, 0)] * 16 for _ in range(16)]
    for y in range(16):
        for x in range(16):
            if y < 8:  # 上半：橄欖綠彈體（帶格紋）
                base = np.array([78, 92, 48]) if (x // 2 + y // 2) % 2 else np.array([66, 78, 40])
            elif y < 12:  # 彈簧夾（金屬灰）
                base = np.array([120, 124, 130])
            else:  # 下半：彈體暗色
                base = np.array([52, 62, 34])
            v = rng.integers(-5, 6)
            px[y][x] = (int(np.clip(base[0] + v, 0, 255)), int(np.clip(base[1] + v, 0, 255)), int(np.clip(base[2] + v, 0, 255)), 255)
    png(os.path.join(RES, 'textures', 'item', 'frag_grenade.png'), 16, 16, px)

def face(u0, v0, u1, v1): return {'uv': [u0, v0, u1, v1], 'texture': '#item'}

def box(a, b, uv):
    return {'from': a, 'to': b, 'faces': {k: face(*uv) for k in ('north', 'east', 'south', 'west', 'up', 'down')}}

def model():
    m = {'textures': {'item': 'provinggrounds:item/frag_grenade', 'particle': 'provinggrounds:item/frag_grenade'},
         'elements': [box([5.5, 1, 5.5], [10.5, 9, 10.5], [0, 0, 8, 7]),          # 彈體
                      box([6.5, 9, 6.5], [9.5, 11, 9.5], [0, 8, 8, 11]),          # 頂蓋
                      box([9.5, 8, 7.5], [11.5, 11.5, 8.5], [0, 8, 8, 11]),       # 握片（彈簧夾）
                      box([6.8, 11, 7.8], [8.2, 12, 8.2], [0, 8, 8, 11])],        # 插銷
         'display': {
             'thirdperson_righthand': {'rotation': [0, 0, 0], 'translation': [0, 2.5, 1], 'scale': [0.6, 0.6, 0.6]},
             'firstperson_righthand': {'rotation': [0, -8, 6], 'translation': [-0.5, 3, 0.5], 'scale': [0.65, 0.65, 0.65]},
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
    write(ff, 'pin', pin()); write(ff, 'bounce', bounce()); write(ff, 'explode', explode())
