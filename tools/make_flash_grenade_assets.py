# 檔案: make_flash_grenade_assets.py
# 目的: 自製閃光彈的原創素材（程式合成，不使用任何既有模組的圖與音）：
#   物品貼圖 textures/item/flash_grenade.png（黑灰圓筒、開孔排氣、黃白斜紋標示帶）、TaCZ 第一人稱模型 geo_models/throwable/flash_grenade_geo.json
#   （沿用破片手榴彈骨架與動畫，只換彈體外形）、物品模型 models/item/flash_grenade.json、
#   爆炸聲 sounds/grenade/flash.ogg（尖銳爆裂＋低頻重擊＋高頻鳴響）、耳鳴聲 sounds/grenade/tinnitus.ogg（3.2 秒可無縫循環的高頻純音）。
# 用法: py tools/make_flash_grenade_assets.py tools/bin/ffmpeg.exe
import json, os, subprocess, sys, tempfile
import numpy as np
from scipy.signal import butter, sosfilt
import soundfile as sf
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from make_impact_grenade_assets import png, RES

def item_texture():
    N = 256; H = N // 2
    rng = np.random.default_rng(11)
    img = np.zeros((N, N, 4)); img[..., 3] = 255
    yy, xx = np.mgrid[0:H, 0:H]
    def noise(scale, amp):
        g = rng.standard_normal((H // scale + 2, H // scale + 2))
        return np.kron(g, np.ones((scale, scale)))[:H, :H] * amp
    # A：霧黑烤漆圓筒＋一排排氣孔
    shade = 1.0 + 0.10 * np.cos(yy / H * np.pi) + noise(4, 0.03) + noise(16, 0.04) + rng.standard_normal((H, H)) * 0.015
    col = np.array([58.0, 60.0, 64.0])[None, None, :] * shade[..., None]
    for cy in (22, 42, 62, 82, 102):
        for cx in range(8, H, 16):
            r = np.hypot(xx - cx, yy - cy)
            col[r < 3.4] = [14, 14, 16]
            col[(r >= 3.4) & (r < 4.6)] = [96, 98, 104]
    img[:H, :H, :3] = col
    # B：暗鋼
    m = 118 + noise(6, 4) + rng.standard_normal((H, H)) * 3
    img[:H, H:, 0] = np.clip(m, 0, 255); img[:H, H:, 1] = np.clip(m + 2, 0, 255); img[:H, H:, 2] = np.clip(m + 6, 0, 255)
    # C：黃白斜紋標示帶
    stripe = ((xx + yy) // 10) % 2 == 0
    c = np.zeros((H, H, 3)); c[stripe] = [236, 200, 36]; c[~stripe] = [236, 236, 232]
    c += noise(6, 2)[..., None]
    img[H:, :H, :3] = np.clip(c, 0, 255)
    img[H:, H:, :3] = 0; img[H:, H:, 3] = 0
    png(os.path.join(RES, 'textures', 'item', 'flash_grenade.png'), N, N, [[tuple(int(v) for v in img[y, x]) for x in range(N)] for y in range(N)])

A, B, C = (0, 0), (128, 0), (0, 128)
def geo():
    g = json.load(open(os.path.join(RES, 'geo_models', 'throwable', 'frag_grenade_geo.json')))
    G = g['minecraft:geometry'][0]; G['description']['identifier'] = 'geometry.pg_flash_grenade'
    def cube(a, b, reg):
        f = {'uv': list(reg), 'uv_size': [128, 128]}
        return {'origin': a, 'size': [round(b[i] - a[i], 3) for i in range(3)], 'uv': {k: dict(f) for k in ('north', 'east', 'south', 'west', 'up', 'down')}}
    cs = [cube([-2.6, 1.0, -2.6], [2.6, 8.8, 2.6], A),      # 圓筒本體
          cube([-2.8, 6.2, -2.8], [2.8, 7.8, 2.8], C),      # 黃白標示帶
          cube([-2.2, 8.8, -2.2], [2.2, 9.6, 2.2], B),      # 肩部
          cube([-1.2, 9.6, -1.2], [1.2, 10.8, 1.2], B),     # 頸
          cube([3.0, 2.6, -0.9], [3.5, 10.4, 0.9], B),      # 彈片
          cube([1.0, 10.0, -0.9], [3.5, 10.6, 0.9], B)]     # 彈片的鉤
    for b in G['bones']:
        if b['name'] == 'base': b['cubes'] = cs
    json.dump(g, open(os.path.join(RES, 'geo_models', 'throwable', 'flash_grenade_geo.json'), 'w'), indent=1)

def model():
    def box(a, b, uv): return {'from': a, 'to': b, 'faces': {k: {'uv': uv, 'texture': '#item'} for k in ('north', 'east', 'south', 'west', 'up', 'down')}}
    BODY, METAL, BAND = [0, 0, 8, 8], [8, 0, 16, 8], [0, 8, 8, 16]
    els = [box([5.4, 1.0, 5.4], [10.6, 8.8, 10.6], BODY), box([5.2, 6.2, 5.2], [10.8, 7.8, 10.8], BAND), box([5.8, 8.8, 5.8], [10.2, 9.6, 10.2], METAL),
           box([6.8, 9.6, 6.8], [9.2, 10.8, 9.2], METAL), box([11.0, 2.6, 7.1], [11.5, 10.4, 8.9], METAL), box([9.0, 10.0, 7.1], [11.5, 10.6, 8.9], METAL)]
    m = {'texture_size': [256, 256], 'textures': {'item': 'provinggrounds:item/flash_grenade', 'particle': 'provinggrounds:item/flash_grenade'}, 'elements': els,
         'display': json.load(open(os.path.join(RES, 'models', 'item', 'frag_grenade.json')))['display']}
    json.dump(m, open(os.path.join(RES, 'models', 'item', 'flash_grenade.json'), 'w', encoding='utf-8'), indent=2)

SR = 44100
def band(x, lo, hi): return sosfilt(butter(3, [lo, hi], btype='band', fs=SR, output='sos'), x)
def to_ogg(ffmpeg, out, name, data):
    wav = os.path.join(tempfile.gettempdir(), name + '.wav')
    sf.write(wav, data, SR, subtype='PCM_16')
    os.makedirs(os.path.dirname(out), exist_ok=True)
    subprocess.run([ffmpeg, '-y', '-loglevel', 'error', '-i', wav, '-c:a', 'libvorbis', '-q:a', '5', out], check=True)

def flash_sound(ffmpeg):
    rng = np.random.default_rng(20261226)
    N = int(SR * 1.6); t = np.arange(N) / SR
    crack = rng.standard_normal(N) * np.exp(-t / 0.018)                       # 尖銳爆裂
    crack = band(crack, 800, 9000) * 1.4
    thump = np.sin(2 * np.pi * (90 * np.exp(-t / 0.12) + 38) * t) * np.exp(-t / 0.20) * 1.0  # 低頻重擊
    body = band(rng.standard_normal(N), 150, 2500) * np.exp(-t / 0.10) * 0.8
    ringing = (np.sin(2 * np.pi * 3100 * t) + 0.6 * np.sin(2 * np.pi * 4700 * t)) * np.exp(-t / 0.55) * 0.18 * np.minimum(1, t / 0.01)
    tail = band(rng.standard_normal(N), 2500, 9000) * np.exp(-t / 0.35) * 0.12
    out = crack + thump + body + ringing + tail
    out = np.tanh(out * 0.9) * 0.95
    out[-int(SR * 0.05):] *= np.linspace(1, 0, int(SR * 0.05))
    to_ogg(ffmpeg, os.path.join(RES, 'sounds', 'grenade', 'flash.ogg'), 'pg_flash', out.astype(np.float32))

def tinnitus_sound(ffmpeg):
    # 3.2 秒內每個頻率都剛好是整數個週期 → 首尾相接沒有爆音，可以無縫循環
    D = 3.2; N = int(SR * D); t = np.arange(N) / SR
    sig = np.sin(2 * np.pi * 4000 * t) * 0.55 + np.sin(2 * np.pi * 6250 * t) * 0.30 + np.sin(2 * np.pi * 8000 * t) * 0.10
    sig *= 1.0 + 0.08 * np.sin(2 * np.pi * 5 / D * t)                           # 輕微起伏（整數週期）
    to_ogg(ffmpeg, os.path.join(RES, 'sounds', 'grenade', 'tinnitus.ogg'), 'pg_tinnitus', (sig * 0.6).astype(np.float32))

if __name__ == '__main__':
    ff = sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(os.path.abspath(__file__)), 'bin', 'ffmpeg.exe')
    item_texture(); geo(); model(); flash_sound(ff); tinnitus_sound(ff)
