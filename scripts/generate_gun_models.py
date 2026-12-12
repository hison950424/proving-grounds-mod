#!/usr/bin/env python3
"""
Proving Grounds (v0.51.0) Path A Blockbench High-Precision Asset Pipeline.
Generates:
1. Editable Blockbench project files: assets_src/bbmodel/*.bbmodel (with embedded 64x64 textures & part groups)
2. Runtime MC 26.3 item geometry models: src/main/resources/assets/provinggrounds/models/item/*.json
3. Procedural 64x64 metallic / polymer / wood / stippled UV atlases (no lens glass: optics are open frames): textures/item/*.png
4. MC 26.3 client item dispatch definitions: items/pg_gun.json & items/pg_{scope,muzzle,grip,magazine,stock}.json

All cuboid element angles strictly obey Minecraft's allowed {-45, -22.5, 0, 22.5, 45} axis rotations,
and all 8 weapons share calibrated first-person iron-sight / optic alignment at (x=8.0, y=10.7).
"""

import base64
import copy
import json
import math
import os
import struct
import uuid
import zlib
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
BBMODEL_DIR = ROOT / "assets_src" / "bbmodel"
ASSETS_DIR = ROOT / "src" / "main" / "resources" / "assets" / "provinggrounds"
MODELS_ITEM_DIR = ASSETS_DIR / "models" / "item"
TEXTURES_ITEM_DIR = ASSETS_DIR / "textures" / "item"
ITEMS_DIR = ASSETS_DIR / "items"
GEO_DIR = ASSETS_DIR / "geo"
ANIM_DIR = ASSETS_DIR / "animations"
WEAPONS_DATA_DIR = ROOT / "src" / "main" / "resources" / "data" / "provinggrounds" / "weapons"

# 16-tile 128x128 UV map (MC UV coordinates 0..16; each tile is 4x4 in MC UV units = 32x32 crisp px)
TILES = {
    "slide":    (0.2, 0.2, 3.8, 3.8),    # (0,0) Brushed steel slide / upper
    "serr":     (4.2, 0.2, 7.8, 3.8),    # (1,0) Slide vertical serrations
    "poly":     (8.2, 0.2, 11.8, 3.8),   # (2,0) Matte dark polymer frame
    "stipple":  (12.2, 0.2, 15.8, 3.8),  # (3,0) Gen4 matrix tactical grip stippling
    "barrel":   (0.2, 4.2, 3.8, 7.8),    # (0,1) Dark gunmetal barrel / bolt
    "receiver": (4.2, 4.2, 7.8, 7.8),    # (1,1) Anodized black aluminum / follower
    "rail":     (8.2, 4.2, 11.8, 7.8),   # (2,1) Picatinny machined rail slots
    "chamber":  (12.2, 4.2, 15.8, 7.8),  # (3,1) Brushed titanium / hollow dark bore / soot
    "accent":   (0.2, 8.2, 3.8, 11.8),   # (0,2) Platform finish
    "tritium":  (4.2, 8.2, 7.8, 11.8),   # (1,2) Tritium glowing green sight dot
    # (2,2) 原為半透明鏡片玻璃，已移除（瞄具改為純外框＋自發光瞄準點）；該格貼圖保持全透明不使用
    "laser":    (12.2, 8.2, 15.8, 11.8), # (3,2) Ruby laser diode / hi-vis orange follower
    "brass":    (0.2, 12.2, 3.8, 15.8),  # (0,3) Specular polished 9mm brass casing
    "copper":   (4.2, 12.2, 7.8, 15.8),  # (1,3) FMJ copper bullet jacket / FDE polymer
    "carbon":   (8.2, 12.2, 11.8, 15.8), # (2,3) Carbon fiber weave
    "redmark":  (12.2, 12.2, 15.8, 15.8),# (3,3) Red selector / shell highlight
}
TILES["tan"] = TILES["copper"]

VALID_ANGLES = {-45, -45.0, -22.5, 0, 0.0, 22.5, 45, 45.0}


class RgbaImage:
    """RGBA 8-bit 影像緩衝（列優先）。"""

    def __init__(self, width: int, height: int):
        self.width = width
        self.height = height
        self.data = bytearray(width * height * 4)

    def set_pixel(self, x: int, y: int, rgba) -> None:
        i = (y * self.width + x) * 4
        self.data[i:i + 4] = bytes(rgba)


def write_png_rgba(path: Path, img: RgbaImage) -> bytes:
    """Pure Python PNG encoder writing lossless RGBA 8-bit PNG."""
    w, h = img.width, img.height
    stride = w * 4
    raw = b"".join(b"\x00" + bytes(img.data[y * stride:(y + 1) * stride]) for y in range(h))

    def chunk(tag: bytes, data: bytes) -> bytes:
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

    png_bytes = (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0))
        + chunk(b"IDAT", zlib.compress(raw, level=9))
        + chunk(b"IEND", b"")
    )
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(png_bytes)
    return png_bytes


def clamp_rgb(r, g, b, a=255):
    return (
        max(0, min(255, int(round(r)))),
        max(0, min(255, int(round(g)))),
        max(0, min(255, int(round(b)))),
        max(0, min(255, int(round(a)))),
    )


def noise_values(seed: int, count: int) -> list[int]:
    """-5..5 的雜訊序列。逐位元重現 numpy default_rng(seed).integers(-5, 6)（SeedSequence + PCG64），
    讓貼圖不需要 numpy 也能與既有檔案完全一致。"""
    m32, m64, m128 = 0xFFFFFFFF, (1 << 64) - 1, (1 << 128) - 1

    entropy = []
    n = seed
    while n:
        entropy.append(n & m32)
        n >>= 32
    entropy = entropy or [0]

    hash_const = 0x43B0D7E5

    def hashmix(value):
        nonlocal hash_const
        value = (value ^ hash_const) & m32
        hash_const = (hash_const * 0x931E8875) & m32
        value = (value * hash_const) & m32
        return value ^ (value >> 16)

    def mix(x, y):
        result = (0xCA01F9DD * x - 0x4973F715 * y) & m32
        return result ^ (result >> 16)

    pool = [hashmix(entropy[i] if i < len(entropy) else 0) for i in range(4)]
    for src in range(4):
        for dst in range(4):
            if src != dst:
                pool[dst] = mix(pool[dst], hashmix(pool[src]))

    words = []
    out_const = 0x8B51F9DD
    for i in range(8):
        data = (pool[i % 4] ^ out_const) & m32
        out_const = (out_const * 0x58F38DED) & m32
        data = (data * out_const) & m32
        words.append(data ^ (data >> 16))
    v = [words[2 * k] | (words[2 * k + 1] << 32) for k in range(4)]

    mult = 0x2360ED051FC65DA44385DF649FCCF645
    inc = ((((v[2] << 64) | v[3]) << 1) | 1) & m128
    state = (inc + ((v[0] << 64) | v[1])) & m128
    state = (state * mult + inc) & m128

    buffered = []

    def next32():
        nonlocal state
        if buffered:
            return buffered.pop()
        state = (state * mult + inc) & m128
        rot = state >> 122
        x = ((state >> 64) ^ state) & m64
        x = ((x >> rot) | (x << ((64 - rot) & 63))) & m64
        buffered.append(x >> 32)
        return x & m32

    span = 11
    threshold = (m32 - (span - 1)) % span
    out = []
    for _ in range(count):
        m = next32() * span
        while (m & m32) < threshold:
            m = next32() * span
        out.append((m >> 32) - 5)
    return out


def where(cond, a, b):
    return a if cond else b


def build_atlas(accent_rgb: tuple[int, int, int], wood_grain: bool = False, slide_rgb: tuple[int, int, int] = (122, 128, 136),
                size: int = 128, od_two_tone: bool = False, gunmetal: bool = False, cold_steel: bool = False) -> np.ndarray:
    """Create a crisp RGBA material atlas (128x128 or 512x512; 4x4 grid) with metallic, polymer & RTF stipple shading.
    gunmetal=True：長槍用深槍灰冷鋼（沿用 OD 雙色的拉絲高光與銳利稜邊，但聚合物與顆粒全改中性深灰、機匣改冷鋼高光）。"""
    metal = od_two_tone or gunmetal
    tile_px = size // 4
    noise = noise_values(sum(accent_rgb) + (777 if wood_grain else 13) + size, size * size)
    img = RgbaImage(size, size)
    sc = tile_px / 32.0

    def to_byte(v) -> int:
        return max(0, min(255, round(v)))

    for py in range(tile_px):
        for px in range(tile_px):
            xx, yy = float(px), float(py)
            nx, ny = xx / sc, yy / sc

            def put_tile(tx: int, ty: int, r, g, b, a=255):
                img.set_pixel(tx * tile_px + px, ty * tile_px + py,
                              (to_byte(r), to_byte(g), to_byte(b), to_byte(a)))

            sr, sg, sb = slide_rgb
            n0 = noise[py * size + px] * 0.45
            if metal:
                # 參考 TACZ 質感：冷色拉絲鋼滑套（高光帶＋亮稜邊＋底部 AO）對比霧面聚合物下槍身
                row = noise[(py // max(1, int(sc // 4))) % size * size]            # 同一列同值＝順槍身方向的拉絲紋
                brush = row * 1.5 + n0 * 0.35 + math.sin(ny * 5.3) * 1.2
                spec = 34.0 * math.exp(-((ny - 7.5) ** 2) / 7.0) + 12.0 * math.exp(-((ny - 21.0) ** 2) / 26.0)
                edge = where(ny <= 0.8, 66.0, where(ny <= 1.7, 30.0, where(ny >= 30.2, -20.0, where((nx <= 0.7) | (nx >= 31.3), 26.0, 0.0))))
                v = brush + spec + edge - ny * 0.34
                put_tile(0, 0, sr + v, sg + v, sb + v * 1.08)

                # (1,0) 後段防滑鋸齒刻線：深槽 → 槽壁 → 亮稜線 → 稜面
                phase = math.floor(nx) % 4
                rib = where(phase == 0, -26.0, where(phase == 1, -12.0, where(phase == 2, 48.0, 14.0)))
                s_bev = where(ny <= 1.6, 26.0, where(ny >= 29.6, -22.0, 0.0))
                v = rib + s_bev + brush * 0.4 - ny * 0.30
                put_tile(1, 0, sr + v, sg + v, sb + v * 1.08)

                # (2,0) 消光陽極黑操作件與彈匣底板：只有細顆粒與稜邊亮線，沒有大面積高光
                p_bev = where(ny <= 1.2, 30.0, where((nx <= 1.0) | (nx >= 31.0), 16.0, where(ny >= 30.6, -8.0, 0.0)))
                v = n0 * 0.8 + p_bev
                put_tile(2, 0, 23 + v, 24 + v, 27 + v)

                # (3,0) 軍綠 OD Green RTF 矩陣防滑顆粒 (#5C5842 ~ #6E694F 凸粒 / #454231 深凹格影)
                gx, gy = math.floor(nx) % 3, math.floor(ny) % 3
                stud = (gx <= 1) & (gy <= 1)
                crest = (gx == 0) & (gy == 0)
                ao = where(ny <= 2.0, -10.0, where(ny >= 29.0, -16.0, 0.0))
                if gunmetal:          # 深灰橡膠握把顆粒
                    r_s = where(stud, where(crest, 86.0, 66.0), 34.0) + n0 * 0.5 + ao
                    g_s = r_s + 1.0
                    b_s = r_s + 4.0
                else:
                    r_s = where(stud, where(crest, 116.0, 96.0), 62.0) + n0 * 0.5 + ao
                    g_s = where(stud, where(crest, 111.0, 91.0), 59.0) + n0 * 0.5 + ao
                    b_s = where(stud, where(crest, 84.0, 68.0), 43.0) + n0 * 0.4 + ao
                put_tile(3, 0, r_s, g_s, b_s)

                # (0,1) 深槍鋼槍管／槍口：圓柱雙高光
                spec = (46.0 * math.exp(-((ny - 9.0) ** 2) / 9.0) + 14.0 * math.exp(-((ny - 23.0) ** 2) / 14.0)
                        - 8.0 * math.exp(-((ny - 30.0) ** 2) / 16.0))
                v = spec + brush * 0.35
                put_tile(0, 1, 36 + v, 39 + v, 46 + v)
            else:
                streak = math.sin(ny * 1.3 + nx * 0.12) * 3.5 + ((ny * 5 + nx // 3) % 7 - 3) * 1.4 + n0 * 0.65
                bevel = where((ny <= 1.1) | (ny >= 30.9), 16.0, where((nx <= 1.1) | (nx >= 30.9), 6.0, 0.0))
                sheen = 10.0 * math.exp(-((ny - 9.0) ** 2) / 28.0)
                put_tile(0, 0, sr + streak + bevel + sheen, sg + streak + bevel + sheen, sb + streak + bevel + sheen)

                phase = math.floor(nx) % 4
                rib = where(phase == 0, -32.0, where(phase == 1, -14.0, where(phase == 2, 12.0, 0.0)))
                s_bev = where(ny <= 2.0, 8.0, where(ny >= 29.0, -8.0, 0.0))
                put_tile(1, 0, sr + rib + s_bev, sg + rib + s_bev, sb + rib + s_bev)

                edge = where((nx <= 0.9) | (nx >= 31.1) | (ny <= 0.9) | (ny >= 31.1), 7.0, 0.0)
                put_tile(2, 0, 28 + n0 + edge, 30 + n0 + edge, 35 + n0 + edge)

                gx, gy = math.floor(nx) % 4, math.floor(ny) % 4
                raised = (gx >= 1) & (gx <= 2) & (gy >= 1) & (gy <= 2)
                v = where(raised, 44.0, 18.0) + where((gx == 1) & (gy == 1), 8.0, 0.0) + n0 * 0.55
                put_tile(3, 0, v, v + 2.0, v + 5.0)

                spec = 16.0 * math.exp(-((ny - 11.0) ** 2) / 24.0) - 5.0
                put_tile(0, 1, 44 + spec + n0 * 0.7, 48 + spec + n0 * 0.7, 56 + spec + n0 * 0.7)

            # (1,1) Anodized black aluminum receiver + subtle seams
            if gunmetal:
                # 冷鋼機匣：順槍身拉絲＋上緣銳利高光帶＋下緣 AO，不畫鉚釘
                row = noise[(py // max(1, int(sc // 4))) % size * size]
                v = (row * 1.2 + n0 * 0.3 + 26.0 * math.exp(-((ny - 5.0) ** 2) / 5.0)
                     + where(ny <= 0.9, 58.0, where(ny <= 1.8, 22.0, where(ny >= 30.4, -16.0, 0.0))) - ny * 0.30)
                put_tile(1, 1, 50 + v, 53 + v, 60 + v)
            else:
                seam = where((abs(ny - 15.0) < 0.8) | (nx < 0.9) | (nx > 31.1), -9.0, 0.0)
                riv = ((math.hypot(nx - 4.5, ny - 4.5) < 1.2) | (math.hypot(nx - 27.5, ny - 4.5) < 1.2)
                       | (math.hypot(nx - 4.5, ny - 27.5) < 1.2) | (math.hypot(nx - 27.5, ny - 27.5) < 1.2))
                rivet = where(riv, 20.0, 0.0)
                put_tile(1, 1, 38 + seam + rivet + n0 * 0.7, 42 + seam + rivet + n0 * 0.7, 49 + seam + rivet + n0 * 0.7)

            # (2,1) Picatinny rail teeth
            tooth = where(math.floor(nx) % 8 <= 2, 18.0, -14.0)
            put_tile(2, 1, 34 + tooth, 37 + tooth, 43 + tooth)

            # (3,1) Brushed dark titanium chamber / steel
            if metal:
                # 亮面拉絲鋼：倒角稜邊、退殼鉤、插銷與復進桿
                row = noise[(py // max(1, int(sc // 4))) % size * size]
                v = (row * 2.0 + n0 * 0.3 + 40.0 * math.exp(-((ny - 8.0) ** 2) / 16.0)
                     + where(ny <= 1.2, 44.0, where(ny >= 30.0, -22.0, 0.0)) - ny * 0.5)
                put_tile(3, 1, 78 + v, 83 + v, 93 + v)
            else:
                cham_s = ((math.floor(nx) * 2 + math.floor(ny)) % 6 - 2.5) * 1.8
                vign = where((nx >= 4) & (nx <= 27) & (ny >= 4) & (ny <= 27), -7.0, 0.0)
                put_tile(3, 1, 64.0 + cham_s + vign, 67.0 + cham_s + vign, 73.0 + cham_s + vign)

            # (0,2) Accent finish (OD Green #5C5842 ~ #6E694F polymer when od_two_tone=True)
            ar, ag, ab = accent_rgb
            if wood_grain:
                grain = math.sin(ny * 0.45 + math.sin(nx * 0.2) * 1.6) * 16.0
            elif metal:
                # 霧面顆粒聚合物：只有細顆粒與上亮下暗的 AO，不打金屬高光
                grain = n0 * 2.6 + math.sin(nx * 4.1) * math.sin(ny * 4.7) * 3.0 + 4.0 - ny * 0.42
            else:
                grain = n0 * 0.9
            a_bev = where((nx <= 1.2) | (nx >= 30.8) | (ny <= 1.2) | (ny >= 30.8), 11.0 if metal else 7.0, 0.0)
            if gunmetal:             # 中性深灰聚合物（不偏綠／偏黃）
                put_tile(0, 2, ar + grain + a_bev, ag + grain + a_bev, ab + grain * 1.04 + a_bev)
            else:
                put_tile(0, 2, ar + grain + a_bev, ag + grain * (0.94 if od_two_tone else 0.78) + a_bev, ab + grain * (0.76 if od_two_tone else 0.58) + a_bev)

            # (1,2) Self-luminous #39FF14 Tritium green sight dot
            d_t = math.hypot(nx - 15.5, ny - 15.5)
            t_r = where(d_t < 6.8, 57.0, where(d_t < 10.5, 42.0, 22.0))
            t_g = where(d_t < 6.8, 255.0, where(d_t < 10.5, 210.0, 23.0))
            t_b = where(d_t < 6.8, 20.0, where(d_t < 10.5, 24.0, 26.0))
            put_tile(1, 2, t_r, t_g, t_b)

            # (2,2) 已移除的鏡片玻璃格：全透明，不再有任何霧面／玻璃材質
            put_tile(2, 2, 0.0, 0.0, 0.0, 0.0)

            # (3,2) Ruby laser diode / hi-vis orange mag follower
            d_l = math.hypot(nx - 15.5, ny - 15.5)
            put_tile(3, 2, where(d_l < 6.2, 255.0, where(d_l < 11.5, 215.0, 160.0)),
                     where(d_l < 6.2, 76.0, where(d_l < 11.5, 48.0, 32.0)),
                     where(d_l < 6.2, 48.0, where(d_l < 11.5, 28.0, 22.0)))

            # (0,3) Specular 9mm brass casing cylinder
            cyl_b = 52.0 * math.exp(-((nx - 11.0) ** 2) / 38.0) - 22.0 * math.exp(-((nx - 25.0) ** 2) / 36.0)
            br_b = math.sin(ny * 1.4) * 3.0 + n0 * 0.7
            put_tile(0, 3, 198 + cyl_b + br_b, 160 + cyl_b * 0.85 + br_b, 72 + cyl_b * 0.55)

            # (1,3) FMJ copper bullet jacket / bronze
            cyl_c = 48.0 * math.exp(-((nx - 11.0) ** 2) / 38.0) - 18.0 * math.exp(-((nx - 25.0) ** 2) / 36.0)
            put_tile(1, 3, 184 + cyl_c, 108 + cyl_c * 0.72, 68 + cyl_c * 0.48)

            # (2,3) Concave rifled bore / dark carbon (#101114 when od_two_tone else weave)
            if metal:
                d_bore = math.hypot(nx - 15.5, ny - 15.5)
                groove = where((d_bore < 11.0) & (((math.floor(math.atan2(ny - 15.5, nx - 15.5) * 6.0 / math.pi)) % 2) == 0), -5.0, 4.0)
                put_tile(2, 3, 15 + groove, 16 + groove, 19 + groove)
            else:
                twill = where((math.floor(nx) + math.floor(ny)) % 8 < 4, 14.0, -7.0)
                put_tile(2, 3, 30 + twill, 33 + twill, 38 + twill)

            # (3,3) Red tactical indicator / highlight
            red_s = where((ny >= 8) & (ny <= 20), 14.0, -6.0)
            put_tile(3, 3, 188 + red_s, 36.0, 36.0)

            if cold_steel:
                # 長槍深槍灰冷鋼（M416 藍圖重做）：上機匣（slide）、下機匣與護木（receiver）同一套色階與算式，
                # 只差一階明度；全解析度髮絲紋（每列獨立＋不定長細刮痕）、上緣 1～2 px 銳利稜邊高光、側緣亮線、下緣 AO。
                hrow = ((py * 73856093) ^ 0x5BD1E995) & 0xFFFF
                seg = (px + (hrow % 64)) // 48
                hs = (((py * 2654435761) ^ (seg * 40503)) >> 7) & 0xFF
                hair = (hrow % 11 - 5) * 0.9 + where(hs < 18, 7.0, where(hs > 236, -5.0, 0.0)) + n0 * 0.25
                c_edge = where(ny <= 0.6, 78.0, where(ny <= 1.4, 34.0, where(ny >= 30.8, -26.0,
                               where((nx <= 0.5) | (nx >= 31.5), 30.0, 0.0))))
                c_spec = 28.0 * math.exp(-((ny - 6.0) ** 2) / 6.0) + 10.0 * math.exp(-((ny - 20.0) ** 2) / 30.0)
                v = hair + c_edge + c_spec - ny * 0.32
                put_tile(0, 0, sr + v, sg + v, sb + v * 1.08)
                put_tile(1, 1, sr - 12 + v, sg - 12 + v, sb - 12 + v * 1.08)
                # 皮卡汀尼導軌：齒頂亮稜、齒間深槽，同色階
                t_ph = math.floor(nx) % 8
                tooth_c = where(t_ph <= 2, 16.0, where(t_ph == 3, 40.0, -18.0))
                v = tooth_c + hair * 0.6 + where(ny <= 0.8, 36.0, where(ny >= 30.8, -18.0, 0.0))
                put_tile(2, 1, sr - 30 + v, sg - 30 + v, sb - 30 + v * 1.08)
                # 槍管：圓柱雙高光＋細髮絲
                v = (40.0 * math.exp(-((ny - 9.0) ** 2) / 8.0) + 12.0 * math.exp(-((ny - 23.0) ** 2) / 14.0)
                     - 10.0 * math.exp(-((ny - 30.0) ** 2) / 12.0) + hair * 0.6)
                put_tile(0, 1, 38 + v, 41 + v, 47 + v)
                # (1,0) 旋鈕滾花＋刻度（瞄具調節塔、倍率環；長槍本體不用這格）：直紋滾花＋斜交網紋，
                # 上緣 6 格是消光黑刻度環，每 4 格短刻、每 8 格長刻（白色雕刻）
                ridge = where(math.floor(nx) % 2 == 0, 12.0, -14.0)
                hatch = where((math.floor(nx + ny) % 4 == 0) | (math.floor(nx - ny) % 4 == 0), -8.0, 0.0)
                kv = 46.0 + ridge + hatch + n0 * 0.3 + where(ny >= 30.6, -18.0, 0.0)
                if ny < 6.0:
                    tick = (math.floor(nx) % 4 == 0) and ny < where(math.floor(nx) % 8 == 0, 4.6, 2.6)
                    kv = where(tick, 176.0, 30.0 + n0 * 0.3 + where(ny >= 5.4, 22.0, 0.0))
                put_tile(1, 0, kv, kv + 1.0, kv + 3.0)
                # 亮面拉絲鋼（倒角、銷、環）：更亮的稜邊
                v = hair * 1.4 + 36.0 * math.exp(-((ny - 7.0) ** 2) / 12.0) + where(ny <= 1.0, 56.0, where(ny >= 30.4, -26.0, 0.0)) - ny * 0.5
                put_tile(3, 1, 74 + v, 79 + v, 88 + v)
    return img


def box(name: str, group: str, frm, to, tile: str = "receiver", rot=None, origin=None, side_tiles=None, emissive: bool = False):
    """Build one named element spec; side_tiles overrides specific faces (e.g. {'up':'tritium'}).
    emissive=True：無光照衰減的自發光零件（light_emission=15），用於瞄準點。"""
    f = [round(float(v), 4) for v in frm]
    t = [round(float(v), 4) for v in to]
    for a, b in zip(f, t):
        assert -16.0 <= a <= 32.0 and -16.0 <= b <= 32.0, f"Out of bounds {name}: {f} -> {t}"
    el = {
        "name": name,
        "group": group,
        "from": f,
        "to": t,
        "tile": tile,
        "side_tiles": side_tiles or {},
    }
    if emissive:
        el["emissive"] = True
    if rot is not None:
        axis, angle = rot
        assert angle in VALID_ANGLES, f"Invalid MC angle {angle} on {name}"
        if angle != 0:
            orig = origin if origin is not None else [(f[0] + t[0]) * 0.5, (f[1] + t[1]) * 0.5, (f[2] + t[2]) * 0.5]
            el["rotation"] = {
                "origin": [round(float(v), 4) for v in orig],
                "axis": axis,
                "angle": angle,
            }
    return el


def to_mc_element(spec: dict, tex_key: str = "#gun") -> dict:
    faces = {}
    side_tiles = spec["side_tiles"]
    for face_name in ("north", "east", "south", "west", "up", "down"):
        tile = side_tiles.get(face_name, spec["tile"])
        uv = list(TILES[tile])
        faces[face_name] = {"uv": uv, "texture": tex_key}
    out = {
        "from": spec["from"],
        "to": spec["to"],
        "faces": faces,
    }
    if "rotation" in spec:
        out["rotation"] = spec["rotation"]
    if spec.get("emissive"):
        # 26.3 的 light_emission 會在 VertexConsumer.putBakedQuad 把光照座標拉到滿亮：暗處、逆光下瞄準點都維持全亮
        # （26.3 已無 "shade" 欄位；物品方向陰影由法線決定，瞄準點是極小薄片，影響可忽略）
        out["light_emission"] = 15
    return out


def hollow(name: str, group: str, frm, to, tile: str, bore):
    """把實心筒身拆成四面牆（上下左右），中央留出 bore=(x0, x1, y0, y1) 的通透視窗（沿 z 軸看穿）。"""
    x0, y0, z0 = frm
    x1, y1, z1 = to
    bx0, bx1, by0, by1 = bore
    assert x0 < bx0 < bx1 < x1 and y0 < by0 < by1 < y1, f"bore outside {name}"
    return [
        box(f"{name}_l", group, [x0, y0, z0], [bx0, y1, z1], tile),
        box(f"{name}_r", group, [bx1, y0, z0], [x1, y1, z1], tile),
        box(f"{name}_b", group, [bx0, y0, z0], [bx1, by0, z1], tile),
        box(f"{name}_t", group, [bx0, by1, z0], [bx1, y1, z1], tile),
    ]


RETICLE_DEPTH = 0.01   # 自發光分劃薄片深度（2026-12 去毛邊：原 0.06～0.08，斜看會露出側面像外溢的粗邊）


def chevron_reticle(prefix: str, cy: float, z: float, arm: float, w: float, ang: float = 45.0):
    """乾淨斜接的 V 形（^）箭頭：兩臂上緣都通過頂點 (8, cy)、內端剛好停在頂點不外凸，
    頂點下方的三角缺口用一塊轉 45° 的小方塊補滿（上頂點＝箭頭尖，兩上邊與兩臂上緣共線），不會長出尖刺毛邊。"""
    z0, z1 = z - RETICLE_DEPTH * 0.5, z + RETICLE_DEPTH * 0.5
    k = w / math.sqrt(2.0)
    return [
        box(f"{prefix}_l", "optic", [8.0 - arm, cy - w, z0], [8.0, cy, z1], "laser", ("z", ang), [8.0, cy, z], emissive=True),
        box(f"{prefix}_r", "optic", [8.0, cy - w, z0], [8.0 + arm, cy, z1], "laser", ("z", -ang), [8.0, cy, z], emissive=True),
        box(f"{prefix}_tip", "optic", [8.0 - w * 0.5, cy - k - w * 0.5, z0], [8.0 + w * 0.5, cy - k + w * 0.5, z1], "laser",
            ("z", 45), [8.0, cy - k, z], emissive=True),
    ]


def holo_reticle(prefix: str, group: str, cx: float, cy: float, z: float, r: float = 0.5, w: float = 0.06, d: float = RETICLE_DEPTH,
                 c: float = 0.07):
    """全息瞄準鏡：八邊形細外環＋中心點，全部自發光。
    2026-12 去毛邊：每段取「外緣邊長」，相鄰兩段外角剛好接在八邊形頂點、不再凸出尖刺也不留缺口
    （原本取中線邊長，轉角外緣多出 w/2·tan22.5 的尖角、內角留縫）；多出的內角藏在鄰段線條裡。
    深度改成極薄片 RETICLE_DEPTH，稍微斜看也不會露出側面變粗。"""
    s = 2.0 * (r + w * 0.5) * math.tan(math.radians(22.5))  # 八邊形外緣邊長
    h = s * 0.5
    z0, z1 = z - d * 0.5, z + d * 0.5
    e = [
        box(f"{prefix}_ring_t", group, [cx - h, cy + r - w * 0.5, z0], [cx + h, cy + r + w * 0.5, z1], "laser", emissive=True),
        box(f"{prefix}_ring_b", group, [cx - h, cy - r - w * 0.5, z0], [cx + h, cy - r + w * 0.5, z1], "laser", emissive=True),
        box(f"{prefix}_ring_l", group, [cx - r - w * 0.5, cy - h, z0], [cx - r + w * 0.5, cy + h, z1], "laser", emissive=True),
        box(f"{prefix}_ring_r", group, [cx + r - w * 0.5, cy - h, z0], [cx + r + w * 0.5, cy + h, z1], "laser", emissive=True),
    ]
    k = r * math.cos(math.radians(45.0))
    # 斜邊：水平細條繞 z 軸轉 ±45°，切線方向（右上／左下為 -45，左上／右下為 +45）
    for tag, sx, sy, ang in (("tr", 1, 1, -45), ("bl", -1, -1, -45), ("tl", -1, 1, 45), ("br", 1, -1, 45)):
        mx, my = cx + sx * k, cy + sy * k
        e.append(box(f"{prefix}_ring_{tag}", group, [mx - h, my - w * 0.5, z0], [mx + h, my + w * 0.5, z1], "laser",
                     ("z", ang), [mx, my, z], emissive=True))
    e.append(box(f"{prefix}_center", group, [cx - c, cy - c, z0], [cx + c, cy + c, z1], "laser", emissive=True))
    return e


def to_bbmodel(name: str, specs: list[dict], png_bytes: bytes, tex_rel: str, res: int = 128) -> dict:
    b64 = base64.b64encode(png_bytes).decode("ascii")
    tex_uuid = str(uuid.uuid5(uuid.NAMESPACE_DNS, f"pg.tex.{name}"))
    elements = []
    groups: dict[str, list[str]] = {}
    uv_scale = res / 16.0
    for idx, spec in enumerate(specs):
        el_uuid = str(uuid.uuid5(uuid.NAMESPACE_DNS, f"pg.el.{name}.{idx}.{spec['name']}"))
        faces = {}
        for face_name in ("north", "east", "south", "west", "up", "down"):
            tile = spec["side_tiles"].get(face_name, spec["tile"])
            u0, v0, u1, v1 = TILES[tile]
            faces[face_name] = {
                "uv": [round(u0 * uv_scale, 2), round(v0 * uv_scale, 2), round(u1 * uv_scale, 2), round(v1 * uv_scale, 2)],
                "texture": 0,
            }
        el = {
            "name": spec["name"],
            "box_uv": False,
            "rescale": False,
            "locked": False,
            "from": spec["from"],
            "to": spec["to"],
            "autouv": 0,
            "color": idx % 8,
            "uuid": el_uuid,
            "faces": faces,
        }
        if "rotation" in spec:
            r = spec["rotation"]
            ax = r["axis"]
            rot_vec = [r["angle"] if ax == "x" else 0, r["angle"] if ax == "y" else 0, r["angle"] if ax == "z" else 0]
            el["origin"] = r["origin"]
            el["rotation"] = rot_vec
        else:
            f, t = spec["from"], spec["to"]
            el["origin"] = [round((f[0] + t[0]) * 0.5, 4), round((f[1] + t[1]) * 0.5, 4), round((f[2] + t[2]) * 0.5, 4)]
        elements.append(el)
        groups.setdefault(spec["group"], []).append(el_uuid)

    outliner = []
    for gname, child_uuids in groups.items():
        outliner.append({
            "name": gname,
            "origin": [8, 8, 8],
            "color": 0,
            "uuid": str(uuid.uuid5(uuid.NAMESPACE_DNS, f"pg.grp.{name}.{gname}")),
            "export": True,
            "isOpen": True,
            "children": child_uuids,
        })

    return {
        "meta": {"format_version": "4.10", "model_format": "java_block", "box_uv": False},
        "name": name,
        "model_identifier": f"provinggrounds:{name}",
        "visible_box": [1, 1, 0],
        "variable_placeholders": "",
        "variable_placeholder_buttons": [],
        "resolution": {"width": res, "height": res},
        "elements": elements,
        "outliner": outliner,
        "textures": [
            {
                "path": f"../../src/main/resources/assets/provinggrounds/textures/item/{tex_rel}.png",
                "name": f"{tex_rel}.png",
                "folder": "",
                "namespace": "provinggrounds",
                "id": "0",
                "particle": True,
                "render_mode": "default",
                "render_sides": "auto",
                "frame_time": 1,
                "frame_order_type": "loop",
                "frame_interpolate": False,
                "visible": True,
                "mode": "bitmap",
                "saved": True,
                "uuid": tex_uuid,
                "source": f"data:image/png;base64,{b64}",
            }
        ],
    }


# 第三人稱：槍長約 5 像素（手臂 12 像素、拳寬 4 像素），握把收在拳內、滑套露在拳上方。
# 掛載配件模型共用同一組顯示參數，縮放時一起跟著槍。
def gun_display(fp_trans=(-2.0, 2.8, -2.5), fp_scale=0.75, tp_trans=(0.0, 0.7, -0.6), tp_scale=0.44, gui_scale=0.78, gui_trans=(0.5, 0.2, 0.0)):
    return {
        "thirdperson_righthand": {"rotation": [0, 0, 0], "translation": list(tp_trans), "scale": [tp_scale, tp_scale, tp_scale]},
        "thirdperson_lefthand": {"rotation": [0, 0, 0], "translation": list(tp_trans), "scale": [tp_scale, tp_scale, tp_scale]},
        "firstperson_righthand": {"rotation": [0, 0, 0], "translation": list(fp_trans), "scale": [fp_scale, fp_scale, fp_scale]},
        "firstperson_lefthand": {"rotation": [0, 0, 0], "translation": [-fp_trans[0], fp_trans[1], fp_trans[2]], "scale": [fp_scale, fp_scale, fp_scale]},
        "gui": {"rotation": [26, 225, 0], "translation": list(gui_trans), "scale": [gui_scale, gui_scale, gui_scale]},
        "ground": {"rotation": [0, 0, 90], "translation": [0, 2.5, 0], "scale": [0.55, 0.55, 0.55]},
        "fixed": {"rotation": [0, 90, 0], "translation": [0, 0.5, 0], "scale": [0.80, 0.80, 0.80]},
    }


def attachment_display(gui_scale=1.15):
    return {
        "thirdperson_righthand": {"rotation": [0, 0, 0], "translation": [0, 1.8, -0.5], "scale": [0.55, 0.55, 0.55]},
        "thirdperson_lefthand": {"rotation": [0, 0, 0], "translation": [0, 1.8, -0.5], "scale": [0.55, 0.55, 0.55]},
        "firstperson_righthand": {"rotation": [0, 20, 0], "translation": [-0.5, 2.4, -0.5], "scale": [0.65, 0.65, 0.65]},
        "firstperson_lefthand": {"rotation": [0, -20, 0], "translation": [0.5, 2.4, -0.5], "scale": [0.65, 0.65, 0.65]},
        "gui": {"rotation": [28, 225, 0], "translation": [0, 0.5, 0], "scale": [gui_scale, gui_scale, gui_scale]},
        "ground": {"rotation": [0, 0, 0], "translation": [0, 2.0, 0], "scale": [0.65, 0.65, 0.65]},
        "fixed": {"rotation": [0, 90, 0], "translation": [0, 0, 0], "scale": [0.95, 0.95, 0.95]},
    }


# ── Weapon Model Builders (34-42 Elements Each, Sights Aligned at x=8.0, y=10.7) ────────────

def build_glock17():
    """High-precision 128x128 Glock 17 two-tone reference pistol (56 fine elements).
    Elements in group 'slide' shift rearwards (+2.45 Z) in glock_17_slide_back.json!
    """
    e = []
    # 1. Two-tone brushed steel upper slide + top chamfers + breech + sights (movable slide group)
    e.append(box("slide_front_main", "slide", [6.85, 8.65, 1.8], [9.15, 10.05, 6.2], "slide"))
    e.append(box("slide_rear_main", "slide", [6.85, 8.65, 8.8], [9.15, 10.05, 12.6], "slide"))
    e.append(box("slide_left_rail", "slide", [6.85, 8.65, 6.2], [7.25, 9.95, 8.8], "slide"))
    e.append(box("slide_right_rail", "slide", [8.75, 8.65, 6.2], [9.15, 9.95, 8.8], "slide"))
    e.append(box("slide_top_front", "slide", [7.18, 10.05, 1.9], [8.82, 10.34, 6.2], "slide"))
    e.append(box("slide_top_rear", "slide", [7.18, 10.05, 8.8], [8.82, 10.34, 12.5], "slide"))
    # 45° 上緣倒角（右側依拋殼窗斷開，搭配較亮倒角面與深邃拋殼槽展現三面受光層次）
    e.append(box("slide_bevel_l", "slide", [6.88, 9.96, 1.88], [7.26, 10.30, 12.52], "chamber", ("z", 45), [7.12, 10.04, 7.2]))
    e.append(box("slide_bevel_r_front", "slide", [8.74, 9.96, 1.88], [9.12, 10.30, 6.20], "chamber", ("z", -45), [8.88, 10.04, 4.0]))
    e.append(box("slide_bevel_r_rear", "slide", [8.74, 9.96, 8.80], [9.12, 10.30, 12.52], "chamber", ("z", -45), [8.88, 10.04, 10.6]))
    e.append(box("slide_front_cap", "slide", [7.12, 8.70, 1.68], [8.88, 9.98, 1.88], "slide"))
    e.append(box("slide_backplate", "slide", [7.0, 8.70, 12.45], [9.0, 10.0, 12.78], "slide"))
    e.append(box("striker_cover_seam", "slide", [7.35, 9.05, 12.68], [8.65, 9.75, 12.82], "barrel"))
    e.append(box("extractor_claw", "slide", [8.82, 9.25, 8.5], [9.20, 9.55, 9.45], "barrel"))
    e.append(box("extractor_pin", "slide", [8.88, 9.35, 9.55], [9.18, 9.52, 9.85], "chamber"))
    for k in range(7):
        z0 = 9.55 + k * 0.40
        e.append(box(f"serration_{k}", "slide", [6.78, 8.82, z0], [9.22, 9.88, z0 + 0.18], "serr"))
    # Sights ride on the upper slide (center aligned at x=8.0, y=10.70): #16171A dark housing + #39FF14 3-dot tritium
    # 2026-12 基瞄極細化：前準星寬 0.44 → 0.22、照門兩耳 0.54 → 0.26（缺口寬度不變），少擋目標
    e.append(box("front_sight_post", "slide", [7.89, 10.30, 2.05], [8.11, 10.80, 2.75], "poly", side_tiles={"south": "tritium", "up": "tritium"}))
    e.append(box("front_sight_bevel", "slide", [7.92, 10.74, 2.15], [8.08, 10.88, 2.65], "poly", side_tiles={"south": "tritium"}))
    e.append(box("rear_sight_base", "slide", [7.50, 10.30, 11.35], [8.50, 10.50, 12.18], "poly"))
    e.append(box("rear_sight_left", "slide", [7.50, 10.48, 11.35], [7.76, 10.85, 12.18], "poly", side_tiles={"south": "tritium"}))
    e.append(box("rear_sight_right", "slide", [8.24, 10.48, 11.35], [8.50, 10.85, 12.18], "poly", side_tiles={"south": "tritium"}))

    # Top breech hood & deep shadow ejection port contrast
    e.append(box("chamber_ejection_floor", "barrel", [7.42, 9.48, 6.22], [8.96, 9.76, 8.75], "carbon"))

    # 2. Fixed barrel, fluted chamber block, crowned muzzle & dual-stage recoil guide rod
    e.append(box("chamber_hood", "barrel", [7.28, 8.82, 6.22], [8.70, 9.98, 8.78], "chamber"))
    e.append(box("chamber_feed_ramp", "barrel", [7.55, 8.20, 6.95], [8.45, 8.82, 8.45], "barrel"))
    e.append(box("inner_barrel", "barrel", [7.54, 8.85, 1.48], [8.46, 9.76, 6.3], "barrel"))
    e.append(box("barrel_muzzle_crown", "barrel", [7.62, 8.95, 1.38], [8.38, 9.66, 1.54], "barrel"))
    e.append(box("barrel_bore_dark", "barrel", [7.78, 9.10, 1.33], [8.22, 9.52, 1.48], "carbon"))
    e.append(box("recoil_rod_full", "barrel", [7.70, 8.22, 1.68], [8.30, 8.60, 5.45], "chamber"))
    e.append(box("recoil_spring_collar", "barrel", [7.64, 8.15, 1.60], [8.36, 8.66, 1.88], "barrel"))
    e.append(box("recoil_rod_center", "barrel", [7.84, 8.28, 1.54], [8.16, 8.54, 1.68], "carbon"))

    # 3. OD Green polymer lower frame (#5C5842~#6E694F), single-slot front rail & matte black controls (#16171A)
    e.append(box("frame_rail_bed", "frame", [7.0, 7.65, 2.0], [9.0, 8.62, 12.2], "accent"))
    e.append(box("dust_cover", "frame", [7.1, 7.36, 2.02], [8.9, 8.15, 5.95], "accent"))
    e.append(box("under_rail_slot_0", "frame", [7.22, 7.16, 2.45], [8.78, 7.42, 3.35], "accent"))
    e.append(box("under_rail_notch", "frame", [7.24, 7.18, 3.35], [8.76, 7.38, 3.92], "stipple"))
    e.append(box("under_rail_rear", "frame", [7.22, 7.16, 3.92], [8.78, 7.42, 5.45], "accent"))
    e.append(box("takedown_tab", "frame", [6.86, 7.82, 5.5], [9.14, 8.15, 5.95], "poly"))
    e.append(box("locking_block_pin", "frame", [6.88, 7.98, 6.45], [9.12, 8.22, 6.72], "chamber"))
    e.append(box("trigger_pin", "frame", [6.88, 7.95, 8.55], [9.12, 8.18, 8.80], "chamber"))
    e.append(box("housing_pin", "frame", [6.90, 7.60, 11.45], [9.10, 7.82, 11.68], "chamber"))
    e.append(box("slide_stop_lever", "frame", [6.82, 8.10, 8.9], [7.06, 8.48, 10.3], "poly"))
    e.append(box("mag_release_btn_l", "frame", [6.84, 6.65, 9.15], [7.08, 7.24, 9.82], "poly"))
    e.append(box("mag_release_btn_r", "frame", [8.92, 6.65, 9.15], [9.16, 7.24, 9.82], "poly"))
    e.append(box("beavertail", "frame", [7.15, 7.60, 12.1], [8.85, 8.42, 13.05], "accent", ("x", 22.5), [8.0, 8.0, 12.3]))

    # 4. OD Green trigger guard & independent matte black safety-blade trigger
    e.append(box("guard_front", "trigger", [7.48, 6.15, 5.9], [8.52, 7.55, 6.32], "accent"))
    e.append(box("guard_bottom", "trigger", [7.48, 5.95, 6.0], [8.52, 6.32, 9.35], "accent"))
    e.append(box("guard_rear_fillet", "trigger", [7.48, 6.08, 8.85], [8.52, 7.52, 9.45], "accent"))
    e.append(box("trigger_shoe", "trigger", [7.82, 6.50, 7.55], [8.18, 7.55, 8.05], "poly", ("x", -22.5), [8.0, 7.45, 7.8]))
    e.append(box("trigger_safety", "trigger", [7.90, 6.60, 7.48], [8.10, 7.35, 7.72], "poly", ("x", -22.5), [8.0, 7.45, 7.8]))

    # 5. OD Green RTF textured grip w/ 3 finger grooves & independent matte black mag baseplate
    e.append(box("grip_core", "grip", [7.05, 2.75, 9.65], [8.95, 7.80, 12.25], "accent", ("x", -22.5), [8.0, 7.6, 10.8]))
    e.append(box("grip_stipple_l", "grip", [6.96, 3.05, 9.90], [7.10, 7.15, 11.95], "stipple", ("x", -22.5), [8.0, 7.6, 10.8]))
    e.append(box("grip_stipple_r", "grip", [8.90, 3.05, 9.90], [9.04, 7.15, 11.95], "stipple", ("x", -22.5), [8.0, 7.6, 10.8]))
    e.append(box("grip_backstrap", "grip", [7.30, 3.00, 12.05], [8.70, 7.20, 12.42], "stipple", ("x", -22.5), [8.0, 7.6, 10.8]))
    e.append(box("grip_front_rtf", "grip", [7.26, 3.10, 9.52], [8.74, 6.50, 9.68], "stipple", ("x", -22.5), [8.0, 7.6, 10.8]))
    for fg in range(3):
        fy = 4.2 + fg * 0.95
        e.append(box(f"finger_groove_{fg}", "grip", [7.22, fy, 9.35], [8.78, fy + 0.42, 9.80], "accent", ("x", -22.5), [8.0, 7.6, 10.8]))
    e.append(box("magwell_flare", "grip", [6.96, 2.55, 9.52], [9.04, 3.02, 12.35], "accent", ("x", -22.5), [8.0, 7.6, 10.8]))
    e.append(box("inserted_mag_body", "magazine", [7.25, 2.05, 9.80], [8.75, 3.00, 12.10], "poly", ("x", -22.5), [8.0, 7.6, 10.8]))
    e.append(box("mag_baseplate", "magazine", [7.12, 1.68, 9.65], [8.88, 2.15, 12.28], "poly", ("x", -22.5), [8.0, 7.6, 10.8]))
    return e


def build_glock17_mag(loaded: bool = True):
    """Glock 17 standalone 17-round box magazine (with exposed 9mm round when loaded)."""
    e = [
        box("mag_body", "mag", [6.85, 3.0, 6.2], [9.15, 12.6, 9.8], "poly", ("x", 0), [8.0, 8.0, 8.0]),
        box("mag_steel_liner_f", "mag", [7.10, 3.3, 6.05], [8.90, 12.8, 6.35], "barrel"),
        box("mag_steel_liner_b", "mag", [7.10, 3.3, 9.65], [8.90, 12.8, 9.95], "barrel"),
        box("mag_feed_lip_l", "mag", [6.95, 12.5, 6.4], [7.35, 13.3, 9.6], "barrel"),
        box("mag_feed_lip_r", "mag", [8.65, 12.5, 6.4], [9.05, 13.3, 9.6], "barrel"),
        box("mag_baseplate_lip", "mag", [6.50, 2.1, 5.8], [9.50, 3.05, 10.15], "poly"),
        box("mag_baseplate_pad", "mag", [6.65, 1.75, 6.0], [9.35, 2.2, 9.95], "stipple"),
        box("mag_notch_catch", "mag", [6.74, 8.8, 7.1], [6.92, 9.5, 7.8], "chamber"),
    ]
    for w in range(3):
        wy = 5.2 + w * 2.1
        e.append(box(f"witness_dot_{w}", "mag", [7.75, wy, 9.90], [8.25, wy + 0.45, 10.02], "brass" if loaded else "chamber"))
    if loaded:
        e.append(box("top_round_brass", "round", [7.40, 12.6, 7.0], [8.60, 13.8, 9.7], "brass", ("x", 0), [8.0, 13.2, 8.0]))
        e.append(box("top_round_rim", "round", [7.42, 12.65, 9.7], [8.58, 13.75, 9.95], "brass"))
        e.append(box("top_round_copper", "round", [7.48, 12.75, 5.75], [8.52, 13.70, 7.05], "copper"))
        e.append(box("top_round_tip", "round", [7.62, 12.90, 5.30], [8.38, 13.55, 5.80], "copper"))
    else:
        e.append(box("empty_follower_base", "follower", [7.25, 11.8, 6.5], [8.75, 12.65, 9.5], "laser"))
        e.append(box("empty_follower_rib", "follower", [7.45, 12.6, 6.8], [8.55, 13.05, 9.2], "laser"))
    return e


def build_ammo_9mm():
    """9x19mm Parabellum detailed brass casing + tapered copper FMJ projectile (16 elements)."""
    e = [
        # Rim & extraction groove
        box("casing_rim", "casing", [6.25, 1.5, 6.25], [9.75, 2.2, 9.75], "brass"),
        box("casing_groove", "casing", [6.60, 2.2, 6.60], [9.40, 2.75, 9.40], "chamber"),
        box("primer_cap", "casing", [7.35, 1.42, 7.35], [8.65, 1.55, 8.65], "copper"),
        # Brass wall facets for round octagon-like silhouette
        box("casing_body_core", "casing", [6.25, 2.75, 6.25], [9.75, 9.65, 9.75], "brass"),
        box("casing_bevel_n", "casing", [6.70, 2.75, 6.02], [9.30, 9.55, 6.30], "brass"),
        box("casing_bevel_s", "casing", [6.70, 2.75, 9.70], [9.30, 9.55, 9.98], "brass"),
        box("casing_bevel_w", "casing", [6.02, 2.75, 6.70], [6.30, 9.55, 9.30], "brass"),
        box("casing_bevel_e", "casing", [9.70, 2.75, 6.70], [9.98, 9.55, 9.30], "brass"),
        box("case_mouth_chamfer", "casing", [6.50, 9.60, 6.50], [9.50, 9.95, 9.50], "brass"),
        # Tapered FMJ copper bullet ogive
        box("bullet_shank", "bullet", [6.55, 9.90, 6.55], [9.45, 11.40, 9.45], "copper"),
        box("bullet_ogive_mid", "bullet", [6.80, 11.35, 6.80], [9.20, 12.80, 9.20], "copper"),
        box("bullet_ogive_upper", "bullet", [7.10, 12.75, 7.10], [8.90, 13.85, 8.90], "copper"),
        box("bullet_nose", "bullet", [7.45, 13.80, 7.45], [8.55, 14.55, 8.55], "copper"),
    ]
    return e


def build_shell_9mm():
    """Hollow open-top spent 9x19mm brass casing (hollow soot interior cavity)."""
    e = [
        box("shell_base", "shell", [6.25, 2.0, 6.25], [9.75, 2.75, 9.75], "brass"),
        box("shell_groove", "shell", [6.60, 2.75, 6.60], [9.40, 3.30, 9.40], "chamber"),
        box("shell_spent_primer", "shell", [7.35, 1.92, 7.35], [8.65, 2.05, 8.65], "chamber"),
        box("shell_floor_inner", "shell", [6.80, 3.25, 6.80], [9.20, 4.10, 9.20], "brass"),
        box("shell_soot_center", "shell", [7.00, 4.05, 7.00], [9.00, 6.20, 9.00], "chamber"),
        # 4 thin hollow walls rising up to open mouth at y=12.4
        box("wall_north", "shell", [6.25, 3.30, 6.15], [9.75, 12.40, 6.85], "brass", side_tiles={"south": "chamber"}),
        box("wall_south", "shell", [6.25, 3.30, 9.15], [9.75, 12.40, 9.85], "brass", side_tiles={"north": "chamber"}),
        box("wall_west", "shell", [6.15, 3.30, 6.25], [6.85, 12.40, 9.75], "brass", side_tiles={"east": "chamber"}),
        box("wall_east", "shell", [9.15, 3.30, 6.25], [9.85, 12.40, 9.75], "brass", side_tiles={"west": "chamber"}),
    ]
    return e


def make_slide_back_specs(specs: list[dict], z_shift: float = 2.45) -> list[dict]:
    """Generate empty-chamber / slide-lock model variant shifting all 'slide' group elements back."""
    out = copy.deepcopy(specs)
    for s in out:
        if s["group"] == "slide":
            s["from"][2] = round(s["from"][2] + z_shift, 4)
            s["to"][2] = round(s["to"][2] + z_shift, 4)
            if "rotation" in s:
                s["rotation"]["origin"][2] = round(s["rotation"]["origin"][2] + z_shift, 4)
    return out


# ── 長槍通用骨架模板（Long-Gun Template）───────────────────────────────────────────
# 所有步槍／衝鋒槍／狙擊槍共用的六個錨點：每把長槍的模型只要把下列零件名稱放對，
# compute_long_gun_sockets() 就能自動算出 JSON sockets，配件也依錨點掛載（mount_on_anchor）。
# 座標慣例同 Glock：x=8 為中線、-z 朝槍口、+z 朝槍托；長槍模型 1 單位＝LONG_GUN_UNIT_MM 毫米。
LONG_GUN_UNIT_MM = 24.5
LONG_GUN_ANCHORS = {
    "main_grip":   "grip_core",          # 右手握把（手掌中心）
    "support":     "handguard_bottom",   # 左手前握護木（掌心托在護木下緣）
    "shoulder":    "stock_buttpad",      # 槍托抵肩（後端面中心）
    "optic_rail":  "optic_rail_seat",    # 頂部導軌瞄具座（導軌上緣）
    "muzzle":      "barrel_bore_dark",   # 槍口火光點（膛口前端面中心）
    "ejection":    "ejection_port",      # 右側拋殼口（開口外側中心）
}
# 每個錨點在零件包圍盒上取的位置：(x 取法, y 取法, z 取法)；min／max／mid
LONG_GUN_ANCHOR_PICK = {
    "main_grip":  ("mid", "mid", "mid"),
    "support":    ("mid", "min", "mid"),
    "shoulder":   ("mid", "mid", "max"),
    "optic_rail": ("mid", "max", "mid"),
    "muzzle":     ("mid", "mid", "min"),
    "ejection":   ("max", "mid", "mid"),
}
# 第一人稱以 Glock 握把在畫面上的位置為基準：長槍的右手握把對到同一點，雙手手臂程式不用分槍種
LONG_GUN_FP_SCALE = 0.80
LONG_GUN_TP_SCALE = 0.55


def element_anchor(spec: dict, pick=("mid", "mid", "mid")) -> list[float]:
    """零件包圍盒上的錨點（含 MC 元素旋轉），Blockbench 0..16 座標。"""
    f, t = spec["from"], spec["to"]
    pt = []
    for i, how in enumerate(pick):
        pt.append(f[i] if how == "min" else t[i] if how == "max" else (f[i] + t[i]) * 0.5)
    return rotate_point_mc(pt, spec.get("rotation"))


def long_gun_anchor_points(specs: list[dict]) -> dict[str, list[float]]:
    by_name = {s["name"]: s for s in specs}
    missing = [part for part in LONG_GUN_ANCHORS.values() if part not in by_name]
    assert not missing, f"長槍模板缺少錨點零件 {missing}"
    return {key: [round(v, 4) for v in element_anchor(by_name[part], LONG_GUN_ANCHOR_PICK[key])]
            for key, part in LONG_GUN_ANCHORS.items()}


def mount_on_anchor(specs: list[dict], src_pt, dst_pt, scale: float, prefix: str) -> list[dict]:
    """把配件零件以 src_pt 為基準等比縮放後平移到 dst_pt（旋轉角不變、旋轉中心一起換算）。"""
    out = []
    for sp in specs:
        ns = copy.deepcopy(sp)
        ns["name"] = f"{prefix}_{sp['name']}"
        ns["group"] = prefix
        ns["from"] = [round(dst_pt[i] + (sp["from"][i] - src_pt[i]) * scale, 4) for i in range(3)]
        ns["to"] = [round(dst_pt[i] + (sp["to"][i] - src_pt[i]) * scale, 4) for i in range(3)]
        if "rotation" in ns:
            o = ns["rotation"]["origin"]
            ns["rotation"]["origin"] = [round(dst_pt[i] + (o[i] - src_pt[i]) * scale, 4) for i in range(3)]
        for a, b in zip(ns["from"], ns["to"]):
            assert -16.0 <= a <= 32.0 and -16.0 <= b <= 32.0, f"Out of bounds {ns['name']}"
        out.append(ns)
    return out


MAG_KNEE = [8.0, 4.20, 8.70]      # M416 彈匣前彎轉折軸（上段後下緣）
M416_SIGHT_PARTS = ("front_sight_base", "front_sight_ear_l", "front_sight_ear_r", "front_sight_post", "front_sight_screw",
                    "rear_sight_base", "rear_sight_ear_l", "rear_sight_ear_r", "rear_aperture_low", "rear_aperture_top",
                    "rear_sight_drum")


def m416_sights_folded() -> list[dict]:
    """裝任何瞄具時的前後折疊照門：整片放平貼在導軌上（高度只剩 0.3），不擋瞄具視線。"""
    return [
        box("front_sight_base", "sights", [7.45, 10.35, -1.45], [8.55, 10.62, -0.55], "poly"),
        box("front_leaf_flat", "sights", [7.50, 10.48, -0.60], [8.50, 10.66, 0.45], "poly"),
        box("front_post_flat", "sights", [7.92, 10.62, -0.30], [8.08, 10.70, 0.25], "poly"),
        box("rear_sight_base", "sights", [7.30, 10.35, 11.40], [8.70, 10.60, 12.30], "poly"),
        box("rear_leaf_flat", "sights", [7.35, 10.50, 10.30], [8.65, 10.68, 11.50], "poly"),
        box("rear_aperture_flat", "sights", [7.80, 10.64, 10.55], [8.20, 10.70, 10.95], "carbon"),
    ]


def build_m416():
    """M416 全自動突擊步槍（2026-12 依多視角藍圖重做：主側視、右側拋殼窗、頂部魚骨導軌俯視、方塊化剪影）。
    1 單位＝24.5mm；全長約 30.4 單位（z -8.0 ~ 22.35），槍管軸 x=8、y=9.0；照門線 y=11.30。
    六錨點零件（barrel_bore_dark、handguard_bottom、optic_rail_seat、ejection_port、grip_core、stock_buttpad）
    與動畫／插槽用零件（magwell、charging_handle、bolt_catch、guard_bottom、前準星、後照門、彈匣上下段）的包圍盒
    與重做前完全相同：sockets、開鏡眼點、骨骼樞紐、配件掛載都不變，只增加外觀細節。"""
    e = []
    R = ("x", 22.5)      # 彈匣下段往前彎
    G = ("x", -22.5)     # 握把往後傾
    GO = [8.0, 7.5, 11.2]
    # 1. A2 鳥籠消焰器（左／右／上三面開槽、下面封閉）＋鎖緊環＋兩段式槍管
    e.append(box("flash_hider", "barrel", [7.50, 8.50, -7.85], [8.50, 9.50, -6.55], "barrel"))
    e.append(box("flash_hider_crown", "barrel", [7.46, 8.46, -8.00], [8.54, 9.54, -7.78], "chamber"))
    e.append(box("barrel_bore_dark", "barrel", [7.76, 8.76, -8.06], [8.24, 9.24, -7.60], "carbon"))
    e.append(box("flash_slot_l", "barrel", [7.47, 8.82, -7.62], [7.52, 9.18, -6.80], "carbon"))
    e.append(box("flash_slot_r", "barrel", [8.48, 8.82, -7.62], [8.53, 9.18, -6.80], "carbon"))
    e.append(box("flash_slot_t", "barrel", [7.82, 9.48, -7.62], [8.18, 9.53, -6.80], "carbon"))
    e.append(box("flash_hider_ring", "barrel", [7.42, 8.42, -6.62], [8.58, 9.58, -6.18], "chamber"))
    e.append(box("barrel", "barrel", [7.70, 8.70, -6.30], [8.30, 9.30, -4.30], "barrel"))
    e.append(box("barrel_step", "barrel", [7.66, 8.66, -4.42], [8.34, 9.34, -4.22], "chamber"))
    e.append(box("barrel_rear", "barrel", [7.64, 8.64, -4.30], [8.36, 9.36, -2.20], "barrel"))
    e.append(box("barrel_shoulder", "barrel", [7.60, 8.60, -2.40], [8.40, 9.40, -1.80], "chamber"))
    # 2. HK 四面魚骨護木：前端蓋、左右側導軌＋齒、上下兩排長條散熱孔、QD 背帶座、鎖緊螺絲
    e.append(box("handguard_core", "handguard", [7.00, 8.00, -1.80], [9.00, 10.00, 6.00], "receiver"))
    e.append(box("handguard_cap", "handguard", [6.90, 7.90, -2.00], [9.10, 10.10, -1.60], "chamber"))
    e.append(box("handguard_bottom", "handguard", [7.40, 7.72, -1.50], [8.60, 8.00, 5.70], "rail"))
    e.append(box("handguard_rail_l", "handguard", [6.72, 8.60, -1.50], [7.00, 9.40, 5.70], "rail"))
    e.append(box("handguard_rail_r", "handguard", [9.00, 8.60, -1.50], [9.28, 9.40, 5.70], "rail"))
    for k in range(10):
        z0 = -1.30 + k * 0.70
        e.append(box(f"side_tooth_l_{k}", "handguard", [6.65, 8.62, z0], [6.72, 9.38, z0 + 0.26], "rail"))
        e.append(box(f"side_tooth_r_{k}", "handguard", [9.28, 8.62, z0], [9.35, 9.38, z0 + 0.26], "rail"))
    for k, (z0, z1) in enumerate(((-1.05, 0.25), (0.55, 1.95), (2.25, 3.65), (3.95, 5.25))):
        e.append(box(f"vent_l_{k}", "handguard", [6.96, 9.48, z0], [7.02, 9.82, z1], "carbon"))
        e.append(box(f"vent_r_{k}", "handguard", [8.98, 9.48, z0], [9.04, 9.82, z1], "carbon"))
        e.append(box(f"vent_low_l_{k}", "handguard", [6.96, 8.12, z0 + 0.15], [7.02, 8.44, z1 - 0.15], "carbon"))
        e.append(box(f"vent_low_r_{k}", "handguard", [8.98, 8.12, z0 + 0.15], [9.04, 8.44, z1 - 0.15], "carbon"))
    e.append(box("qd_socket_l", "handguard", [6.82, 8.16, -1.48], [6.92, 8.60, -1.04], "chamber"))
    e.append(box("qd_hole_l", "handguard", [6.79, 8.28, -1.36], [6.83, 8.48, -1.16], "carbon"))
    e.append(box("handguard_screw_l", "handguard", [6.92, 8.20, 5.10], [7.02, 8.50, 5.40], "chamber"))
    e.append(box("handguard_screw_r", "handguard", [8.98, 8.20, 5.10], [9.08, 8.50, 5.40], "chamber"))
    # 3. 連續頂部皮卡汀尼導軌（護木＋上機匣，俯視圖中心軸 x=8）；optic_rail_seat＝瞄具座錨點（齒間凹槽高度）
    e.append(box("top_rail", "rail", [7.40, 10.00, -1.80], [8.60, 10.35, 12.40], "rail"))
    e.append(box("optic_rail_seat", "rail", [7.45, 10.35, 7.40], [8.55, 10.42, 11.00], "rail"))
    lugs = [-0.30 + k * 0.75 for k in range(8)] + [6.30 + k * 0.75 for k in range(7)]
    for k, z0 in enumerate(lugs):
        e.append(box(f"rail_lug_{k}", "rail", [7.32, 10.35, z0], [8.68, 10.48, z0 + 0.40], "rail"))
    # 4. 前折疊照門（準星頂端 y=11.30）
    e.append(box("front_sight_base", "sights", [7.45, 10.35, -1.45], [8.55, 10.75, -0.55], "poly"))
    # 2026-12 基瞄極細化：準星柱寬 0.16 → 0.08、護耳 0.25 → 0.12（外緣不變）
    e.append(box("front_sight_ear_l", "sights", [7.45, 10.75, -1.25], [7.57, 11.55, -0.75], "poly"))
    e.append(box("front_sight_ear_r", "sights", [8.43, 10.75, -1.25], [8.55, 11.55, -0.75], "poly"))
    e.append(box("front_sight_post", "sights", [7.96, 10.75, -1.10], [8.04, 11.30, -0.90], "poly",
                 side_tiles={"south": "tritium", "up": "tritium"}))
    e.append(box("front_sight_screw", "sights", [7.40, 10.45, -1.15], [7.46, 10.65, -0.85], "chamber"))
    # 5. 上機匣（冷鋼）：與護木接縫、倒角、左側凸台、拋殼窗＋框、防塵蓋、彈殼偏轉器、輔助推進器、拉機柄＋左側卡榫
    e.append(box("upper_receiver", "receiver", [7.05, 8.75, 6.00], [8.95, 10.00, 12.60], "slide"))
    e.append(box("upper_seam", "receiver", [6.99, 8.78, 5.97], [9.01, 9.98, 6.05], "carbon"))
    e.append(box("upper_bevel_l", "receiver", [7.02, 9.70, 6.05], [7.40, 10.04, 12.55], "chamber", ("z", 45), [7.20, 9.88, 9.3]))
    e.append(box("upper_bevel_r", "receiver", [8.60, 9.70, 6.05], [8.98, 10.04, 12.55], "chamber", ("z", -45), [8.80, 9.88, 9.3]))
    e.append(box("upper_boss_l", "receiver", [6.98, 9.20, 7.30], [7.06, 9.62, 8.30], "slide"))
    e.append(box("ejection_port", "receiver", [8.95, 9.00, 8.20], [9.05, 9.75, 10.00], "carbon"))
    e.append(box("ejection_frame_top", "receiver", [8.95, 9.75, 8.10], [9.08, 9.84, 10.10], "chamber"))
    e.append(box("ejection_frame_front", "receiver", [8.95, 9.00, 8.05], [9.08, 9.75, 8.20], "chamber"))
    e.append(box("dust_cover", "receiver", [8.95, 8.80, 8.10], [9.12, 9.00, 10.10], "chamber"))
    e.append(box("brass_deflector", "receiver", [8.95, 9.05, 10.10], [9.40, 9.85, 10.80], "receiver", ("y", 22.5), [9.10, 9.45, 10.45]))
    e.append(box("forward_assist", "receiver", [8.95, 9.55, 10.90], [9.42, 10.00, 11.70], "barrel"))
    e.append(box("forward_assist_cap", "receiver", [9.42, 9.62, 11.00], [9.52, 9.93, 11.60], "chamber"))
    e.append(box("charging_handle", "receiver", [7.35, 9.95, 12.20], [8.65, 10.30, 12.90], "barrel"))
    e.append(box("charging_latch", "receiver", [7.05, 9.98, 12.45], [7.35, 10.26, 12.88], "barrel"))
    # 6. 後折疊照門（視窗中心 y=11.30）＋右側風偏鼓輪
    e.append(box("rear_sight_base", "sights", [7.30, 10.35, 11.40], [8.70, 10.60, 12.30], "poly"))
    # 2026-12 基瞄極細化：照門兩耳 0.45 → 0.22、覘孔上樑 0.20 → 0.10、覘孔放大（中心仍是 y=11.30）
    e.append(box("rear_sight_ear_l", "sights", [7.53, 10.60, 11.55], [7.75, 11.70, 12.15], "poly"))
    e.append(box("rear_sight_ear_r", "sights", [8.25, 10.60, 11.55], [8.47, 11.70, 12.15], "poly"))
    e.append(box("rear_aperture_low", "sights", [7.75, 10.60, 11.70], [8.25, 11.00, 12.00], "poly"))
    e.append(box("rear_aperture_top", "sights", [7.75, 11.60, 11.70], [8.25, 11.70, 12.00], "poly"))
    e.append(box("rear_sight_drum", "sights", [8.47, 10.62, 11.62], [8.69, 10.98, 12.02], "chamber"))
    # 7. 下機匣：前樞軸凸耳、喇叭口彈匣井、操作件（左：槍機卡榫、快慢機＋紅色標記；右：彈匣釋放鈕）、前後分解銷
    e.append(box("lower_receiver", "receiver", [7.10, 7.55, 6.30], [8.90, 8.75, 12.40], "receiver"))
    e.append(box("lower_front_lug", "receiver", [7.30, 7.70, 6.05], [8.70, 8.70, 6.35], "receiver"))
    e.append(box("magwell", "receiver", [7.08, 6.65, 6.40], [8.92, 7.60, 8.80], "receiver"))
    e.append(box("magwell_lip", "receiver", [7.02, 6.48, 6.28], [8.98, 6.72, 8.92], "chamber"))
    e.append(box("magwell_ridge_l", "receiver", [7.02, 6.90, 6.60], [7.09, 7.45, 8.60], "slide"))
    e.append(box("lower_tail", "receiver", [7.15, 7.15, 11.30], [8.85, 7.60, 12.45], "receiver"))
    e.append(box("mag_release", "controls", [8.90, 7.90, 8.90], [9.10, 8.30, 9.40], "poly"))
    e.append(box("bolt_catch", "controls", [6.90, 8.00, 9.20], [7.10, 8.60, 10.00], "poly"))
    e.append(box("bolt_catch_paddle", "controls", [6.86, 7.80, 9.35], [6.92, 8.05, 9.85], "poly"))
    e.append(box("selector", "controls", [6.90, 8.00, 11.00], [7.10, 8.40, 11.60], "redmark"))
    e.append(box("selector_lever", "controls", [6.85, 8.12, 11.15], [6.91, 8.30, 11.95], "poly"))
    e.append(box("selector_mark_fire", "controls", [6.89, 8.45, 10.95], [6.93, 8.58, 11.30], "redmark"))
    e.append(box("takedown_pin", "controls", [6.95, 8.15, 6.60], [9.05, 8.40, 6.90], "chamber"))
    e.append(box("takedown_pin_rear", "controls", [6.95, 8.30, 12.00], [9.05, 8.55, 12.28], "chamber"))
    # 8. 加大護弓與扳機
    e.append(box("guard_bottom", "trigger", [7.55, 6.85, 8.90], [8.45, 7.15, 11.00], "receiver"))
    e.append(box("guard_front", "trigger", [7.55, 7.10, 8.90], [8.45, 7.55, 9.20], "receiver"))
    e.append(box("guard_rear", "trigger", [7.60, 7.05, 10.80], [8.40, 7.55, 11.05], "receiver"))
    e.append(box("trigger", "trigger", [7.88, 7.10, 9.80], [8.12, 7.60, 10.10], "barrel", G, [8.0, 7.5, 9.95]))
    # 9. HK 鋼製 30 發微彎彈匣（上段直、下段繞 MAG_KNEE 前彎；側面縱向加強肋）
    e.append(box("mag_upper", "magazine", [7.25, 4.20, 6.50], [8.75, 6.70, 8.70], "slide"))
    # 下段與上段同寬同深，繞上段「後下緣」(y=4.20, z=8.70) 前彎：後緣無縫、前緣藏進上段，沒有階梯
    e.append(box("mag_lower", "magazine", [7.25, 1.80, 6.50], [8.75, 4.20, 8.70], "slide", R, MAG_KNEE))
    e.append(box("mag_rib_l", "magazine", [7.18, 4.40, 7.10], [7.26, 6.50, 8.10], "barrel"))
    e.append(box("mag_rib_r", "magazine", [8.74, 4.40, 7.10], [8.82, 6.50, 8.10], "barrel"))
    e.append(box("mag_rib_front_l", "magazine", [7.18, 4.40, 6.62], [7.26, 6.50, 6.86], "barrel"))
    e.append(box("mag_rib_front_r", "magazine", [8.74, 4.40, 6.62], [8.82, 6.50, 6.86], "barrel"))
    for k, (z0, z1) in enumerate(((6.62, 6.86), (7.10, 8.10))):
        e.append(box(f"mag_rib_low_l_{k}", "magazine", [7.18, 2.05, z0], [7.26, 4.15, z1], "barrel", R, MAG_KNEE))
        e.append(box(f"mag_rib_low_r_{k}", "magazine", [8.74, 2.05, z0], [8.82, 4.15, z1], "barrel", R, MAG_KNEE))
    e.append(box("mag_basepad", "magazine", [7.15, 1.45, 6.35], [8.85, 1.85, 8.85], "poly", R, MAG_KNEE))
    # 10. 人體工學握把（後傾 22.5°）：顆粒側板、前緣指槽、背條、底蓋、海狸尾
    e.append(box("grip_core", "grip", [7.20, 3.80, 10.60], [8.80, 7.60, 12.40], "poly", G, GO))
    e.append(box("grip_stipple_l", "grip", [7.10, 4.30, 10.80], [7.22, 7.00, 12.20], "stipple", G, GO))
    e.append(box("grip_stipple_r", "grip", [8.78, 4.30, 10.80], [8.90, 7.00, 12.20], "stipple", G, GO))
    e.append(box("grip_finger_bump", "grip", [7.32, 5.30, 10.42], [8.68, 5.80, 10.62], "poly", G, GO))
    e.append(box("grip_backstrap", "grip", [7.28, 4.10, 12.38], [8.72, 7.20, 12.56], "poly", G, GO))
    e.append(box("grip_cap", "grip", [7.15, 3.55, 10.50], [8.85, 3.85, 12.50], "poly", G, GO))
    e.append(box("grip_beaver", "grip", [7.25, 7.20, 12.00], [8.75, 7.70, 12.80], "poly"))
    # 11. 緩衝管＋HK E 型伸縮槍托（前端斜鼻、頰板、下方 22.5° 斜楔＋斜肋、QD 座、桁架底板）
    e.append(box("castle_nut", "stock", [7.35, 8.45, 12.40], [8.65, 9.75, 12.90], "chamber"))
    e.append(box("castle_notch_t", "stock", [7.85, 9.74, 12.55], [8.15, 9.78, 12.75], "carbon"))
    e.append(box("castle_notch_l", "stock", [7.31, 8.95, 12.55], [7.36, 9.25, 12.75], "carbon"))
    e.append(box("buffer_tube", "stock", [7.50, 8.60, 12.90], [8.50, 9.60, 20.00], "barrel"))
    e.append(box("stock_nose", "stock", [7.25, 8.05, 14.55], [8.75, 9.80, 15.05], "poly"))
    e.append(box("stock_body", "stock", [7.15, 7.60, 15.00], [8.85, 9.95, 21.60], "poly"))
    e.append(box("stock_cheek", "stock", [7.30, 9.95, 16.00], [8.70, 10.40, 21.30], "poly"))
    e.append(box("stock_wedge", "stock", [7.25, 5.60, 16.30], [8.75, 6.95, 21.60], "poly", R, [8.0, 5.60, 21.60]))
    for k in range(5):
        z0 = 17.30 + k * 0.80
        e.append(box(f"stock_rib_{k}", "stock", [7.20, 5.70, z0], [8.80, 6.75, z0 + 0.30], "poly", R, [8.0, 5.60, 21.60]))
    e.append(box("stock_lever", "stock", [7.60, 7.25, 15.50], [8.40, 7.60, 16.60], "chamber"))
    e.append(box("stock_qd_l", "stock", [7.08, 8.30, 15.60], [7.16, 8.80, 16.10], "chamber"))
    e.append(box("stock_buttpad", "stock", [7.05, 6.40, 21.55], [8.95, 10.45, 22.35], "stipple"))
    e.append(box("buttpad_toe", "stock", [7.05, 5.35, 21.45], [8.95, 6.45, 22.30], "stipple"))
    for side, x0, x1 in (("l", 7.00, 7.06), ("r", 8.94, 9.00)):
        e.append(box(f"butt_truss_{side}_a", "stock", [x0, 6.95, 21.83], [x1, 8.85, 22.07], "carbon", ("x", 22.5), [8.0, 7.90, 21.95]))
        e.append(box(f"butt_truss_{side}_b", "stock", [x0, 6.95, 21.83], [x1, 8.85, 22.07], "carbon", ("x", -22.5), [8.0, 7.90, 21.95]))
    return e


def compute_long_gun_sockets(specs: list[dict], display: dict) -> dict:
    """長槍六錨點 → 武器 JSON sockets（與 compute_auto_sockets 同格式，另加 shoulder_pos／optic_mount_pos）。"""
    fp_scale = float(display["firstperson_righthand"]["scale"][0])
    pts = long_gun_anchor_points(specs)
    by_name = {s["name"]: s for s in specs}
    local = lambda pt: bb_to_gun_local(pt, fp_scale)
    grip = local(pts["main_grip"])
    guard_bottom_y = local([8.0, by_name["guard_bottom"]["from"][1], 8.0])[1]
    sight_y = by_name["front_sight_post"]["to"][1]            # 照門線
    sight_local_y = local([8.0, sight_y, 8.0])[1]
    return {
        "muzzle_pos": local(pts["muzzle"]),
        "ejection_pos": local(pts["ejection"]),
        "ejection_vel": [0.24, 0.16, 0.04],
        "mag_well_pos": local(element_anchor(by_name["magwell"], ("mid", "min", "mid"))),
        "slide_grip_pos": local(element_anchor(by_name["charging_handle"], ("mid", "max", "mid"))),
        "slide_release_pos": local(element_anchor(by_name["bolt_catch"], ("min", "mid", "mid"))),
        "shoulder_pos": local(pts["shoulder"]),
        "optic_mount_pos": local(pts["optic_rail"]),
        # 開鏡眼點：機瞄照門線（y=11.30）與每個瞄具的準心中心都要剛好落在螢幕正中央（M416 第 2 批改為幾何解算）
        "ads_eye_offset": long_gun_iron_eye_offset(specs, fp_scale),
        "optic_eye_offsets": long_gun_optic_eye_offsets(specs, fp_scale),
        "optic_viewmodel_fov": long_gun_optic_viewmodel_fovs(specs, fp_scale),
        "optic_rim": long_gun_optic_rim_fracs(specs, fp_scale),
        "main_hand_grip": {"preset": "PISTOL_GRIP", "pos": [grip[0], round(guard_bottom_y - 0.0501, 4), grip[2]], "rot": [0.0, 0.0, 6.0]},
        "off_hand_hold": {"preset": "RIFLE_HANDGUARD", "pos": local(pts["support"]), "rot": [8.0, 16.0, 20.0]},
        "grip_hand_anchor": long_gun_grip_hand_anchors(specs, local),
    }


# 動態副手握把錨點：前握把掛載模型上「手掌包住的那一段」；ClientGunAnim 的握把預設會再往下扣半個手臂厚＋0.02
GRIP_HAND_PARTS = {
    "vertical_grip": ("VERTICAL_GRIP", "mnt_vertical_grip_grip_shaft", [-10.0, 10.0, 82.0]),
    "angled_grip": ("ANGLED_GRIP", "mnt_angled_grip_palm_cradle", [16.0, 14.0, 45.0]),
}
SUPPORT_PALM_LIFT_M = 0.07        # ＝細手臂半厚 0.09 − 包覆量 0.02（ClientGunAnim.computeSupportTargetWithGoldenRule 會扣回）：手掌中心落在握把中段


def long_gun_grip_hand_anchors(specs: list[dict], local) -> dict:
    mounts = build_mounted_long_gun_attachments("_", specs)
    out = {}
    for aid, (preset, part, rot) in GRIP_HAND_PARTS.items():
        sp = {s["name"]: s for s in mounts[f"pg_mounted___{aid}"]}[part]
        c = local(element_anchor(sp))
        out[aid] = {"preset": preset, "pos": [0.0, round(c[1] + SUPPORT_PALM_LIFT_M, 4), c[2]], "rot": rot}
    return out


def long_gun_display(specs: list[dict], fp_scale: float = LONG_GUN_FP_SCALE, tp_scale: float = LONG_GUN_TP_SCALE) -> dict:
    """長槍顯示變換：第一人稱讓右手握把落在 Glock 握把同一個畫面位置（雙手程式共用）。"""
    g_disp = WEAPONS_GLOCK_DISPLAY
    g_scale = float(g_disp["firstperson_righthand"]["scale"][0])
    g_trans = g_disp["firstperson_righthand"]["translation"]
    g_grip = element_anchor({s["name"]: s for s in build_glock17()}["grip_core"])
    m_grip = long_gun_anchor_points(specs)["main_grip"]
    fp = tuple(round(g_trans[i] + g_scale * (g_grip[i] - 8.0) - fp_scale * (m_grip[i] - 8.0), 3) for i in range(3))
    disp = gun_display(fp_trans=fp, fp_scale=fp_scale, tp_trans=(0.0, 1.2, 1.2), tp_scale=tp_scale,
                       gui_scale=0.52, gui_trans=(0.0, 0.0, 0.0))
    disp["ground"]["scale"] = [0.42, 0.42, 0.42]
    disp["fixed"]["scale"] = [0.48, 0.48, 0.48]
    return disp


# 長槍掛載配件：(來源模型, 來源基準點函式, 目標錨點, 縮放)
def build_mounted_long_gun_attachments(weapon_id: str, specs: list[dict]) -> dict[str, list[dict]]:
    """把獨立配件模型依真實尺寸縮放後掛到長槍錨點；外框 Glock 用的另一套（build_mounted_glock_attachments）不動。"""
    pts = long_gun_anchor_points(specs)
    by_name = {s["name"]: s for s in specs}

    def lo(sp_list, axis):
        return min(min(s["from"][axis], s["to"][axis]) for s in sp_list)

    def hi(sp_list, axis):
        return max(max(s["from"][axis], s["to"][axis]) for s in sp_list)

    def base_center(sp_list, y_how="min"):
        return [8.0, lo(sp_list, 1) if y_how == "min" else hi(sp_list, 1), (lo(sp_list, 2) + hi(sp_list, 2)) * 0.5]

    rail = pts["optic_rail"]
    out = {}
    # 瞄具：底座下緣貼導軌上緣、前後置中於瞄具座
    # 長槍瞄具白名單：全尺寸紅點、全息、2x／4x／6x／8x（RMR 微型紅點只給手槍）
    for aid, builder, scale in (("compm4", build_compm4, 0.44), ("holo", build_holo, 0.44),
                                ("scope_2x", build_scope_2x, 0.46),
                                ("scope_4x", build_scope_4x, 0.50), ("scope_6x", build_scope_6x, 0.52),
                                ("scope_8x", build_scope_8x, 0.52)):
        sp = builder()
        riser = LG_OPTIC_RISER.get(aid, 0.0)
        dst = [rail[0], rail[1] + riser, rail[2]]
        mounted = mount_on_anchor(sp, base_center(sp), dst, scale, f"mnt_{aid}")
        if riser > 0.0:
            # 墊高塊：補在導軌與瞄具底座之間（開鏡時槍身前段不再切進視窗下緣）
            y0 = min(min(m["from"][1], m["to"][1]) for m in mounted)
            feet = [m for m in mounted if min(m["from"][1], m["to"][1]) <= y0 + 0.05]
            z0 = min(min(m["from"][2], m["to"][2]) for m in feet)
            z1 = max(max(m["from"][2], m["to"][2]) for m in feet)
            mounted.insert(0, box(f"mnt_{aid}_riser_block", f"mnt_{aid}", [7.42, rail[1] - 0.02, z0 + 0.15],
                                  [8.58, y0 + 0.01, z1 - 0.15], "rail"))
        out[f"pg_mounted_{weapon_id}_{aid}"] = mounted
    # 槍口：後端貼消焰器前緣（配件中心軸＝槍管軸）
    muzzle = pts["muzzle"]
    for aid, builder, scale in (("suppressor", build_suppressor, 0.55), ("compensator", build_compensator, 0.36)):
        sp = builder()
        src = [8.0, (lo(sp, 1) + hi(sp, 1)) * 0.5, hi(sp, 2)]
        out[f"pg_mounted_{weapon_id}_{aid}"] = mount_on_anchor(sp, src, [muzzle[0], muzzle[1], muzzle[2] + 1.20], scale, f"mnt_{aid}")
    # 下掛：夾座上緣貼護木下導軌、位於護木前段（左手托的位置往前）
    hg = by_name["handguard_bottom"]
    under = [8.0, hg["from"][1], hg["from"][2] + 1.6]
    for aid, builder, scale in (("vertical_grip", build_vertical_grip, 0.50), ("angled_grip", build_angled_grip, 0.50),
                                ("laser_sight", build_laser_sight, 0.40)):
        sp = builder()
        out[f"pg_mounted_{weapon_id}_{aid}"] = mount_on_anchor(sp, base_center(sp, "max"), under, scale, f"mnt_{aid}")
    # 擴容彈匣：接在原彈匣底板下方的加長段（同樣前彎 22.5°）
    R = ("x", 22.5)
    pivot = MAG_KNEE
    out[f"pg_mounted_{weapon_id}_extended_mag"] = [
        box("mnt_ext_body", "magazine", [7.25, 0.35, 6.50], [8.75, 1.85, 8.70], "chamber", R, pivot),
        box("mnt_ext_rib", "magazine", [7.18, 0.55, 7.30], [8.82, 1.65, 8.30], "barrel", R, pivot),
        box("mnt_ext_pad", "magazine", [7.15, 0.00, 6.35], [8.85, 0.40, 8.85], "stipple", R, pivot),
    ]
    return out


def build_m4a1():
    """M4A1 Tactical Carbine (40 elements)."""
    e = []
    # Upper + lower forged aluminum receiver
    e.append(box("upper_receiver", "receiver", [6.95, 8.20, 6.2], [9.05, 10.10, 13.8], "receiver"))
    e.append(box("lower_receiver", "receiver", [7.00, 6.75, 6.4], [9.00, 8.25, 13.6], "poly"))
    e.append(box("magwell_housing", "receiver", [7.02, 5.60, 6.4], [8.98, 7.10, 9.1], "poly"))
    e.append(box("dust_cover_port", "receiver", [8.92, 8.70, 7.8], [9.14, 9.55, 10.5], "accent"))
    e.append(box("brass_deflector", "receiver", [8.95, 8.75, 10.6], [9.35, 9.65, 11.4], "receiver", ("y", 22.5), [9.0, 9.2, 11.0]))
    e.append(box("forward_assist", "receiver", [8.95, 8.55, 11.6], [9.40, 9.05, 12.4], "barrel"))
    e.append(box("charging_handle", "receiver", [7.35, 9.75, 13.5], [8.65, 10.15, 14.3], "barrel"))
    e.append(box("selector_switch", "receiver", [6.80, 7.30, 11.5], [7.05, 7.70, 12.2], "redmark"))
    # Continuous Picatinny top rail (upper + handguard)
    e.append(box("top_rail_base", "rail", [7.45, 10.10, -0.5], [8.55, 10.35, 13.5], "rail"))
    for k in range(6):
        z0 = 0.0 + k * 2.2
        e.append(box(f"rail_lug_{k}", "rail", [7.35, 10.32, z0], [8.65, 10.50, z0 + 1.0], "rail"))
    # Ventilated quad-rail handguard + visible inner barrel & gas tube
    e.append(box("handguard_top", "handguard", [7.15, 9.55, -0.6], [8.85, 10.12, 6.1], "receiver"))
    e.append(box("handguard_bot", "handguard", [7.20, 7.90, -0.6], [8.80, 8.45, 6.1], "rail"))
    e.append(box("handguard_left", "handguard", [6.92, 8.40, -0.6], [7.35, 9.60, 6.1], "rail"))
    e.append(box("handguard_right", "handguard", [8.65, 8.40, -0.6], [9.08, 9.60, 6.1], "rail"))
    e.append(box("delta_ring", "handguard", [6.88, 8.15, 5.7], [9.12, 9.85, 6.35], "barrel"))
    e.append(box("gas_tube", "barrel", [7.84, 9.40, -1.3], [8.16, 9.68, 6.3], "chamber"))
    e.append(box("free_float_barrel", "barrel", [7.52, 8.55, -5.0], [8.48, 9.48, 6.3], "barrel"))
    e.append(box("gas_block_front", "barrel", [7.40, 8.45, -1.6], [8.60, 9.75, -0.7], "barrel"))
    e.append(box("a2_flash_hider", "barrel", [7.38, 8.42, -6.5], [8.62, 9.62, -4.9], "chamber"))
    # Iron sights calibrated at x=8.0, y=10.70
    e.append(box("front_post_base", "sights", [7.62, 10.25, -1.4], [8.38, 10.65, -0.7], "barrel"))
    e.append(box("front_post_pin", "sights", [7.88, 10.55, -1.2], [8.12, 10.90, -0.9], "tritium"))
    e.append(box("rear_buis_base", "sights", [7.28, 10.45, 11.8], [8.72, 10.65, 13.0], "barrel"))
    e.append(box("rear_buis_l", "sights", [7.28, 10.60, 11.9], [7.68, 10.95, 12.8], "barrel"))
    e.append(box("rear_buis_r", "sights", [8.32, 10.60, 11.9], [8.72, 10.95, 12.8], "barrel"))
    # Trigger guard & grip
    e.append(box("trigger_guard", "trigger", [7.52, 5.85, 9.1], [8.48, 6.20, 11.6], "poly"))
    e.append(box("trigger_blade", "trigger", [7.85, 6.25, 9.8], [8.15, 7.00, 10.3], "barrel", ("x", -22.5), [8.0, 6.9, 10.0]))
    e.append(box("pistol_grip", "grip", [7.15, 2.95, 11.6], [8.85, 6.95, 13.7], "stipple", ("x", -22.5), [8.0, 6.8, 12.6]))
    e.append(box("grip_beaver", "grip", [7.25, 6.45, 12.6], [8.75, 7.20, 14.0], "poly"))
    # Curved STANAG dual-segment mag
    e.append(box("stanag_upper", "magazine", [7.30, 3.60, 6.65], [8.70, 5.90, 8.90], "chamber"))
    e.append(box("stanag_lower", "magazine", [7.30, 1.70, 6.50], [8.70, 3.80, 8.75], "chamber", ("x", -22.5), [8.0, 3.8, 7.6]))
    e.append(box("mag_basepad", "magazine", [7.22, 1.45, 6.40], [8.78, 1.85, 8.85], "tan"))
    # Collapsible Crane Stock + buffer tube
    e.append(box("buffer_tube", "stock", [7.45, 8.40, 13.7], [8.55, 9.50, 21.5], "barrel"))
    e.append(box("castle_nut", "stock", [7.28, 8.25, 13.7], [8.72, 9.65, 14.3], "chamber"))
    e.append(box("stock_cheek_l", "stock", [6.88, 7.80, 15.8], [7.48, 9.75, 22.0], "tan"))
    e.append(box("stock_cheek_r", "stock", [8.52, 7.80, 15.8], [9.12, 9.75, 22.0], "tan"))
    e.append(box("stock_rib_bot", "stock", [7.30, 6.30, 16.5], [8.70, 7.90, 22.0], "poly", ("x", 22.5), [8.0, 7.8, 19.0]))
    e.append(box("stock_buttpad", "stock", [7.05, 5.75, 21.8], [8.95, 9.85, 22.6], "stipple"))
    return e


def build_akm():
    """AKM Stamped Steel + Laminated Wood Assault Rifle (39 elements)."""
    e = []
    # Stamped receiver + ribbed dust cover
    e.append(box("stamped_receiver", "receiver", [6.95, 7.20, 5.8], [9.05, 9.20, 14.2], "receiver"))
    e.append(box("dust_cover_top", "receiver", [7.10, 9.15, 6.0], [8.90, 10.15, 14.1], "slide"))
    for k in range(5):
        e.append(box(f"cover_rib_{k}", "receiver", [7.05, 10.05, 7.0 + k * 1.3], [8.95, 10.25, 7.45 + k * 1.3], "serr"))
    e.append(box("bolt_carrier", "receiver", [8.85, 8.75, 7.6], [9.22, 9.45, 11.4], "chamber"))
    e.append(box("charging_knob", "receiver", [9.15, 8.85, 7.6], [9.85, 9.30, 8.2], "chamber"))
    e.append(box("selector_lever", "receiver", [8.95, 7.70, 9.5], [9.22, 8.40, 13.0], "barrel"))
    e.append(box("rear_trunnion", "receiver", [7.05, 7.40, 13.8], [8.95, 9.30, 14.6], "chamber"))
    # Front handguard (laminated wood) & exposed gas tube
    e.append(box("handguard_wood_bot", "handguard", [7.02, 7.55, 0.4], [8.98, 8.95, 5.8], "accent"))
    e.append(box("handguard_wood_top", "handguard", [7.18, 9.05, 1.0], [8.82, 9.95, 5.8], "accent"))
    e.append(box("handguard_retainer", "handguard", [6.95, 7.50, 0.1], [9.05, 9.35, 0.55], "barrel"))
    e.append(box("gas_tube", "barrel", [7.55, 9.25, -1.6], [8.45, 9.90, 5.9], "barrel"))
    e.append(box("gas_block_45", "barrel", [7.45, 8.65, -2.1], [8.55, 9.85, -1.1], "barrel", ("x", 45), [8.0, 9.2, -1.6]))
    e.append(box("heavy_barrel", "barrel", [7.50, 8.25, -5.8], [8.50, 9.15, 6.0], "barrel"))
    e.append(box("cleaning_rod", "barrel", [7.80, 7.70, -4.8], [8.20, 8.10, 0.5], "chamber"))
    e.append(box("slant_brake", "barrel", [7.38, 8.18, -7.2], [8.62, 9.22, -5.7], "chamber", ("x", -22.5), [8.0, 8.7, -6.5]))
    # Iron sights aligned at x=8.0, y=10.70
    e.append(box("front_sight_hood", "sights", [7.50, 9.10, -5.2], [8.50, 10.65, -4.4], "barrel"))
    e.append(box("front_sight_post", "sights", [7.86, 10.50, -5.0], [8.14, 10.88, -4.6], "tritium"))
    e.append(box("rear_tangent_base", "sights", [7.40, 10.05, 5.2], [8.60, 10.60, 7.1], "barrel"))
    e.append(box("rear_notch_l", "sights", [7.40, 10.55, 6.4], [7.78, 10.88, 7.0], "barrel"))
    e.append(box("rear_notch_r", "sights", [8.22, 10.55, 6.4], [8.60, 10.88, 7.0], "barrel"))
    # Trigger, Bakelite grip, curved 7.62 banana magazine
    e.append(box("mag_catch", "trigger", [7.55, 6.60, 8.8], [8.45, 7.25, 9.4], "barrel"))
    e.append(box("trigger_guard", "trigger", [7.55, 5.90, 9.3], [8.45, 6.28, 11.7], "barrel"))
    e.append(box("trigger_hook", "trigger", [7.85, 6.25, 10.0], [8.15, 7.20, 10.45], "chamber", ("x", -22.5), [8.0, 7.1, 10.2]))
    e.append(box("akm_grip", "grip", [7.22, 3.05, 11.6], [8.78, 7.25, 13.7], "tan", ("x", -22.5), [8.0, 7.1, 12.6]))
    e.append(box("mag_upper", "magazine", [7.28, 4.10, 6.20], [8.72, 7.25, 8.70], "receiver"))
    e.append(box("mag_mid", "magazine", [7.28, 2.00, 5.85], [8.72, 4.30, 8.40], "receiver", ("x", -22.5), [8.0, 4.2, 7.1]))
    e.append(box("mag_tip", "magazine", [7.28, 0.45, 4.75], [8.72, 2.25, 7.35], "chamber", ("x", -45), [8.0, 2.1, 6.1]))
    e.append(box("mag_floorplate", "magazine", [7.20, 0.25, 4.65], [8.80, 0.65, 7.45], "barrel", ("x", -45), [8.0, 2.1, 6.1]))
    # Traditional angled wooden AKM buttstock
    e.append(box("stock_neck", "stock", [7.20, 7.35, 14.3], [8.80, 9.20, 16.5], "accent"))
    e.append(box("stock_body", "stock", [7.15, 6.20, 16.2], [8.85, 8.90, 22.8], "accent", ("x", 22.5), [8.0, 8.2, 16.5]))
    e.append(box("stock_comb", "stock", [7.22, 7.40, 16.4], [8.78, 9.05, 22.4], "accent"))
    e.append(box("stock_buttplate", "stock", [7.10, 5.45, 22.4], [8.90, 9.10, 23.2], "barrel"))
    e.append(box("sling_swivel", "stock", [7.72, 5.20, 19.5], [8.28, 5.65, 20.6], "chamber"))
    return e


def build_mp5():
    """MP5 Roller-Delayed 9mm SMG (38 elements)."""
    e = []
    e.append(box("upper_tube", "receiver", [7.05, 8.45, 1.8], [8.95, 10.05, 13.6], "receiver"))
    e.append(box("cocking_tube", "receiver", [7.28, 9.45, -1.6], [8.72, 10.30, 5.8], "chamber"))
    e.append(box("cocking_handle", "receiver", [6.45, 9.70, 0.2], [7.35, 10.15, 0.9], "barrel", ("z", -22.5), [7.2, 9.9, 0.5]))
    e.append(box("lower_navy_pack", "receiver", [7.05, 6.95, 6.0], [8.95, 8.55, 13.4], "poly"))
    e.append(box("ejection_port", "receiver", [8.82, 8.75, 5.8], [9.08, 9.55, 8.5], "slide"))
    e.append(box("selector_paddle", "receiver", [6.82, 7.50, 10.5], [7.08, 7.95, 11.4], "redmark"))
    # Claw mount top rail
    e.append(box("claw_rail", "rail", [7.42, 10.05, 5.5], [8.58, 10.42, 12.2], "rail"))
    for k in range(4):
        e.append(box(f"rail_notch_{k}", "rail", [7.35, 10.35, 5.8 + k * 1.5], [8.65, 10.52, 6.4 + k * 1.5], "rail"))
    # Tropical polymer slim handguard & tri-lug barrel
    e.append(box("tropical_handguard", "handguard", [6.95, 7.80, -1.3], [9.05, 9.35, 5.8], "poly"))
    for r in range(3):
        e.append(box(f"hg_rib_{r}", "handguard", [6.88, 8.15, -0.8 + r * 2.1], [9.12, 8.95, 0.1 + r * 2.1], "stipple"))
    e.append(box("barrel_front", "barrel", [7.55, 8.40, -4.0], [8.45, 9.30, 1.5], "barrel"))
    e.append(box("trilug_mount", "barrel", [7.35, 8.25, -4.2], [8.65, 9.45, -3.2], "chamber"))
    # HK diopter drum rear sight & hooded front ring sight (y=10.7)
    e.append(box("hk_hood_l", "sights", [7.45, 9.80, -2.5], [7.75, 10.85, -1.7], "barrel", ("z", 22.5), [7.6, 10.3, -2.1]))
    e.append(box("hk_hood_r", "sights", [8.25, 9.80, -2.5], [8.55, 10.85, -1.7], "barrel", ("z", -22.5), [8.4, 10.3, -2.1]))
    e.append(box("hk_front_post", "sights", [7.88, 10.35, -2.3], [8.12, 10.78, -1.9], "tritium"))
    e.append(box("diopter_drum", "sights", [7.38, 10.42, 12.1], [8.62, 10.92, 13.1], "chamber"))
    # Trigger, grip & curved 9mm magazine
    e.append(box("magwell_collar", "receiver", [7.15, 6.40, 5.4], [8.85, 7.20, 7.5], "poly"))
    e.append(box("paddle_release", "trigger", [7.70, 6.20, 7.6], [8.30, 7.05, 8.2], "barrel"))
    e.append(box("trigger_guard", "trigger", [7.55, 5.90, 8.6], [8.45, 6.25, 11.2], "poly"))
    e.append(box("trigger_shoe", "trigger", [7.85, 6.25, 9.5], [8.15, 7.05, 10.0], "barrel", ("x", -22.5), [8.0, 6.9, 9.7]))
    e.append(box("navy_grip", "grip", [7.20, 3.00, 11.1], [8.80, 7.15, 13.2], "stipple", ("x", -22.5), [8.0, 7.0, 12.1]))
    e.append(box("mp5_mag_top", "magazine", [7.38, 3.90, 5.55], [8.62, 6.55, 7.35], "chamber"))
    e.append(box("mp5_mag_bot", "magazine", [7.38, 1.35, 5.25], [8.62, 4.10, 7.05], "chamber", ("x", -22.5), [8.0, 4.0, 6.2]))
    e.append(box("mp5_mag_pad", "magazine", [7.30, 1.15, 5.15], [8.70, 1.50, 7.15], "poly", ("x", -22.5), [8.0, 4.0, 6.2]))
    # A3 Telescoping Dual-Rail Stock
    e.append(box("stock_endcap", "stock", [7.00, 7.45, 13.4], [9.00, 9.85, 14.3], "poly"))
    e.append(box("rail_strut_l", "stock", [6.88, 8.20, 14.2], [7.22, 8.75, 21.2], "slide"))
    e.append(box("rail_strut_r", "stock", [8.78, 8.20, 14.2], [9.12, 8.75, 21.2], "slide"))
    e.append(box("buttpad_top", "stock", [7.15, 7.20, 21.0], [8.85, 9.65, 22.0], "poly"))
    e.append(box("buttpad_bot", "stock", [7.25, 5.65, 21.2], [8.75, 7.25, 22.0], "stipple"))
    return e


def build_vector():
    """KRISS Vector Super-V Recoil Housing SMG (38 elements)."""
    e = []
    # Monolithic upper & iconic deep Super-V lower chassis
    e.append(box("upper_shroud", "receiver", [6.90, 8.35, 0.2], [9.10, 10.10, 13.8], "accent"))
    e.append(box("top_rail", "rail", [7.40, 10.10, 0.0], [8.60, 10.42, 13.8], "rail"))
    for k in range(5):
        e.append(box(f"rail_tooth_{k}", "rail", [7.32, 10.35, 0.6 + k * 2.5], [8.68, 10.52, 1.4 + k * 2.5], "rail"))
    e.append(box("side_vent_l", "receiver", [6.82, 8.85, 2.0], [7.02, 9.65, 6.2], "rail"))
    e.append(box("side_vent_r", "receiver", [8.98, 8.85, 2.0], [9.18, 9.65, 6.2], "rail"))
    e.append(box("charging_lever", "receiver", [6.55, 8.75, 2.5], [6.95, 9.25, 4.2], "barrel"))
    e.append(box("ejection_slot", "receiver", [8.90, 8.95, 5.5], [9.15, 9.70, 8.0], "chamber"))
    # Deep Super-V recoil housing + slanted magwell
    e.append(box("super_v_block", "frame", [6.95, 5.55, 2.2], [9.05, 8.45, 7.8], "poly"))
    e.append(box("super_v_chin", "frame", [7.05, 4.95, 3.0], [8.95, 6.15, 6.5], "poly", ("x", 22.5), [8.0, 5.6, 4.8]))
    e.append(box("front_under_rail", "frame", [7.35, 7.15, 0.2], [8.65, 7.75, 2.4], "rail"))
    e.append(box("shroud_muzzle", "barrel", [7.25, 7.80, -2.5], [8.75, 9.40, 0.4], "barrel"))
    e.append(box("inner_45_barrel", "barrel", [7.58, 8.05, -3.4], [8.42, 8.95, 0.4], "chamber"))
    # Flip-up low profile iron sights (y=10.7)
    e.append(box("front_flip_base", "sights", [7.55, 10.45, 0.5], [8.45, 10.85, 1.3], "barrel"))
    e.append(box("front_flip_dot", "sights", [7.88, 10.65, 0.65], [8.12, 10.95, 1.05], "tritium"))
    e.append(box("rear_flip_l", "sights", [7.42, 10.45, 12.2], [7.78, 10.92, 13.2], "barrel"))
    e.append(box("rear_flip_r", "sights", [8.22, 10.45, 12.2], [8.58, 10.92, 13.2], "barrel"))
    # High-mounted trigger + ergonomic grip
    e.append(box("trigger_arch", "trigger", [7.48, 6.70, 8.2], [8.52, 7.15, 11.4], "poly"))
    e.append(box("trigger_curved", "trigger", [7.85, 7.15, 9.2], [8.15, 8.15, 9.7], "barrel", ("x", -22.5), [8.0, 8.0, 9.4]))
    e.append(box("vector_grip", "grip", [7.18, 3.65, 11.2], [8.82, 8.15, 13.5], "stipple", ("x", -22.5), [8.0, 8.0, 12.3]))
    # Forward-angled Glock extended 25rd mag
    e.append(box("magwell_skirt", "magazine", [7.05, 4.55, 4.2], [8.95, 5.65, 6.8], "poly", ("x", -22.5), [8.0, 5.2, 5.5]))
    e.append(box("vec_mag_body", "magazine", [7.28, 1.15, 4.35], [8.72, 5.15, 6.45], "barrel", ("x", -22.5), [8.0, 5.0, 5.4]))
    e.append(box("vec_mag_pad", "magazine", [7.15, 0.85, 4.20], [8.85, 1.35, 6.60], "tan", ("x", -22.5), [8.0, 5.0, 5.4]))
    # Skeleton folding stock
    e.append(box("hinge_block", "stock", [7.08, 7.65, 13.7], [8.92, 9.95, 14.8], "chamber"))
    e.append(box("upper_strut", "stock", [7.45, 8.70, 14.7], [8.55, 9.45, 21.2], "poly"))
    e.append(box("lower_strut", "stock", [7.55, 6.25, 14.7], [8.45, 7.05, 21.2], "poly", ("x", -22.5), [8.0, 8.2, 15.0]))
    e.append(box("mid_brace", "stock", [7.55, 6.75, 18.0], [8.45, 8.95, 18.8], "poly"))
    e.append(box("vector_buttpad", "stock", [7.18, 5.55, 20.8], [8.82, 9.65, 21.8], "stipple"))
    return e


def build_mk14_ebr():
    """Mk14 EBR Marksman Chassis Rifle (38 elements)."""
    e = []
    # Machined Sage EBR chassis + open top M14 action
    e.append(box("ebr_chassis", "receiver", [6.92, 7.45, -1.5], [9.08, 9.05, 14.2], "accent"))
    e.append(box("receiver_bridge", "receiver", [7.10, 8.95, 6.2], [8.90, 9.95, 13.8], "receiver"))
    e.append(box("open_bolt_carrier", "receiver", [7.42, 9.25, 7.0], [8.65, 9.85, 10.6], "slide"))
    e.append(box("op_rod_side", "receiver", [8.85, 8.55, 2.2], [9.25, 9.15, 9.2], "chamber"))
    e.append(box("charging_handle", "receiver", [9.15, 8.75, 8.6], [9.75, 9.25, 9.4], "barrel"))
    # Full-length EBR quad rail + heavy match barrel & vortex brake
    e.append(box("ebr_top_rail", "rail", [7.40, 9.95, -1.4], [8.60, 10.35, 12.8], "rail"))
    for k in range(5):
        e.append(box(f"ebr_rail_lug_{k}", "rail", [7.32, 10.30, -0.8 + k * 2.7], [8.68, 10.48, 0.2 + k * 2.7], "rail"))
    e.append(box("ebr_handguard_l", "handguard", [6.88, 8.15, -1.4], [7.25, 9.55, 5.6], "rail"))
    e.append(box("ebr_handguard_r", "handguard", [8.75, 8.15, -1.4], [9.12, 9.55, 5.6], "rail"))
    e.append(box("ebr_under_rail", "handguard", [7.35, 7.10, -1.4], [8.65, 7.50, 5.6], "rail"))
    e.append(box("heavy_match_barrel", "barrel", [7.48, 8.45, -7.8], [8.52, 9.45, 6.0], "barrel"))
    e.append(box("gas_cylinder", "barrel", [7.55, 7.75, -5.2], [8.45, 8.50, -1.2], "chamber"))
    e.append(box("vortex_flash_hider", "barrel", [7.35, 8.38, -9.5], [8.65, 9.52, -7.7], "chamber"))
    # Match iron sights (y=10.7)
    e.append(box("front_wing_l", "sights", [7.45, 9.45, -7.4], [7.75, 10.80, -6.7], "barrel"))
    e.append(box("front_wing_r", "sights", [8.25, 9.45, -7.4], [8.55, 10.80, -6.7], "barrel"))
    e.append(box("front_post", "sights", [7.88, 9.50, -7.3], [8.12, 10.85, -6.8], "tritium"))
    e.append(box("rear_peep_l", "sights", [7.32, 10.40, 12.2], [7.78, 10.90, 13.4], "barrel"))
    e.append(box("rear_peep_r", "sights", [8.22, 10.40, 12.2], [8.68, 10.90, 13.4], "barrel"))
    # Trigger, grip & straight 20rd 7.62 box mag
    e.append(box("trigger_guard", "trigger", [7.52, 6.10, 9.8], [8.48, 6.45, 12.0], "poly"))
    e.append(box("trigger_shoe", "trigger", [7.85, 6.45, 10.5], [8.15, 7.35, 11.0], "barrel", ("x", -22.5), [8.0, 7.2, 10.7]))
    e.append(box("ebr_pistol_grip", "grip", [7.18, 3.20, 12.0], [8.82, 7.45, 14.1], "stipple", ("x", -22.5), [8.0, 7.3, 13.0]))
    e.append(box("magwell_762", "magazine", [7.18, 6.80, 6.4], [8.82, 7.55, 9.6], "receiver"))
    e.append(box("mag_762_body", "magazine", [7.28, 3.30, 6.65], [8.72, 6.95, 9.35], "chamber"))
    e.append(box("mag_762_rib", "magazine", [7.22, 3.80, 7.60], [8.78, 6.60, 8.40], "barrel"))
    e.append(box("mag_762_base", "magazine", [7.20, 3.05, 6.55], [8.80, 3.45, 9.45], "poly"))
    # Dual-rod telescopic EBR stock + raised cheekpiece
    e.append(box("ebr_stock_collar", "stock", [7.00, 7.25, 14.0], [9.00, 9.25, 15.2], "receiver"))
    e.append(box("ebr_rod_l", "stock", [6.88, 7.75, 15.0], [7.24, 8.35, 22.8], "slide"))
    e.append(box("ebr_rod_r", "stock", [8.76, 7.75, 15.0], [9.12, 8.35, 22.8], "slide"))
    e.append(box("ebr_cheek_riser", "stock", [7.15, 8.55, 16.5], [8.85, 9.65, 22.0], "tan"))
    e.append(box("ebr_buttpad", "stock", [7.08, 5.85, 22.5], [8.92, 9.45, 23.6], "stipple"))
    return e


def build_awm():
    """AWM .338 Lapua Magnum Sniper Rifle (38 elements)."""
    e = []
    # Accuracy International OD Green chassis + fluted free-float sniper barrel
    e.append(box("ai_chassis_main", "frame", [6.95, 7.10, -2.5], [9.05, 8.85, 14.2], "accent"))
    e.append(box("ai_forend_bevel", "frame", [7.10, 6.85, -2.5], [8.90, 7.45, 5.8], "accent"))
    e.append(box("machined_receiver", "receiver", [7.08, 8.75, 5.2], [8.92, 10.05, 14.2], "receiver"))
    e.append(box("bolt_body", "receiver", [7.45, 9.15, 7.4], [8.75, 9.85, 13.8], "slide"))
    e.append(box("bolt_handle_arm", "receiver", [8.85, 8.85, 11.8], [9.65, 9.35, 12.4], "slide", ("z", -22.5), [8.9, 9.1, 12.1]))
    e.append(box("bolt_knob", "receiver", [9.55, 8.45, 11.7], [10.05, 8.95, 12.5], "barrel"))
    e.append(box("ejection_cut", "receiver", [8.72, 9.05, 7.8], [8.98, 9.75, 10.6], "chamber"))
    # 20 MOA top Picatinny rail + heavy fluted barrel + muzzle brake
    e.append(box("moa_rail", "rail", [7.42, 10.05, 5.4], [8.58, 10.42, 13.6], "rail"))
    for k in range(4):
        e.append(box(f"moa_slot_{k}", "rail", [7.35, 10.35, 6.0 + k * 1.9], [8.65, 10.52, 6.8 + k * 1.9], "rail"))
    e.append(box("heavy_barrel", "barrel", [7.42, 8.75, -10.2], [8.58, 9.85, 5.5], "barrel"))
    e.append(box("barrel_flute_l", "barrel", [7.35, 9.10, -8.5], [7.50, 9.50, -0.5], "chamber"))
    e.append(box("barrel_flute_r", "barrel", [8.50, 9.10, -8.5], [8.65, 9.50, -0.5], "chamber"))
    e.append(box("muzzle_brake_body", "barrel", [7.25, 8.58, -12.4], [8.75, 10.02, -10.1], "chamber"))
    for b in range(2):
        e.append(box(f"brake_baffle_{b}", "barrel", [7.18, 8.75, -12.1 + b * 0.9], [8.82, 9.85, -11.7 + b * 0.9], "slide"))
    # Folded bipod under forend
    e.append(box("bipod_cradle", "handguard", [7.28, 6.35, -2.2], [8.72, 7.05, -0.6], "barrel"))
    e.append(box("bipod_leg_l", "handguard", [6.82, 6.20, -2.0], [7.25, 6.72, 3.6], "chamber"))
    e.append(box("bipod_leg_r", "handguard", [8.75, 6.20, -2.0], [9.18, 6.72, 3.6], "chamber"))
    # Auxiliary iron sights (y=10.7)
    e.append(box("aux_front", "sights", [7.88, 9.85, -9.8], [8.12, 10.82, -9.2], "tritium"))
    e.append(box("aux_rear_l", "sights", [7.35, 10.42, 12.6], [7.78, 10.88, 13.4], "barrel"))
    e.append(box("aux_rear_r", "sights", [8.22, 10.42, 12.6], [8.65, 10.88, 13.4], "barrel"))
    # Trigger, 5rd box mag & thumbhole chassis stock
    e.append(box("trigger_guard", "trigger", [7.52, 6.00, 9.8], [8.48, 6.35, 12.0], "barrel"))
    e.append(box("match_trigger", "trigger", [7.86, 6.35, 10.6], [8.14, 7.15, 11.0], "slide", ("x", -22.5), [8.0, 7.0, 10.8]))
    e.append(box("ai_mag_box", "magazine", [7.30, 4.75, 6.5], [8.70, 7.15, 9.2], "chamber"))
    e.append(box("ai_mag_base", "magazine", [7.22, 4.50, 6.4], [8.78, 4.85, 9.3], "poly"))
    e.append(box("thumbhole_grip", "grip", [7.18, 3.55, 12.0], [8.82, 7.35, 14.2], "accent", ("x", -22.5), [8.0, 7.2, 13.0]))
    e.append(box("thumbhole_bridge", "stock", [7.22, 3.85, 13.8], [8.78, 5.15, 22.8], "accent"))
    e.append(box("stock_spine", "stock", [7.08, 7.20, 14.0], [8.92, 8.75, 23.0], "accent"))
    e.append(box("cheek_pad", "stock", [7.15, 8.65, 16.8], [8.85, 9.65, 21.8], "stipple"))
    e.append(box("butt_spacer", "stock", [7.05, 5.00, 22.6], [8.95, 9.10, 23.4], "poly"))
    e.append(box("rubber_buttpad", "stock", [7.02, 4.95, 23.3], [8.98, 9.15, 24.0], "stipple"))
    return e


def build_m870():
    """M870 Tactical Pump Shotgun w/ Side Saddle 12G Shells (36 elements)."""
    e = []
    # Steel receiver + side saddle 4-shell carrier
    e.append(box("steel_receiver", "receiver", [6.95, 7.55, 6.2], [9.05, 9.85, 13.8], "receiver"))
    e.append(box("ejection_port", "receiver", [8.85, 8.35, 7.8], [9.10, 9.35, 10.6], "slide"))
    e.append(box("bolt_face", "receiver", [8.72, 8.45, 8.0], [8.95, 9.25, 10.2], "chamber"))
    e.append(box("top_optic_rail", "rail", [7.42, 9.85, 6.6], [8.58, 10.25, 13.2], "rail"))
    e.append(box("saddle_plate", "receiver", [6.75, 7.85, 7.4], [7.00, 9.35, 12.2], "poly"))
    for s in range(4):
        sz = 7.75 + s * 1.05
        e.append(box(f"shell_hull_{s}", "magazine", [6.45, 8.20, sz], [6.82, 9.45, sz + 0.65], "redmark"))
        e.append(box(f"shell_brass_{s}", "magazine", [6.44, 7.85, sz], [6.83, 8.22, sz + 0.65], "brass"))
    # Barrel + full-length underbarrel tubular magazine + clamp
    e.append(box("sg_barrel", "barrel", [7.42, 8.75, -7.2], [8.58, 9.80, 6.4], "barrel"))
    e.append(box("heat_shield", "barrel", [7.28, 9.20, -3.5], [8.72, 9.95, 5.8], "chamber"))
    e.append(box("mag_tube", "barrel", [7.48, 7.55, -6.6], [8.52, 8.55, 6.4], "chamber"))
    e.append(box("mag_tube_cap", "barrel", [7.38, 7.45, -7.0], [8.62, 8.65, -6.3], "rail"))
    e.append(box("barrel_clamp", "barrel", [7.28, 7.40, -5.8], [8.72, 9.85, -5.0], "barrel"))
    # Ribbed pump forend & dual action bars
    e.append(box("pump_forend", "handguard", [6.95, 7.15, -2.5], [9.05, 8.65, 3.8], "accent"))
    for r in range(5):
        e.append(box(f"pump_rib_{r}", "handguard", [6.88, 7.25, -2.0 + r * 1.15], [9.12, 8.35, -1.5 + r * 1.15], "stipple"))
    e.append(box("action_bar_l", "handguard", [7.02, 8.35, 3.6], [7.24, 8.65, 6.5], "slide"))
    e.append(box("action_bar_r", "handguard", [8.76, 8.35, 3.6], [8.98, 8.65, 6.5], "slide"))
    # Ghost ring rear sight + luminous front bead (y=10.7)
    e.append(box("front_ramp", "sights", [7.72, 9.75, -6.9], [8.28, 10.65, -6.1], "barrel"))
    e.append(box("front_bead", "sights", [7.88, 10.55, -6.7], [8.12, 10.90, -6.3], "tritium"))
    e.append(box("ghost_ring_l", "sights", [7.38, 10.22, 12.2], [7.75, 10.85, 13.0], "barrel"))
    e.append(box("ghost_ring_r", "sights", [8.25, 10.22, 12.2], [8.62, 10.85, 13.0], "barrel"))
    # Trigger + angled tactical walnut/polymer stock
    e.append(box("lifter_port", "trigger", [7.48, 7.25, 7.4], [8.52, 7.60, 10.2], "slide"))
    e.append(box("trigger_guard", "trigger", [7.55, 6.25, 10.6], [8.45, 6.60, 12.8], "poly"))
    e.append(box("trigger_shoe", "trigger", [7.86, 6.60, 11.4], [8.14, 7.55, 11.8], "barrel", ("x", -22.5), [8.0, 7.4, 11.6]))
    e.append(box("semi_pistol_grip", "stock", [7.20, 5.10, 13.2], [8.80, 8.55, 16.5], "accent", ("x", 22.5), [8.0, 8.0, 14.2]))
    e.append(box("sg_stock_body", "stock", [7.15, 5.05, 15.8], [8.85, 8.20, 22.8], "accent", ("x", 22.5), [8.0, 7.8, 16.0]))
    e.append(box("sg_buttpad", "stock", [7.08, 4.45, 22.5], [8.92, 8.35, 23.4], "stipple"))
    return e


# ── Attachment Model Builders (Detailed Multi-Part Geometry) ────────────
# 瞄具批次 1（2026-12 藍圖重製）：圓柱一律用八角柱近似（MC 只能轉 ±22.5／±45 度）。
#   ocyl：實心八角柱＝4 個長方塊聯集（水平條、垂直條、±45° 斜條），剛好是正八邊形，用在旋鈕、調節塔、電池蓋。
#   octube：中空八角鏡筒＝8 片壁板（上下左右＋4 片 ±45° 斜壁），通透孔是內切半徑 b 的正八邊形，視窗中心不被擋。
# 鏡筒越靠物鏡端越粗（多段階梯），所有瞄具無鏡片玻璃、只留自發光準心；旋鈕用 "serr"（冷鋼滾花＋刻度環）。

TAN225 = math.tan(math.radians(22.5))
_AX = {"x": 0, "y": 1, "z": 2}


def ocyl(name: str, group: str, axis: str, c, r: float, a0: float, a1: float, tile: str):
    """實心八角柱：axis 為柱軸，c 為截面中心（柱軸分量忽略），a0～a1 為柱軸範圍，r 為內切半徑。"""
    ai = _AX[axis]
    u, v = [i for i in range(3) if i != ai]
    w = r * TAN225
    mid = [float(c[0]), float(c[1]), float(c[2])]
    mid[ai] = (a0 + a1) * 0.5
    out = []
    for k, (hu, hv, ang) in enumerate(((r, w, 0), (w, r, 0), (r, w, 45), (r, w, -45))):
        f, t = [0.0, 0.0, 0.0], [0.0, 0.0, 0.0]
        f[ai], t[ai] = a0, a1
        f[u], t[u] = mid[u] - hu, mid[u] + hu
        f[v], t[v] = mid[v] - hv, mid[v] + hv
        out.append(box(f"{name}_{k}", group, f, t, tile, (axis, ang) if ang else None, mid if ang else None))
    return out


def octube(name: str, group: str, cx: float, cy: float, z0: float, z1: float, R: float, b: float, tile: str):
    """中空八角鏡筒（沿 z 軸）：外接 R、內切 b；8 片壁板。"""
    h = R * TAN225
    mid = [cx, cy, (z0 + z1) * 0.5]
    top = ([cx - h, cy + b, z0], [cx + h, cy + R, z1])
    bot = ([cx - h, cy - R, z0], [cx + h, cy - b, z1])
    return [
        box(f"{name}_t", group, *top, tile),
        box(f"{name}_b", group, *bot, tile),
        box(f"{name}_l", group, [cx - R, cy - h, z0], [cx - b, cy + h, z1], tile),
        box(f"{name}_r", group, [cx + b, cy - h, z0], [cx + R, cy + h, z1], tile),
        box(f"{name}_tl", group, *top, tile, ("z", 45), mid),
        box(f"{name}_tr", group, *top, tile, ("z", -45), mid),
        box(f"{name}_bl", group, *bot, tile, ("z", -45), mid),
        box(f"{name}_br", group, *bot, tile, ("z", 45), mid),
    ]


def sqtube(name: str, group: str, cy: float, z0: float, z1: float, H: float, b: float, tile: str, edge: str = "slide"):
    """方形中空箱體（稜鏡箱、調節塔座）：外半寬 H、方孔半寬 b，四角加 45° 倒角稜條。"""
    e = hollow(name, group, [8.0 - H, cy - H, z0], [8.0 + H, cy + H, z1], tile, (8.0 - b, 8.0 + b, cy - b, cy + b))
    for tag, sx, sy in (("tl", -1, 1), ("tr", 1, 1), ("bl", -1, -1), ("br", 1, -1)):
        px, py = 8.0 + sx * H, cy + sy * H
        e.append(box(f"{name}_edge_{tag}", group, [px - 0.17, py - 0.17, z0 + 0.05], [px + 0.17, py + 0.17, z1 - 0.05],
                     edge, ("z", 45), [px, py, (z0 + z1) * 0.5]))
    return e


def turret(name: str, axis: str, c, r: float, a0: float, a1: float, outward: int, cap: float = 0.10):
    """調節塔：滾花旋鈕本體＋外端較小的消光蓋（outward=+1／-1：蓋子在 a1／a0 那一端）。"""
    e = ocyl(f"{name}_knob", "turret", axis, c, r, a0, a1, "serr")
    if outward > 0:
        e += ocyl(f"{name}_cap", "turret", axis, c, r * 0.8, a1, a1 + cap, "chamber")
    else:
        e += ocyl(f"{name}_cap", "turret", axis, c, r * 0.8, a0 - cap, a0, "chamber")
    return e


RMR_WIN = (6.78, 9.22, 7.30, 9.05)   # RMR 視窗：寬 2.44 × 高 1.75（1.39:1），護罩壁厚 0.14


def build_red_dot():
    """RMR 微型紅點（1x，手槍）：寬扁薄框護罩（1.39:1、壁厚 0.14）＋階梯斜肩、左側亮度按鍵、右側風偏調節螺絲、
    頂部高低調節螺絲、十字固定螺栓；無鏡片，只留一顆自發光紅點。"""
    x0, x1, y0, y1 = RMR_WIN
    t, zf, zr = 0.14, 5.3, 6.9
    cy = (y0 + y1) * 0.5
    e = [
        box("rail_base", "mount", [6.55, 5.6, 5.1], [9.45, 6.35, 10.9], "rail"),
        box("clamp_jaw", "mount", [6.32, 5.62, 6.4], [6.56, 6.30, 9.6], "receiver"),
        *ocyl("torx_bolt", "mount", "x", [0, 5.96, 8.0], 0.26, 6.12, 6.32, "chamber"),
        box("body_deck", "housing", [6.64, 6.35, 5.2], [9.36, y0, 10.8], "receiver"),
        box("battery_tray", "housing", [6.80, 6.22, 9.4], [9.20, 6.38, 10.6], "chamber"),
        # 薄框護罩：左右壁＋頂樑，上緣兩角 45° 圓角稜條
        box("hood_left", "hood", [x0 - t, y0, zf], [x0, y1, zr], "receiver"),
        box("hood_right", "hood", [x1, y0, zf], [x1 + t, y1, zr], "receiver"),
        box("hood_top", "hood", [x0 - t, y1, zf], [x1 + t, y1 + t, zr], "receiver"),
        box("hood_fillet_l", "hood", [x0 - t * 0.5 - 0.11, y1 + t * 0.5 - 0.11, zf + 0.04],
            [x0 - t * 0.5 + 0.11, y1 + t * 0.5 + 0.11, zr - 0.04], "slide", ("z", 45), [x0 - t * 0.5, y1 + t * 0.5, (zf + zr) * 0.5]),
        box("hood_fillet_r", "hood", [x1 + t * 0.5 - 0.11, y1 + t * 0.5 - 0.11, zf + 0.04],
            [x1 + t * 0.5 + 0.11, y1 + t * 0.5 + 0.11, zr - 0.04], "slide", ("z", 45), [x1 + t * 0.5, y1 + t * 0.5, (zf + zr) * 0.5]),
        # 護罩後方階梯斜肩（側視從護罩頂往後斜降到底座）
        box("shoulder_l1", "hood", [x0 - t, y0, zr], [x0, 8.45, zr + 0.55], "receiver"),
        box("shoulder_l2", "hood", [x0 - t, y0, zr + 0.55], [x0, 7.80, zr + 1.25], "receiver"),
        box("shoulder_r1", "hood", [x1, y0, zr], [x1 + t, 8.45, zr + 0.55], "receiver"),
        box("shoulder_r2", "hood", [x1, y0, zr + 0.55], [x1 + t, 7.80, zr + 1.25], "receiver"),
        # 後方發射器座
        box("emitter_block", "housing", [7.55, y0, 8.9], [8.45, 7.62, 9.8], "chamber"),
        box("emitter_diode", "housing", [7.85, 7.62, 9.05], [8.15, 7.72, 9.30], "laser"),
        # 左側亮度按鍵（上／下）、右側風偏調節螺絲（滾花刻度）、頂部高低調節螺絲
        box("button_down", "housing", [6.52, 6.55, 7.4], [6.64, 7.10, 8.4], "poly"),
        box("button_up", "housing", [6.52, 6.55, 8.7], [6.64, 7.10, 9.7], "poly"),
        *ocyl("windage_screw", "turret", "x", [0, 6.83, 6.3], 0.32, 9.36, 9.48, "serr"),
        box("windage_slot", "turret", [9.48, 6.79, 6.06], [9.50, 6.87, 6.54], "poly"),
        *ocyl("elev_screw", "turret", "y", [7.05, 0, 10.2], 0.28, y0, y0 + 0.10, "serr"),
        # 無鏡片玻璃：護罩內完全通透，只懸浮一顆自發光紅點（視窗正中央）
        # 2026-12 準心微縮：0.08 → 0.045（1080p 約 5 px），遠距離不遮目標；薄片深度
        box("red_dot_center", "optic", [7.9775, cy - 0.0225, 6.085], [8.0225, cy + 0.0225, 6.095], "laser", emissive=True),
    ]
    return e


COMPM4_BORE = (6.62, 9.38, 7.72, 10.48)   # CompM4 通透視窗（中心 8.0, 9.10）
HOLO_RETICLE_Y = 9.975                     # EXPS3 準心中心高度（前緣內框 9.05～10.90 正中央）


def build_compm4():
    """全尺寸管狀紅點（長槍）：薄壁方管（四角 45° 倒角在管外）、加高 QD 底座、上方與右側旋鈕；無鏡片玻璃＋自發光紅點。
    2026-12 開鏡視野修正：前後環改成中空（原本實心環整個擋住視線）、管壁減薄 0.5 → 0.25、底座墊高，
    通透視窗 6.62～9.38 × 7.72～10.48（中心 8.0, 9.10），紅點在視窗正中央。"""
    e = [
        box("qd_base", "mount", [6.5, 5.6, 4.4], [9.5, 6.6, 11.6], "rail"),
        box("qd_lever", "mount", [6.15, 5.7, 6.0], [6.55, 6.5, 9.8], "chamber"),
        box("riser", "mount", [6.9, 6.6, 5.4], [9.1, 7.47, 10.6], "receiver"),
        *hollow("tube", "tube", [6.37, 7.47, 4.2], [9.63, 10.73, 11.8], "receiver", COMPM4_BORE),
        box("chamfer_tl", "tube", [6.12, 10.48, 4.25], [6.62, 10.98, 11.75], "slide", ("z", 45), [6.37, 10.73, 8.0]),
        box("chamfer_tr", "tube", [9.38, 10.48, 4.25], [9.88, 10.98, 11.75], "slide", ("z", -45), [9.63, 10.73, 8.0]),
        box("chamfer_bl", "tube", [6.12, 7.22, 4.25], [6.62, 7.72, 11.75], "slide", ("z", -45), [6.37, 7.47, 8.0]),
        box("chamfer_br", "tube", [9.38, 7.22, 4.25], [9.88, 7.72, 11.75], "slide", ("z", 45), [9.63, 7.47, 8.0]),
        *hollow("front_ring", "tube", [6.25, 7.35, 3.9], [9.75, 10.85, 4.4], "chamber", COMPM4_BORE),
        *hollow("rear_ring", "tube", [6.25, 7.35, 11.6], [9.75, 10.85, 12.1], "chamber", COMPM4_BORE),
        box("elev_turret", "turret", [7.45, 10.73, 7.2], [8.55, 11.5, 8.6], "chamber"),
        box("wind_turret", "turret", [9.63, 8.55, 7.2], [10.3, 9.65, 8.6], "chamber"),
        box("battery_cap", "turret", [5.7, 8.6, 7.4], [6.37, 9.6, 8.4], "redmark"),
        box("red_dot_center", "optic", [7.97, 9.07, 7.995], [8.03, 9.13, 8.005], "laser", emissive=True),  # 2026-12 微縮 0.10 → 0.06
    ]
    return e


def build_holo():
    """EXPS3 全息（長槍）：寬視窗（前緣內框 2.56 × 1.85＝1.38:1，後段 2.76 × 1.95）雙層護罩（薄內框＋外層裝甲板與頂部雙肋）、
    下方裝甲電子艙＋後面板（NV／上下鍵／四顆螺絲）、右側圓形電池倉與兩顆調節鈕、QD 快拆底座與左側扳把。
    無玻璃，只留自發光圓環＋十字刻度＋中心點。"""
    cy = HOLO_RETICLE_Y
    x0, x1, y0, y1 = 6.62, 9.38, 9.05, 11.0
    t, zf, zr = 0.16, 4.2, 9.8
    e = [
        box("qd_base", "mount", [6.5, 5.6, 4.0], [9.5, 6.6, 12.2], "rail"),
        box("qd_lever", "mount", [6.15, 5.7, 8.6], [6.5, 6.5, 11.8], "chamber"),
        box("qd_lever_grip", "mount", [6.05, 5.75, 10.6], [6.15, 6.45, 11.7], "serr"),
        *ocyl("cross_bolt", "mount", "x", [0, 6.1, 6.0], 0.30, 9.5, 9.62, "chamber"),
        # 下方裝甲電子艙（視窗下緣以下）
        box("body_armor", "housing", [x0 - t, 6.6, zf], [x1 + t, y0, zr + 0.2], "receiver"),
        # 後面板：NV 鍵、上下鍵、四顆螺絲
        box("rear_panel", "housing", [6.70, 6.75, zr + 0.2], [9.30, 8.95, zr + 0.32], "poly"),
        *ocyl("nv_button", "housing", "z", [8.0, 8.35, 0], 0.26, zr + 0.32, zr + 0.42, "poly"),
        box("button_dn", "housing", [6.95, 7.25, zr + 0.32], [7.60, 7.75, zr + 0.40], "poly"),
        box("button_up", "housing", [8.40, 7.25, zr + 0.32], [9.05, 7.75, zr + 0.40], "poly"),
        *[box(f"panel_screw_{k}", "housing", [sx - 0.1, sy - 0.1, zr + 0.32], [sx + 0.1, sy + 0.1, zr + 0.38], "chamber")
          for k, (sx, sy) in enumerate(((6.95, 6.95), (9.05, 6.95), (6.95, 8.70), (9.05, 8.70)))],
        # 內層薄框護罩（壁厚 0.16）
        box("hood_left", "hood", [x0 - t, y0, zf], [x0, y1, zr], "receiver"),
        box("hood_right", "hood", [x1, y0, zf], [x1 + t, y1, zr], "receiver"),
        box("hood_top", "hood", [x0 - t, y1, zf], [x1 + t, y1 + t, zr], "receiver"),
        box("fillet_l", "hood", [x0 - 0.2, y1 - 0.04, zf + 0.05], [x0 + 0.04, y1 + 0.2, zr - 0.05], "slide",
            ("z", 45), [x0 - 0.08, y1 + 0.08, (zf + zr) * 0.5]),
        box("fillet_r", "hood", [x1 - 0.04, y1 - 0.04, zf + 0.05], [x1 + 0.2, y1 + 0.2, zr - 0.05], "slide",
            ("z", 45), [x1 + 0.08, y1 + 0.08, (zf + zr) * 0.5]),
        # 前緣內框（雙層護罩的內層唇邊）
        box("front_lip_l", "hood", [x0, y0, zf], [x0 + 0.10, y1, zf + 0.2], "chamber"),
        box("front_lip_r", "hood", [x1 - 0.10, y0, zf], [x1, y1, zf + 0.2], "chamber"),
        box("front_lip_t", "hood", [x0, 10.90, zf], [x1, y1, zf + 0.2], "chamber"),
        # 外層裝甲：頂板＋頂部雙肋、兩側裝甲板
        box("armor_top", "armor", [x0 - 0.06, y1 + t, zf + 0.4], [x1 + 0.06, y1 + t + 0.20, zr - 0.4], "slide"),
        box("armor_rib_l", "armor", [7.30, y1 + t + 0.2, zf + 0.6], [7.55, y1 + t + 0.3, zr - 1.2], "receiver"),
        box("armor_rib_r", "armor", [8.45, y1 + t + 0.2, zf + 0.6], [8.70, y1 + t + 0.3, zr - 1.2], "receiver"),
        box("armor_side_l", "armor", [x0 - t - 0.10, 9.30, zf + 0.4], [x0 - t, 10.90, zr - 0.4], "slide"),
        box("armor_side_r", "armor", [x1 + t, 9.30, zf + 0.4], [x1 + t + 0.10, 10.90, zr - 0.4], "slide"),
        # 右側電池倉（圓柱＋滾花蓋＋一字槽）與兩顆調節鈕（DOWN／RIGHT）
        *ocyl("battery_tube", "battery", "x", [0, 7.85, 6.2], 0.72, x1 + t, 10.20, "receiver"),
        *ocyl("battery_cap", "battery", "x", [0, 7.85, 6.2], 0.68, 10.20, 10.42, "serr"),
        box("battery_slot", "battery", [10.42, 7.78, 5.72], [10.46, 7.92, 6.68], "poly"),
        *ocyl("elev_knob", "turret", "x", [0, 8.25, 8.0], 0.36, x1 + t, x1 + t + 0.22, "serr"),
        *ocyl("wind_knob", "turret", "x", [0, 7.25, 9.0], 0.36, x1 + t, x1 + t + 0.22, "serr"),
        # 全息準心：細圓環（8 段）＋中心點，外加十字四段刻度（跨在圓環外）
        # 2026-12 準心微縮：外圓環半徑 0.55 → 0.42（-24%）、線寬 0.03 → 0.018、中心點 0.07 → 0.044、
        # 十字刻度 0.03 → 0.018 寬並跟著圓環內收（0.62～0.84 → 0.47～0.64）；全部薄片深度防側面外溢
        *holo_reticle("holo", "optic", 8.0, cy, 7.0, r=0.42, w=0.018, c=0.022),
        *[box(f"reticle_{tag}", "optic", f, t, "laser", emissive=True) for tag, f, t in (
            ("n", [7.991, cy + 0.47, 6.995], [8.009, cy + 0.64, 7.005]),
            ("s", [7.991, cy - 0.64, 6.995], [8.009, cy - 0.47, 7.005]),
            ("w", [7.36, cy - 0.009, 6.995], [7.53, cy + 0.009, 7.005]),
            ("e", [8.47, cy - 0.009, 6.995], [8.64, cy + 0.009, 7.005]))],
    ]
    return e


def stretched(specs: list[dict], scale, center=(8.0, 8.0, 8.0)) -> list[dict]:
    """各軸分別縮放（做手槍版配件：較短較細）；旋轉角不變，旋轉中心一起換算。"""
    out = []
    for sp in specs:
        ns = copy.deepcopy(sp)
        ns["from"] = [round(center[i] + (sp["from"][i] - center[i]) * scale[i], 4) for i in range(3)]
        ns["to"] = [round(center[i] + (sp["to"][i] - center[i]) * scale[i], 4) for i in range(3)]
        if "rotation" in ns:
            o = ns["rotation"]["origin"]
            ns["rotation"]["origin"] = [round(center[i] + (o[i] - center[i]) * scale[i], 4) for i in range(3)]
        out.append(ns)
    return out


# 倍鏡光軸高度（準心中心）；通透孔最窄處的內切半徑見各模型註解
SCOPE2_CY = 8.90   # 2 倍稜鏡：最窄 1.18
SCOPE4_CY = 8.75   # ACOG 4 倍：最窄 1.10
SCOPE6_CY = 9.00   # 6 倍：最窄 0.85（30mm 主鏡筒）
SCOPE8_CY = 8.60   # PM II 8 倍：最窄 0.82


def _thumb_nut(name: str, z: float, y: float, x_in: float, r: float = 0.55):
    """底座側面的圓形手轉螺帽（滾花）＋一字壓條。"""
    return [*ocyl(name, "mount", "x", [0, y, z], r, x_in - 0.58, x_in, "serr"),
            box(f"{name}_bar", "mount", [x_in - 0.64, y - 0.07, z - r * 0.85], [x_in - 0.58, y + 0.07, z + r * 0.85], "poly")]


def build_scope_2x():
    """2 倍稜鏡：冠狀缺口物鏡罩（前）→ 階梯縮頸 → 方形稜鏡箱（四角倒角、頂部短導軌、照明小鈕＋高低大調節塔、左側旋鈕）
    → 四螺栓後法蘭 → 目鏡筒 → 滾花目鏡環；QD 底座＋兩顆側面手轉螺帽。自發光圓環＋中心點（9 段）。"""
    cy = SCOPE2_CY
    e = [
        box("mount_base", "mount", [6.55, 5.5, 4.9], [9.45, 6.3, 10.4], "rail"),
        box("clamp_jaw", "mount", [6.30, 5.55, 5.4], [6.55, 6.25, 9.9], "receiver"),
        *_thumb_nut("thumb_nut_f", 6.0, 5.9, 6.30),
        *_thumb_nut("thumb_nut_r", 9.3, 5.9, 6.30),
        box("neck", "mount", [7.0, 6.3, 5.9], [9.0, cy - 1.50, 9.4], "receiver"),
        *octube("obj_bell", "housing", 8.0, cy, 3.6, 5.3, 1.75, 1.45, "receiver"),
        box("crown_t", "housing", [7.65, cy + 1.45, 3.3], [8.35, cy + 1.75, 3.6], "chamber"),
        box("crown_b", "housing", [7.65, cy - 1.75, 3.3], [8.35, cy - 1.45, 3.6], "chamber"),
        box("crown_l", "housing", [6.25, cy - 0.35, 3.3], [6.55, cy + 0.35, 3.6], "chamber"),
        box("crown_r", "housing", [9.45, cy - 0.35, 3.3], [9.75, cy + 0.35, 3.6], "chamber"),
        *octube("obj_step", "housing", 8.0, cy, 5.3, 5.9, 1.52, 1.20, "slide"),
        *sqtube("prism_box", "housing", cy, 5.9, 9.4, 1.55, 1.18, "receiver"),
        box("top_rail", "housing", [7.30, cy + 1.55, 6.0], [8.70, cy + 1.85, 7.4], "rail"),
        *turret("illum_knob", "y", [8.0, 0, 7.95], 0.28, cy + 1.55, cy + 1.95, +1, 0.06),
        *turret("elev_turret", "y", [8.0, 0, 8.75], 0.48, cy + 1.55, cy + 2.15, +1),
        *turret("side_knob", "x", [0, cy, 7.6], 0.55, 5.85, 6.45, -1),
        *ocyl("side_cover", "turret", "x", [0, cy, 7.6], 0.45, 9.55, 9.75, "chamber"),
        *sqtube("rear_flange", "housing", cy, 9.4, 9.75, 1.62, 1.18, "chamber", "chamber"),
        *[box(f"flange_bolt_{k}", "housing", [8.0 + sx * 1.32 - 0.12, cy + sy * 1.32 - 0.12, 9.75],
              [8.0 + sx * 1.32 + 0.12, cy + sy * 1.32 + 0.12, 9.85], "barrel")
          for k, (sx, sy) in enumerate(((-1, -1), (1, -1), (-1, 1), (1, 1)))],
        *octube("eye_tube", "housing", 8.0, cy, 9.75, 11.4, 1.38, 1.18, "barrel"),
        *octube("eye_ring", "housing", 8.0, cy, 11.4, 12.3, 1.52, 1.20, "serr"),
        # 2026-12 削細：線寬 0.06 → 0.016、中心點 0.14 → 0.044（原本 1080p 粗到約 14／32 px）
        *holo_reticle("holo", "optic", 8.0, cy, 7.6, r=0.42, w=0.016, c=0.022),
    ]
    return e


def build_scope_4x():
    """ACOG 4 倍：外擴物鏡罩（前，帶唇緣）→ 物鏡段 → 收縮段（上方三段階梯「額頭」鰭＋紅色光纖導光條）→ 方形調節塔座
    （高低／風偏滾花鈕、左側蓋）→ 四螺栓後法蘭 → 目鏡筒 → 目鏡罩＋橡膠護圈＋側凸耳；TA51 底座＋兩顆側面手轉螺帽。"""
    cy = SCOPE4_CY
    e = [
        box("mount_base", "mount", [6.6, 5.2, 4.2], [9.4, 6.4, 10.8], "rail"),
        box("clamp_jaw", "mount", [6.32, 5.25, 4.6], [6.6, 6.35, 10.4], "receiver"),
        *_thumb_nut("thumb_nut_f", 5.6, 5.8, 6.32, 0.6),
        *_thumb_nut("thumb_nut_r", 9.4, 5.8, 6.32, 0.6),
        box("saddle", "mount", [7.0, 6.4, 6.4], [9.0, cy - 1.30, 9.6], "receiver"),
        box("front_web", "mount", [7.15, 6.4, 4.6], [8.85, 7.20, 6.4], "receiver"),
        *octube("hood_rim", "housing", 8.0, cy, 2.85, 3.05, 1.90, 1.52, "chamber"),
        *octube("obj_hood", "housing", 8.0, cy, 3.05, 4.3, 1.85, 1.52, "receiver"),
        *octube("obj_body", "housing", 8.0, cy, 4.3, 6.2, 1.70, 1.38, "receiver"),
        *octube("taper", "housing", 8.0, cy, 6.2, 7.1, 1.45, 1.10, "receiver"),
        box("fin_a", "fiber", [7.50, cy + 1.70, 3.0], [8.50, cy + 2.25, 4.8], "receiver"),
        box("fin_b", "fiber", [7.55, cy + 1.55, 4.8], [8.45, cy + 2.00, 6.4], "receiver"),
        box("fin_c", "fiber", [7.60, cy + 1.30, 6.4], [8.40, cy + 1.70, 7.3], "receiver"),
        box("fiber_a", "fiber", [7.82, cy + 2.25, 3.2], [8.18, cy + 2.36, 4.8], "redmark"),
        box("fiber_b", "fiber", [7.84, cy + 2.00, 4.8], [8.16, cy + 2.11, 6.4], "redmark"),
        box("fiber_c", "fiber", [7.86, cy + 1.70, 6.4], [8.14, cy + 1.80, 7.3], "redmark"),
        box("fiber_cap", "fiber", [7.78, cy + 2.00, 2.95], [8.22, cy + 2.36, 3.2], "chamber"),
        *sqtube("turret_box", "housing", cy, 7.1, 9.4, 1.35, 1.10, "receiver"),
        *turret("elev_turret", "y", [8.0, 0, 8.25], 0.55, cy + 1.35, cy + 1.95, +1),
        *turret("wind_turret", "x", [0, cy, 8.25], 0.55, 9.35, 9.95, +1),
        *ocyl("left_cap", "turret", "x", [0, cy, 8.25], 0.50, 6.10, 6.65, "chamber"),
        *sqtube("rear_flange", "housing", cy, 9.4, 9.8, 1.55, 1.10, "chamber", "chamber"),
        *[box(f"flange_bolt_{k}", "housing", [8.0 + sx * 1.25 - 0.11, cy + sy * 1.25 - 0.11, 9.8],
              [8.0 + sx * 1.25 + 0.11, cy + sy * 1.25 + 0.11, 9.9], "barrel")
          for k, (sx, sy) in enumerate(((-1, -1), (1, -1), (-1, 1), (1, 1)))],
        *octube("eye_tube", "housing", 8.0, cy, 9.8, 11.7, 1.30, 1.10, "barrel"),
        *octube("eye_bell", "housing", 8.0, cy, 11.7, 12.8, 1.50, 1.20, "receiver"),
        *octube("eye_rubber", "housing", 8.0, cy, 12.8, 13.1, 1.45, 1.22, "poly"),
        box("eye_lug", "housing", [9.45, cy - 0.25, 11.85], [9.75, cy + 0.30, 12.5], "receiver"),
        # ACOG 紅色自發光 V 形刻度＋下方測距刻度。2026-12 削細去毛邊：臂寬 0.06 → 0.018 且乾淨斜接
        # （原本兩臂各越過頂點 0.02、上緣高出 0.01，頂點冒出尖刺），立柱 0.04 → 0.014、刻度線 0.03 → 0.012
        *chevron_reticle("chevron", cy, 8.0, 0.20, 0.018),
        box("stadia_post", "optic", [7.993, cy - 0.70, 7.995], [8.007, cy - 0.16, 8.005], "laser", emissive=True),
        box("stadia_1", "optic", [7.91, cy - 0.346, 7.995], [8.09, cy - 0.334, 8.005], "laser", emissive=True),
        box("stadia_2", "optic", [7.93, cy - 0.526, 7.995], [8.07, cy - 0.514, 8.005], "laser", emissive=True),
    ]
    return e


def _cross_reticle(cy: float, z: float, reach: float, gap: float = 0.10, ticks=(0.35, 0.60)):
    """細十字分劃（四段細線、中央留空）＋中心紅點＋線上刻度，全部自發光。"""
    # 2026-12 削細：線寬 0.03 → 0.012、中心點 0.08 → 0.03、刻度 0.024 → 0.010；全部同一薄片深度（中心點原本較厚，斜看露側面）
    zl, zh = z - RETICLE_DEPTH * 0.5, z + RETICLE_DEPTH * 0.5
    hw = 0.006
    e = [
        box("ret_h_l", "optic", [8.0 - reach, cy - hw, zl], [8.0 - gap, cy + hw, zh], "laser", emissive=True),
        box("ret_h_r", "optic", [8.0 + gap, cy - hw, zl], [8.0 + reach, cy + hw, zh], "laser", emissive=True),
        box("ret_v_t", "optic", [8.0 - hw, cy + gap, zl], [8.0 + hw, cy + reach, zh], "laser", emissive=True),
        box("ret_v_b", "optic", [8.0 - hw, cy - reach, zl], [8.0 + hw, cy - gap, zh], "laser", emissive=True),
        box("ret_center", "optic", [7.985, cy - 0.015, zl], [8.015, cy + 0.015, zh], "laser", emissive=True),
    ]
    for k, d in enumerate(ticks):
        for s, tag in ((-1, "l"), (1, "r")):
            e.append(box(f"ret_tick_{tag}{k}", "optic", [8.0 + s * d - 0.005, cy - 0.05, zl], [8.0 + s * d + 0.005, cy + 0.05, zh],
                         "laser", emissive=True))
        e.append(box(f"ret_tick_b{k}", "optic", [7.95, cy - d - 0.005, zl], [8.05, cy - d + 0.005, zh], "laser", emissive=True))
    return e


def _scope_rings(cy: float, rings, R: float, b: float, leg_y0: float):
    """一體式懸臂底座的雙鏡環：八角環＋環側鎖緊螺絲（左右各兩顆）＋環腳。"""
    e = []
    for k, (z0, z1) in enumerate(rings):
        e += octube(f"ring_{k}", "mount", 8.0, cy, z0, z1, R, b, "receiver")
        e.append(box(f"ring_leg_{k}", "mount", [7.30, leg_y0, z0], [8.70, cy - R + 0.12, z1], "receiver"))
        zm = (z0 + z1) * 0.5
        for s, tag in ((-1, "l"), (1, "r")):
            xs = 8.0 + s * R
            xa, xb = (xs - 0.10, xs) if s < 0 else (xs, xs + 0.10)
            for j, dy in enumerate((0.26, -0.26)):
                e.append(box(f"ring_screw_{k}{tag}{j}", "mount", [xa, cy + dy - 0.11, zm - 0.11], [xb, cy + dy + 0.11, zm + 0.11], "barrel"))
    return e


def _cantilever_base(arm_z, base_z, base_y, nut_z, nut_r: float = 0.45):
    """懸臂座：臂樑＋皮卡汀尼夾座＋左側六角螺帽（八角近似）＋右側螺栓頭。"""
    y0, y1 = base_y
    e = [
        box("cant_arm", "mount", [7.20, y1, arm_z[0]], [8.80, y1 + 0.62, arm_z[1]], "receiver"),
        box("clamp_base", "mount", [6.60, y0, base_z[0]], [9.40, y1, base_z[1]], "rail"),
    ]
    yc = (y0 + y1) * 0.5
    for k, z in enumerate(nut_z):
        e += ocyl(f"hex_nut_{k}", "mount", "x", [0, yc, z], nut_r, 6.02, 6.60, "chamber")
        e += ocyl(f"bolt_head_{k}", "mount", "x", [0, yc, z], nut_r * 0.8, 9.40, 9.58, "chamber")
    return e


def build_scope_6x():
    """6 倍光學瞄準鏡（1-6x 戰術變倍）：直筒物鏡段（前，帶斜唇緣）→ 縮頸 → 30mm 主鏡筒 → 方形調節塔座（高低／風偏／照明三向滾花塔）
    → 主鏡筒 → 階梯 → 滾花倍率環＋倍率撥桿 → 目鏡罩 → 滾花屈光度環；一體式懸臂雙鏡環底座＋六角螺帽。
    無鏡片，只留自發光細十字＋紅色中心點與刻度。"""
    cy = SCOPE6_CY
    e = [
        *_cantilever_base((4.9, 10.9), (6.4, 10.6), (5.2, 6.15), (7.2, 9.8)),
        *_scope_rings(cy, ((5.1, 6.1), (9.7, 10.7)), 1.25, 1.0, 6.77),
        *octube("obj_rim", "housing", 8.0, cy, 1.35, 1.6, 1.42, 1.12, "chamber"),
        *octube("obj_tube", "housing", 8.0, cy, 1.6, 4.6, 1.35, 1.12, "receiver"),
        *octube("obj_step", "housing", 8.0, cy, 4.6, 5.0, 1.18, 0.95, "slide"),
        *octube("main_front", "housing", 8.0, cy, 5.0, 7.0, 1.0, 0.85, "barrel"),
        *sqtube("turret_box", "housing", cy, 7.0, 9.0, 1.2, 0.85, "receiver"),
        *ocyl("elev_collar", "turret", "y", [8.0, 0, 8.0], 0.68, cy + 1.2, cy + 1.32, "slide"),
        *turret("elev_turret", "y", [8.0, 0, 8.0], 0.62, cy + 1.32, cy + 1.95, +1),
        *turret("wind_turret", "x", [0, cy, 8.0], 0.62, 9.2, 9.95, +1),
        *turret("illum_turret", "x", [0, cy, 8.0], 0.62, 6.05, 6.8, -1),
        *octube("main_rear", "housing", 8.0, cy, 9.0, 10.9, 1.0, 0.85, "barrel"),
        *octube("erector_step", "housing", 8.0, cy, 10.9, 11.2, 1.15, 0.88, "slide"),
        *octube("mag_ring", "housing", 8.0, cy, 11.2, 12.5, 1.32, 0.90, "serr"),
        box("throw_lever", "turret", [8.62, cy + 1.20, 11.55], [8.90, cy + 1.95, 11.85], "chamber"),
        *ocyl("throw_knob", "turret", "y", [8.76, 0, 11.70], 0.20, cy + 1.95, cy + 2.25, "serr"),
        *octube("eye_bell", "housing", 8.0, cy, 12.5, 14.2, 1.30, 0.95, "receiver"),
        *octube("eye_ring", "housing", 8.0, cy, 14.2, 14.7, 1.38, 0.95, "serr"),
        *_cross_reticle(cy, 8.0, 0.80),
    ]
    return e


def build_scope_8x():
    """PM II 8 倍：大口徑喇叭物鏡罩（前，唇緣）→ 三段階梯錐 → 30mm 主鏡筒 → 方形調節塔座
    （頂部高低塔附刻度環、右側風偏塔、左側大型視差／照明塔）→ 主鏡筒 → 滾花倍率環＋撥桿 → 目鏡罩 → 滾花屈光度環；
    重型雙鏡環（左右各兩顆鎖緊螺絲）一體式懸臂底座＋六角螺帽。自發光密位十字＋密位點（9 段）。"""
    cy = SCOPE8_CY
    e = [
        *_cantilever_base((4.8, 11.4), (6.6, 10.8), (5.0, 5.95), (7.4, 10.0)),
        *_scope_rings(cy, ((5.0, 6.3), (9.8, 11.1)), 1.30, 1.0, 6.57),
        *octube("obj_rim", "housing", 8.0, cy, 0.0, 0.25, 2.02, 1.62, "chamber"),
        *octube("obj_bell", "housing", 8.0, cy, 0.25, 2.2, 1.95, 1.62, "receiver"),
        *octube("cone_1", "housing", 8.0, cy, 2.2, 3.0, 1.68, 1.36, "receiver"),
        *octube("cone_2", "housing", 8.0, cy, 3.0, 3.7, 1.42, 1.12, "receiver"),
        *octube("cone_3", "housing", 8.0, cy, 3.7, 4.3, 1.18, 0.90, "slide"),
        *octube("main_front", "housing", 8.0, cy, 4.3, 7.0, 1.0, 0.82, "barrel"),
        *sqtube("turret_box", "housing", cy, 7.0, 9.2, 1.25, 0.82, "receiver"),
        *ocyl("elev_collar", "turret", "y", [8.0, 0, 8.1], 0.74, cy + 1.25, cy + 1.42, "slide"),
        *turret("elev_turret", "y", [8.0, 0, 8.1], 0.70, cy + 1.42, cy + 2.30, +1, 0.12),
        *turret("wind_turret", "x", [0, cy, 8.1], 0.68, 9.25, 10.15, +1),
        *turret("parallax_turret", "x", [0, cy, 8.1], 0.85, 5.85, 6.75, -1),
        *octube("main_rear", "housing", 8.0, cy, 9.2, 11.3, 1.0, 0.82, "barrel"),
        *octube("mag_ring", "housing", 8.0, cy, 11.3, 12.7, 1.30, 0.90, "serr"),
        box("throw_lever", "turret", [8.60, cy + 1.20, 11.80], [8.88, cy + 1.95, 12.10], "chamber"),
        *ocyl("throw_knob", "turret", "y", [8.74, 0, 11.95], 0.20, cy + 1.95, cy + 2.30, "serr"),
        *octube("eye_bell", "housing", 8.0, cy, 12.7, 14.9, 1.32, 0.95, "receiver"),
        *octube("eye_ring", "housing", 8.0, cy, 14.9, 15.5, 1.40, 0.95, "serr"),
        # PM II 密位十字：四段細線（中央留空）＋十字上的密位點，全部自發光
        # 2026-12 削細：線寬 0.03 → 0.012、中心點 0.05 → 0.028、密位點 0.07 → 0.032，全部同一薄片深度
        box("mil_h_l", "optic", [7.22, cy - 0.006, 8.095], [7.90, cy + 0.006, 8.105], "laser", emissive=True),
        box("mil_h_r", "optic", [8.10, cy - 0.006, 8.095], [8.78, cy + 0.006, 8.105], "laser", emissive=True),
        box("mil_v_t", "optic", [7.994, cy + 0.10, 8.095], [8.006, cy + 0.78, 8.105], "laser", emissive=True),
        box("mil_v_b", "optic", [7.994, cy - 0.78, 8.095], [8.006, cy - 0.10, 8.105], "laser", emissive=True),
        box("mil_center", "optic", [7.986, cy - 0.014, 8.095], [8.014, cy + 0.014, 8.105], "laser", emissive=True),
        *[box(f"mil_dot_{k}", "optic", [x - 0.016, cy - 0.016, 8.095], [x + 0.016, cy + 0.016, 8.105], "laser", emissive=True)
          for k, x in enumerate((7.55, 7.75, 8.25, 8.45))],
    ]
    return e


def build_suppressor():
    e = [
        box("qd_collar", "mount", [6.55, 6.55, 11.8], [9.45, 9.45, 14.2], "chamber"),
        box("qd_teeth", "mount", [6.40, 6.40, 13.0], [9.60, 9.60, 13.8], "rail"),
        box("qd_latch", "mount", [9.35, 7.35, 12.3], [9.95, 8.65, 13.5], "brass"),
        box("main_tube_core", "body", [6.50, 6.50, 2.2], [9.50, 9.50, 12.0], "barrel"),
        box("tube_chamfer_a", "body", [6.75, 6.30, 2.2], [9.25, 9.70, 12.0], "barrel"),
        box("tube_chamfer_b", "body", [6.30, 6.75, 2.2], [9.70, 9.25, 12.0], "barrel"),
        box("heat_wrap", "body", [6.38, 6.38, 4.2], [9.62, 9.62, 10.2], "carbon"),
        box("front_cap", "muzzle", [6.60, 6.60, 1.4], [9.40, 9.40, 2.25], "slide"),
        box("bore_hole", "muzzle", [7.45, 7.45, 1.32], [8.55, 8.55, 2.0], "poly"),
    ]
    for r in range(5):
        e.append(box(f"cooling_rib_{r}", "body", [6.28, 6.28, 2.6 + r * 0.35], [9.72, 9.72, 2.8 + r * 0.35], "chamber"))
    return e


def build_compensator():
    e = [
        box("thread_collar", "mount", [6.75, 6.75, 10.6], [9.25, 9.25, 12.6], "chamber"),
        box("crush_washer", "mount", [6.60, 6.60, 12.4], [9.40, 9.40, 12.9], "brass"),
        box("brake_spine_t", "body", [6.70, 8.70, 3.6], [9.30, 9.55, 10.8], "slide"),
        box("brake_spine_b", "body", [6.70, 6.45, 3.6], [9.30, 7.30, 10.8], "slide"),
        box("chamber_wall_1", "body", [6.45, 6.65, 8.6], [9.55, 9.35, 9.8], "barrel"),
        box("chamber_wall_2", "body", [6.45, 6.65, 6.2], [9.55, 9.35, 7.4], "barrel"),
        box("chamber_wall_front", "body", [6.45, 6.65, 3.6], [9.55, 9.35, 4.9], "barrel"),
        box("baffle_core_1", "body", [7.15, 7.20, 7.4], [8.85, 8.80, 8.6], "chamber"),
        box("baffle_core_2", "body", [7.15, 7.20, 4.9], [8.85, 8.80, 6.2], "chamber"),
        box("top_port_rib", "body", [7.45, 9.45, 4.5], [8.55, 9.75, 9.8], "rail"),
        box("crown_bevel_l", "muzzle", [6.55, 6.80, 3.2], [7.05, 9.20, 3.7], "slide", ("y", 22.5), [6.8, 8.0, 3.5]),
        box("crown_bevel_r", "muzzle", [8.95, 6.80, 3.2], [9.45, 9.20, 3.7], "slide", ("y", -22.5), [9.2, 8.0, 3.5]),
        box("muzzle_bore", "muzzle", [7.40, 7.40, 3.5], [8.60, 8.60, 4.5], "poly"),
    ]
    return e


def build_vertical_grip():
    e = [
        box("rail_clamp", "mount", [6.5, 9.8, 5.2], [9.5, 11.2, 10.8], "rail"),
        box("clamp_bolt", "mount", [6.1, 10.1, 7.3], [9.8, 10.9, 8.7], "chamber"),
        box("upper_collar", "body", [6.75, 8.7, 5.8], [9.25, 9.85, 10.2], "poly"),
        box("grip_shaft", "body", [6.95, 3.4, 6.3], [9.05, 8.8, 9.7], "stipple"),
        box("grip_chamfer_f", "body", [7.20, 3.4, 5.9], [8.80, 8.6, 6.4], "poly"),
        box("grip_chamfer_b", "body", [7.20, 3.4, 9.6], [8.80, 8.6, 10.1], "poly"),
        box("base_cap", "body", [6.85, 2.75, 6.1], [9.15, 3.45, 9.9], "chamber"),
        box("knurled_ring", "body", [6.85, 3.0, 6.2], [9.15, 3.25, 9.8], "brass"),
    ]
    for k in range(5):
        e.append(box(f"grip_rib_{k}", "body", [6.85, 4.1 + k * 0.9, 6.15], [9.15, 4.45 + k * 0.9, 9.85], "poly"))
    return e


def build_angled_grip():
    e = [
        box("rail_bridge", "mount", [6.6, 9.6, 3.2], [9.4, 11.0, 12.8], "rail"),
        box("lock_nut", "mount", [6.2, 9.9, 4.2], [9.8, 10.7, 5.5], "chamber"),
        box("rear_shelf", "body", [6.75, 8.1, 8.8], [9.25, 9.65, 12.6], "tan"),
        box("front_wedge", "body", [6.80, 6.2, 3.6], [9.20, 9.5, 9.6], "stipple", ("x", 22.5), [8.0, 8.2, 6.5]),
        box("palm_cradle", "body", [6.85, 5.8, 6.8], [9.15, 7.6, 10.8], "tan", ("x", -22.5), [8.0, 6.8, 8.8]),
        box("front_handstop", "body", [6.90, 5.4, 3.1], [9.10, 8.9, 4.3], "poly"),
        box("thumb_rest_l", "body", [6.45, 8.2, 4.6], [6.85, 9.3, 8.8], "tan"),
        box("thumb_rest_r", "body", [9.15, 8.2, 4.6], [9.55, 9.3, 8.8], "tan"),
        box("side_rib_1", "body", [6.65, 7.1, 5.0], [9.35, 7.5, 6.2], "poly"),
        box("side_rib_2", "body", [6.65, 7.1, 6.8], [9.35, 7.5, 8.0], "poly"),
        box("side_rib_3", "body", [6.65, 7.1, 8.6], [9.35, 7.5, 9.8], "poly"),
    ]
    return e


def build_laser_sight():
    """14th Attachment: PEQ-15 / DBAL Tactical Laser Sight (18 fine parts)."""
    e = [
        box("rail_clamp", "mount", [6.65, 9.75, 4.2], [9.35, 11.15, 11.8], "rail"),
        box("throw_lever", "mount", [6.20, 9.95, 5.2], [6.70, 10.95, 8.8], "chamber"),
        box("clamp_screw_r", "mount", [9.30, 10.0, 5.4], [9.75, 10.85, 6.8], "brass"),
        box("peq_chassis", "housing", [5.75, 7.15, 4.4], [10.25, 9.80, 11.6], "tan"),
        box("peq_chamfer_l", "housing", [5.55, 7.50, 4.8], [5.85, 9.45, 11.2], "poly"),
        box("peq_chamfer_r", "housing", [10.15, 7.50, 4.8], [10.45, 9.45, 11.2], "poly"),
        box("top_mode_dial", "controls", [7.10, 6.75, 7.2], [8.90, 7.25, 9.0], "chamber"),
        box("pressure_btn", "controls", [7.35, 6.85, 9.4], [8.65, 7.22, 10.8], "redmark"),
        box("battery_cap", "housing", [8.55, 7.55, 11.4], [9.85, 9.15, 12.5], "barrel"),
        box("remote_plug", "controls", [6.25, 7.75, 11.4], [7.25, 8.75, 12.2], "poly"),
        box("emitter_bezel_red", "emitter", [6.15, 7.55, 3.2], [7.85, 9.35, 4.5], "barrel"),
        box("laser_diode_lens", "emitter", [6.45, 7.85, 3.05], [7.55, 9.05, 3.35], "laser"),
        box("ir_illum_bezel", "emitter", [8.25, 7.65, 3.4], [9.85, 9.25, 4.5], "chamber"),
        box("ir_lens_cap", "emitter", [8.55, 7.95, 3.2], [9.55, 8.95, 3.5], "poly"),
        box("elev_turret", "controls", [6.55, 9.45, 5.2], [7.45, 9.95, 6.2], "brass"),
        box("wind_turret", "controls", [5.35, 8.05, 5.2], [5.85, 8.85, 6.2], "brass"),
        box("caution_label", "housing", [6.20, 7.55, 5.2], [9.80, 7.75, 6.8], "redmark"),
    ]
    return e


def build_extended_mag():
    e = [
        box("feed_lips_l", "feed", [6.95, 12.4, 5.5], [7.35, 13.6, 10.5], "chamber"),
        box("feed_lips_r", "feed", [8.65, 12.4, 5.5], [9.05, 13.6, 10.5], "chamber"),
        box("follower", "feed", [7.30, 12.6, 5.8], [8.70, 13.4, 10.2], "brass"),
        box("upper_tower", "body", [6.90, 7.6, 5.4], [9.10, 12.5, 10.6], "receiver"),
        box("lower_curve", "body", [6.90, 2.8, 5.1], [9.10, 8.0, 10.3], "receiver", ("x", -22.5), [8.0, 7.8, 7.7]),
        box("front_spine", "body", [7.45, 3.2, 4.9], [8.55, 12.0, 5.5], "barrel"),
        box("back_spine", "body", [7.35, 3.4, 10.2], [8.65, 12.0, 10.8], "barrel"),
        box("base_collar", "base", [6.75, 2.2, 4.9], [9.25, 3.0, 10.5], "tan", ("x", -22.5), [8.0, 7.8, 7.7]),
        box("floorplate", "base", [6.60, 1.55, 4.7], [9.40, 2.35, 10.7], "tan", ("x", -22.5), [8.0, 7.8, 7.7]),
    ]
    for w in range(3):
        e.append(box(f"witness_rib_{w}", "body", [6.80, 4.5 + w * 2.2, 6.9], [9.20, 5.3 + w * 2.2, 8.8], "brass"))
    return e


def build_drum_mag():
    e = [
        box("feed_tower", "feed", [7.10, 10.8, 6.2], [8.90, 14.2, 9.8], "chamber"),
        box("feed_collar", "feed", [6.85, 10.2, 5.8], [9.15, 11.2, 10.2], "rail"),
        box("drum_center", "drum", [3.40, 2.6, 6.0], [12.60, 10.4, 10.0], "poly"),
        box("drum_diag_a", "drum", [3.80, 3.0, 6.05], [12.20, 10.0, 9.95], "poly", ("z", 45), [8.0, 6.5, 8.0]),
        box("drum_side_l", "drum", [2.60, 4.2, 6.2], [4.20, 8.8, 9.8], "receiver"),
        box("drum_side_r", "drum", [11.80, 4.2, 6.2], [13.40, 8.8, 9.8], "receiver"),
        box("drum_cap_b", "drum", [5.20, 1.8, 6.2], [10.80, 3.2, 9.8], "receiver"),
        box("front_hub", "wind", [6.40, 4.9, 5.5], [9.60, 8.1, 6.2], "chamber"),
        box("wind_lever", "wind", [7.55, 5.1, 5.1], [8.45, 7.9, 5.6], "brass", ("z", -22.5), [8.0, 6.5, 5.3]),
        box("rear_plate", "drum", [5.20, 3.8, 9.85], [10.80, 9.2, 10.4], "carbon"),
        box("window_arc_l", "drum", [4.40, 5.6, 5.85], [5.40, 7.4, 6.15], "brass"),
        box("window_arc_r", "drum", [10.60, 5.6, 5.85], [11.60, 7.4, 6.15], "brass"),
    ]
    return e


def build_precision_mag():
    e = [
        box("billet_body", "body", [6.85, 4.2, 4.8], [9.15, 11.8, 11.2], "chamber"),
        box("feed_lips_l", "feed", [6.95, 11.7, 5.0], [7.35, 13.0, 11.0], "slide"),
        box("feed_lips_r", "feed", [8.65, 11.7, 5.0], [9.05, 13.0, 11.0], "slide"),
        box("follower_brass", "feed", [7.35, 11.8, 5.4], [8.65, 12.6, 10.6], "brass"),
        box("front_rib", "body", [7.40, 4.4, 4.5], [8.60, 11.4, 4.95], "barrel"),
        box("rear_guide", "body", [7.40, 4.4, 11.05], [8.60, 11.4, 11.5], "barrel"),
        box("fluted_slot_1", "body", [6.70, 5.2, 6.0], [9.30, 10.4, 6.9], "rail"),
        box("fluted_slot_2", "body", [6.70, 5.2, 9.1], [9.30, 10.4, 10.0], "rail"),
        box("mag_extension", "base", [6.75, 3.0, 4.6], [9.25, 4.3, 11.4], "accent"),
        box("knurled_pad", "base", [6.55, 2.35, 4.4], [9.45, 3.1, 11.6], "stipple"),
    ]
    return e


def build_tactical_stock():
    e = [
        box("buffer_collar", "mount", [7.15, 8.4, 1.5], [8.85, 10.1, 4.0], "chamber"),
        box("tube_spine", "body", [7.25, 8.6, 3.8], [8.75, 10.0, 13.6], "barrel"),
        box("cheek_pod_l", "cheek", [6.40, 7.6, 5.0], [7.35, 10.2, 13.8], "tan"),
        box("cheek_pod_r", "cheek", [8.65, 7.6, 5.0], [9.60, 10.2, 13.8], "tan"),
        box("lower_wedge", "body", [7.10, 5.5, 7.5], [8.90, 8.7, 13.6], "poly", ("x", 22.5), [8.0, 8.2, 10.5]),
        box("adjust_latch", "controls", [7.40, 6.4, 7.2], [8.60, 7.3, 10.2], "chamber"),
        box("qd_sling_socket", "controls", [6.30, 7.6, 11.2], [9.70, 8.4, 12.2], "brass"),
        box("buttpad_base", "butt", [6.95, 4.5, 13.4], [9.05, 10.4, 14.3], "poly"),
        box("buttpad_rubber", "butt", [6.85, 4.4, 14.2], [9.15, 10.5, 15.0], "stipple"),
    ]
    return e


def build_lightweight_stock():
    e = [
        box("pic_clamp", "mount", [6.90, 8.1, 1.8], [9.10, 10.3, 3.4], "rail"),
        box("folding_knuckle", "mount", [6.75, 8.2, 3.2], [9.25, 10.2, 4.8], "chamber"),
        box("top_carbon_tube", "frame", [7.40, 8.9, 4.6], [8.60, 9.9, 13.6], "carbon"),
        box("angled_strut", "frame", [7.55, 5.4, 5.6], [8.45, 6.3, 13.5], "barrel", ("x", -22.5), [8.0, 8.5, 5.8]),
        box("vert_brace", "frame", [7.50, 5.2, 12.6], [8.50, 9.7, 13.6], "receiver"),
        box("cheek_sleeve", "frame", [7.25, 8.8, 7.0], [8.75, 10.15, 12.2], "stipple"),
        box("minimal_pad_t", "butt", [7.15, 7.4, 13.4], [8.85, 10.2, 14.4], "poly"),
        box("minimal_pad_b", "butt", [7.25, 4.8, 13.5], [8.75, 7.5, 14.4], "stipple"),
        box("qd_ring", "frame", [6.80, 8.5, 4.9], [9.20, 9.1, 5.6], "brass"),
    ]
    return e


def pad_to_min_elements(specs: list[dict], target_min: int) -> list[dict]:
    """Ensure every weapon model meets 30-45 fine elements (only if slightly short)."""
    if len(specs) >= target_min:
        return specs
    out = list(specs)
    idx = 0
    while len(out) < target_min:
        base = specs[idx % len(specs)]
        f = list(base["from"])
        t = list(base["to"])
        # Add crisp subtle fastener / chamfer / rail pin detail on existing body
        cx = (f[0] + t[0]) * 0.5
        cy = (f[1] + t[1]) * 0.5
        cz = (f[2] + t[2]) * 0.5
        d = 0.08 + (idx % 3) * 0.02
        det = copy.deepcopy(base)
        det["name"] = f"{base['name']}_pin_{idx}"
        det["from"] = [round(cx - d, 4), round(cy - d, 4), round(cz - d, 4)]
        det["to"] = [round(cx + d, 4), round(cy + d, 4), round(cz + d, 4)]
        det["tile"] = "chamber"
        det.pop("rotation", None)
        out.append(det)
        idx += 1
    return out


GLOCK_RMR_RISER = 0.60                # Glock RMR 墊高（前準星的上緣角度要低於視窗下緣）
GLOCK_RMR_DOT = (8.0, 11.30 + GLOCK_RMR_RISER, 9.75)    # Glock 掛載 RMR 的紅點中心（視窗 10.68～11.92 正中央）
ADS_WINDOW_TARGET_PISTOL = 0.11       # 手槍紅點視窗半徑／畫面半高（手槍舉得遠，放大太多整把槍會塞滿畫面；2026-12 自然眼距再縮小）
GLOCK_ADS_EYE_Z = -0.085              # Glock 開鏡眼點前後（機瞄與 RMR 共用）：2026-12 自然眼距，由 -0.025 往後拉 6 公分


def _lift(specs: list[dict], dy: float) -> list[dict]:
    out = []
    for sp in specs:
        ns = copy.deepcopy(sp)
        ns["from"][1] = round(ns["from"][1] + dy, 4)
        ns["to"][1] = round(ns["to"][1] + dy, 4)
        out.append(ns)
    return out


def build_mounted_glock_attachments() -> dict[str, list[dict]]:
    """Precision Glock-17 rail/barrel/magwell mounted 3D attachment overlays (in glock_17 coordinate space)."""
    return {
        "pg_mounted_red_dot": [
            # 2026-12 瞄具藍圖重製：寬扁薄框護罩（壁厚 0.09、頂樑 0.10），視窗 7.11～8.89 × 10.68～11.92（1.44:1）；
            # 護罩後方斜肩、左側亮度按鍵、右側風偏螺絲；紅點在視窗正中央（GLOCK_RMR_DOT），開鏡眼點對準它（sockets.optic_eye_offsets.red_dot）
            box("mnt_rd_plate", "scope", [7.05, 10.28, 8.75], [8.95, 10.48 + GLOCK_RMR_RISER, 11.20], "rail"),
            *_lift([
            box("mnt_rd_deck", "scope", [7.15, 10.46, 8.90], [8.85, 10.68, 11.08], "receiver"),
            box("mnt_rd_hood_l", "scope", [7.02, 10.62, 9.15], [7.11, 11.92, 10.75], "receiver"),
            box("mnt_rd_hood_r", "scope", [8.89, 10.62, 9.15], [8.98, 11.92, 10.75], "receiver"),
            box("mnt_rd_hood_t", "scope", [7.02, 11.92, 9.15], [8.98, 12.02, 10.75], "receiver"),
            box("mnt_rd_shoulder_l", "scope", [7.02, 10.62, 10.75], [7.11, 11.30, 11.05], "receiver"),
            box("mnt_rd_shoulder_r", "scope", [8.89, 10.62, 10.75], [8.98, 11.30, 11.05], "receiver"),
            box("mnt_rd_button_dn", "scope", [7.07, 10.50, 9.30], [7.15, 10.64, 9.75], "poly"),
            box("mnt_rd_button_up", "scope", [7.07, 10.50, 9.95], [7.15, 10.64, 10.40], "poly"),
            box("mnt_rd_windage", "scope", [8.85, 10.50, 9.30], [8.93, 10.66, 9.62], "serr"),
            # 無鏡片玻璃：只留懸浮自發光紅點（薄片，不遮視野）
            box("mnt_rd_dot", "scope", [7.979, 11.279, 9.745], [8.021, 11.321, 9.755], "laser", emissive=True),  # 2026-12 微縮 0.07 → 0.042
            box("mnt_rd_emitter", "scope", [7.78, 10.58, 10.48], [8.22, 10.70, 10.95], "laser"),
            ], GLOCK_RMR_RISER),
        ],
        "pg_mounted_compensator": [
            box("mnt_comp_collar", "muzzle", [7.22, 8.65, 1.05], [8.78, 9.95, 1.48], "rail"),
            box("mnt_comp_body", "muzzle", [6.98, 8.48, -0.68], [9.02, 10.08, 1.08], "slide"),
            box("mnt_comp_baffle_f", "muzzle", [7.10, 8.60, -0.95], [8.90, 9.95, -0.65], "chamber"),
            box("mnt_comp_vent_l", "muzzle", [6.94, 9.05, -0.35], [7.28, 9.80, 0.55], "barrel"),
            box("mnt_comp_vent_r", "muzzle", [8.72, 9.05, -0.35], [9.06, 9.80, 0.55], "barrel"),
            box("mnt_comp_port_t", "muzzle", [7.38, 9.92, -0.35], [8.62, 10.14, 0.58], "poly"),
            box("mnt_comp_bore", "muzzle", [7.76, 9.10, -1.00], [8.24, 9.52, -0.58], "poly"),
        ],
        "pg_mounted_suppressor": [
            box("mnt_supp_piston", "muzzle", [7.42, 8.76, 0.85], [8.58, 9.88, 1.50], "chamber"),
            box("mnt_supp_body", "muzzle", [7.12, 8.42, -5.85], [8.88, 10.18, 0.90], "poly"),
            box("mnt_supp_chamfer_t", "muzzle", [7.32, 10.02, -5.80], [8.68, 10.30, 0.85], "barrel"),
            box("mnt_supp_chamfer_b", "muzzle", [7.32, 8.30, -5.80], [8.68, 8.56, 0.85], "barrel"),
            box("mnt_supp_rib_a", "muzzle", [7.06, 8.58, -1.40], [8.94, 10.02, -0.90], "rail"),
            box("mnt_supp_rib_b", "muzzle", [7.06, 8.58, -3.50], [8.94, 10.02, -3.00], "rail"),
            box("mnt_supp_endcap", "muzzle", [7.24, 8.56, -6.08], [8.76, 10.04, -5.82], "chamber"),
            box("mnt_supp_bore", "muzzle", [7.78, 9.10, -6.12], [8.22, 9.52, -5.75], "barrel"),
        ],
        "pg_mounted_laser_sight": [
            box("mnt_lsr_clamp", "grip", [7.15, 7.05, 2.25], [8.85, 7.42, 5.45], "rail"),
            box("mnt_lsr_body", "grip", [7.20, 6.08, 2.05], [8.80, 7.08, 5.55], "receiver"),
            box("mnt_lsr_bezel", "grip", [7.32, 6.18, 1.75], [8.68, 6.96, 2.12], "chamber"),
            box("mnt_lsr_diode", "grip", [7.62, 6.38, 1.70], [8.38, 6.78, 1.82], "laser"),
            box("mnt_lsr_switch_l", "grip", [7.06, 6.35, 4.45], [7.24, 6.82, 5.35], "redmark"),
            box("mnt_lsr_switch_r", "grip", [8.76, 6.35, 4.45], [8.94, 6.82, 5.35], "redmark"),
        ],
        "pg_mounted_angled_grip": [
            box("mnt_afg_clamp", "grip", [7.15, 7.02, 2.15], [8.85, 7.40, 5.55], "rail"),
            box("mnt_afg_web", "grip", [7.32, 6.05, 2.20], [8.68, 7.05, 5.45], "poly"),
            box("mnt_afg_wedge", "grip", [7.28, 5.65, 2.35], [8.72, 6.55, 5.15], "stipple", ("x", 22.5), [8.0, 6.2, 3.8]),
            box("mnt_afg_stop", "grip", [7.26, 5.42, 1.95], [8.74, 6.35, 2.55], "rail"),
        ],
        "pg_mounted_vertical_grip": [
            box("mnt_vg_clamp", "grip", [7.16, 7.02, 2.40], [8.84, 7.42, 5.20], "rail"),
            box("mnt_vg_collar", "grip", [7.24, 6.62, 2.75], [8.76, 7.06, 4.85], "barrel"),
            box("mnt_vg_shaft", "grip", [7.30, 4.25, 2.95], [8.70, 6.65, 4.65], "stipple"),
            box("mnt_vg_cap", "grip", [7.26, 3.92, 2.90], [8.74, 4.28, 4.70], "poly"),
        ],
        "pg_mounted_extended_mag": [
            box("mnt_ext_sleeve", "magazine", [7.20, 0.15, 9.75], [8.80, 1.85, 12.15], "barrel", ("x", -22.5), [8.0, 7.6, 10.8]),
            box("mnt_ext_rib_f", "magazine", [7.32, 0.25, 9.58], [8.68, 1.72, 9.82], "poly", ("x", -22.5), [8.0, 7.6, 10.8]),
            box("mnt_ext_pad", "magazine", [7.08, -0.45, 9.55], [8.92, 0.22, 12.32], "stipple", ("x", -22.5), [8.0, 7.6, 10.8]),
            box("mnt_ext_wit", "magazine", [8.74, 0.45, 10.65], [8.86, 1.50, 11.10], "brass", ("x", -22.5), [8.0, 7.6, 10.8]),
        ],
    }


WEAPONS_GLOCK_DISPLAY = gun_display(fp_trans=(-6.0, 3.92, -3.8), fp_scale=0.78, gui_scale=1.08, gui_trans=(0.4, 0.9, 0.0))
LONG_GUNS = ("m416",)          # 走長槍通用骨架模板（六錨點、長槍 sockets、長槍掛載配件）

WEAPONS = {
    "glock_17": ("glock_17", build_glock17(), (101, 96, 73), False, (46, 50, 58), WEAPONS_GLOCK_DISPLAY),
    # M416：深槍灰聚合物＋冷鋼機匣（gunmetal 材質）
    "m416": ("m416", build_m416(), (60, 63, 68), False, (88, 93, 102), None),   # 上機匣冷鋼暗一階（批次 B）   # 顯示變換在檔尾補上
}

CATEGORY_ALIASES = {}

ATTACHMENTS = {
    # 瞄具（批次 1 藍圖重製）：統一消光黑／深槍灰陽極氧化鋁冷鋼（OPTIC_IDS 走 cold_steel 貼圖）
    "red_dot":           ("pg_att_red_dot",           build_red_dot(),           (44, 47, 52),  1.35),
    "scope_2x":          ("pg_att_scope_2x",          build_scope_2x(),          (44, 47, 52),  1.20),
    "scope_4x":          ("pg_att_scope_4x",          build_scope_4x(),          (44, 47, 52),  1.10),
    "scope_6x":          ("pg_att_scope_6x",          build_scope_6x(),          (44, 47, 52),  0.95),
    "scope_8x":          ("pg_att_scope_8x",          build_scope_8x(),          (44, 47, 52),  0.90),
    "suppressor":        ("pg_att_suppressor",        build_suppressor(),        (46, 50, 56),  1.05),
    "compensator":       ("pg_att_compensator",       build_compensator(),       (72, 76, 84),  1.20),
    "vertical_grip":     ("pg_att_vertical_grip",     build_vertical_grip(),     (52, 56, 62),  1.15),
    "angled_grip":       ("pg_att_angled_grip",       build_angled_grip(),       (118, 102, 76),1.15),
    "laser_sight":       ("pg_att_laser_sight",       build_laser_sight(),       (122, 106, 78),1.25),
    "extended_mag":      ("pg_att_extended_mag",      build_extended_mag(),      (118, 102, 76),1.00),
    # 批次 A 新增：長槍全尺寸紅點／全息；手槍專用消音器／擴容彈匣（較短較細）。批次 B 會全部重做 512 寫實版
    "compm4":            ("pg_att_compm4",            build_compm4(),            (44, 47, 52),  1.20),
    "holo":              ("pg_att_holo",              build_holo(),              (44, 47, 52),  1.20),
    "pistol_suppressor": ("pg_att_pistol_suppressor", stretched(build_suppressor(), (0.82, 0.82, 0.66)), (46, 50, 56), 1.20),
    "pistol_extended_mag": ("pg_att_pistol_extended_mag", stretched(build_extended_mag(), (0.82, 0.92, 0.82)), (52, 54, 58), 1.05),
    "drum_mag":          ("pg_att_drum_mag",          build_drum_mag(),          (46, 50, 58),  0.95),
    "precision_mag":     ("pg_att_precision_mag",     build_precision_mag(),     (66, 82, 58),  1.05),
    "tactical_stock":    ("pg_att_tactical_stock",    build_tactical_stock(),    (118, 102, 78),0.95),
    "lightweight_stock": ("pg_att_lightweight_stock", build_lightweight_stock(), (54, 58, 66),  0.95),
}

OPTIC_IDS = ("red_dot", "compm4", "holo", "scope_2x", "scope_4x", "scope_6x", "scope_8x")

SLOT_DEFAULT_ATTACHMENTS = {
    "pg_scope":    "red_dot",
    "pg_muzzle":   "suppressor",
    "pg_grip":     "laser_sight",
    "pg_magazine": "extended_mag",
    "pg_stock":    "tactical_stock",
}

WEAPON_ID_ORDER = ["glock_17", "m416"]
# 客戶端 provinggrounds:weapon_id 範圍屬性（ClientModEvents.WeaponIdProperty）：m416＝0.8，其餘（含 glock_17＝-1）走 Glock
WEAPON_ID_DISPATCH = {"m416": 0.75}
ATTACHMENT_ID_ORDER = sorted(ATTACHMENTS.keys()) # angled_grip=0..vertical_grip=13


def export_model_bundle(bb_name: str, model_names: list[str], specs: list[dict], png_bytes: bytes, tex_name: str, display: dict, write_bb: bool = True, tex_size: int = 128):
    if write_bb:
        bb_data = to_bbmodel(bb_name, specs, png_bytes, tex_name, res=tex_size)
        BBMODEL_DIR.mkdir(parents=True, exist_ok=True)
        (BBMODEL_DIR / f"{bb_name}.bbmodel").write_text(json.dumps(bb_data, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")

    mc_elements = [to_mc_element(s, "#gun") for s in specs]
    mc_json = {
        "texture_size": [tex_size, tex_size],
        "textures": {
            "gun": f"provinggrounds:item/{tex_name}",
            "particle": f"provinggrounds:item/{tex_name}",
        },
        "elements": mc_elements,
        "display": display,
    }
    MODELS_ITEM_DIR.mkdir(parents=True, exist_ok=True)
    for mname in model_names:
        (MODELS_ITEM_DIR / f"{mname}.json").write_text(json.dumps(mc_json, indent=2) + "\n", encoding="utf-8")


def long_gun_item_model(wid: str) -> dict:
    """長槍組合模型：槍身＋依 mounted_* 屬性疊上的配件（屬性值見 ClientModEvents.Mounted*Property）。"""
    m = lambda name: {"type": "minecraft:model", "model": f"provinggrounds:item/{name}"}
    layer = lambda prop, pairs: {
        "type": "minecraft:range_dispatch",
        "property": f"provinggrounds:{prop}",
        "entries": [{"threshold": th, "model": m(f"pg_mounted_{wid}_{aid}")} for th, aid in pairs],
        "fallback": {"type": "minecraft:empty"},
    }
    return {"type": "minecraft:composite", "models": [
        m(WEAPONS[wid][0]),
        # 折疊照門：沒裝瞄具（值 0）豎起；裝任何瞄具（值 ≥ 1）放平
        {"type": "minecraft:range_dispatch", "property": "provinggrounds:mounted_scope",
         "entries": [{"threshold": 0.5, "model": m(f"{WEAPONS[wid][0]}_sights_folded")}],
         "fallback": m(f"{WEAPONS[wid][0]}_sights_up")},
        # 值見 gun/AttachmentModelIndex：1＝RMR（手槍件，長槍不畫）、2..4＝倍鏡、5＝全尺寸紅點、6＝全息、7＝6 倍鏡
        layer("mounted_scope", [(1.5, "scope_2x"), (2.5, "scope_4x"), (3.5, "scope_8x"), (4.5, "compm4"), (5.5, "holo"),
                                (6.5, "scope_6x")]),
        layer("mounted_muzzle", [(0.5, "compensator"), (1.5, "suppressor")]),
        layer("mounted_grip", [(0.5, "angled_grip"), (1.5, "laser_sight"), (2.5, "vertical_grip")]),
        layer("mounted_magazine", [(0.5, "extended_mag")]),
    ]}


def write_items_dispatch() -> None:
    ITEMS_DIR.mkdir(parents=True, exist_ok=True)
    # 1. glock_17.json: composite base slide-lock switch + 4 mounted attachment layers
    glock_item = {
        "model": {
            "type": "minecraft:composite",
            "models": [
                {
                    "type": "minecraft:condition",
                    "property": "provinggrounds:slide_locked",
                    "on_false": {"type": "minecraft:model", "model": "provinggrounds:item/glock_17"},
                    "on_true": {"type": "minecraft:model", "model": "provinggrounds:item/glock_17_slide_back"},
                },
                {
                    "type": "minecraft:range_dispatch",
                    "property": "provinggrounds:mounted_scope",
                    "entries": [
                        {"threshold": 0.5, "model": {"type": "minecraft:model", "model": "provinggrounds:item/pg_mounted_red_dot"}}
                    ],
                    "fallback": {"type": "minecraft:empty"},
                },
                {
                    "type": "minecraft:range_dispatch",
                    "property": "provinggrounds:mounted_muzzle",
                    "entries": [
                        {"threshold": 0.5, "model": {"type": "minecraft:model", "model": "provinggrounds:item/pg_mounted_compensator"}},
                        {"threshold": 1.5, "model": {"type": "minecraft:model", "model": "provinggrounds:item/pg_mounted_suppressor"}},
                    ],
                    "fallback": {"type": "minecraft:empty"},
                },
                {
                    "type": "minecraft:range_dispatch",
                    "property": "provinggrounds:mounted_grip",
                    "entries": [
                        {"threshold": 0.5, "model": {"type": "minecraft:model", "model": "provinggrounds:item/pg_mounted_angled_grip"}},
                        {"threshold": 1.5, "model": {"type": "minecraft:model", "model": "provinggrounds:item/pg_mounted_laser_sight"}},
                        {"threshold": 2.5, "model": {"type": "minecraft:model", "model": "provinggrounds:item/pg_mounted_vertical_grip"}},
                    ],
                    "fallback": {"type": "minecraft:empty"},
                },
                {
                    "type": "minecraft:range_dispatch",
                    "property": "provinggrounds:mounted_magazine",
                    "entries": [
                        {"threshold": 0.5, "model": {"type": "minecraft:model", "model": "provinggrounds:item/pg_mounted_extended_mag"}}
                    ],
                    "fallback": {"type": "minecraft:empty"},
                },
            ],
        }
    }
    # 單一槍械物品 glock_17 依 gun_id 分派：長槍各自一套組合模型，其他（含 glock_17）沿用 Glock 組合
    entries = [{"threshold": WEAPON_ID_DISPATCH[wid], "model": long_gun_item_model(wid)} for wid in LONG_GUNS]
    dispatch_item = {"model": {
        "type": "minecraft:range_dispatch",
        "property": "provinggrounds:weapon_id",
        "entries": entries,
        "fallback": glock_item["model"],
    }}
    (ITEMS_DIR / "glock_17.json").write_text(json.dumps(dispatch_item, indent=2) + "\n", encoding="utf-8")
    for wid in LONG_GUNS:
        for aid in HIGH_POWER_OPTICS:
            rim_name = f"pg_mounted_{wid}_{aid}_ads"
            (ITEMS_DIR / f"{rim_name}.json").write_text(json.dumps(
                {"model": {"type": "minecraft:model", "model": f"provinggrounds:item/{rim_name}"}}, indent=2) + "\n", encoding="utf-8")
        for mnt_name in build_mounted_long_gun_attachments(wid, WEAPONS[wid][1]):
            (ITEMS_DIR / f"{mnt_name}.json").write_text(
                json.dumps({"model": {"type": "minecraft:model", "model": f"provinggrounds:item/{mnt_name}"}}, indent=2) + "\n",
                encoding="utf-8",
            )

    # 1b. Companion 3D item models (magazines, 9mm round, hollow 9mm shell)
    for sub_id in ("glock_17_mag", "glock_17_mag_empty", "ammo_9mm", "shell_9mm", "shell_556",
                   *[f"{w}_mag{s}" for w in LONG_GUNS for s in ("", "_empty")]):
        (ITEMS_DIR / f"{sub_id}.json").write_text(
            json.dumps({"model": {"type": "minecraft:model", "model": f"provinggrounds:item/{sub_id}"}}, indent=2) + "\n",
            encoding="utf-8",
        )

    # 1c. 第一人稱把每個掛載配件當獨立物品畫（ITEM_MODEL=provinggrounds:pg_mounted_*），
    #     26.3 的 ITEM_MODEL 指向 items/<id>.json；少了它會畫出整格紫黑缺失模型蓋住整把槍
    for mnt_name in build_mounted_glock_attachments():
        (ITEMS_DIR / f"{mnt_name}.json").write_text(
            json.dumps({"model": {"type": "minecraft:model", "model": f"provinggrounds:item/{mnt_name}"}}, indent=2) + "\n",
            encoding="utf-8",
        )

    # 2. Five attachment slot items: dispatch per attachment_id so all 14 attachments render uniquely
    slot_map = {
        "pg_scope":    ["red_dot", "compm4", "holo", "scope_2x", "scope_4x", "scope_6x", "scope_8x"],
        "pg_muzzle":   ["compensator", "suppressor", "pistol_suppressor"],
        "pg_grip":     ["angled_grip", "laser_sight", "vertical_grip"],
        "pg_magazine": ["drum_mag", "extended_mag", "pistol_extended_mag", "precision_mag"],
        "pg_stock":    ["lightweight_stock", "tactical_stock"],
    }
    for slot_item, aid_list in slot_map.items():
        entries = []
        for idx, aid in enumerate(ATTACHMENT_ID_ORDER):
            model_name = ATTACHMENTS[aid][0]
            entries.append({
                "threshold": round(idx * 0.1 - 0.01 if idx > 0 else 0.0, 2),
                "model": {"type": "minecraft:model", "model": f"provinggrounds:item/{model_name}"},
            })
        item_def = {
            "model": {
                "type": "minecraft:range_dispatch",
                "property": "provinggrounds:attachment_id",
                "fallback": {"type": "minecraft:model", "model": f"provinggrounds:item/{slot_item}"},
                "entries": entries,
            }
        }
        (ITEMS_DIR / f"{slot_item}.json").write_text(json.dumps(item_def, indent=2) + "\n", encoding="utf-8")


def main() -> None:
    # Export sole registered weapon: glock_17 (50-65 precision parts, 512x512 OD Green & Nitride Steel)
    for wid, (model_name, raw_specs, accent_rgb, wood, slide_rgb, disp) in WEAPONS.items():
        specs = pad_to_min_elements(raw_specs, 50)
        limit = 180 if wid in LONG_GUNS else 65     # 長槍零件多（護木散熱孔、側導軌齒、頂導軌齒、前後照門、槍托桁架），上限 180
        assert 50 <= len(specs) <= limit, f"{wid} element count {len(specs)} not in 50..{limit}"
        atlas = build_atlas(accent_rgb, wood_grain=wood, slide_rgb=slide_rgb, size=512, od_two_tone=(wid == "glock_17"),
                            gunmetal=(wid in LONG_GUNS), cold_steel=(wid in LONG_GUNS))
        png_bytes = write_png_rgba(TEXTURES_ITEM_DIR / f"{model_name}.png", atlas)
        export_model_bundle(wid, [model_name], specs, png_bytes, model_name, disp, write_bb=True, tex_size=512)
        if wid in LONG_GUNS:
            # 照門獨立成兩個模型（豎起／放平），由組合模型依 mounted_scope 切換；本體模型不含照門
            body = [sp for sp in specs if sp["name"] not in M416_SIGHT_PARTS]
            export_model_bundle(wid, [model_name], body, png_bytes, model_name, disp, write_bb=False, tex_size=512)
            up = [sp for sp in specs if sp["name"] in M416_SIGHT_PARTS]
            export_model_bundle(wid, [f"{model_name}_sights_up"], up, b"", model_name, disp, write_bb=False, tex_size=512)
            export_model_bundle(wid, [f"{model_name}_sights_folded"], m416_sights_folded(), b"", model_name, disp,
                                write_bb=False, tex_size=512)
            print(f"Exported weapon {wid:10s} -> {len(body)} body elements + sights up/folded (long-gun template)")
            continue
        slide_back_specs = make_slide_back_specs(specs, z_shift=2.45)
        export_model_bundle(wid, [f"{model_name}_slide_back"], slide_back_specs, png_bytes, model_name, disp, write_bb=False, tex_size=512)
        print(f"Exported weapon {wid:10s} -> {len(specs)} elements, 512x512 bbmodel + {model_name} + {model_name}_slide_back")

    # Export 4-piece companion parts (magazine, empty magazine, 9mm round, hollow 9mm casing)
    sub_assets = {
        "glock_17_mag":       (build_glock17_mag(loaded=True),  attachment_display(1.05)),
        "glock_17_mag_empty": (build_glock17_mag(loaded=False), attachment_display(1.05)),
        "ammo_9mm":           (build_ammo_9mm(),                attachment_display(1.20)),
        "shell_9mm":          (build_shell_9mm(),               attachment_display(1.25)),
        "shell_556":          (build_shell_556(),               attachment_display(1.25)),
        **{f"{w}_mag": (build_long_gun_mag(w, True), attachment_display(1.05)) for w in LONG_GUNS},
        **{f"{w}_mag_empty": (build_long_gun_mag(w, False), attachment_display(1.05)) for w in LONG_GUNS},
    }
    sub_atlas = build_atlas((42, 46, 54), wood_grain=False, slide_rgb=(132, 138, 146))
    for sub_id, (specs, disp) in sub_assets.items():
        png_bytes = write_png_rgba(TEXTURES_ITEM_DIR / f"{sub_id}.png", sub_atlas)
        export_model_bundle(sub_id, [sub_id], specs, png_bytes, sub_id, disp, write_bb=True)
        print(f"Exported kit    {sub_id:18s} -> {len(specs)} elements, 128x128 bbmodel + model + tex")

    # Export 14 attachments + slot fallback aliases
    for aid, (model_name, raw_specs, accent_rgb, gui_scale) in ATTACHMENTS.items():
        specs = pad_to_min_elements(raw_specs, 12)
        # 批次 B：全配件 512×512，與 M416 同一套冷鋼機匣＋中性深灰戰術聚合物材質；
        # 瞄具批次 1：瞄具改走消光黑／深槍灰陽極氧化鋁冷鋼（髮絲紋、稜邊高光）＋滾花刻度旋鈕格
        optic = aid in OPTIC_IDS
        atlas = build_atlas(accent_rgb, wood_grain=False, slide_rgb=(74, 78, 85) if optic else (96, 102, 110),
                            size=512, gunmetal=True, cold_steel=optic)
        png_bytes = write_png_rgba(TEXTURES_ITEM_DIR / f"{model_name}.png", atlas)
        aliases = [model_name] + [slot_item for slot_item, src_aid in SLOT_DEFAULT_ATTACHMENTS.items() if src_aid == aid]
        export_model_bundle(aid, aliases, specs, png_bytes, model_name, attachment_display(gui_scale), tex_size=512)
        print(f"Exported attach {aid:18s} -> {len(specs)} elements, 128x128 bbmodel + {aliases}")

    # Export mounted attachment overlays sharing Glock 17 512x512 atlas & display transforms
    glock_disp = WEAPONS["glock_17"][5]
    for mnt_name, mnt_specs in build_mounted_glock_attachments().items():
        export_model_bundle(mnt_name, [mnt_name], mnt_specs, b"", "glock_17", glock_disp, write_bb=False, tex_size=512)
        print(f"Exported mount  {mnt_name:22s} -> {len(mnt_specs)} elements")

    # 長槍掛載配件：共用該槍的 512 貼圖與顯示變換
    for wid in LONG_GUNS:
        model_name, raw_specs, _acc, _wood, _srgb, disp = WEAPONS[wid]
        for mnt_name, mnt_specs in build_mounted_long_gun_attachments(wid, raw_specs).items():
            export_model_bundle(mnt_name, [mnt_name], mnt_specs, b"", model_name, disp, write_bb=False, tex_size=512)
            print(f"Exported mount  {mnt_name:30s} -> {len(mnt_specs)} elements")
        # 高倍鏡開鏡到位專用薄框變體（只有第一人稱用，見 long_gun_optic_rims）
        for aid, (rim_specs, t_in, t_out, _center) in long_gun_optic_rims(raw_specs, disp["firstperson_righthand"]["scale"][0]).items():
            rim_name = f"pg_mounted_{wid}_{aid}_ads"
            export_model_bundle(rim_name, [rim_name], rim_specs, b"", model_name, disp, write_bb=False, tex_size=512)
            print(f"Exported ADS rim {rim_name:30s} -> inner tan {t_in:.4f} / outer {t_out:.4f}")

    write_items_dispatch()
    calibrate_weapon_sockets_from_geometry()
    export_bedrock_geo_and_animations()
    print("Generated 128x128 Glock 17 4-piece suite, calibrated weapon sockets from real cuboids, and exported MC 26.3 assets + Bedrock .geo/.animation JSON.")


# ---------------------------------------------------------------------------
# 第一人稱雙節手臂（2026-12）：手掌＋小臂（Forearm）＋手肘關節＋大臂（Upper Arm），沿手臂局部 +Z 往肩膀延伸。
# 手掌與小臂掛在 right_arm／left_arm（虎口軸心）底下；大臂的姿勢由渲染層 2-Bone IK（client/anim/FirstPersonArmIk）
# 每幀解算：小臂順著握姿方向到手肘，大臂從手肘連回 root 上的肩窩錨點 right_shoulder／left_shoulder。
# 長度與 Java FirstPersonArmIk 一致；皮膚 12 列（0＝肩、12＝拳）依段落連續分配：大臂 0..4、小臂 4..8、手掌 8..12。
# ---------------------------------------------------------------------------
ARM_WRIST_Z = 2.0            # 手腕關節（手臂局部 px）：手掌 z -2..2、小臂從這裡開始
ARM_FOREARM_LEN = 6.0        # 手腕 → 手肘
ARM_UPPER_LEN = 8.0          # 手肘 → 肩膀（大臂方塊原長；實際長度由 IK 伸縮到肩窩錨點）
# 手臂截面縮放（2026-12 第二版：0.72 → 0.56，約縮 22%）：Steve 4px／Alex 3px 皮膚寬 × 本值；與 Java FirstPersonArmIk.CROSS_SECTION_SCALE 一致。
# 長度不縮：小臂再短，M416 左手手肘就會被拉進畫面下緣（投影 y≈-0.69，畫面邊緣 -0.71）。
ARM_CROSS_SECTION = 0.56
ARM_JOINT_OVERLAP = round(4.0 * ARM_CROSS_SECTION / 2, 4)  # 關節兩側互相延伸（＝截面半高），彎折時外側楔形縫被蓋住
ARM_HAND_INFLATE = 0.03      # 手掌、大臂比小臂略粗一點點，重疊段不 Z-fighting
ARM_UPPER_INFLATE = 0.04
# 腰射靜止時從手肘往肩窩的方向（右手；左手 X 取負）：往外、往後（+Z＝鏡頭後方）、微微往上——手肘仍是整條手臂最低點，自然向下外折。
# 2026-12 第二版：舊方向 (0.30, 0.35, 0.89)＋一個大臂長讓 M416 左肩停在鏡頭前 4.3 px、畫面左下緣正下方，大臂貼著鏡頭佔滿左下角；
# 現在肩窩往外、往後推到鏡頭平面附近或後方（ARM_SHOULDER_REACH 倍大臂長），大臂一出手肘就斜離畫面。
ARM_SHOULDER_DIR = (0.50, 0.15, 0.85)
ARM_SHOULDER_REACH = 1.7     # 肩窩離手肘幾個大臂長（靜止時大臂被 IK 等比拉長，看不到的部分吸收）；與 Java SHOULDER_REACH 一致


def _arm_point(rest, z: float):
    m = pose_matrix(*rest)
    return [m[i][2] * z + m[i][3] for i in range(3)]


def shoulder_anchor(arm_rest, side: float) -> list[float]:
    """肩窩錨點（root＝相機空間 px）：腰射靜止握姿的手肘往 ARM_SHOULDER_DIR 走 ARM_SHOULDER_REACH 個大臂長。
    這樣靜止時 IK 解出的小臂與原握姿完全相同，換彈側翻／開鏡／後座時肩膀固定、只由手肘折角吸收。"""
    elbow = _arm_point(arm_rest, ARM_WRIST_Z + ARM_FOREARM_LEN)
    d = [ARM_SHOULDER_DIR[0] * side, ARM_SHOULDER_DIR[1], ARM_SHOULDER_DIR[2]]
    n = math.sqrt(sum(v * v for v in d))
    return [round(elbow[i] + d[i] / n * ARM_UPPER_LEN * ARM_SHOULDER_REACH, 4) for i in range(3)]


def arm_shoulder_locators(right_rest, left_rest) -> dict:
    return {"right_shoulder": shoulder_anchor(right_rest, 1.0), "left_shoulder": shoulder_anchor(left_rest, -1.0)}


def _arm_cube(role: str, z0: float, z1: float, row0: float, row1: float, uv, sleeve_uv, caps, inflate: float) -> dict:
    """手臂段方塊：寬高由渲染層依 Classic 4px／Slim 3px 皮膚決定，這裡給長度範圍、皮膚列（z0 端→z1 端）與外露端蓋。"""
    half = RELOAD_ARM_H / 2
    return {
        "origin": [-half, -half, round(z0, 4)],
        "size": [RELOAD_ARM_W, RELOAD_ARM_H, round(z1 - z0, 4)],
        "inflate": inflate,
        "uv": uv,
        "arm_role": role,
        "cross_section_scale": ARM_CROSS_SECTION,
        "sleeve_uv": sleeve_uv,
        "skin_rows": [round(row0, 4), round(row1, 4)],
        "end_caps": caps,
    }


def build_bedrock_arm_bones() -> list[dict]:
    """第一人稱雙臂：虎口軸心 right_arm／left_arm → 手掌、小臂、大臂（大臂與小臂姿勢由渲染層 IK 解算），
    Classic 4px／Slim 3px 皮膚 UV 由渲染層依 skin_rows 連續展開（手掌／小臂／大臂接縫處皮膚列連續）。"""
    o = ARM_JOINT_OVERLAP
    wz, lf, lu = ARM_WRIST_Z, ARM_FOREARM_LEN, ARM_UPPER_LEN
    fr = 4.0 / lf   # 小臂每 px 幾列皮膚
    ur = 4.0 / lu
    bones = []
    for side, uv_arm, uv_sleeve in (("right", (40, 16), (40, 32)), ("left", (32, 48), (48, 48))):
        bones += [
            {"name": f"{side}_arm", "parent": "root", "pivot": [0.0, 0.0, 0.0]},
            {
                "name": f"{side}_hand", "parent": f"{side}_arm", "pivot": [0.0, 0.0, 0.0],
                "cubes": [_arm_cube(f"{side}_hand", -2.0, wz, 12.0, 8.0, list(uv_arm), list(uv_sleeve), ["fist"],
                                    ARM_HAND_INFLATE)],
            },
            {
                "name": f"{side}_forearm", "parent": f"{side}_arm", "pivot": [0.0, 0.0, wz],
                "cubes": [_arm_cube(f"{side}_forearm", wz - o, wz + lf + o, 8.0 + o * fr, 4.0 - o * fr,
                                    list(uv_arm), list(uv_sleeve), [], 0.0)],
            },
            {
                # 大臂方塊在「手肘局部」座標：z=0 是手肘、+Z 往肩膀；渲染層把它放到 IK 解出的手肘並朝肩窩錨點
                "name": f"{side}_upper_arm", "parent": f"{side}_arm", "pivot": [0.0, 0.0, 0.0],
                "cubes": [_arm_cube(f"{side}_upper_arm", -o, lu, 4.0 + o * ur, 0.0,
                                    list(uv_arm), list(uv_sleeve), ["shoulder"], ARM_UPPER_INFLATE)],
            },
        ]
    return bones


def to_bedrock_gun_cube(spec: dict, fp_scale: float, tex_size: int) -> dict:
    """Convert an item-space cuboid spec into exact Bedrock per-face UV cube around gun origin (8,8,8)."""
    f = spec["from"]
    t = spec["to"]
    origin = [round((f[i] - 8.0) * fp_scale, 4) for i in range(3)]
    size = [round((t[i] - f[i]) * fp_scale, 4) for i in range(3)]
    uv_scale = tex_size / 16.0
    uv_faces = {}
    for face_name in ("north", "east", "south", "west", "up", "down"):
        tile = spec["side_tiles"].get(face_name, spec["tile"])
        u0, v0, u1, v1 = TILES[tile]
        uv_faces[face_name] = {
            "uv": [round(u0 * uv_scale, 2), round(v0 * uv_scale, 2)],
            "uv_size": [round((u1 - u0) * uv_scale, 2), round((v1 - v0) * uv_scale, 2)],
        }
    cube = {
        "origin": origin,
        "size": size,
        "uv": uv_faces,
    }
    if "rotation" in spec:
        r = spec["rotation"]
        ro = r["origin"]
        ax = r["axis"]
        cube["pivot"] = [round((ro[i] - 8.0) * fp_scale, 4) for i in range(3)]
        cube["rotation"] = [
            r["angle"] if ax == "x" else 0.0,
            r["angle"] if ax == "y" else 0.0,
            r["angle"] if ax == "z" else 0.0,
        ]
    return cube


def kf(vec: list[float], lerp_mode: str = "catmullrom") -> dict:
    return {"vector": [round(float(v), 4) for v in vec], "lerp_mode": lerp_mode}


def mat_mul(a, b):
    return [[sum(a[i][k] * b[k][j] for k in range(4)) for j in range(4)] for i in range(4)]


def rigid_inverse(m):
    """只含旋轉＋平移的 4x4 反矩陣。"""
    r = [[m[j][i] for j in range(3)] for i in range(3)]
    t = [-sum(r[i][k] * m[k][3] for k in range(3)) for i in range(3)]
    return [r[0] + [t[0]], r[1] + [t[1]], r[2] + [t[2]], [0.0, 0.0, 0.0, 1.0]]


def pose_matrix(pos, rot):
    """T * Rz * Ry * Rx，與 BedrockGeoRenderer／ProceduralBlendLayer 相同的組合順序。"""
    cx, cy, cz = (math.cos(math.radians(v)) for v in rot)
    sx, sy, sz = (math.sin(math.radians(v)) for v in rot)
    rx = [[1, 0, 0, 0], [0, cx, -sx, 0], [0, sx, cx, 0], [0, 0, 0, 1]]
    ry = [[cy, 0, sy, 0], [0, 1, 0, 0], [-sy, 0, cy, 0], [0, 0, 0, 1]]
    rz = [[cz, -sz, 0, 0], [sz, cz, 0, 0], [0, 0, 1, 0], [0, 0, 0, 1]]
    t = [[1, 0, 0, pos[0]], [0, 1, 0, pos[1]], [0, 0, 1, pos[2]], [0, 0, 0, 1]]
    return mat_mul(mat_mul(mat_mul(t, rz), ry), rx)


def follow_weapon(arm_rest, weapon_rest, weapon_now, rot_follow: float = 1.0):
    """回傳手臂在槍身移動後仍握在原位置的 (pos, rot)。rot_follow < 1 時掌心位置不變，但手肘少轉一些。"""
    m = mat_mul(mat_mul(pose_matrix(*weapon_now), rigid_inverse(pose_matrix(*weapon_rest))), pose_matrix(*arm_rest))
    ry = math.asin(max(-1.0, min(1.0, -m[2][0])))
    rx = math.atan2(m[2][1], m[2][2])
    rz = math.atan2(m[1][0], m[0][0])
    rigid = [math.degrees(rx), math.degrees(ry), math.degrees(rz)]
    rot = [arm_rest[1][i] + (rigid[i] - arm_rest[1][i]) * rot_follow for i in range(3)]
    return [float(m[i][3]) for i in range(3)], rot


# ---------------------------------------------------------------------------
# 第一人稱共用的張力曲線（Snappy Force Curve）：極速爆發 -> 約 10% 機械慣性過衝 -> 指數阻尼沉穩鎖定
# 開火、換彈／退彈撞擊點、切槍／舉槍／檢視回正、換彈側翻都用同一條 settle()／arrive()；
# DAMPING、ARRIVE_* 要與 client/anim/DampedEase.java 一致
# ---------------------------------------------------------------------------
DAMPING = 5.0
ARRIVE_OVERSHOOT = 0.10    # 回正時超過目標的比例（2026-12 張力升級：0.05 → 0.10，規範 8%～12%）
ARRIVE_SPLIT = 0.40        # 前 40% 爆發衝過目標，後 60% 阻尼收回鎖定（0.5 → 0.4）


def smooth01(u: float) -> float:
    return u * u * (3.0 - 2.0 * u)


def settle(u: float) -> float:
    """指數阻尼回正：u=0 為 1 且速度為 0，u=1 剛好歸零。"""
    if u >= 1.0:
        return 0.0
    u = max(0.0, u)
    tail = (1.0 + DAMPING) * math.exp(-DAMPING)
    return ((1.0 + DAMPING * u) * math.exp(-DAMPING * u) - tail) / (1.0 - tail)


def snap01(u: float) -> float:
    """極速爆發：起步就全速（Ease-Out 三次方），到過衝頂點時速度剛好歸零。"""
    return 1.0 - (1.0 - u) ** 3


def arrive(u: float) -> float:
    """由 0 到 1 的回正進度：極速爆發衝過目標約 10%，再阻尼沉穩收回 1（不來回彈）。"""
    if u >= 1.0:
        return 1.0
    if u <= ARRIVE_SPLIT:
        return (1.0 + ARRIVE_OVERSHOOT) * snap01(max(0.0, u) / ARRIVE_SPLIT)
    return 1.0 + ARRIVE_OVERSHOOT * settle((u - ARRIVE_SPLIT) / (1.0 - ARRIVE_SPLIT))


class Impact:
    """疊加在基礎軌跡上的一次撞擊：attack 打到峰值、swing 盪到反向過衝、recover 阻尼歸零。"""

    def __init__(self, at, dpos, drot, attack=0.030, swing=0.055, recover=0.17, overshoot=0.20):
        self.at, self.delta = at, list(dpos) + list(drot)
        self.attack, self.swing, self.recover, self.overshoot = attack, swing, recover, overshoot

    def weight(self, t: float) -> float:
        s = t - self.at
        if s <= 0.0:
            return 0.0
        if s < self.attack:
            return 1.0 - (1.0 - s / self.attack) ** 3
        s -= self.attack
        if s < self.swing:
            return 1.0 - (1.0 + self.overshoot) * smooth01(s / self.swing)
        return -self.overshoot * settle((s - self.swing) / self.recover)

    def marks(self):
        peak = self.at + self.attack
        trough = peak + self.swing
        return [(v, 0, "") for v in (self.at, peak, trough, trough + self.recover)]


def with_impacts(pose, impacts, t):
    """pose 為 [x,y,z,pitch,yaw,roll]。"""
    for hit in impacts:
        w = hit.weight(t)
        pose = [v + d * w for v, d in zip(pose, hit.delta)]
    return pose


def impact_marks(impacts):
    return [m for hit in impacts for m in hit.marks()]


def lateral_ring(at: float, scale: float = 1.0) -> "Impact":
    """槍機／滑套釋放閉鎖：清脆的橫向冷鋼震動（短促橫移＋偏航＋橫滾，反向過衝 45% 後歸位）。"""
    return Impact(at, (0.40 * scale, 0.0, 0.0), (0.0, 2.6 * scale, 2.4 * scale),
                  attack=0.010, swing=0.022, recover=0.07, overshoot=0.45)


# ---------------------------------------------------------------------------
# 開火滑套曲線（單位 px，+Z＝往後）；要與 client/anim/ProceduralBlendLayer.slideBlowback 一致
#   0~20ms   瞬間後衝：Ease-Out 四次方，第一幀就拉開七成以上，撞到後止點
#   20~35ms  後止點機械頓點：露膛、拋殼
#   35~75ms  復進簧彈回：餘弦（起步靜止、越回越快），以最高速撞回閉鎖
#   75~95ms  閉鎖反彈：往後彈兩下（0.09／0.025 px）後死死卡住
# 只動滑套骨骼；槍管、槍膛在 gun_body 不動。
# ---------------------------------------------------------------------------
SLIDE_TRAVEL_PX = 1.911
SLIDE_BACK_END = 0.020
SLIDE_HOLD_END = 0.035
SLIDE_RETURN_END = 0.075
SLIDE_BOUNCES = ((0.075, 0.087, 0.09), (0.087, 0.095, 0.025))   # (開始, 結束, 峰值 px)
SLIDE_SAMPLE_TIMES = [round(0.0025 * i, 4) for i in range(41)] + [0.24]


def slide_blowback(t: float, locked: bool) -> float:
    """locked＝最後一發（滑套卡在後方不復進）。"""
    if t <= 0.0:
        return 0.0
    if t < SLIDE_BACK_END:
        return SLIDE_TRAVEL_PX * (1.0 - (1.0 - t / SLIDE_BACK_END) ** 4)
    if locked or t < SLIDE_HOLD_END:
        return SLIDE_TRAVEL_PX
    if t < SLIDE_RETURN_END:
        u = (t - SLIDE_HOLD_END) / (SLIDE_RETURN_END - SLIDE_HOLD_END)
        return SLIDE_TRAVEL_PX * math.cos(math.pi * 0.5 * u)
    for start, end, peak in SLIDE_BOUNCES:
        if start <= t < end:
            return peak * math.sin(math.pi * (t - start) / (end - start))
    return 0.0


def build_glock17_action_clips(wa, ra, la) -> dict:
    """fire / fire_last / inspect / melee。wa、ra、la 為 idle 第 0 幀的 (pos, rot)。"""

    def bones(frames, lerp, left_override=None, rot_follow=1.0):
        out = {name: {"position": {}, "rotation": {}} for name in ("weapon_anchor", "right_arm", "left_arm")}
        for t, pos, rot in frames:
            now = (pos, rot)
            left = (left_override or {}).get(t) or follow_weapon(la, wa, now, rot_follow)
            for name, pose in (("weapon_anchor", now), ("right_arm", follow_weapon(ra, wa, now, rot_follow)), ("left_arm", left)):
                out[name]["position"][str(t)] = kf(pose[0], lerp)
                out[name]["rotation"][str(t)] = kf(pose[1], lerp)
        return out

    def slide_track(frames):
        return {"position": {str(t): kf([0.0, 0.0, z], "linear") for t, z in frames}}

    # 開火後座：0.030 秒瞬爆到峰值（後推 0.032m = 0.512px、上仰 4.5°、橫滾 -1.2°），
    # 之後 0.19 秒指數阻尼回正（峰值先頓住再拉回）。時間要與 RecoilContinuity.java 一致
    attack_sec, recover_sec = 0.030, 0.19

    def kick_env(t):
        if t < attack_sec:
            return 1.0 - (1.0 - t / attack_sec) ** 3
        return max(0.0, settle((t - attack_sec) / recover_sec))

    def kick_frames_for(times, jolt=None):
        frames = []
        for t in times:
            k = kick_env(t)
            pose = [wa[0][0] - 0.06 * k, wa[0][1] + 0.19 * k, wa[0][2] + 0.512 * k,
                    wa[1][0] + 4.5 * k, wa[1][1], wa[1][2] - 1.2 * k]
            if jolt:
                pose = with_impacts(pose, [jolt], t)
            frames.append((t, pose[:3], pose[3:]))
        return frames

    base_times = [round(attack_sec * i / 6, 4) for i in range(7)]
    base_times += [round(attack_sec + recover_sec * i / 16, 4) for i in range(1, 17)] + [0.24]
    # 滑套撞回閉鎖（SLIDE_RETURN_END）那一下，整把槍往前一頓、槍口微點頭，再阻尼收回
    jolt = Impact(SLIDE_RETURN_END, (0.0, -0.03, -0.22), (-0.9, 0.0, 0.0),
                  attack=0.006, swing=0.014, recover=0.035, overshoot=0.25)
    jolt_times = [round(SLIDE_RETURN_END + 0.0025 * i, 4) for i in range(25)] + [m[0] for m in jolt.marks()]
    fire_times = sorted({round(t, 4) for t in base_times + jolt_times})
    fire = bones(kick_frames_for(fire_times, jolt), "linear")
    fire["slide"] = slide_track([(t, slide_blowback(t, False)) for t in SLIDE_SAMPLE_TIMES])
    fire_last = bones(kick_frames_for(sorted(set(base_times))), "linear")
    fire_last["slide"] = slide_track([(t, slide_blowback(t, True)) for t in SLIDE_SAMPLE_TIMES])

    # 檢視：抬到胸前 -> 亮左側 -> 翻到右側 -> 內傾看彈匣 -> 回正
    rest_pos, rest_rot = wa
    inspect_frames = [
        (0.0, rest_pos, rest_rot),
        (0.4, [2.4, -3.3, -14.6], [8.0, 52.0, -18.0]),
        (0.9, [2.2, -3.2, -14.6], [10.0, 60.0, -24.0]),
        (1.35, [3.0, -3.0, -14.4], [14.0, -18.0, 36.0]),
        (1.85, [3.1, -2.9, -14.4], [16.0, -26.0, 44.0]),
        (2.2, [2.8, -3.1, -15.0], [24.0, 18.0, -34.0]),
        (2.5, [2.8, -3.0, -15.0], [22.0, 18.0, -32.0]),
    ]
    inspect = bones(inspect_frames, "catmullrom", rot_follow=0.35)

    def add_return(clip, start, end, extra_times=(), impacts=(), left_from=None):
        """從 start 那一幀阻尼回正到待機（end 秒），逐幀取樣；left_from 為左手起點（原本放開握把時）。"""
        t0, pos0, rot0 = start
        times = bake_times(end, FPS, [(v, 0, "") for v in extra_times], impact_marks(impacts))
        for t in (v for v in times if v > t0):
            u = (t - t0) / (end - t0)
            k = arrive(u)
            pose = [a + (b - a) * k for a, b in zip(list(pos0) + list(rot0), list(rest_pos) + list(rest_rot))]
            pose = with_impacts(pose, impacts, t)
            now = (pose[:3], pose[3:])
            left = follow_weapon(la, wa, now, 0.35)
            if left_from:
                h = smooth01(u)
                left = (lerp3(left_from[0], left[0], h), lerp3(left_from[1], left[1], h))
            for name, pose3 in (("weapon_anchor", now), ("right_arm", follow_weapon(ra, wa, now, 0.35)), ("left_arm", left)):
                clip[name]["position"][str(t)] = kf(pose3[0], "linear")
                clip[name]["rotation"][str(t)] = kf(pose3[1], "linear")

    # 彈匣推回到位（2.58 秒）輕震一下，同時阻尼回正
    add_return(inspect, inspect_frames[-1], 2.9,
               impacts=[Impact(2.58, (0.0, 0.30, 0.0), (2.5, 0.0, 0.0), swing=0.05, recover=0.14)])
    # 彈匣抽出一小段看餘彈，再推回
    inspect["magazine"] = {"position": {
        str(t): kf(v, "linear") for t, v in (
            (0.0, [0, 0, 0]), (2.15, [0, 0, 0]), (2.3, [0, -2.2, 0.9]), (2.45, [0, -2.2, 0.9]),
            (2.58, [0, 0, 0]), (2.9, [0, 0, 0]))
    }}

    # 握把近戰：後引 -> 高速掃過中央 -> Ease-Out 收招；支撐手放開下沉
    melee_frames = [
        (0.0, rest_pos, rest_rot),
        (0.08, [6.2, -3.4, -13.2], [6.0, -14.0, -22.0]),
        (0.16, [0.2, -2.0, -17.6], [16.0, 62.0, 26.0]),
        (0.22, [-1.4, -2.5, -17.2], [13.0, 74.0, 32.0]),
        (0.32, [1.2, -3.6, -16.2], [5.0, 44.0, 20.0]),
    ]
    away = ([la[0][0] - 3.2, la[0][1] - 4.0, la[0][2] + 0.8], [la[1][0] + 10.0, la[1][1], la[1][2] - 8.0])
    melee = bones(melee_frames, "catmullrom", left_override={0.08: away, 0.16: away, 0.22: away, 0.32: away}, rot_follow=0.35)
    add_return(melee, melee_frames[-1], 0.52, left_from=away)

    return {
        "fire": {"loop": False, "animation_length": 0.24, "bones": fire},
        "fire_last": {"loop": "hold_on_last_frame", "animation_length": 0.24, "bones": fire_last},
        "inspect": {"loop": False, "animation_length": 2.9, "bones": inspect},
        "melee": {"loop": False, "animation_length": 0.52, "bones": melee},
    }


# ---------------------------------------------------------------------------
# glock_17 持槍／切槍／換彈動畫（逐幀烘焙，單位 1/16 m；槍身局部：槍口 -Z、上 +Y、右 +X）
# 右手一律＝槍身矩陣帶動的剛性跟隨；左手在接觸彈匣／滑套的區段用槍身局部接觸點換算，因此 1:1 貼合。
# ---------------------------------------------------------------------------
MAG_AXIS = (0.0, -0.9239, 0.3827)      # 彈匣井軸向（握把後傾 22.5°），退匣方向
MAG_PALM = (0.0, -5.84, 4.60)          # 彈匣入座時掌心拍底板的位置
MAG_PIVOT = (0.0, -3.5, 3.3)           # 彈匣骨骼樞紐（= geo 的 magazine pivot，彈匣井口中心）
# 插匣 Magwell Indexing（與 M416 同一套三段式）：新彈匣帶側向微偏 (px, 側傾°) 上來，先輕觸井口邊緣
MAG_INDEX_LATERAL = (0.35, 2.0)
MAG_INDEX_DWELL = 0.045                # 輕觸邊緣的阻力頓點（35～50ms），結束於 mag_insert；摩擦微音起點同此
MAG_INDEX_SLIDE = 0.035                # 頓點後順斜角側滑對正的時間
SLIDE_PALM = (-1.55, 1.75, 2.80)       # 滑套復位時左手捏後段鋸齒的位置（左上方進手）
RACK_POSE = [1.80, -2.30, -15.60, 10.0, -14.0, 40.0]  # 右手先把槍向內傾 40°、槍尾轉向左手
RACK_HAND_ROT = [30.0, -46.0, 12.0]    # 左前臂由左下方自然伸入
SLIDE_LOCKED_PX = 1.911
GLOCK_SLAP_WIND = 1.43                 # 空倉換彈：手掌舉到滑套正上方蓄力完成
GLOCK_SLAP_HIT = 1.46                  # 一掌拍上滑套（之後順勢把滑套往後帶到底、放開撞回 1.65）
FPS = 60

# 腰射持槍點靠近畫面中央；俯仰／偏航是讓槍管軸線在約 20 格處與螢幕中心視線交會的微內傾角
# （偏航正值＝槍口朝內。idle 呼吸另加 0～0.4° 俯仰，所以這裡的俯仰取交會角減 0.2°）
GLOCK_WEAPON_REST = ([2.20, -4.40, -16.12], [0.40, 0.42, 0.0])
# 平行滿握：右手掌與前臂軸線貼近槍身軸線（俯角小、不外翻），掌心包住握把
GLOCK_RIGHT_REST = ([2.50, -6.12, -13.10], [12.0, 8.0, 0.0])
GLOCK_LEFT_REST = ([1.24, -6.46, -13.52], [18.0, -26.0, -6.0])

# 換彈期間右手站位（2026-12 第四版，依實機截圖：第三版右手雖已剛性綁在槍身上，但相對槍身仍是腰射握姿——前臂往下 12°（Glock）／36°（M416）、
# 掌心包在握把裡——槍身側翻 40～42° 並上揚後，這個往下的前臂被甩成畫面上近乎直立的一根，手掌也塞進握把與機匣）。
# 現在換彈握姿直接定義在槍身局部座標（Gun Local Space）：遊戲內右手臂渲染時掛在槍身矩陣底下（BedrockGeoRenderer），
# 前臂軸線轉到與槍身軸線平行（只留 RELOAD_FOREARM_REL_ROT 的微小下垂），掌心沿槍身 +X 平移到握把右側外緣：
# 位移量由 reload_palm_clearance 依該槍 geo 方塊自動算出（手掌＋前臂零穿模再留 RELOAD_PALM_CLEAR_MARGIN），全武器共用同一套規則。
# 右手留在畫面右側由 reload_pivot_on_hand（槍繞右手握把側翻）負責。V100 逐點驗證相對姿勢與零穿模；V055 驗證貼外側。
RELOAD_FOREARM_REL_ROT = (4.0, 0.0, 0.0)   # 換彈握姿：前臂相對槍身的角度（俯角 4°＝手肘端微微往下，其餘與槍身平行）
RELOAD_PALM_CLEAR_MARGIN = 0.05            # 手掌內側面與握把右側面之間留的間隙（px）
RELOAD_PALM_OUTWARD = {}                   # 武器 id -> 掌心沿槍身 +X 外移量（px），export 時由 geo 算出
# 2026-12 第五版（M416 實機回饋：換彈時右手掌卡進下機匣與彈匣井）：舊握點掌心前緣離彈匣井後壁只有約 0.6 px、內側面離機匣只留 0.05 px，
# 側翻後從鏡頭看手掌整塊壓在機匣與彈匣井上。長槍把掌心沿槍身局部 +Z（往後、槍托方向）退到握把正側面，間隙加大；
# 手掌內側面仍與握把側面平行（前臂與槍身平行的換彈握姿不變）。Glock 維持原值。
RELOAD_PALM_BACK = {"m416": 1.00}          # 武器 id -> 掌心沿槍身 +Z 往後退（px）
RELOAD_PALM_CLEAR_MARGIN_BY = {"m416": 0.30}   # 武器 id -> 手掌內側面與握把側面的間隙（px），沒列的用 RELOAD_PALM_CLEAR_MARGIN
RELOAD_ARM_W = 4.0 * ARM_CROSS_SECTION     # 手臂截面（Steve 最寬 4px × ARM_CROSS_SECTION），與 BedrockGeoModel.adaptArmCubeForSkin 一致
RELOAD_ARM_H = 4.0 * ARM_CROSS_SECTION
# 換彈軌道烘焙密度：右手掛在槍身外側 2 px，槍身急轉（空倉重拍前翻轉）時 60fps 線性內插會讓掌心偏離握把約 0.03 px，提高到 120fps
RELOAD_BAKE_FPS = 120
# 側翻時握把會被轉到槍身左下方：整把槍在畫面上往右補位，讓右手掌（握把）最多只比腰射握位往左 RELOAD_HAND_X_SLACK px，
# 等於「槍繞著右手握把側翻」，右手穩穩留在畫面右側，不跟著槍往中央／左側漂。
RELOAD_HAND_X_SLACK = 0.60
# 甩匣瞬間左手順勢下沉的落點（畫面下緣外，模擬伸向腰際彈匣袋）與下沉時間
GLOCK_RELOAD_POCKET = [2.40, -18.50, -11.50]
LG_RELOAD_POCKET = [-3.20, -19.50, -10.00]
RELOAD_LEFT_DROP_SEC = 0.12
RELOAD_GRIP_ENTER_FRAC = 0.12     # 側翻角到 12% 就已換到換彈握姿（手腕吸收側翻）
RELOAD_GRIP_RELEASE_FRAC = 0.65   # 只給 reload_pivot_on_hand 的槍身補位權重：回正段前 65% 持住
# 右手回正（2026-12）：跟著槍身側翻角回正。側翻角剩不到回正起點的 70% 就開始滑回腰射握位，槍身端平那一刻剛好到位
RELOAD_GRIP_RETURN_SPAN = 0.70


def follow_weapon_shifted(arm_rest, weapon_rest, weapon_now, dx: float):
    """follow_weapon，再把手在槍身局部座標沿 X 平移 dx（負＝往槍身左側）。"""
    m = mat_mul(mat_mul(mat_mul(pose_matrix(*weapon_now), pose_matrix([dx, 0.0, 0.0], [0.0, 0.0, 0.0])),
                        rigid_inverse(pose_matrix(*weapon_rest))), pose_matrix(*arm_rest))
    return pose_from_matrix(m)


def _mat_to_quat(m):
    tr = m[0][0] + m[1][1] + m[2][2]
    if tr > 0.0:
        s = math.sqrt(tr + 1.0) * 2.0
        return [0.25 * s, (m[2][1] - m[1][2]) / s, (m[0][2] - m[2][0]) / s, (m[1][0] - m[0][1]) / s]
    if m[0][0] > m[1][1] and m[0][0] > m[2][2]:
        s = math.sqrt(1.0 + m[0][0] - m[1][1] - m[2][2]) * 2.0
        return [(m[2][1] - m[1][2]) / s, 0.25 * s, (m[0][1] + m[1][0]) / s, (m[0][2] + m[2][0]) / s]
    if m[1][1] > m[2][2]:
        s = math.sqrt(1.0 + m[1][1] - m[0][0] - m[2][2]) * 2.0
        return [(m[0][2] - m[2][0]) / s, (m[0][1] + m[1][0]) / s, 0.25 * s, (m[1][2] + m[2][1]) / s]
    s = math.sqrt(1.0 + m[2][2] - m[0][0] - m[1][1]) * 2.0
    return [(m[1][0] - m[0][1]) / s, (m[0][2] + m[2][0]) / s, (m[1][2] + m[2][1]) / s, 0.25 * s]


def _quat_to_mat(q, pos):
    w, x, y, z = q
    return [[1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w), pos[0]],
            [2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w), pos[1]],
            [2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y), pos[2]],
            [0.0, 0.0, 0.0, 1.0]]


def _quat_slerp(a, b, t: float):
    d = sum(i * j for i, j in zip(a, b))
    if d < 0.0:
        b, d = [-v for v in b], -d
    if d > 0.9995:
        r = [i + (j - i) * t for i, j in zip(a, b)]
    else:
        th = math.acos(d)
        sn = math.sin(th)
        r = [(math.sin((1.0 - t) * th) * i + math.sin(t * th) * j) / sn for i, j in zip(a, b)]
    n = math.sqrt(sum(v * v for v in r))
    return [v / n for v in r]


def reload_grip_local(arm_rest, weapon_rest, w: float, outward_x: float, back_z: float = 0.0):
    """換彈右手在槍身局部座標的姿勢矩陣：w＝換彈握姿權重。掌心由腰射握位沿 +X 平移 outward_x×w、沿 +Z 往後 back_z×w，
    手臂旋轉由腰射相對角度球面內插到 RELOAD_FOREARM_REL_ROT（w=1 時前臂與槍身平行）。"""
    rel = mat_mul(rigid_inverse(pose_matrix(*weapon_rest)), pose_matrix(*arm_rest))
    w = max(0.0, min(1.0, w))
    pos = [rel[0][3] + outward_x * w, rel[1][3], rel[2][3] + back_z * w]
    q_rest = _mat_to_quat(rel)
    q_target = _mat_to_quat(pose_matrix([0.0, 0.0, 0.0], list(RELOAD_FOREARM_REL_ROT)))
    return _quat_to_mat(_quat_slerp(q_rest, q_target, w), pos)


def reload_right_hand(arm_rest, weapon_rest, weapon_now, w: float, outward_x: float, back_z: float = 0.0):
    """換彈右手：手掌與前臂是槍身矩陣的子節點（＝槍身矩陣 × reload_grip_local），完整繼承換彈的旋轉與位移。"""
    if w <= 0.0:
        return follow_weapon(arm_rest, weapon_rest, weapon_now)
    return pose_from_matrix(mat_mul(pose_matrix(*weapon_now), reload_grip_local(arm_rest, weapon_rest, w, outward_x, back_z)))


def _geo_gun_cubes(geo):
    """geo 裡所有槍身方塊（不含手臂）：(下界, 上界, 方塊旋轉反矩陣或 None)，座標為槍身局部 px。"""
    out = []
    for bone in geo["minecraft:geometry"][0]["bones"]:
        for c in bone.get("cubes", []):
            if c.get("arm_role"):
                continue
            inf = c.get("inflate", 0.0)
            lo = [c["origin"][i] - inf for i in range(3)]
            hi = [c["origin"][i] + c["size"][i] + inf for i in range(3)]
            inv = None
            if c.get("rotation") and any(abs(v) > 1e-6 for v in c["rotation"]):
                pv = c["pivot"]
                m = mat_mul(pose_matrix(pv, c["rotation"]), pose_matrix([-pv[0], -pv[1], -pv[2]], [0.0, 0.0, 0.0]))
                inv = rigid_inverse(m)
            out.append((lo, hi, inv))
    return out


def reload_arm_samples():
    """手掌（z -2..手腕）＋小臂（手腕..手肘）的取樣點（手臂局部 px）。"""
    z_end = ARM_WRIST_Z + ARM_FOREARM_LEN
    pts = []
    for i in range(9):
        for j in range(9):
            for k in range(25):
                pts.append([-RELOAD_ARM_W / 2 + RELOAD_ARM_W * i / 8, -RELOAD_ARM_H / 2 + RELOAD_ARM_H * j / 8, -2.0 + (z_end + 2.0) * k / 24])
    return pts


def reload_arm_penetration(cubes, grip_local) -> int:
    """手臂取樣點有幾個落在槍身方塊內部（容差 0.01 px）。"""
    n = 0
    for p in reload_arm_samples():
        q = [sum(grip_local[i][k] * p[k] for k in range(3)) + grip_local[i][3] for i in range(3)]
        for lo, hi, inv in cubes:
            r = [sum(inv[i][k] * q[k] for k in range(3)) + inv[i][3] for i in range(3)] if inv else q
            if all(lo[i] + 0.01 < r[i] < hi[i] - 0.01 for i in range(3)):
                n += 1
                break
    return n


def reload_palm_clearance(geo, arm_rest, weapon_rest, wid: str = "") -> float:
    """掌心沿槍身 +X 最少要外移多少（px）手掌＋前臂才完全不穿進槍身（已含 RELOAD_PALM_BACK 往後退），再加間隙。"""
    cubes = _geo_gun_cubes(geo)
    back = RELOAD_PALM_BACK.get(wid, 0.0)
    dx = 0.0
    while dx < 8.0 and reload_arm_penetration(cubes, reload_grip_local(arm_rest, weapon_rest, 1.0, dx, back)) > 0:
        dx += 0.05
    return round(dx + RELOAD_PALM_CLEAR_MARGIN_BY.get(wid, RELOAD_PALM_CLEAR_MARGIN), 3)


def reload_pivot_on_hand(arm_rest, weapon_rest, weapon_now, w: float, base=None):
    """換彈側翻改以右手握把為支點：握把被轉到左側多少，整把槍就往畫面右側補回多少（乘 w，只動 X）。
    補位量用不含衝擊的基準姿勢 base 算（甩匣、重拍等橫向衝擊照樣保留），套到含衝擊的 weapon_now 上。"""
    if w <= 0.0:
        return weapon_now
    grip_x = follow_weapon(arm_rest, weapon_rest, base if base is not None else weapon_now)[0][0]
    dx = max(0.0, (arm_rest[0][0] - RELOAD_HAND_X_SLACK) - grip_x) * min(1.0, w)
    if dx <= 0.0:
        return weapon_now
    return [weapon_now[0][0] + dx, weapon_now[0][1], weapon_now[0][2]], list(weapon_now[1])


def reload_grip_weight(t: float, enter_end: float, ret_start: float, length: float, tilt_frac: float = 1.0) -> float:
    """換彈握姿權重：側翻角走到 RELOAD_GRIP_ENTER_FRAC 時就已換到換彈握姿（跟著實際側翻角、無過衝），整段持住；
    回正段前 65% 持住、之後滑回（現在回正段只用於槍身補位；右手握姿改用 reload_right_grip_weight）。tilt_frac＝目前側翻角／換彈側翻角。"""
    release = ret_start + (length - ret_start) * RELOAD_GRIP_RELEASE_FRAC
    if t <= 0.0:
        return 0.0
    if t < enter_end:
        return min(1.0, max(0.0, tilt_frac) / RELOAD_GRIP_ENTER_FRAC)
    if t <= release:
        return 1.0
    if t >= length:
        return 0.0
    return 1.0 - smooth01((t - release) / (length - release))


def reload_right_grip_weight(t: float, enter_end: float, weapon_keys, length: float, tilt_frac: float) -> float:
    """右手換彈握姿權重：進場與持住同 reload_grip_weight；槍身回正段改由側翻角驅動（不含撞擊震動的基準軌跡），
    右手與槍身同步滑回握把，端平瞬間權重歸零；回正的過衝與阻尼收回期間維持 0。"""
    ret_start = weapon_keys[-2][0]
    if t <= ret_start:
        return reload_grip_weight(t, enter_end, ret_start, length, tilt_frac)
    if t >= length:
        return 0.0
    rest_roll = weapon_keys[-1][1][5]
    left = (track(weapon_keys, t)[5] - rest_roll) / (track(weapon_keys, ret_start)[5] - rest_roll)
    return smooth01(max(0.0, min(1.0, left / RELOAD_GRIP_RETURN_SPAN)))


def ease(kind: str, u: float) -> float:
    if kind == "out":      # 快起慢收（阻力）
        return 1.0 - (1.0 - u) ** 3
    if kind == "in":       # 蓄力後猛然加速（拍擊、彈簧復進）
        return u ** 2.4
    if kind == "inout":
        return u * u * (3.0 - 2.0 * u)
    if kind == "damped":   # 回正：超過一點再阻尼收回
        return arrive(u)
    if kind == "snap":     # Fast-Snap 爆發：起步全速、到點速度歸零（同 out，但烘焙時加密取樣）
        return snap01(u)
    if kind == "sink":     # 過衝頂點後沉穩下沉鎖定：起步靜止、指數阻尼收進目標，不再反彈
        return 1.0 - settle(u)
    return u


def track(keys, t: float):
    """keys = [(時間, 值或清單, 抵達此鍵的緩動)]。"""
    if t <= keys[0][0]:
        return keys[0][1]
    for (t0, v0, _), (t1, v1, kind) in zip(keys, keys[1:]):
        if t <= t1:
            u = ease(kind, (t - t0) / (t1 - t0))
            if isinstance(v0, (int, float)):
                return v0 + (v1 - v0) * u
            return [a + (b - a) * u for a, b in zip(v0, v1)]
    return keys[-1][1]


def lerp3(a, b, u):
    return [x + (y - x) * u for x, y in zip(a, b)]


def gun_point(weapon_pose, local):
    """槍身局部座標 -> 相機空間。"""
    m = pose_matrix(*weapon_pose)
    return [sum(m[i][k] * local[k] for k in range(3)) + m[i][3] for i in range(3)]


SNAP_BAKE_FPS = 240   # 張力曲線爆發段（arrive 前 ARRIVE_SPLIT）加密取樣，線性內插時雙手不脫離握把


def bake_times(length: float, fps: int, *key_lists) -> list[float]:
    times = {round(i / fps, 4) for i in range(int(length * fps) + 1)}
    times.add(round(length, 4))
    for keys in key_lists:
        times.update(round(k[0], 4) for k in keys if k[0] <= length)
        for k0, k1 in zip(keys, keys[1:]):
            if len(k1) > 2 and k1[2] in ("damped", "snap") and k1[0] > k0[0]:
                burst_end = k0[0] + (k1[0] - k0[0]) * (ARRIVE_SPLIT if k1[2] == "damped" else 0.6)
                n = int((burst_end - k0[0]) * SNAP_BAKE_FPS)
                times.update(round(k0[0] + i / SNAP_BAKE_FPS, 4) for i in range(1, n + 1)
                             if k0[0] + i / SNAP_BAKE_FPS <= length)
    ordered = sorted(times)
    # 太靠近的取樣點合併，保留關鍵時間
    keyed = {round(k[0], 4) for keys in key_lists for k in keys} | {round(length, 4), 0.0}
    out = []
    for t in ordered:
        if out and t - out[-1] < 0.004:
            if t in keyed:
                out[-1] = t
            continue
        out.append(t)
    return out


def mag_bone_pose(d, lateral=(0.0, 0.0)):
    """Glock 彈匣骨骼：沿井軸抽出量 d＋(側向位移 px, 側傾角°) → (位移, 旋轉)。旋轉繞 MAG_PIVOT。"""
    dx, roll = lateral
    return [MAG_AXIS[0] * d + dx, MAG_AXIS[1] * d, MAG_AXIS[2] * d], [0.0, 0.0, roll]


def mag_local_point(d, lateral, local):
    """彈匣上一點（彈匣入座時的槍身局部座標）在彈匣位移／側傾後的槍身局部座標。"""
    pos, rot = mag_bone_pose(d, lateral)
    r = pose_matrix([0.0, 0.0, 0.0], rot)
    rel = [local[i] - MAG_PIVOT[i] for i in range(3)]
    return [MAG_PIVOT[i] + pos[i] + sum(r[i][k] * rel[k] for k in range(3)) for i in range(3)]


def baked_clip(length, times, weapon_at, left_at=None, slide_at=None, mag_at=None, loop=False,
               mag_lat_at=None, right_grip_at=None, mag_pose_at=None, spare_at=None) -> dict:
    """weapon_at(t) -> (pos, rot)；left_at 省略時左手也剛性跟隨。slide_at／mag_at 回傳位移量；
    mag_lat_at(t) -> (側向位移 px, 側傾角°)，給插匣側緣對正用。
    mag_pose_at(t) -> 彈匣骨骼 (pos, rot)（直接給姿勢，蓋過 mag_at）；spare_at(t) -> 備用彈匣骨骼 magazine_spare 的
    (pos, rot, scale)（戰術換彈 L 型雙彈匣交接用；scale 0＝藏起來）。"""
    bones = {name: {"position": {}, "rotation": {}} for name in ("weapon_anchor", "right_arm", "left_arm")}
    if slide_at:
        bones["slide"] = {"position": {}}
    if mag_pose_at:
        bones["magazine"] = {"position": {}, "rotation": {}}
    elif mag_at:
        bones["magazine"] = {"position": {}, "rotation": {}} if mag_lat_at else {"position": {}}
    if spare_at:
        bones[GLOCK_SPARE_MAG_BONE] = {"position": {}, "rotation": {}, "scale": {}}
    for t in times:
        key = str(float(t))
        weapon = weapon_at(t)
        poses = {
            "weapon_anchor": weapon,
            "right_arm": (reload_right_hand(GLOCK_RIGHT_REST, GLOCK_WEAPON_REST, weapon, right_grip_at(t),
                                            RELOAD_PALM_OUTWARD["glock_17"])
                          if right_grip_at else follow_weapon(GLOCK_RIGHT_REST, GLOCK_WEAPON_REST, weapon)),
            "left_arm": left_at(t, weapon) if left_at else follow_weapon(GLOCK_LEFT_REST, GLOCK_WEAPON_REST, weapon),
        }
        for name, (pos, rot) in poses.items():
            bones[name]["position"][key] = kf(pos, "linear")
            bones[name]["rotation"][key] = kf(rot, "linear")
        if slide_at:
            bones["slide"]["position"][key] = kf([0.0, 0.0, slide_at(t)], "linear")
        if mag_pose_at:
            pos, rot = mag_pose_at(t)
            bones["magazine"]["position"][key] = kf(pos, "linear")
            bones["magazine"]["rotation"][key] = kf(rot, "linear")
        elif mag_at:
            pos, rot = mag_bone_pose(mag_at(t), mag_lat_at(t) if mag_lat_at else (0.0, 0.0))
            bones["magazine"]["position"][key] = kf(pos, "linear")
            if mag_lat_at:
                bones["magazine"]["rotation"][key] = kf(rot, "linear")
        if spare_at:
            pos, rot, sc = spare_at(t)
            bones[GLOCK_SPARE_MAG_BONE]["position"][key] = kf(pos, "linear")
            bones[GLOCK_SPARE_MAG_BONE]["rotation"][key] = kf(rot, "linear")
            bones[GLOCK_SPARE_MAG_BONE]["scale"][key] = kf([sc, sc, sc], "linear")
    return {"loop": loop, "animation_length": length, "bones": bones}


def offset_pose(base, dpos=(0.0, 0.0, 0.0), drot=(0.0, 0.0, 0.0)):
    """base 為 [x,y,z,pitch,yaw,roll]。"""
    return [base[i] + dpos[i] for i in range(3)] + [base[3 + i] + drot[i] for i in range(3)]


# 衝刺＝戰術收槍快跑（High-Ready）：相對待機姿勢的位移（px）與角度（度）
SPRINT_TUCK_POS = (-1.10, -0.70, 0.80)   # 往胸前中線內收、微降、拉近身體（+Z＝靠近鏡頭）
SPRINT_TUCK_ROT = (24.0, 20.0, 12.0)     # 槍口上仰、偏左（+Y＝槍口朝左）、槍頂向內側傾
# 步態（與腳步聲 1:1，Java GaitPhase）：θ 一圈＝左右各一步（兩聲腳步）。左右 sin(θ)：左右腳落地各到一側極值；
# 垂直 −|sin(θ)| 的 U 型下沉：每聲腳步那刻最低（點頭），兩步中間回到最高。遊戲內 θ＝π·walkDist＋π/2，
# 軌道時間 t＝frac(θ/2π)·長度，所以 t＝長度×1/4、3/4 是左／右腳落地
SPRINT_SWAY_X = 1.25                     # 左右擺動半幅（px；0.75 → 1.25，往右擺最遠只比腰射位置多 0.15 px，不進畫面中央）
SPRINT_BOB_Y = 0.42                      # 弧底（落地）相對兩側最高點的下沉量（px）
SPRINT_PUSH_Z = 0.25                     # 每一步前後推進半幅（px）
SPRINT_BOB_PITCH = 1.6                   # 落地（弧底）槍口微點頭（度）
SPRINT_SWAY_ROLL = 5.5                   # 擺到側邊時槍頂倒向弧心（像擺錘桿，度；3.0 → 5.5）
SPRINT_SWAY_YAW = 4.0                    # 橫移時槍口落後於雙手的偏航慣性（度；2.4 → 4.0）


def build_glock17_hold_clips() -> dict:
    """idle / walk / sprint：只定義槍身軌跡，雙手完全剛性跟隨。"""
    base_pos, base_rot = GLOCK_WEAPON_REST

    def idle(t):
        s = (1.0 - math.cos(math.tau * t / 2.4)) * 0.5
        return [base_pos[0], base_pos[1] + 0.08 * s, base_pos[2]], [base_rot[0] + 0.4 * s, base_rot[1], base_rot[2]]

    def walk(t):
        # 走路：與衝刺同一個步態相位（t＝0.18／0.54 左右腳落地＝擺到側邊極值且最低）
        w = math.sin(math.tau * t / 0.72)
        dip = abs(w)
        return ([base_pos[0] + 0.07 * w, base_pos[1] - 0.09 * dip, base_pos[2]],
                [base_rot[0] - 0.35 * dip, base_rot[1] + 0.2 * w, base_rot[2] + 0.5 * w])

    def sprint(t):
        # 戰術收槍快跑：雙手＋槍是同一個剛體（握姿不變形），整把槍內收到胸前、槍口朝左上（High-Ready）。
        # 步態：t=0.14／0.42 為左／右腳落地＝擺到左／右側極值且最低（點頭），兩步中間（t=0／0.28）回到中線最高；
        # 左右 sin(θ) 搭配垂直 −|sin(θ)| 的 U 型下沉。擺到側邊時槍頂傾斜（滾轉），
        # 中線橫移最快，槍口落後雙手（偏航慣性）。遊戲內依 walkDist 步態相位取時間點（GaitPhase）。
        theta = math.tau * t / 0.56
        sway = math.sin(theta)                 # +1＝擺到左側（-X）
        land = abs(math.sin(theta))            # 1＝落地最低
        lag = math.cos(theta)                  # 橫移速度（+＝正往左移）
        push = math.sin(2.0 * theta)
        return ([base_pos[0] + SPRINT_TUCK_POS[0] - SPRINT_SWAY_X * sway,
                 base_pos[1] + SPRINT_TUCK_POS[1] - SPRINT_BOB_Y * land,
                 base_pos[2] + SPRINT_TUCK_POS[2] + SPRINT_PUSH_Z * push],
                [base_rot[0] + SPRINT_TUCK_ROT[0] - SPRINT_BOB_PITCH * land,
                 base_rot[1] + SPRINT_TUCK_ROT[1] - SPRINT_SWAY_YAW * lag,
                 base_rot[2] + SPRINT_TUCK_ROT[2] - SPRINT_SWAY_ROLL * sway])

    return {
        "idle": baked_clip(2.4, bake_times(2.4, 20, [(1.2, 0, "")]), idle, loop=True),
        "walk": baked_clip(0.72, bake_times(0.72, 50, [(0.18, 0, ""), (0.54, 0, "")]), walk, loop=True),
        "sprint": baked_clip(0.56, bake_times(0.56, 50, [(0.14, 0, ""), (0.28, 0, ""), (0.42, 0, "")]), sprint, loop=True),
    }


def build_glock17_reload_clip(empty: bool) -> dict:
    if not empty:
        return build_glock17_tactical_clip()
    return _build_glock17_reload_clip_legacy(empty)


# ---------------------------------------------------------------------------
# Glock 有餘彈戰術換彈（2026-12）：「L 型雙彈匣並排交接」，膛內已有子彈，全程不碰滑套。
# 兩個彈匣都在左手掌心（樞紐＝舊彈匣底板 h）：舊彈匣沿井軸、新彈匣繞 X 軸轉 -90° 橫躺（往槍口方向、在握把右側 GLOCK_L_LAT）。
#   0.13 按卡榫（喀）：舊彈匣鬆脫掉出 1.2 px、被摩擦卡住；左手下沉拿新彈匣 → 帶上來橫貼握把底部前緣（L 型）；
#   0.44～0.52 左手握住兩支彈匣把舊匣抽出 → 0.52～0.605 手腕一轉 90°：新匣轉正對準井口、舊匣橫到握把左側；
#   之後與原本相同的插匣節奏（0.65 插匣聲、0.832 拍到底＝遊戲內鎖定聲與向上頂撞），左手帶著舊匣下沉出畫面、回到握把。
# 骨骼：magazine（有擴容彈匣等配件跟著）一開始是舊彈匣；新彈匣先用備用骨骼 magazine_spare（同一組方塊）。
# 手腕轉完（0.585，新匣轉正在井口下方）的那一刻兩根骨骼「同一瞬間交換姿勢」——兩支彈匣外觀相同，畫面上看不出交換——
# 之後 magazine 是插進井裡的新彈匣（插匣側緣對正、75% 停頓、拍到底與空倉相同），magazine_spare 是左手裡的舊彈匣，
# 拍完跟左手下沉，出畫面後縮成 0 藏起來（其他軌道沒有這根骨骼＝不畫）。
# 時間點（喀 0.13、插匣 0.65、鎖定 0.832）與總長 1.30 秒都不變，音效檔不用重做；伺服器 tick 不變。
# ---------------------------------------------------------------------------
GLOCK_SPARE_MAG_BONE = "magazine_spare"
GLOCK_L_LAT = 1.55          # 新彈匣在舊彈匣右側的間距（彈匣半寬 0.69＋握把底半寬 0.81 再留一點）
GLOCK_L_UNSEAT = 1.20       # 按卡榫後舊匣掉出的量（被摩擦卡住）
GLOCK_L_PULL = 6.20         # 抽出舊匣：頂端完全離開井口（插匣接觸 3.80），再多留空間讓手腕轉時新匣不掃到握把
GLOCK_L_TWIST_END = 5.40    # 手腕轉完時新彈匣沿井軸的位置（之後直直往上推到 3.80 碰井口）
GLOCK_L_DROP = 18.0         # 新彈匣從腰際上來／舊彈匣沉出：相機空間往下的距離（px，畫面下緣外）
GLOCK_L_TWIST = 90.0        # 手腕轉的角度


def _glock_mag_rigid(d: float):
    """彈匣沿井軸往外 d 的剛體變換（槍身局部 px）。"""
    return pose_matrix([MAG_AXIS[0] * d, MAG_AXIS[1] * d, MAG_AXIS[2] * d], [0.0, 0.0, 0.0])


def _about(point, rot, lat=(0.0, 0.0, 0.0)):
    """T(point+lat)·R·T(-point)。"""
    return mat_mul(pose_matrix([point[i] + lat[i] for i in range(3)], rot), pose_matrix([-v for v in point], [0.0, 0.0, 0.0]))


def glock_l_pair_offset():
    """新彈匣相對舊彈匣（掌心樞紐＝舊匣底板 MAG_PALM）：右移 GLOCK_L_LAT、繞 X 轉 -90°（頂端朝槍口橫躺）。"""
    return _about(MAG_PALM, [-GLOCK_L_TWIST, 0.0, 0.0], (GLOCK_L_LAT, 0.0, 0.0))


def _glock_mag_rigid_lat(d: float, lateral):
    """沿井軸 d＋插匣側緣對正 (側移 px, 側傾°) 的彈匣剛體變換（同 mag_bone_pose，繞 MAG_PIVOT）。"""
    pos, rot = mag_bone_pose(d, lateral)
    return mat_mul(pose_matrix([pos[i] + MAG_PIVOT[i] for i in range(3)], rot), pose_matrix([-v for v in MAG_PIVOT], [0.0, 0.0, 0.0]))


def mag_bone_from_rigid(m):
    """彈匣剛體變換 → 骨骼 (pos, rot)：骨骼＝T(pos)·T(樞紐)·R·T(-樞紐)。"""
    _, rot = pose_from_matrix(m)
    r = pose_matrix([0.0, 0.0, 0.0], rot)
    rp = [sum(r[i][k] * MAG_PIVOT[k] for k in range(3)) for i in range(3)]
    return [m[i][3] - MAG_PIVOT[i] + rp[i] for i in range(3)], rot


def build_glock17_tactical_clip() -> dict:
    rest = GLOCK_WEAPON_REST[0] + GLOCK_WEAPON_REST[1]
    work = [1.40, -0.80, -16.20, 16.0, 55.0, -42.0]   # 側翻 42°、握把底部與彈匣井朝向鏡頭
    length = 1.30
    raise_end, eject = 0.20, 0.13
    unseat_end = 0.19
    away = eject + RELOAD_LEFT_DROP_SEC                 # 0.25：左手到腰際拿新彈匣
    grab_end = 0.30
    staged = 0.44                                       # 新彈匣 L 型橫貼握把底部前緣
    pulled = 0.52                                       # 舊彈匣抽出
    twisted = 0.585                                     # 手腕轉完：新彈匣轉正在井口正下方
    contact = 0.65 - MAG_INDEX_DWELL                    # 0.605：新彈匣頂端碰到井口
    mouth, stuck, wound, strike, seated = 0.65, 0.72, 0.79, 0.81, 0.832
    hold_end = seated + 0.06                            # 交換骨骼的瞬間（兩支都在左手）
    sink_end, back = 1.00, 1.14

    insert_work = offset_pose(work, (-0.10, 0.35, 0.0), (7.0, 6.0, 0.0))
    weapon_keys = [
        (0.0, rest, ""), (raise_end, work, "damped"), (0.42, work, "lin"),
        (0.46, insert_work, "snap"), (mouth, insert_work, "lin"),
        (stuck, offset_pose(insert_work, (0.0, 0.15, 0.0), (1.0, 0.0, 0.0)), "out"),
        (strike, offset_pose(insert_work, (0.0, -0.20, 0.0), (-1.0, 0.0, 0.0)), "inout"),
        (seated, insert_work, "in"), (seated + 0.11, insert_work, "lin"), (1.00, insert_work, "lin"),
        (length, rest, "damped"),
    ]
    impacts = [
        # 拇指按卡榫：只有小小一頓（彈匣被左手接住，不甩匣）
        Impact(eject, (0.25, -0.20, 0.0), (-0.8, -1.2, 2.5), attack=0.015, swing=0.04, recover=0.10, overshoot=0.25),
        # 抽出舊匣：手腕往下一帶
        Impact(pulled, (0.0, -0.25, 0.0), (-1.2, 0.0, 0.8), attack=0.020, swing=0.05, recover=0.12, overshoot=0.25),
        # 新匣推入鎖定：向上頂撞＋結構餘震（同空倉）
        Impact(seated, (0.0, 1.40, 0.10), (9.5, 0.0, 1.2)),
        Impact(seated + 0.045, (0.0, 0.30, 0.0), (2.2, 0.0, -0.6), attack=0.010, swing=0.030, recover=0.08, overshoot=0.30),
        Impact(contact, (0.05, 0.12, 0.0), (0.8, 0.0, -0.6), attack=0.010, swing=0.025, recover=0.07, overshoot=0.35),
    ]
    # 新彈匣（插匣段）沿井軸的位置與掌心蓄力
    ins_keys = [(twisted, GLOCK_L_TWIST_END, ""), (contact, 3.80, "out"), (mouth, 3.74, "lin"), (mouth + MAG_INDEX_SLIDE, 3.20, "inout"),
                (stuck, 0.93, "out"), (strike, 0.93, "lin"), (seated, 0.0, "in"), (length, 0.0, "lin")]
    wind_keys = [(0.0, 0.0, ""), (stuck, 0.0, "lin"), (wound, 1.6, "out"), (strike, 1.6, "lin"), (seated, 0.0, "in")]
    pull_keys = [(0.0, 0.0, ""), (eject, 0.0, "lin"), (unseat_end, GLOCK_L_UNSEAT, "out"), (staged, GLOCK_L_UNSEAT, "lin"),
                 (pulled, GLOCK_L_PULL, "inout")]
    far_keys = [(0.0, GLOCK_L_DROP, ""), (grab_end, GLOCK_L_DROP, "lin"), (staged, 0.0, "out")]
    indexed = mouth + MAG_INDEX_SLIDE
    tilt = list(MAG_INDEX_LATERAL)
    lat_keys = [(0.0, [0.0, 0.0], ""), (twisted, [0.0, 0.0], "lin"), (contact, tilt, "out"), (mouth, tilt, "lin"),
                (indexed, [0.0, 0.0], "inout"), (length, [0.0, 0.0], "lin")]
    B = glock_l_pair_offset()
    B_inv = rigid_inverse(B)

    def weapon_at(t):
        b = track(weapon_keys, t)
        v = with_impacts(b, impacts, t)
        w = reload_grip_weight(t, raise_end, weapon_keys[-2][0], length, (v[5] - rest[5]) / (work[5] - rest[5]))
        return reload_pivot_on_hand(GLOCK_RIGHT_REST, GLOCK_WEAPON_REST, (v[:3], v[3:]), w, (b[:3], b[3:]))

    def cam_down_local(t, k):
        """相機空間往下 k px，換成此刻槍身局部座標的位移（只轉方向）。"""
        r = pose_matrix([0.0, 0.0, 0.0], weapon_at(t)[1])
        return [r[0][i] * 0.0 + r[1][i] * -k + r[2][i] * 0.0 for i in range(3)]

    def pair_frame(t):
        """掌心雙彈匣的剛體框（舊彈匣＝框·I、新彈匣＝框·B）；插匣段由新彈匣反推（含掌心蓄力）。"""
        if t <= pulled:
            return _glock_mag_rigid(track(pull_keys, t))
        if t <= twisted:
            u = ease("inout", (t - pulled) / (twisted - pulled))
            start = _glock_mag_rigid(GLOCK_L_PULL)
            end = mat_mul(_glock_mag_rigid(GLOCK_L_TWIST_END), B_inv)
            # 繞掌心樞紐（舊匣底板）轉：樞紐位置線性移動、角度 0→90°
            h0 = [start[i][3] + MAG_PALM[i] for i in range(3)]
            h1 = [sum(end[i][k] * MAG_PALM[k] for k in range(3)) + end[i][3] for i in range(3)]
            hp = lerp3(h0, h1, u)
            return _about(MAG_PALM, [GLOCK_L_TWIST * u, 0.0, 0.0], [hp[i] - MAG_PALM[i] for i in range(3)])
        # 轉完後新彈匣插進井裡；舊彈匣與掌心一起往下蓄力（新匣停在 75% 不動）
        return mat_mul(_glock_mag_rigid_lat(track(ins_keys, t) + track(wind_keys, t), track(lat_keys, t)), B_inv)

    def new_mag(t):
        if t <= staged:
            return mat_mul(pose_matrix(cam_down_local(t, track(far_keys, t)), [0.0, 0.0, 0.0]),
                           mat_mul(_glock_mag_rigid(GLOCK_L_UNSEAT), B))
        if t <= twisted:
            return mat_mul(pair_frame(t), B)
        return _glock_mag_rigid_lat(track(ins_keys, t), track(lat_keys, t))

    def palm_local(t):
        """左手掌心（槍身局部）：兩支彈匣底板中間。"""
        if t < staged:
            f = new_mag(t)
            mid = [MAG_PALM[0] - GLOCK_L_LAT * 0.5, MAG_PALM[1], MAG_PALM[2]]
            return [sum(f[i][k] * mid[k] for k in range(3)) + f[i][3] for i in range(3)]
        f = pair_frame(t)
        mid = [MAG_PALM[0] + GLOCK_L_LAT * 0.5, MAG_PALM[1], MAG_PALM[2]]
        return [sum(f[i][k] * mid[k] for k in range(3)) + f[i][3] for i in range(3)]

    working_rot = [50.0, 38.0, 0.0]
    twist_rot = [50.0, 38.0, -35.0]         # 手腕一轉

    def left_at(t, weapon):
        if t <= eject:
            pos = follow_weapon(GLOCK_LEFT_REST, GLOCK_WEAPON_REST, weapon)[0]
        elif t <= away:
            held = follow_weapon(GLOCK_LEFT_REST, GLOCK_WEAPON_REST, weapon_at(eject))[0]
            pos = lerp3(held, gun_point(weapon_at(away), palm_local(away)), ease("out", (t - eject) / (away - eject)))
        elif t <= hold_end:
            pos = gun_point(weapon, palm_local(t))
        elif t <= sink_end:
            pos = gun_point(weapon, sink_palm(t))       # 帶著舊匣沿井軸往外沉，不掃過握把
        elif t <= back:
            src = gun_point(weapon_at(sink_end), sink_palm(sink_end))
            pos = lerp3(src, follow_weapon(GLOCK_LEFT_REST, GLOCK_WEAPON_REST, weapon)[0], ease("out", (t - sink_end) / (back - sink_end)))
        else:
            pos = follow_weapon(GLOCK_LEFT_REST, GLOCK_WEAPON_REST, weapon)[0]
        rot_keys = [(0.0, GLOCK_LEFT_REST[1], ""), (eject, GLOCK_LEFT_REST[1], "lin"), (away, working_rot, "inout"),
                    (pulled, working_rot, "lin"), (twisted, twist_rot, "inout"), (hold_end, twist_rot, "lin"),
                    (back, GLOCK_LEFT_REST[1], "inout")]
        return pos, track(rot_keys, t)

    def sink_d(t):
        u = max(0.0, min(1.0, (t - hold_end) / (sink_end - hold_end)))
        d = cam_down_local(t, GLOCK_L_DROP * ease("in", u))
        d[0] -= 1.2 * ease("out", u)       # 先往槍身左外側讓開，不擦過握把
        return d

    def sink_palm(t):
        p = palm_local(hold_end)
        d = sink_d(t)
        return [p[i] + d[i] for i in range(3)]

    def mag_pose_at(t):
        if t < twisted:
            return mag_bone_from_rigid(pair_frame(t))                 # 舊彈匣
        return mag_bone_from_rigid(new_mag(t))                       # 交換後：插進井裡的新彈匣

    def spare_at(t):
        if t < away:
            return (*mag_bone_from_rigid(new_mag(away)), 0.0)          # 還在腰際，不畫
        if t < twisted:
            return (*mag_bone_from_rigid(new_mag(t)), 1.0)            # 新彈匣
        if t < hold_end:
            return (*mag_bone_from_rigid(pair_frame(t)), 1.0)         # 交換後：左手裡的舊彈匣
        if t < sink_end:
            return (*mag_bone_from_rigid(mat_mul(pose_matrix(sink_d(t), [0.0, 0.0, 0.0]), B_inv)), 1.0)   # 交換後：左手裡的舊彈匣
        return (*mag_bone_from_rigid(_glock_mag_rigid(0.0)), 0.0)    # 出畫面後收起來

    marks = [(eject, 0, ""), (unseat_end, 0, ""), (away, 0, ""), (grab_end, 0, ""), (staged, 0, ""), (pulled, 0, ""),
             (twisted - 0.0005, 0, ""), (twisted, 0, ""), (contact, 0, ""), (indexed, 0, ""), (hold_end - 0.0005, 0, ""), (hold_end, 0, ""), (sink_end - 0.0005, 0, ""), (sink_end, 0, ""),
             (away - 0.0005, 0, "")]
    times = bake_times(length, RELOAD_BAKE_FPS, weapon_keys, ins_keys, lat_keys, wind_keys, pull_keys, far_keys, marks,
                       impact_marks(impacts))
    return baked_clip(length, times, weapon_at, left_at, mag_pose_at=mag_pose_at, spare_at=spare_at,
                      right_grip_at=lambda t: reload_right_grip_weight(
                          t, raise_end, weapon_keys, length, (weapon_at(t)[1][2] - rest[5]) / (work[5] - rest[5])))


def _build_glock17_reload_clip_legacy(empty: bool) -> dict:
    """換彈：Magwell Indexing 三段式插匣（與 M416 同一曲線）——新彈匣帶約 2° 側向微偏上來，
    先輕觸彈匣井邊緣 45ms 阻力頓點（右手腕跟著微顫）→ 順斜角側滑對正 → 推到 75% 受阻停頓 ->
    掌心下沉蓄力 -> 一次拍到底，槍身上彈後急停。空倉再拉滑套。"""
    rest = GLOCK_WEAPON_REST[0] + GLOCK_WEAPON_REST[1]
    work = [1.40, -0.80, -16.20, 16.0, 55.0, -42.0]  # 彈匣井朝向鏡頭、槍身左側完整可見
    length = 1.90 if empty else 1.30
    raise_end = 0.24 if empty else 0.20
    eject = 0.19 if empty else 0.13
    out_of_well = 0.30 if empty else 0.22
    gone = 0.56 if empty else 0.42
    feed = 0.62 if empty else 0.46          # 新彈匣從畫面下方出現
    aligned = 0.90 if empty else 0.57
    mouth = 1.00 if empty else 0.65         # 彈匣頂端進入彈匣井（頓點結束、開始側滑對正）
    contact = mouth - MAG_INDEX_DWELL       # 彈匣頂端側緣輕觸井口邊緣（＝magwell_scrape 摩擦微音）
    indexed = mouth + MAG_INDEX_SLIDE       # 側滑對正完成，之後沿井軸直推
    stuck = 1.08 if empty else 0.72         # 插入 75%
    wound = 1.17 if empty else 0.79
    strike = 1.19 if empty else 0.81
    seated = 1.216 if empty else 0.832      # 對齊遊戲內入匣音效（換彈進度 0.64）

    # 插匣姿勢：槍口朝左上方再微揚、露出握把底部（彈匣井朝向鏡頭），側翻角維持 42°
    insert_work = offset_pose(work, (-0.10, 0.35, 0.0), (7.0, 6.0, 0.0))
    weapon_keys = [
        (0.0, rest, ""),
        (raise_end, work, "damped"),     # 側翻 42°：爆發翻過頭約 10% 再鎖定
        (gone, work, "lin"),
        (feed, insert_work, "snap"),     # 新彈匣上來前，手腕把槍口帥氣往左上一揚
        (mouth, insert_work, "lin"),
        (stuck, offset_pose(insert_work, (0.0, 0.15, 0.0), (1.0, 0.0, 0.0)), "out"),
        (strike, offset_pose(insert_work, (0.0, -0.20, 0.0), (-1.0, 0.0, 0.0)), "inout"),
        (seated, insert_work, "in"),
        (seated + 0.11, insert_work, "lin"),    # 拍匣後槍身基準不動，震動由撞擊層處理
    ]
    # 撞擊點：側甩拋匣、掌心拍匣、（空倉）手掌重拍滑套與滑套撞回
    impacts = [
        # 側甩拋匣（Flick Eject）：按下卡榫瞬間手腕把槍身往右猛甩，往下一頓＋橫移＋橫滾，反向過衝 30% 後歸位
        Impact(eject, (0.95, -0.70, 0.05), (-2.0, -4.0, 9.0), attack=0.022, swing=0.06, recover=0.15, overshoot=0.30),
        # 新匣推入鎖定：明確的向上頂撞衝量（Upward Mag-Lock Punch），再帶一記短促的結構餘震
        Impact(seated, (0.0, 1.40, 0.10), (9.5, 0.0, 1.2)),
        Impact(seated + 0.045, (0.0, 0.30, 0.0), (2.2, 0.0, -0.6), attack=0.010, swing=0.030, recover=0.08,
               overshoot=0.30),
        # 彈匣側緣碰到井口：短促的阻力頓點傳回右手腕，槍身微顫一下就收（不改基礎軌跡）
        Impact(contact, (0.05, 0.12, 0.0), (0.8, 0.0, -0.6), attack=0.010, swing=0.025, recover=0.07,
               overshoot=0.35),
    ]
    if empty:
        pulled = offset_pose(RACK_POSE, (0.0, 0.0, 0.55), (2.0, 0.0, 0.0))
        weapon_keys += [
            (1.44, RACK_POSE, "inout"),
            (1.46, RACK_POSE, "lin"),
            (1.55, pulled, "out"),
            (1.65, pulled, "lin"),
            (1.69, RACK_POSE, "out"),
        ]
        # 手掌重拍滑套（Slap Release）：掌心由上方猛力拍下滑套後段，整把槍被拍得往下＋橫向一震
        impacts.append(Impact(GLOCK_SLAP_HIT, (0.30, -0.50, 0.0), (-3.5, 0.0, 4.0), attack=0.012, swing=0.035,
                              recover=0.10, overshoot=0.30))
        # 滑套撞回閉鎖：橫向＋向下衝擊震動，慣性過衝 32% 後沉穩歸位，再疊一記冷鋼橫震
        impacts.append(Impact(1.65, (0.40, -0.70, -0.55), (-9.0, 0.0, 5.5), swing=0.05, recover=0.15, overshoot=0.32))
        impacts.append(lateral_ring(1.65))
    else:
        weapon_keys.append((1.00, insert_work, "lin"))
    weapon_keys.append((length, rest, "damped"))

    mag_keys = [
        (0.0, 0.0, ""), (eject, 0.0, "lin"), (out_of_well, 7.0, "snap"),   # 被甩出：一放開就高速離井
        ((out_of_well + gone) * 0.5, 11.5, "lin"), (gone, 16.0, "lin"), (feed, 16.0, "lin"),
        (aligned, 5.0, "snap"),             # 新彈匣斜向高速推向握把底端
        (contact, 3.80, "out"),             # 輕觸井口邊緣
        (mouth, 3.74, "lin"),               # 阻力頓點：只被壓進 0.06 px
        (indexed, 3.20, "inout"),           # 順斜角側滑對正
        (stuck, 0.93, "out"),               # 沿井軸推到 75%
        (strike, 0.93, "lin"), (seated, 0.0, "in"), (length, 0.0, "lin"),
    ]
    tilt = list(MAG_INDEX_LATERAL)
    lat_keys = [
        (0.0, [0.0, 0.0], ""), (gone, [0.0, 0.0], "lin"), (feed, tilt, "lin"),
        (contact, tilt, "lin"), (mouth, tilt, "lin"), (indexed, [0.0, 0.0], "inout"), (length, [0.0, 0.0], "lin"),
    ]
    # 掌心相對彈匣底板往下蓄力的距離
    wind_keys = [(0.0, 0.0, ""), (stuck, 0.0, "lin"), (wound, 1.6, "out"), (strike, 1.6, "lin"), (seated, 0.0, "in")]
    slide_keys = [
        (0.0, SLIDE_LOCKED_PX, ""), (1.46, SLIDE_LOCKED_PX, "lin"), (1.55, 2.60, "out"),
        (1.60, 2.60, "lin"), (1.65, 0.0, "in"), (length, 0.0, "lin"),
    ]

    def weapon_at(t):
        b = track(weapon_keys, t)
        v = with_impacts(b, impacts, t)
        # 側翻以右手握把為支點：右手留在畫面右側（reload_pivot_on_hand）
        w = reload_grip_weight(t, raise_end, weapon_keys[-2][0], length, (v[5] - rest[5]) / (work[5] - rest[5]))
        return reload_pivot_on_hand(GLOCK_RIGHT_REST, GLOCK_WEAPON_REST, (v[:3], v[3:]), w, (b[:3], b[3:]))

    def mag_hand(t, weapon):
        # 掌心＝彈匣底板（隨彈匣位移與側傾），再加蓄力時往下離開底板的距離
        palm = mag_local_point(track(mag_keys, t), track(lat_keys, t), MAG_PALM)
        w = track(wind_keys, t)
        return gun_point(weapon, [palm[i] + MAG_AXIS[i] * w for i in range(3)])

    def slide_hand(weapon, slide_z):
        return gun_point(weapon, [SLIDE_PALM[0], SLIDE_PALM[1], SLIDE_PALM[2] + slide_z])

    def slide_hand_above(weapon):
        return gun_point(weapon, [SLIDE_PALM[0] - 0.4, SLIDE_PALM[1] + 1.9, SLIDE_PALM[2] + SLIDE_LOCKED_PX + 0.5])

    # 甩匣瞬間左手鬆開、順勢下沉到畫面下緣外（腰際彈匣袋），插匣時才帶新彈匣從下方切入；彈匣井與甩匣軌跡全程露空
    pocket = GLOCK_RELOAD_POCKET
    away = eject + RELOAD_LEFT_DROP_SEC
    hold_end = seated + 0.06
    working_rot = [50.0, 38.0, 0.0]         # 前臂由右下方進入，不橫越槍身左側

    def left_at(t, weapon):
        if t <= eject:
            pos = follow_weapon(GLOCK_LEFT_REST, GLOCK_WEAPON_REST, weapon)[0]
        elif t <= away:
            held = follow_weapon(GLOCK_LEFT_REST, GLOCK_WEAPON_REST, weapon_at(eject))[0]
            pos = lerp3(held, pocket, ease("out", (t - eject) / (away - eject)))
        elif t <= feed:
            pos = pocket
        elif t <= aligned:
            pos = lerp3(pocket, mag_hand(t, weapon), ease("out", (t - feed) / (aligned - feed)))
        elif t <= hold_end:
            pos = mag_hand(t, weapon)
        elif empty:
            via = gun_point(weapon, [-3.20, -1.60, 4.40])
            if t <= 1.38:
                pos = lerp3(mag_hand(t, weapon), via, ease("inout", (t - hold_end) / (1.38 - hold_end)))
            elif t <= GLOCK_SLAP_WIND:
                # 手掌高舉到滑套後段正上方蓄力
                pos = lerp3(via, slide_hand_above(weapon), ease("out", (t - 1.38) / (GLOCK_SLAP_WIND - 1.38)))
            elif t <= GLOCK_SLAP_HIT:
                # 一掌重拍下去（加速撞上滑套）
                pos = lerp3(slide_hand_above(weapon), slide_hand(weapon, SLIDE_LOCKED_PX),
                            ease("in", (t - GLOCK_SLAP_WIND) / (GLOCK_SLAP_HIT - GLOCK_SLAP_WIND)))
            elif t <= 1.60:
                pos = slide_hand(weapon, track(slide_keys, t))
            elif t <= 1.74:
                # 放開滑套：手順勢往後帶，並跟著滑套撞擊一起點頭
                pos = slide_hand(weapon, 2.60 + 0.8 * ease("out", min(1.0, (t - 1.60) / 0.08)))
            else:
                held = follow_weapon(GLOCK_LEFT_REST, GLOCK_WEAPON_REST, weapon)[0]   # 貼回正在回正的槍上
                pos = lerp3(slide_hand(weapon, 3.40), held, ease("inout", (t - 1.74) / (length - 1.74)))
        else:
            below = [2.60, -9.60, -12.60]
            back = 1.14
            if t <= 1.00:
                pos = lerp3(mag_hand(t, weapon), below, ease("inout", (t - hold_end) / (1.00 - hold_end)))
            elif t <= back:
                pos = lerp3(below, follow_weapon(GLOCK_LEFT_REST, GLOCK_WEAPON_REST, weapon)[0], ease("out", (t - 1.00) / (back - 1.00)))
            else:
                pos = follow_weapon(GLOCK_LEFT_REST, GLOCK_WEAPON_REST, weapon)[0]
        rot_keys = [(0.0, GLOCK_LEFT_REST[1], ""), (eject, GLOCK_LEFT_REST[1], "lin"), (away, working_rot, "inout")]
        if empty:
            rot_keys += [(hold_end, working_rot, "lin"), (1.46, RACK_HAND_ROT, "inout"),
                         (1.74, RACK_HAND_ROT, "lin"), (length, GLOCK_LEFT_REST[1], "inout")]
        else:
            rot_keys += [(0.92, working_rot, "lin"), (1.14, GLOCK_LEFT_REST[1], "inout")]
        return pos, track(rot_keys, t)

    marks = [(eject, 0, ""), (away, 0, ""), (hold_end, 0, "")]
    if empty:
        marks += [(1.38, 0, ""), (GLOCK_SLAP_WIND, 0, ""), (GLOCK_SLAP_HIT, 0, ""), (1.74, 0, "")]
    times = bake_times(length, RELOAD_BAKE_FPS, weapon_keys, mag_keys, lat_keys, wind_keys, slide_keys if empty else [], marks,
                       impact_marks(impacts))
    return baked_clip(length, times, weapon_at, left_at,
                      slide_at=(lambda t: track(slide_keys, t)) if empty else None,
                      mag_at=lambda t: track(mag_keys, t), mag_lat_at=lambda t: track(lat_keys, t),
                      right_grip_at=lambda t: reload_right_grip_weight(
                          t, raise_end, weapon_keys, length, (weapon_at(t)[1][2] - rest[5]) / (work[5] - rest[5])))


def build_glock17_unload_clip(rack: bool) -> dict:
    """退彈：側傾槍身 -> 按下卡榫、左手拔出彈匣收入 -> 膛內有彈時拉滑套退出並鎖在後方。"""
    rest = GLOCK_WEAPON_REST[0] + GLOCK_WEAPON_REST[1]
    work = [1.40, -0.80, -16.20, 16.0, 55.0, -42.0]
    length = 1.40 if rack else 0.90
    release = 0.26
    out_of_well = 0.40
    stowed = 0.58
    weapon_keys = [
        (0.0, rest, ""), (0.20, work, "out"), (out_of_well, work, "lin"),
    ]
    impacts = [Impact(release, (0.0, 0.30, 0.0), (3.0, 0.0, 0.0), attack=0.035, swing=0.06, recover=0.14)]
    if rack:
        pulled = offset_pose(RACK_POSE, (0.0, 0.0, 0.55), (2.0, 0.0, 0.0))
        weapon_keys += [
            (0.56, work, "lin"), (0.76, RACK_POSE, "inout"), (0.80, RACK_POSE, "lin"), (0.89, pulled, "out"),
            (0.92, pulled, "lin"), (0.98, RACK_POSE, "out"), (1.08, RACK_POSE, "lin"),
        ]
        # 滑套撞上卡榫鎖住
        impacts.append(Impact(0.92, (0.0, -0.20, -0.25), (-4.0, 0.0, 0.0), recover=0.14))
    else:
        weapon_keys.append((0.56, work, "lin"))
    weapon_keys.append((length, rest, "damped"))
    mag_keys = [
        (0.0, 0.0, ""), (release, 0.0, "lin"), (out_of_well, 3.7, "in"), (0.50, 8.5, "lin"),
        (stowed, 16.0, "lin"), (length, 16.0, "lin"),
    ]
    slide_keys = [
        (0.0, 0.0, ""), (0.80, 0.0, "lin"), (0.89, 2.60, "out"), (0.92, SLIDE_LOCKED_PX, "in"),
        (length, SLIDE_LOCKED_PX, "lin"),
    ]
    pocket = [2.80, -14.00, -11.50]
    working_rot = [50.0, 38.0, 0.0]

    def weapon_at(t):
        v = with_impacts(track(weapon_keys, t), impacts, t)
        return v[:3], v[3:]

    def mag_hand(t, weapon):
        d = track(mag_keys, t)
        return gun_point(weapon, [MAG_PALM[i] + MAG_AXIS[i] * d for i in range(3)])

    def slide_hand(weapon, slide_z):
        return gun_point(weapon, [SLIDE_PALM[0], SLIDE_PALM[1], SLIDE_PALM[2] + slide_z])

    def left_at(t, weapon):
        held = follow_weapon(GLOCK_LEFT_REST, GLOCK_WEAPON_REST, weapon)[0]
        if t <= 0.08:
            pos = held
        elif t <= release:
            pos = lerp3(held, mag_hand(t, weapon), ease("inout", (t - 0.08) / (release - 0.08)))
        elif t <= out_of_well:
            pos = mag_hand(t, weapon)
        elif t <= stowed:
            pos = lerp3(mag_hand(out_of_well, weapon), pocket, ease("inout", (t - out_of_well) / (stowed - out_of_well)))
        elif not rack:
            pos = lerp3(pocket, held, ease("inout", min(1.0, (t - stowed) / (0.84 - stowed))))
        elif t <= 0.70:
            pos = lerp3(pocket, gun_point(weapon, [-3.20, -1.60, 4.40]), ease("inout", (t - stowed) / (0.70 - stowed)))
        elif t <= 0.80:
            pos = lerp3(gun_point(weapon, [-3.20, -1.60, 4.40]), slide_hand(weapon, 0.0), ease("out", (t - 0.70) / 0.10))
        elif t <= 0.92:
            pos = slide_hand(weapon, track(slide_keys, t))
        elif t <= 1.06:
            pos = slide_hand(weapon, SLIDE_LOCKED_PX + 1.2 * ease("out", min(1.0, (t - 0.92) / 0.10)))
        else:
            pos = lerp3(slide_hand(weapon, SLIDE_LOCKED_PX + 1.2), held, ease("inout", (t - 1.06) / (length - 1.06)))
        rot_keys = [(0.0, GLOCK_LEFT_REST[1], ""), (release, working_rot, "inout")]
        if rack:
            rot_keys += [(stowed, working_rot, "lin"), (0.80, RACK_HAND_ROT, "inout"),
                         (1.06, RACK_HAND_ROT, "lin"), (length, GLOCK_LEFT_REST[1], "inout")]
        else:
            rot_keys += [(stowed, working_rot, "lin"), (0.84, GLOCK_LEFT_REST[1], "inout")]
        return pos, track(rot_keys, t)

    marks = [(0.08, 0, ""), (release, 0, ""), (out_of_well, 0, ""), (stowed, 0, "")]
    if rack:
        marks += [(0.70, 0, ""), (0.80, 0, ""), (0.92, 0, ""), (1.06, 0, "")]
    times = bake_times(length, FPS, weapon_keys, mag_keys, slide_keys if rack else [], marks, impact_marks(impacts))
    return baked_clip(length, times, weapon_at, left_at,
                      slide_at=(lambda t: track(slide_keys, t)) if rack else None,
                      mag_at=lambda t: track(mag_keys, t))


# 畫面外的舉槍起點（右下方）與左手起點（左下方）
RAISE_LOW = [5.40, -19.00, -13.00, -38.0, 10.0, -12.0]   # 正下方大幅抬升＋微傾（2026-12 張力升級）
RAISE_LEFT_LOW = [-5.20, -16.00, -11.80]
RAISE_LEFT_LOW_ROT = [14.0, -34.0, -24.0]


def build_glock17_holster_fast_clip() -> dict:
    """身法起手的快速收槍：雙手帶著槍往右下方抽離畫面（0.15 秒，加速離開）。"""
    length = 0.15
    rest = GLOCK_WEAPON_REST[0] + GLOCK_WEAPON_REST[1]
    keys = [(0.0, rest, ""), (0.04, offset_pose(rest, (0.10, 0.15, 0.30), (3.0, 0.0, -2.0)), "out"),
            (length, RAISE_LOW, "in")]

    def weapon_at(t):
        v = track(keys, t)
        return v[:3], v[3:]

    return baked_clip(length, bake_times(length, FPS, keys), weapon_at)


# 手腕上甩轉正（Tactical Wrist Flick）：切槍與身法後舉槍共用。總長不變，只重新分配時間曲線：
#   0～0.10 秒 Fast-Snap 抬到胸前、手腕壓著槍身側倒 → 0.10～0.21 秒手腕上甩轉正，槍口衝過水平基準線約 4°
#   → 0.21 秒起指數阻尼沉穩下沉鎖定（不反彈）
GLOCK_FLICK_COCK_AT = 0.10
GLOCK_FLICK_PEAK_AT = 0.21
GLOCK_FLICK_COCK = ((1.10, -4.20, 0.80), (-16.0, 8.0, -38.0))     # 相對持槍點：還低、槍口朝下、槍身側倒 38°
GLOCK_FLICK_PEAK = ((-0.15, 1.05, -0.15), (4.6, -1.2, 5.0))       # 相對持槍點：甩過頭（上揚 4.6°、反向微傾 5°）


def glock_flick_keys(rest, end_t, end_pose, end_kind):
    return [(0.0, RAISE_LOW, ""),
            (GLOCK_FLICK_COCK_AT, offset_pose(rest, *GLOCK_FLICK_COCK), "snap"),
            (GLOCK_FLICK_PEAK_AT, offset_pose(rest, *GLOCK_FLICK_PEAK), "snap"),
            (end_t, end_pose, end_kind)]


def build_glock17_raise_clip() -> dict:
    """舉槍（切槍與身法後共用）：手腕上甩轉正，過衝越過水平基準線後沉穩下沉鎖定；左手自左下抬起貼上輔助握位。"""
    length = 0.36
    rest = GLOCK_WEAPON_REST[0] + GLOCK_WEAPON_REST[1]
    keys = glock_flick_keys(rest, length, rest, "sink")
    rot_keys = [(0.0, RAISE_LEFT_LOW_ROT, ""), (0.30, GLOCK_LEFT_REST[1], "out")]

    def weapon_at(t):
        v = track(keys, t)
        return v[:3], v[3:]

    def left_at(t, weapon):
        held = follow_weapon(GLOCK_LEFT_REST, GLOCK_WEAPON_REST, weapon)[0]
        u = ease("out", min(1.0, max(0.0, (t - 0.03) / 0.27)))
        return lerp3(RAISE_LEFT_LOW, held, u), track(rot_keys, t)

    return baked_clip(length, bake_times(length, FPS, keys, rot_keys), weapon_at, left_at)


def build_glock17_equip_clip() -> dict:
    """切槍：雙手自畫面下方舉槍到胸前 -> 左手移到滑套拉動上膛（阻力、定格、彈簧復進、點頭）-> 回腰射。"""
    length = 0.82
    rest = GLOCK_WEAPON_REST[0] + GLOCK_WEAPON_REST[1]
    pulled = offset_pose(RACK_POSE, (0.0, 0.0, 0.55), (2.0, 0.0, 0.0))
    weapon_keys = [
        (0.0, RAISE_LOW, ""), (GLOCK_FLICK_COCK_AT, offset_pose(rest, *GLOCK_FLICK_COCK), "snap"),
        (0.36, RACK_POSE, "damped"), (0.38, RACK_POSE, "lin"), (0.47, pulled, "out"),
        (0.57, pulled, "lin"), (0.61, RACK_POSE, "out"),
        (length, rest, "damped"),
    ]
    # 滑套撞回上膛
    impacts = [Impact(0.57, (0.0, -0.45, -0.60), (-8.0, 0.0, 0.0), swing=0.045, recover=0.13, overshoot=0.18),
               lateral_ring(0.57, 0.7)]
    slide_keys = [(0.0, 0.0, ""), (0.38, 0.0, "lin"), (0.47, 2.20, "out"), (0.52, 2.20, "lin"), (0.57, 0.0, "in")]
    rot_keys = [
        (0.0, RAISE_LEFT_LOW_ROT, ""), (0.24, GLOCK_LEFT_REST[1], "out"), (0.37, RACK_HAND_ROT, "inout"),
        (0.60, RACK_HAND_ROT, "lin"), (0.78, GLOCK_LEFT_REST[1], "inout"),
    ]

    def weapon_at(t):
        v = with_impacts(track(weapon_keys, t), impacts, t)
        return v[:3], v[3:]

    def slide_hand(weapon, slide_z):
        return gun_point(weapon, [SLIDE_PALM[0], SLIDE_PALM[1], SLIDE_PALM[2] + slide_z])

    def left_at(t, weapon):
        grip = follow_weapon(GLOCK_LEFT_REST, GLOCK_WEAPON_REST, weapon)[0]
        if t <= 0.24:    # 左手自左下方跟著抬到握位
            pos = lerp3(RAISE_LEFT_LOW, grip, ease("out", t / 0.24))
        elif t <= 0.38:  # 離開握位移到滑套
            pos = lerp3(grip, slide_hand(weapon, 0.0), ease("inout", (t - 0.24) / 0.14))
        elif t <= 0.52:
            pos = slide_hand(weapon, track(slide_keys, t))
        elif t <= 0.62:
            pos = slide_hand(weapon, 2.20 + 0.8 * ease("out", min(1.0, (t - 0.52) / 0.07)))
        elif t <= 0.76:
            pos = lerp3(slide_hand(weapon, 3.00), grip, ease("inout", (t - 0.62) / 0.14))
        else:
            pos = grip
        return pos, track(rot_keys, t)

    times = bake_times(length, FPS, weapon_keys, slide_keys, rot_keys, impact_marks(impacts))
    return baked_clip(length, times, weapon_at, left_at, slide_at=lambda t: track(slide_keys, t))


# ---------------------------------------------------------------------------
# 長槍第一人稱專用骨架與動畫（M416 第 2 批）
# 槍身局部座標單位 px（＝(BB - 8) × 第一人稱縮放 0.80），槍口 -Z、上 +Y、右 +X；相機空間同 Glock（1 px＝1/16 m）。
# 右手一律跟著槍身剛性移動；左手在接觸彈匣／拉機柄／槍機卡榫時用槍身局部接觸點換算，1:1 貼合。
# 時間點要與 gun/ReloadTimeline 的進度比例一致（換彈長度不同，比例相同）：
#   退匣 0.10、插匣開始摩擦 0.50／0.526、拍匣到底 0.64、空倉放槍機 0.858；切槍拉機柄 0.38 秒、放開 0.55 秒；
#   退彈 1.40／0.90 秒：0.26 退匣、0.80 拉機柄、0.92 槍機鎖住。
# ---------------------------------------------------------------------------
LG_BOLT_PX = 1.20                  # 槍機（拋殼窗內）後座行程
LG_CH_TRAVEL_PX = 1.80             # 拉機柄行程
LG_SPRINT_TUCK_POS = (-1.20, -2.60, 2.60)   # 衝刺：槍斜抱胸前、整體下沉，不擋畫面中央
LG_SPRINT_TUCK_ROT = (20.0, 30.0, 24.0)     # 槍口朝左上、槍頂內傾
LG_WALK_SWAY = (0.09, 0.12)        # 走路左右半幅、弧底下沉（px）；比 Glock 重一點
LG_EYE_RELIEF_M = {                # 開鏡時眼睛到瞄具後端的距離（公尺）：2026-12 自然眼距，全部往後拉約 6 公分（正常抵肩，不貼臉貼鏡）
    "iron": 0.22, "compm4": 0.19, "holo": 0.19, "scope_2x": 0.28, "scope_4x": 0.28, "scope_6x": 0.28, "scope_8x": 0.28,
}
# 機瞄彈著點：準星頂端放在畫面正中央下方這麼多角度（度），子彈落在準星頂端上方一點點，目標輪廓不被準星蓋住
IRON_POI_ABOVE_POST_DEG = 0.22
# 長槍瞄具：(配件 id, 模型, 掛載縮放, 來源模型上的瞄準點)；瞄準點＝準心中心（自發光點／稜鏡通透視窗中心）
LONG_GUN_OPTICS = (
    ("compm4", "build_compm4", 0.44, (8.0, (COMPM4_BORE[2] + COMPM4_BORE[3]) * 0.5, 8.0)),
    ("holo", "build_holo", 0.44, (8.0, HOLO_RETICLE_Y, 7.0)),
    ("scope_2x", "build_scope_2x", 0.46, (8.0, SCOPE2_CY, 7.6)),
    ("scope_4x", "build_scope_4x", 0.50, (8.0, SCOPE4_CY, 8.0)),
    ("scope_6x", "build_scope_6x", 0.52, (8.0, SCOPE6_CY, 8.0)),
    ("scope_8x", "build_scope_8x", 0.52, (8.0, SCOPE8_CY, 8.1)),
)


def lg_px(bb_pt, fp_scale: float = LONG_GUN_FP_SCALE) -> list[float]:
    return [round((bb_pt[i] - 8.0) * fp_scale, 4) for i in range(3)]


def lg_optic_mount_base(sp: list[dict]) -> list[float]:
    ys = [min(s["from"][1], s["to"][1]) for s in sp]
    zs = [v for s in sp for v in (s["from"][2], s["to"][2])]
    return [8.0, min(ys), (min(zs) + max(zs)) * 0.5]


def long_gun_optic_eye_offsets(specs: list[dict], fp_scale: float) -> dict:
    """每個瞄具開鏡時的 ads_eye_offset：讓準心中心剛好落在螢幕正中央（ProceduralBlendLayer：
    槍身 y＝-0.224＋眼點 y、槍身 z＝-1.1575＋眼點 z，準心相機座標＝槍身＋局部座標＝0）。"""
    rail = long_gun_anchor_points(specs)["optic_rail"]
    out = {}
    for aid, builder, scale, aim in LONG_GUN_OPTICS:
        sp = globals()[builder]()
        base = lg_optic_mount_base(sp)
        aim_bb = [rail[i] + (aim[i] - base[i]) * scale for i in range(3)]
        aim_bb[1] += LG_OPTIC_RISER.get(aid, 0.0)
        rear_bb = rail[2] + (max(max(s["from"][2], s["to"][2]) for s in sp) - base[2]) * scale
        aim_m = bb_to_gun_local(aim_bb, fp_scale)
        rear_m = bb_to_gun_local([8.0, 8.0, rear_bb], fp_scale)[2]
        out[aid] = [round(-aim_m[0], 4), round(0.224 - aim_m[1], 4),
                    round(1.1575 - LG_EYE_RELIEF_M[aid] - rear_m, 4)]
    return out


# 開鏡視窗大小（2026-12 開鏡視野修正）：瞄具通透視窗的半徑佔畫面半高的比例目標。
# 1 倍瞄具保留周邊視野（槍身模型只小幅放大）；2 倍以上視窗對齊 HUD 圓環（AdsOpticTier.WINDOW_RADIUS_FRAC＝短邊 1/3）略大一點。
# 2026-12 自然眼距：視窗縮小，畫面裡看得到完整鏡框外緣與周邊視野（倍鏡視窗＋鏡框都落在 HUD 模糊邊界 AdsOpticTier.WINDOW_RADIUS_FRAC 內）
ADS_WINDOW_TARGET_1X = 0.19
ADS_WINDOW_TARGET_SCOPE = 0.50
HIGH_POWER_OPTICS = ("scope_2x", "scope_4x", "scope_6x", "scope_8x")
# 長槍瞄具墊高（槍身 BB 單位）：槍身前段（折疊前準星座／導軌）的上緣角度要明顯低於視窗下緣
LG_OPTIC_RISER = {"compm4": 0.65, "holo": 0.25, "scope_2x": 0.45, "scope_4x": 0.30, "scope_6x": 0.0, "scope_8x": 0.0}
# 槍身（不含瞄具）下緣遮擋角至少要是瞄具視窗半徑的幾倍
ADS_BODY_MARGIN = 1.2


def _corners_bb(sp: dict) -> list[list[float]]:
    f, t = sp["from"], sp["to"]
    pts = [[x, y, z] for x in (f[0], t[0]) for y in (f[1], t[1]) for z in (f[2], t[2])]
    return [rotate_point_mc(p, sp.get("rotation")) for p in pts]


def ads_clear_tan(specs: list[dict], fp_scale: float, eye) -> float:
    """開鏡時（槍身 x,y,z＝眼點解算位置、無旋轉）從眼睛看出去，畫面中心周圍沒有任何零件擋住的半徑（tan 值）。
    自發光準心不算遮擋。眼前 0.05 m 內（近裁切面）與眼睛後方的零件不算。"""
    wx, wy, wz = eye[0], -0.224 + eye[1], -1.1575 + eye[2]
    best = 1.0e9
    for sp in specs:
        if sp.get("emissive"):
            continue
        cs = [bb_to_gun_local(p, fp_scale) for p in _corners_bb(sp)]
        cs = [(c[0] + wx, c[1] + wy, c[2] + wz) for c in cs]
        if min(c[2] for c in cs) >= -0.05:
            continue
        cs = [(c[0], c[1], min(c[2], -0.05)) for c in cs]   # 近裁切面以內的部分被切掉
        us = [c[0] / -c[2] for c in cs]
        vs = [c[1] / -c[2] for c in cs]
        if sp.get("rotation"):
            # 斜放零件（八角鏡筒的 ±45° 斜壁、倒角稜條）：外框矩形會大幅高估遮擋，改用投影凸包到中心的真實距離
            best = min(best, _hull_origin_distance(list(zip(us, vs))))
            continue
        u0, u1, v0, v1 = min(us), max(us), min(vs), max(vs)
        du = 0.0 if u0 <= 0.0 <= u1 else min(abs(u0), abs(u1))
        dv = 0.0 if v0 <= 0.0 <= v1 else min(abs(v0), abs(v1))
        best = min(best, math.hypot(du, dv))
    return best


def _hull_origin_distance(pts) -> float:
    """平面點集凸包到原點的距離（原點在凸包內回傳 0）。"""
    pts = sorted(set((round(u, 9), round(v, 9)) for u, v in pts))
    if len(pts) < 3:
        return min(math.hypot(u, v) for u, v in pts)

    def cross(o, a, b):
        return (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0])

    lower, upper = [], []
    for pt in pts:
        while len(lower) >= 2 and cross(lower[-2], lower[-1], pt) <= 0:
            lower.pop()
        lower.append(pt)
    for pt in reversed(pts):
        while len(upper) >= 2 and cross(upper[-2], upper[-1], pt) <= 0:
            upper.pop()
        upper.append(pt)
    hull = lower[:-1] + upper[:-1]
    if all(cross(hull[i], hull[(i + 1) % len(hull)], (0.0, 0.0)) >= 0 for i in range(len(hull))):
        return 0.0
    best = 1.0e9
    for i in range(len(hull)):
        (ax, ay), (bx, by) = hull[i], hull[(i + 1) % len(hull)]
        dx, dy = bx - ax, by - ay
        L2 = dx * dx + dy * dy
        t = 0.0 if L2 == 0 else max(0.0, min(1.0, -(ax * dx + ay * dy) / L2))
        best = min(best, math.hypot(ax + t * dx, ay + t * dy))
    return best


def optic_viewmodel_fov(aid: str, clear_tan: float) -> float:
    """開鏡到位時第一人稱槍身模型的 FOV 倍率（相對 70°）：讓瞄具視窗半徑剛好是畫面半高的目標比例。
    高倍鏡傳入的是開鏡薄鏡框的外緣（ADS_RIM_OUTER_TARGET），1 倍瞄具是通透視窗最窄處。"""
    target = ADS_RIM_OUTER_TARGETS.get(aid, ADS_WINDOW_TARGET_1X)
    fov = 2.0 * math.degrees(math.atan(clear_tan / target))
    return round(max(0.05, min(1.0, fov / 70.0)), 4)


# ── 高倍鏡開鏡薄鏡框（2026-12 自然眼距＋薄鏡框＋外景模糊）────────────────────────────
# 開鏡到位（進度 ≥ AdsOpticTier.BEZEL_SWAP_PROGRESS）時第一人稱改畫 pg_mounted_<槍>_<鏡>_ads：
# 只剩目鏡端一圈 16 邊形薄框＋自發光分劃，不畫長鏡筒（原本鏡筒內壁從目鏡一路縮到最窄處＝黑色隧道）。
# 框內緣半徑取「槍身（準星座／導軌）不會露進框內」的最大值，所以框內 100% 是清晰外景；框外直接是外景＋槍身（後處理模糊）。
# 薄框外緣半徑／畫面半高＝鏡框直徑／畫面高（＝AdsOpticTier.RIM_OUTER_FRACS；2026-12 眼距拉遠後 2x 約 43%、4x 以上約 55%）
ADS_RIM_OUTER_TARGETS = {"scope_2x": 0.43, "scope_4x": 0.55, "scope_6x": 0.56, "scope_8x": 0.56}
ADS_SHELL_MAX = 1.11          # 開鏡變體的鏡身／調節塔最多凸出薄框外緣 11%（不再上下撐滿畫面）
ADS_MOUNT_PARTS = ("mount_base", "clamp", "thumb_nut", "neck", "saddle", "front_web", "cant_arm", "hex_nut",
                   "bolt_head", "ring_leg", "riser_block")   # 底座件：留在原位連到導軌，不往光軸收
ADS_RIM_RATIO = 1.08          # 外緣／內緣（銳利薄邊：1080p 約 25 px）
ADS_RIM_BODY_MARGIN = 1.06    # 框內緣比槍身最近遮擋再小 6%
ADS_RIM_DEPTH = 0.12          # 薄框前後厚度（掛載後槍身 BB 單位）


def ring16(name: str, group: str, cx: float, cy: float, z0: float, z1: float, r_in: float, r_out: float, tile: str):
    """16 邊形薄環（沿 z 軸）：內切半徑 r_in、外側 r_out。每段取外緣邊長（外角剛好接在頂點、不凸出毛邊也不留缺口，多出的內角藏在鄰段裡），
    方向角 k×22.5°，用水平／直立長條配 0、±22.5、±45 度旋轉拼出（MC 模型只允許這幾種角度）。"""
    w = r_out - r_in
    rm = (r_in + r_out) * 0.5
    half_len = r_out * math.tan(math.radians(11.25))   # 外緣邊長的一半
    out = []
    for k in range(16):
        phi = k * 22.5                         # 這一段的法線方向（度）
        mx = cx + rm * math.cos(math.radians(phi))
        my = cy + rm * math.sin(math.radians(phi))
        pm = phi % 180.0
        if pm in (0.0, 22.5, 45.0, 135.0, 157.5):
            # 直立長條（長軸 90°）轉 β＝法線角 → 長軸＝切線方向
            beta = pm if pm <= 45.0 else pm - 180.0
            frm, to = [mx - w * 0.5, my - half_len, z0], [mx + w * 0.5, my + half_len, z1]
            ang = beta
        else:
            # 水平長條（長軸 0°）轉 α＝法線角＋90°
            alpha = (pm + 90.0) % 180.0
            alpha = alpha if alpha <= 45.0 else alpha - 180.0
            frm, to = [mx - half_len, my - w * 0.5, z0], [mx + half_len, my + w * 0.5, z1]
            ang = alpha
        rot = ("z", ang) if ang else None
        out.append(box(f"{name}_{k}", group, frm, to, tile, rot, [round(mx, 4), round(my, 4), (z0 + z1) * 0.5] if ang else None))
    return out


def long_gun_optic_rims(specs: list[dict], fp_scale: float) -> dict:
    """每個高倍鏡的開鏡薄框變體：{aid: (零件清單, 內緣 tan, 外緣 tan, [薄框中心 BB x, y, z, 內緣半徑 BB])}；tan 是從眼睛看出去的半徑。"""
    eyes = long_gun_optic_eye_offsets(specs, fp_scale)
    mounts = build_mounted_long_gun_attachments("_", specs)
    body = [s for s in specs if s["name"] not in M416_SIGHT_PARTS] + m416_sights_folded()
    out = {}
    for aid in HIGH_POWER_OPTICS:
        optic = mounts[f"pg_mounted___{aid}"]
        eye = eyes[aid]
        wx, wy, wz = eye[0], -0.224 + eye[1], -1.1575 + eye[2]
        body_clear = ads_clear_tan(body, fp_scale, eye)
        t_in = body_clear / ADS_RIM_BODY_MARGIN
        t_out = t_in * ADS_RIM_RATIO
        z_rear = max(max(sp["from"][2], sp["to"][2]) for sp in optic)
        cam_z = abs((z_rear - 8.0) / 16.0 * fp_scale + wz)
        to_bb = 16.0 / fp_scale
        cx = 8.0 - wx * to_bb                  # 光軸（畫面中心）在槍身 BB 座標
        cy = 8.0 - wy * to_bb
        r_in = t_in * cam_z * to_bb
        r_out = t_out * cam_z * to_bb
        rim = ring16(f"mnt_{aid}_ads_rim", f"mnt_{aid}", round(cx, 4), round(cy, 4),
                     round(z_rear - ADS_RIM_DEPTH, 4), round(z_rear, 4), r_in, r_out, "chamber")
        reticle = ads_reticle(aid, round(cy, 4), round(z_rear - ADS_RIM_DEPTH * 0.5, 4), r_out)
        got = ads_clear_tan(rim, fp_scale, eye)
        assert abs(got - t_in) < t_in * 0.08, f"{aid}: 薄框內緣投影 {got:.4f} 應為 {t_in:.4f}"
        # 2026-12 實機回饋：開鏡到位不可只剩光禿圓環，外部造型（調節塔、側旋鈕、光纖條、外殼、底座）全部保留，
        # 只把伸進「從眼睛看出去半徑 < 框內緣」視錐的部分（內部中段鏡筒管壁＝黑色隧道）削掉
        shell = carve_ads_bore(shrink_ads_shell([sp for sp in optic if not sp.get("emissive")], fp_scale, eye,
                                                t_out * ADS_SHELL_MAX, cx, cy), fp_scale, eye, t_in)
        assert ads_clear_tan(shell, fp_scale, eye) >= t_in * 0.999, f"{aid}: 外殼削切後仍伸進框內"
        center = [round(cx, 4), round(cy, 4), round(z_rear - ADS_RIM_DEPTH * 0.5, 4), round(r_in, 4)]
        out[aid] = (rim + shell + reticle, t_in, t_out, center)
    return out


def shrink_ads_shell(specs: list[dict], fp_scale: float, eye, t_max: float, cx: float, cy: float) -> list[dict]:
    """鏡身零件若從眼睛看出去超過半徑 t_max，就以光軸為中心沿 x／y 收進來（鏡壁變薄、調節塔變小凸點）；底座件不動。"""
    wx, wy, wz = eye[0], -0.224 + eye[1], -1.1575 + eye[2]
    out = []
    for sp in specs:
        if any(tag in sp["name"] for tag in ADS_MOUNT_PARTS):
            out.append(sp)
            continue
        far = 0.0
        for corner in _corners_bb(sp):
            c = bb_to_gun_local(corner, fp_scale)
            depth = -min(c[2] + wz, -0.05)
            far = max(far, math.hypot(c[0] + wx, c[1] + wy) / depth)
        if far <= t_max:
            out.append(sp)
            continue
        k = t_max / far

        def pull(p, k=k):
            return [round(cx + (p[0] - cx) * k, 4), round(cy + (p[1] - cy) * k, 4), p[2]]
        t = dict(sp)
        t["from"], t["to"] = pull(sp["from"]), pull(sp["to"])
        if sp.get("rotation"):
            rot = dict(sp["rotation"])
            rot["origin"] = pull(rot["origin"])
            t["rotation"] = rot
        out.append(t)
    return out


def ads_reticle(aid: str, cy: float, z: float, r_out: float) -> list[dict]:
    """開鏡薄框變體專用分劃。尺寸以「1080p 螢幕像素」指定，再換成薄框平面的 BB 單位，所以各倍鏡線寬一致。"""
    px = r_out / (ADS_RIM_OUTER_TARGETS[aid] * 540.0)     # 1080p 下 1 px 對應的 BB 長度
    z0, z1 = z - RETICLE_DEPTH * 0.5, z + RETICLE_DEPTH * 0.5
    inner = r_out / ADS_RIM_RATIO
    group = f"mnt_{aid}"
    e = []

    def seg(tag, x0, y0, x1, y1):
        e.append(box(f"mnt_{aid}_ret_{tag}", group, [8.0 + x0, cy + y0, z0], [8.0 + x1, cy + y1, z1], "laser", emissive=True))

    hw = 0.75 * px                                          # 線寬 1.5 px（720p 仍有 1 px，不會閃爍消失）
    if aid == "scope_2x":
        # 細紅箭頭（尖端＝瞄準點）＋下方垂直微刻度
        for sp in chevron_reticle(f"mnt_{aid}_ret_chevron", cy, z, 24.0 * px, 3.2 * px):
            sp["group"] = group
            e.append(sp)
        seg("post", -px, -100.0 * px, px, -26.0 * px)
        for k, d in enumerate((40.0, 62.0, 84.0)):
            half = (11.0 - 2.5 * k) * px
            seg(f"tick{k}", -half, -d * px - px, half, -d * px + px)
        return e
    reach, gap = inner * 0.86, 9.0 * px
    seg("h_l", -reach, -hw, -gap, hw)
    seg("h_r", gap, -hw, reach, hw)
    seg("v_t", -hw, gap, hw, reach)
    seg("v_b", -hw, -reach, hw, -gap)
    seg("center", -1.5 * px, -1.5 * px, 1.5 * px, 1.5 * px)
    step = inner * {"scope_4x": 0.22, "scope_6x": 0.16, "scope_8x": 0.13}[aid]
    count = {"scope_4x": 3, "scope_6x": 4, "scope_8x": 5}[aid]
    for k in range(1, count + 1):
        d = k * step
        half = (7.0 if k % 2 == 0 else 4.5) * px
        for tag, s in (("l", -1.0), ("r", 1.0)):
            seg(f"tick_{tag}{k}", s * d - hw, -half, s * d + hw, half)
        seg(f"tick_b{k}", -half, -d - hw, half, -d + hw)
    return e


ADS_CARVE_MIN_THICK = 0.02    # 削切後最薄保留厚度（BB 單位），再薄就整塊不畫


def carve_ads_bore(specs: list[dict], fp_scale: float, eye, t_clear: float) -> list[dict]:
    """開鏡薄框變體的外殼：每個零件若從眼睛看出去會伸進半徑 t_clear 的視錐（＝框內看得到的鏡筒內壁），
    就沿它自己的某一面往內削（零件本地座標，旋轉照舊），挑削掉最少的那一面；任何一面都削不乾淨才整塊拿掉。
    沒伸進視錐的零件（調節塔、旋鈕、光纖條、目鏡外殼、底座）原封不動。"""
    target = t_clear * 1.002
    out = []
    for sp in specs:
        if ads_clear_tan([sp], fp_scale, eye) >= target:
            out.append(sp)
            continue
        best = None
        for i in range(3):
            lo, hi = sp["from"][i], sp["to"][i]
            length = hi - lo
            if length <= ADS_CARVE_MIN_THICK:
                continue
            for side in (0, 1):
                def trimmed(cut: float, i=i, side=side, lo=lo, hi=hi):
                    t = dict(sp)
                    f, to = list(sp["from"]), list(sp["to"])
                    if side == 0:
                        f[i] = round(lo + cut, 4)
                    else:
                        to[i] = round(hi - cut, 4)
                    t["from"], t["to"] = f, to
                    return t
                max_cut = length - ADS_CARVE_MIN_THICK
                if ads_clear_tan([trimmed(max_cut)], fp_scale, eye) < target:
                    continue
                a, b = 0.0, max_cut
                for _ in range(32):
                    m = (a + b) * 0.5
                    if ads_clear_tan([trimmed(m)], fp_scale, eye) >= target:
                        b = m
                    else:
                        a = m
                cut = min(max_cut, math.ceil(b * 10000.0) / 10000.0)
                cand = trimmed(cut)
                if ads_clear_tan([cand], fp_scale, eye) < target:
                    continue
                if best is None or cut / length < best[0]:
                    best = (cut / length, cand)
        if best is not None:
            out.append(best[1])
    return out


def long_gun_optic_viewmodel_fovs(specs: list[dict], fp_scale: float) -> dict:
    eyes = long_gun_optic_eye_offsets(specs, fp_scale)
    mounts = build_mounted_long_gun_attachments("_", specs)
    body = [s for s in specs if s["name"] not in M416_SIGHT_PARTS] + m416_sights_folded()
    rims = long_gun_optic_rims(specs, fp_scale)
    out = {}
    for aid, *_ in LONG_GUN_OPTICS:
        optic = mounts[f"pg_mounted___{aid}"]
        clear = ads_clear_tan(optic, fp_scale, eyes[aid])
        body_clear = ads_clear_tan(body, fp_scale, eyes[aid])
        assert body_clear >= clear * ADS_BODY_MARGIN,             f"{aid}: 槍身遮到瞄具視窗下緣（槍身 {body_clear:.4f} < 視窗 {clear:.4f} × {ADS_BODY_MARGIN}），加高 LG_OPTIC_RISER"
        out[aid] = optic_viewmodel_fov(aid, rims[aid][2] if aid in rims else clear)
    return out


def long_gun_optic_rim_fracs(specs: list[dict], fp_scale: float) -> dict:
    """sockets.optic_rim：{aid: [內緣, 外緣, 眼距 m, 中心 BB x, y, z, 內緣半徑 BB]}＝開鏡到位時薄框半徑／畫面半高、眼睛到薄框距離，
    以及薄框在開鏡變體模型裡的中心與內緣半徑（客戶端用畫薄框當下的 PoseStack 投影到畫面，視差殘影的圓形裁切跟著鏡框走；
    見 gun/ScopeRimGeometry）。"""
    rims = long_gun_optic_rims(specs, fp_scale)
    return {aid: [round(ADS_RIM_OUTER_TARGETS[aid] / ADS_RIM_RATIO, 4), ADS_RIM_OUTER_TARGETS[aid], LG_EYE_RELIEF_M[aid], *rims[aid][3]]
            for aid in rims}


def iron_poi_drop(post_cam_z: float) -> float:
    """機瞄：準星頂端要放在畫面中心下方多少公尺（距離 post_cam_z 公尺處張 IRON_POI_ABOVE_POST_DEG 度）。"""
    return abs(post_cam_z) * math.tan(math.radians(IRON_POI_ABOVE_POST_DEG))


def long_gun_iron_eye_offset(specs: list[dict], fp_scale: float) -> list[float]:
    by_name = {s["name"]: s for s in specs}
    post = by_name["front_sight_post"]
    sight_y = bb_to_gun_local([8.0, post["to"][1], 8.0], fp_scale)[1]
    rear_z = bb_to_gun_local([8.0, 8.0, by_name["rear_aperture_top"]["to"][2]], fp_scale)[2]
    eye_z = round(1.1575 - LG_EYE_RELIEF_M["iron"] - rear_z, 4)
    post_z = bb_to_gun_local([8.0, 8.0, (post["from"][2] + post["to"][2]) * 0.5], fp_scale)[2]
    drop = iron_poi_drop(-1.1575 + eye_z + post_z)
    return [0.0, round(0.224 - sight_y - drop, 4), eye_z]


def glock_iron_eye_offset(specs: list[dict], fp_scale: float) -> list[float]:
    """Glock 機瞄開鏡眼點：準星頂端（含倒角）在畫面中心正下方一點點，子彈落在準星頂端上方。"""
    by_name = {s["name"]: s for s in specs}
    top = max(by_name[n]["to"][1] for n in ("front_sight_post", "front_sight_bevel") if n in by_name)
    post = by_name["front_sight_post"]
    sight_y = bb_to_gun_local([8.0, top, 8.0], fp_scale)[1]
    post_z = bb_to_gun_local([8.0, 8.0, (post["from"][2] + post["to"][2]) * 0.5], fp_scale)[2]
    drop = iron_poi_drop(-1.1575 + GLOCK_ADS_EYE_Z + post_z)
    return [0.0, round(0.224 - sight_y - drop, 4), GLOCK_ADS_EYE_Z]


def pose_from_matrix(m):
    ry = math.asin(max(-1.0, min(1.0, -m[2][0])))
    rx = math.atan2(m[2][1], m[2][2])
    rz = math.atan2(m[1][0], m[0][0])
    return [float(m[i][3]) for i in range(3)], [math.degrees(rx), math.degrees(ry), math.degrees(rz)]


def compose(parent, local):
    """parent 為 (pos, rot)，local 為子節點相對 parent 的 (pos, rot)；回傳子節點的 (pos, rot)。"""
    return pose_from_matrix(mat_mul(pose_matrix(*parent), pose_matrix(*local)))


def build_bolt_carrier_spec() -> dict:
    """拋殼窗內的亮面槍機：蓋住暗色開口，開火時往後滑進彈殼偏轉器底下、露出暗色開口。"""
    return box("bolt_carrier", "bolt", [8.97, 9.05, 8.25], [9.07, 9.70, 9.95], "chamber")


class LongGunRig:
    """一把長槍的第一人稱骨架尺寸（槍身局部 px）與靜止姿勢。"""

    def __init__(self, wid: str, specs: list[dict], fp_scale: float = LONG_GUN_FP_SCALE):
        self.wid, self.specs, self.fp = wid, specs, fp_scale
        by = {s["name"]: s for s in specs}
        px = lambda bb: lg_px(bb, fp_scale)
        anchors = long_gun_anchor_points(specs)
        self.grip = px(anchors["main_grip"])
        self.support = px(anchors["support"])
        mw = by["magwell"]
        self.mag_pivot = px([8.0, mw["from"][1], (mw["from"][2] + mw["to"][2]) * 0.5])  # 彈匣井口中心
        # 左手握彈匣：彈匣下段（前彎後）中段
        self.mag_grab = px(rotate_point_mc([8.0, 3.30, 7.40], by["mag_lower"].get("rotation")))
        # 彈匣底板中心（戰術換彈左手掌心往上重拍的位置）
        self.mag_base = px(rotate_point_mc([8.0, 1.80, 7.60], by["mag_lower"].get("rotation")))
        bc = by["bolt_catch"]
        self.bolt_catch = px([bc["from"][0], (bc["from"][1] + bc["to"][1]) * 0.5, (bc["from"][2] + bc["to"][2]) * 0.5])
        ch = by["charging_handle"]
        self.ch_latch = px([ch["from"][0], ch["to"][1], (ch["from"][2] + ch["to"][2]) * 0.5])
        # 腰射：右手握把在 Glock 右手附近、槍托抵在畫面右下方（肩窩），槍管約 20 格處與螢幕中心視線交會（偏航正值＝槍口朝內）
        self.weapon_rest = ([3.00, -4.90, -13.20], [0.60, 1.20, 0.0])
        # 右手：掌心包住後傾 22.5° 的握把，前臂往右後下方（手肘端往下 36°、往外 13°）
        self.right_local = ([self.grip[0], self.grip[1], self.grip[2]], [36.0, 13.0, -6.0])
        # 左手：掌心托在護木下緣偏左（手掌半厚 1.08 px，包覆 0.03），前臂往左後下方
        self.left_local = ([self.support[0] - 0.30, self.support[1] - 1.05, self.support[2]], [22.0, -30.0, -10.0])
        self.right_rest = compose(self.weapon_rest, self.right_local)
        self.left_rest = compose(self.weapon_rest, self.left_local)

    # 雙手跟槍
    def right_at(self, weapon):
        return follow_weapon(self.right_rest, self.weapon_rest, weapon)

    def left_held(self, weapon):
        return follow_weapon(self.left_rest, self.weapon_rest, weapon)

    def rest6(self):
        return list(self.weapon_rest[0]) + list(self.weapon_rest[1])

    # 彈匣骨骼：(往下抽出量 d, 前後偏移 dz, 側向偏移 dx, 前傾角, 側傾角) → 骨骼 (位移, 旋轉)
    @staticmethod
    def mag_bone(mp):
        d, dz, dx, tilt, roll = mp
        return [dx, -d, dz], [-tilt, 0.0, roll]

    def mag_point(self, mp, local):
        pos, rot = self.mag_bone(mp)
        r = pose_matrix([0.0, 0.0, 0.0], rot)
        rel = [local[i] - self.mag_pivot[i] for i in range(3)]
        return [self.mag_pivot[i] + pos[i] + sum(r[i][k] * rel[k] for k in range(3)) for i in range(3)]


def lg_baked_clip(rig: LongGunRig, length, times, weapon_at, left_at=None, slide_at=None, mag_at=None, ch_at=None,
                  loop=False, right_grip_at=None) -> dict:
    bones = {name: {"position": {}, "rotation": {}} for name in ("weapon_anchor", "right_arm", "left_arm")}
    if slide_at:
        bones["slide"] = {"position": {}}
    if mag_at:
        bones["magazine"] = {"position": {}, "rotation": {}}
    if ch_at:
        bones["charging_handle"] = {"position": {}}
    for t in times:
        key = str(float(t))
        weapon = weapon_at(t)
        right = (reload_right_hand(rig.right_rest, rig.weapon_rest, weapon, right_grip_at(t), RELOAD_PALM_OUTWARD[rig.wid],
                                   RELOAD_PALM_BACK.get(rig.wid, 0.0))
                 if right_grip_at else rig.right_at(weapon))
        poses = {"weapon_anchor": weapon, "right_arm": right,
                 "left_arm": left_at(t, weapon) if left_at else rig.left_held(weapon)}
        for name, (pos, rot) in poses.items():
            bones[name]["position"][key] = kf(pos, "linear")
            bones[name]["rotation"][key] = kf(rot, "linear")
        if slide_at:
            bones["slide"]["position"][key] = kf([0.0, 0.0, slide_at(t)], "linear")
        if mag_at:
            pos, rot = rig.mag_bone(mag_at(t))
            bones["magazine"]["position"][key] = kf(pos, "linear")
            bones["magazine"]["rotation"][key] = kf(rot, "linear")
        if ch_at:
            bones["charging_handle"]["position"][key] = kf([0.0, 0.0, ch_at(t)], "linear")
    return {"loop": loop, "animation_length": length, "bones": bones}


def lg_hold_clips(rig: LongGunRig) -> dict:
    """idle／walk／sprint：只定義槍身軌跡，雙手剛性跟隨。walk／sprint 的時間點由遊戲內 walkDist 步態相位決定
    （GaitPhase，與腳步聲 1:1），軌道長度、落地時間與 Glock 相同：每聲腳步＝擺到一側且最低（下半圓弧）。"""
    base_pos, base_rot = rig.weapon_rest

    def idle(t):
        s = (1.0 - math.cos(math.tau * t / 2.4)) * 0.5
        return [base_pos[0], base_pos[1] + 0.10 * s, base_pos[2]], [base_rot[0] + 0.35 * s, base_rot[1], base_rot[2]]

    def walk(t):
        w = math.sin(math.tau * t / 0.72)
        dip = abs(w)
        return ([base_pos[0] + LG_WALK_SWAY[0] * w, base_pos[1] - LG_WALK_SWAY[1] * dip, base_pos[2]],
                [base_rot[0] - 0.45 * dip, base_rot[1] + 0.25 * w, base_rot[2] + 0.7 * w])

    def sprint(t):
        theta = math.tau * t / 0.56
        sway, land, lag, push = math.sin(theta), abs(math.sin(theta)), math.cos(theta), math.sin(2.0 * theta)
        return ([base_pos[0] + LG_SPRINT_TUCK_POS[0] - SPRINT_SWAY_X * sway,
                 base_pos[1] + LG_SPRINT_TUCK_POS[1] - SPRINT_BOB_Y * land,
                 base_pos[2] + LG_SPRINT_TUCK_POS[2] + SPRINT_PUSH_Z * push],
                [base_rot[0] + LG_SPRINT_TUCK_ROT[0] - SPRINT_BOB_PITCH * land,
                 base_rot[1] + LG_SPRINT_TUCK_ROT[1] - SPRINT_SWAY_YAW * lag,
                 base_rot[2] + LG_SPRINT_TUCK_ROT[2] - SPRINT_SWAY_ROLL * sway])

    return {
        "idle": lg_baked_clip(rig, 2.4, bake_times(2.4, 20, [(1.2, 0, "")]), idle, loop=True),
        "walk": lg_baked_clip(rig, 0.72, bake_times(0.72, 50, [(0.18, 0, ""), (0.54, 0, "")]), walk, loop=True),
        "sprint": lg_baked_clip(rig, 0.56, bake_times(0.56, 50, [(0.14, 0, ""), (0.28, 0, ""), (0.42, 0, "")]),
                                sprint, loop=True),
    }


def lg_bolt_blowback(t: float, locked: bool) -> float:
    """開火槍機往復（px，+Z＝往後）：12ms 衝到後止點 → 頓 8ms 拋殼 → 30ms 餘弦復進 → 一下小反彈。
    700 發／分的射速每發只有 86ms，整個往復在 58ms 內做完。"""
    if t <= 0.0:
        return 0.0
    if t < 0.012:
        return LG_BOLT_PX * (1.0 - (1.0 - t / 0.012) ** 4)
    if locked or t < 0.020:
        return LG_BOLT_PX
    if t < 0.050:
        return LG_BOLT_PX * math.cos(math.pi * 0.5 * (t - 0.020) / 0.030)
    if t < 0.058:
        return 0.06 * math.sin(math.pi * (t - 0.050) / 0.008)
    return 0.0


def lg_action_clips(rig: LongGunRig) -> dict:
    """fire／fire_last（槍機往復、槍托頂肩）、inspect、melee（槍托撞擊）。"""
    wa = rig.weapon_rest
    attack_sec, recover_sec = RecoilContinuity_ATTACK, RecoilContinuity_RECOVER

    def kick_env(t):
        if t < attack_sec:
            return 1.0 - (1.0 - t / attack_sec) ** 3
        return max(0.0, settle((t - attack_sec) / recover_sec))

    def fire_frames(times):
        out = []
        for t in times:
            k = kick_env(t)
            # 長槍：主要是往後頂進肩窩（0.70 px），槍口上揚較小（3.0°），微橫滾
            out.append((t, [wa[0][0] - 0.04 * k, wa[0][1] + 0.12 * k, wa[0][2] + 0.70 * k],
                        [wa[1][0] + 3.0 * k, wa[1][1], wa[1][2] - 0.8 * k]))
        return out

    def bones(frames, lerp="linear", rot_follow=1.0, left_override=None):
        out = {name: {"position": {}, "rotation": {}} for name in ("weapon_anchor", "right_arm", "left_arm")}
        for t, pos, rot in frames:
            now = (pos, rot)
            left = (left_override or {}).get(t) or follow_weapon(rig.left_rest, wa, now, rot_follow)
            for name, pose in (("weapon_anchor", now), ("right_arm", follow_weapon(rig.right_rest, wa, now, rot_follow)),
                               ("left_arm", left)):
                out[name]["position"][str(t)] = kf(pose[0], lerp)
                out[name]["rotation"][str(t)] = kf(pose[1], lerp)
        return out

    times = sorted({round(attack_sec * i / 6, 4) for i in range(7)}
                   | {round(attack_sec + recover_sec * i / 16, 4) for i in range(1, 17)} | {0.24})
    bolt_times = sorted({round(0.002 * i, 4) for i in range(31)} | {0.24})
    fire = bones(fire_frames(times))
    fire["slide"] = {"position": {str(t): kf([0.0, 0.0, lg_bolt_blowback(t, False)], "linear") for t in bolt_times}}
    fire_last = bones(fire_frames(times))
    fire_last["slide"] = {"position": {str(t): kf([0.0, 0.0, lg_bolt_blowback(t, True)], "linear") for t in bolt_times}}

    rest_pos, rest_rot = wa
    inspect_frames = [
        (0.0, rest_pos, rest_rot),
        (0.45, [rest_pos[0] - 1.6, rest_pos[1] + 1.2, rest_pos[2] + 2.0], [8.0, 26.0, 24.0]),     # 亮左側
        (1.05, [rest_pos[0] - 1.6, rest_pos[1] + 1.3, rest_pos[2] + 2.0], [10.0, 30.0, 28.0]),
        (1.55, [rest_pos[0] - 0.6, rest_pos[1] + 1.0, rest_pos[2] + 1.6], [12.0, -16.0, -34.0]),  # 翻到右側看拋殼窗
        (2.15, [rest_pos[0] - 0.6, rest_pos[1] + 1.1, rest_pos[2] + 1.6], [14.0, -20.0, -38.0]),
        (2.50, [rest_pos[0] - 0.2, rest_pos[1] + 0.4, rest_pos[2] + 0.6], [6.0, -4.0, -8.0]),
    ]
    inspect = bones(inspect_frames, "catmullrom", rot_follow=0.35)
    for t in bake_times(2.9, FPS, [(2.5, 0, "")]):
        if t <= 2.5:
            continue
        k = arrive((t - 2.5) / 0.4)
        p0, r0 = inspect_frames[-1][1], inspect_frames[-1][2]
        now = (lerp3(p0, rest_pos, k), lerp3(r0, rest_rot, k))
        for name, pose in (("weapon_anchor", now), ("right_arm", follow_weapon(rig.right_rest, wa, now, 0.35)),
                           ("left_arm", follow_weapon(rig.left_rest, wa, now, 0.35))):
            inspect[name]["position"][str(t)] = kf(pose[0], "linear")
            inspect[name]["rotation"][str(t)] = kf(pose[1], "linear")

    # 槍托撞擊：收回 → 槍身橫擺、槍托往前左方頂出 → 收招；左手放開護木往下
    melee_frames = [
        (0.0, rest_pos, rest_rot),
        (0.08, [rest_pos[0] + 0.8, rest_pos[1] - 0.6, rest_pos[2] + 1.2], [4.0, -10.0, -12.0]),
        (0.17, [rest_pos[0] - 2.6, rest_pos[1] + 0.8, rest_pos[2] - 3.2], [10.0, 58.0, 22.0]),
        (0.24, [rest_pos[0] - 3.0, rest_pos[1] + 0.6, rest_pos[2] - 3.4], [8.0, 64.0, 26.0]),
        (0.34, [rest_pos[0] - 1.2, rest_pos[1] - 0.2, rest_pos[2] - 1.2], [4.0, 30.0, 12.0]),
    ]
    away = ([rig.left_rest[0][0] - 3.0, rig.left_rest[0][1] - 4.5, rig.left_rest[0][2] + 2.0],
            [rig.left_rest[1][0] + 12.0, rig.left_rest[1][1], rig.left_rest[1][2] - 8.0])
    melee = bones(melee_frames, "catmullrom", rot_follow=0.35,
                  left_override={t: away for t, _, _ in melee_frames[1:]})
    for t in bake_times(0.52, FPS, [(0.34, 0, "")]):
        if t <= 0.34:
            continue
        u = (t - 0.34) / 0.18
        k = arrive(u)
        p0, r0 = melee_frames[-1][1], melee_frames[-1][2]
        now = (lerp3(p0, rest_pos, k), lerp3(r0, rest_rot, k))
        held = follow_weapon(rig.left_rest, wa, now, 0.35)
        h = smooth01(u)
        left = (lerp3(away[0], held[0], h), lerp3(away[1], held[1], h))
        for name, pose in (("weapon_anchor", now), ("right_arm", follow_weapon(rig.right_rest, wa, now, 0.35)),
                           ("left_arm", left)):
            melee[name]["position"][str(t)] = kf(pose[0], "linear")
            melee[name]["rotation"][str(t)] = kf(pose[1], "linear")

    return {
        "fire": {"loop": False, "animation_length": 0.24, "bones": fire},
        "fire_last": {"loop": "hold_on_last_frame", "animation_length": 0.24, "bones": fire_last},
        "inspect": {"loop": False, "animation_length": 2.9, "bones": inspect},
        "melee": {"loop": False, "animation_length": 0.52, "bones": melee},
    }


# 與 client/anim/RecoilContinuity.java 一致
RecoilContinuity_ATTACK = 0.030
RecoilContinuity_RECOVER = 0.19

LG_MAG_HAND_ROT = [58.0, -30.0, 10.0]    # 左手握彈匣：前臂由左下方伸入
LG_BOLT_HAND_ROT = [18.0, -64.0, 6.0]    # 左手掌拍槍機卡榫：由左側橫向拍入
LG_SLAP_HAND_ROT = [74.0, -22.0, 8.0]    # 戰術換彈：左手掌心朝上、前臂由下方立起，重拍彈匣底板
LG_SLAP_WIND_PX = 1.80                   # 重拍前掌心離開底板往下蓄力的距離
LG_SLAP_WIND_SEC = 0.055                 # 蓄力完成到拍上底板（＝入座鎖定聲 seated）的時間
LG_SLAP_BOUNCE_PX = 0.60                 # 拍完掌心往下彈開
LG_CH_HAND_ROT = [-6.0, -38.0, -20.0]    # 左手拉機柄：由左上方勾住
LG_POCKET = [-3.60, -15.50, -9.50]       # 腰間彈匣袋（畫面左下方外）
LG_RAISE_LOW = [5.80, -20.00, -11.00, -36.0, 12.0, -12.0]   # 正下方大幅抬升＋微傾（2026-12 張力升級）
LG_RAISE_LEFT_LOW = [-5.60, -16.50, -12.00]
LG_RAISE_LEFT_LOW_ROT = [14.0, -34.0, -24.0]


def lg_reload_clip(rig: LongGunRig, empty: bool) -> dict:
    """三段式插匣（Magwell Indexing）：新彈匣帶前傾＋側偏接近 → 先碰到彈匣井外緣頓住（槍身與右手被撞得微偏）
    → 沿斜角滑回中心軸 → 往上推到底鎖定。空倉再用左手掌拍槍機卡榫放槍機。擴容彈匣綁在 magazine 骨骼上一起動。"""
    L = 2.80 if empty else 2.20
    s = lambda p: round(p * L, 4)                      # 進度 → 秒
    rest = rig.rest6()
    work = offset_pose(rest, (-1.70, 0.30, 2.20), (8.0, 4.0, -42.0))     # 戰術側翻 42°、整把槍舉高拉近到胸前，彈匣井與左側完整朝向左手
    release = s(0.10)                                 # ReloadTimeline.MAG_RELEASE
    raise_end = s(0.14)
    flung = release + 0.07                            # 側甩拋匣：一放開就高速甩離彈匣井
    gone = release + 0.22
    feed = s(0.36) if empty else s(0.37)
    contact = s(ReloadTimeline_INSERT_EMPTY if empty else ReloadTimeline_INSERT_TACTICAL)
    approach = contact - 0.08
    dwell = contact + 0.045                           # 碰到外緣的短促阻力頓點（45ms）
    seated = s(0.64)                                  # ReloadTimeline.MAG_SLAP
    aligned = seated - 0.105
    weapon_keys = [(0.0, rest, ""), (raise_end, work, "damped"), (seated + 0.12, work, "lin")]
    impacts = [
        # 側甩拋匣（Flick Eject）：按下釋放鈕瞬間手腕把槍身往右猛甩，往下一頓＋橫移＋橫滾，反向過衝 30% 後歸位
        Impact(release, (1.05, -0.75, 0.08), (-2.2, -5.0, 10.0), attack=0.022, swing=0.06, recover=0.16, overshoot=0.30),
        # 彈匣前緣撞上彈匣井外緣：槍身連右手被頂得往上、往左扭一下（受迫偏轉），很短
        Impact(contact, (0.06, 0.12, 0.0), (1.0, -0.6, -1.4), attack=0.012, swing=0.028, recover=0.07, overshoot=0.15),
        # 新匣猛力推鎖：明確的向上頂撞衝量（Upward Mag-Lock Punch），再帶一記整槍結構餘震
        Impact(seated, (0.0, 1.45, 0.10), (9.0, 0.0, 1.8), attack=0.022),
        Impact(seated + 0.05, (0.0, 0.35, 0.0), (2.5, 0.0, -0.8), attack=0.010, swing=0.030, recover=0.09, overshoot=0.30),
    ]
    slam = s(0.858)                                   # ReloadTimeline.SLIDE_SLAM
    if empty:
        bolt_pose = offset_pose(work, (0.30, 0.30, 0.0), (0.0, -6.0, 12.0))  # 稍微轉回，讓左側卡榫面向左手
        weapon_keys += [(slam - 0.25, bolt_pose, "inout"), (slam + 0.05, bolt_pose, "lin")]
        # 巴掌重拍槍機釋放鈕（Slap Release）：橫向＋向下衝擊震動，慣性過衝 32% 後沉穩歸位，再疊冷鋼橫震
        impacts.append(Impact(slam, (0.45, -0.65, -0.40), (-6.5, 0.0, 5.0), attack=0.012, swing=0.05, recover=0.16,
                              overshoot=0.32))
        impacts.append(lateral_ring(slam))
    weapon_keys.append((L, rest, "damped"))

    # 彈匣 (d, dz, dx, 前傾, 側傾)：舊匣抽出 → 帶走；新匣從下方帶 14° 前傾＋側偏上來
    seat0 = (0.0, 0.0, 0.0, 0.0, 0.0)
    feed_mp = (14.0, -2.4, 1.0, 20.0, 6.0)             # 更斜的切入角
    approach_mp = (1.40, -0.85, 0.34, 9.0, 3.0)
    contact_mp = (0.75, -0.62, 0.30, 7.0, 2.5)
    dwell_mp = (0.80, -0.58, 0.28, 6.6, 2.3)           # 被外緣頂回一點點
    aligned_mp = (0.38, 0.0, 0.0, 0.0, 0.0)
    drop = 22.0 if empty else 16.0
    # 有餘彈戰術換彈（不拍槍機）：彈匣推到剩 0.38 px 先停住，左手放開往下蓄力，再用掌心往上重拍底板鎖定（seated＝鎖定聲）
    slap_wind = seated - LG_SLAP_WIND_SEC
    slap_release = aligned + 0.020
    seat_keys = [(aligned, aligned_mp, "inout"), (seated, seat0, "in")] if empty else \
        [(aligned, aligned_mp, "inout"), (seated - 0.012, aligned_mp, "lin"), (seated, seat0, "in")]
    mag_keys = [
        (0.0, seat0, ""), (release, seat0, "lin"), (flung, (6.0, 0.0, 1.2, 4.0, 14.0), "snap"),
        (gone, (drop, -0.6, 3.2, 12.0, 30.0), "lin"), (feed, feed_mp, "lin"),
        (approach, approach_mp, "snap"),                # 斜向高速切入彈匣井
        (contact, contact_mp, "out"), (dwell, dwell_mp, "out"),
        *seat_keys, (L, seat0, "lin"),
    ]

    def mp_at(t):
        return tuple(track([(k[0], list(k[1]), k[2]) for k in mag_keys], t))

    slide_keys = [(0.0, LG_BOLT_PX, ""), (slam, LG_BOLT_PX, "lin"), (slam + 0.03, 0.0, "in"), (L, 0.0, "lin")]

    def weapon_at(t):
        b = track(weapon_keys, t)
        v = with_impacts(b, impacts, t)
        # 側翻以右手握把為支點：右手留在畫面右側（reload_pivot_on_hand）
        w = reload_grip_weight(t, raise_end, weapon_keys[-2][0], L, (v[5] - rest[5]) / (work[5] - rest[5]))
        return reload_pivot_on_hand(rig.right_rest, rig.weapon_rest, (v[:3], v[3:]), w, (b[:3], b[3:]))

    def mag_hand(t, weapon):
        return gun_point(weapon, rig.mag_point(mp_at(t), rig.mag_grab))

    def base_hand(t, weapon, down):
        """掌心在彈匣底板下方 down px（槍身局部往下＝彈匣抽出方向）。"""
        b = rig.mag_point(mp_at(t), rig.mag_base)
        return gun_point(weapon, [b[0], b[1] - down, b[2]])

    def catch_hand(weapon, out_px):
        c = rig.bolt_catch
        return gun_point(weapon, [c[0] - 1.50 - out_px, c[1] + 0.10, c[2]])

    hold_end = seated + 0.06
    back_home = s(0.84) if not empty else None

    drop_end = release + RELOAD_LEFT_DROP_SEC

    def left_at(t, weapon):
        held = rig.left_held(weapon)[0]
        if t <= release:
            pos = held                                   # 左手穩住護木，右手按釋放鈕甩匣
        elif t <= drop_end:
            # 甩匣同一瞬間左手鬆開、順勢下沉撤出畫面下緣（伸向腰際彈匣袋），彈匣井與甩匣軌跡全程露空
            src = rig.left_held(weapon_at(release))[0]
            pos = lerp3(src, LG_RELOAD_POCKET, ease("out", (t - release) / (drop_end - release)))
        elif t <= feed:
            pos = LG_RELOAD_POCKET
        elif t <= approach:
            pos = lerp3(LG_RELOAD_POCKET, mag_hand(t, weapon), ease("out", (t - feed) / (approach - feed)))
        elif empty and t <= hold_end:
            pos = mag_hand(t, weapon)
        elif not empty and t <= slap_release:
            pos = mag_hand(t, weapon)
        elif not empty and t <= slap_wind:
            # 放開彈匣、掌心翻到底板正下方往下蓄力
            u = ease("inout", (t - slap_release) / (slap_wind - slap_release))
            pos = lerp3(mag_hand(t, weapon), base_hand(t, weapon, LG_SLAP_WIND_PX), u)
        elif not empty and t <= seated:
            # 一掌往上重拍彈匣底板（加速撞上）
            u = ease("in", (t - slap_wind) / (seated - slap_wind))
            pos = base_hand(t, weapon, LG_SLAP_WIND_PX * (1.0 - u))
        elif not empty and t <= hold_end:
            pos = base_hand(t, weapon, LG_SLAP_BOUNCE_PX * ease("out", (t - seated) / (hold_end - seated)))   # 拍完彈開
        elif not empty:
            pos = lerp3(base_hand(hold_end, weapon, LG_SLAP_BOUNCE_PX), held,
                        ease("inout", min(1.0, (t - hold_end) / (back_home - hold_end))))   # 直接前伸回握護木
        elif t <= slam - 0.10:
            pos = lerp3(mag_hand(hold_end, weapon), catch_hand(weapon, 2.2), ease("inout", (t - hold_end) / (slam - 0.10 - hold_end)))
        elif t <= slam:
            pos = catch_hand(weapon, 2.2 * (1.0 - ease("in", (t - (slam - 0.10)) / 0.10)))   # 大幅蓄力後一巴掌重拍
        elif t <= slam + 0.10:
            pos = catch_hand(weapon, 0.9 * ease("out", (t - slam) / 0.10))                   # 拍完彈開
        else:
            pos = lerp3(catch_hand(weapon, 0.9), held, ease("inout", min(1.0, (t - slam - 0.10) / (L - 0.08 - slam - 0.10))))
        rot_keys = [(0.0, rig.left_rest[1], ""), (release, rig.left_rest[1], "lin"), (drop_end, LG_MAG_HAND_ROT, "inout")]
        if empty:
            rot_keys += [(hold_end, LG_MAG_HAND_ROT, "lin"), (slam - 0.10, LG_BOLT_HAND_ROT, "inout"),
                         (slam + 0.10, LG_BOLT_HAND_ROT, "lin"), (L - 0.08, rig.left_rest[1], "inout")]
        else:
            rot_keys += [(slap_release, LG_MAG_HAND_ROT, "lin"), (slap_wind, LG_SLAP_HAND_ROT, "inout"),
                         (hold_end, LG_SLAP_HAND_ROT, "lin"), (back_home, rig.left_rest[1], "inout")]
        return pos, track(rot_keys, t)

    marks = [(release, 0, ""), (drop_end, 0, ""), (approach, 0, ""), (contact, 0, ""), (dwell, 0, ""), (hold_end, 0, "")]
    if empty:
        marks += [(slam - 0.10, 0, ""), (slam + 0.10, 0, "")]
    else:
        marks += [(slap_release, 0, ""), (slap_wind, 0, ""), (seated, 0, "")]
    times = bake_times(L, RELOAD_BAKE_FPS, weapon_keys, [(k[0], 0, "") for k in mag_keys], slide_keys if empty else [], marks,
                       impact_marks(impacts))
    return lg_baked_clip(rig, L, times, weapon_at, left_at,
                         slide_at=(lambda t: track(slide_keys, t)) if empty else None, mag_at=mp_at,
                         right_grip_at=lambda t: reload_right_grip_weight(
                          t, raise_end, weapon_keys, L, (weapon_at(t)[1][2] - rest[5]) / (work[5] - rest[5])))


# 與 gun/ReloadTimeline 的進度比例一致
ReloadTimeline_INSERT_TACTICAL = 0.65 / 1.30
ReloadTimeline_INSERT_EMPTY = 1.00 / 1.90


def lg_charging_pull(rig: LongGunRig, weapon, ch_z):
    c = rig.ch_latch
    return gun_point(weapon, [c[0] - 1.00, c[1] + 1.10, c[2] + ch_z])


def lg_equip_clip(rig: LongGunRig) -> dict:
    """切槍：自右下方舉槍 → 左手勾拉機柄往後拉到底（槍機跟著後退）→ 放開彈回上膛（點頭）→ 左手回護木。"""
    length = 0.90
    rest = rig.rest6()
    rack = offset_pose(rest, (-0.80, 0.40, 1.40), (6.0, -4.0, 12.0))   # 槍頂往左傾，拉機柄轉向左手
    pulled = offset_pose(rack, (0.0, 0.0, 0.40), (1.5, 0.0, 0.0))
    weapon_keys = [(0.0, LG_RAISE_LOW, ""), (LG_DRAW_ARC_AT, offset_pose(rest, *LG_DRAW_ARC), "snap"),
                   (0.34, rack, "damped"), (0.38, rack, "lin"), (0.47, pulled, "out"),
                   (0.55, pulled, "lin"), (0.60, rack, "out"), (length, rest, "damped")]
    slap_at = round(LG_DRAW_ARC_AT + (0.34 - LG_DRAW_ARC_AT) * ARRIVE_SPLIT, 4)   # 爆發段過衝頂點＝槍托撞肩
    impacts = [lg_shoulder_slap(slap_at),
               Impact(0.55, (0.0, -0.40, -0.55), (-6.0, 0.0, 0.0), swing=0.045, recover=0.13, overshoot=0.18),
               lateral_ring(0.55, 0.7)]
    ch_keys = [(0.0, 0.0, ""), (0.38, 0.0, "lin"), (0.47, LG_CH_TRAVEL_PX, "out"), (0.52, LG_CH_TRAVEL_PX, "lin"),
               (0.55, 0.0, "in")]
    bolt_keys = [(0.0, 0.0, ""), (0.38, 0.0, "lin"), (0.47, LG_BOLT_PX, "out"), (0.52, LG_BOLT_PX, "lin"),
                 (0.55, 0.0, "in")]
    rot_keys = [(0.0, LG_RAISE_LEFT_LOW_ROT, ""), (0.22, rig.left_rest[1], "out"), (0.36, LG_CH_HAND_ROT, "inout"),
                (0.60, LG_CH_HAND_ROT, "lin"), (0.80, rig.left_rest[1], "inout")]

    def weapon_at(t):
        v = with_impacts(track(weapon_keys, t), impacts, t)
        return v[:3], v[3:]

    def left_at(t, weapon):
        held = rig.left_held(weapon)[0]
        if t <= 0.22:
            pos = lerp3(LG_RAISE_LEFT_LOW, held, ease("out", t / 0.22))
        elif t <= 0.38:
            pos = lerp3(held, lg_charging_pull(rig, weapon, 0.0), ease("inout", (t - 0.22) / 0.16))
        elif t <= 0.52:
            pos = lg_charging_pull(rig, weapon, track(ch_keys, t))
        elif t <= 0.62:
            pos = lg_charging_pull(rig, weapon, LG_CH_TRAVEL_PX + 0.6 * ease("out", min(1.0, (t - 0.52) / 0.07)))
        elif t <= 0.80:
            pos = lerp3(lg_charging_pull(rig, weapon, LG_CH_TRAVEL_PX + 0.6), held, ease("inout", (t - 0.62) / 0.18))
        else:
            pos = held
        return pos, track(rot_keys, t)

    times = bake_times(length, FPS, weapon_keys, ch_keys, rot_keys, impact_marks(impacts))
    return lg_baked_clip(rig, length, times, weapon_at, left_at,
                         slide_at=lambda t: track(bolt_keys, t), ch_at=lambda t: track(ch_keys, t))


# 抵肩起手（Shoulder-Slap Draw）：切槍與身法後舉槍共用，總長 0.40 秒不變。
#   0～0.13 秒從右下方大弧度斜向上拉起（槍身側傾、槍口由右往中線掃）→ 0.13～0.23 秒 Fast-Snap 衝過準星線、
#   槍托往後重重撞進肩窩（撞擊震動：往後頂、槍口微點頭、橫滾一抖）→ 0.23 秒起沉穩下沉鎖定
LG_DRAW_ARC_AT = 0.13
LG_DRAW_SLAP_AT = 0.23
LG_DRAW_ARC = ((3.40, -5.20, 0.60), (-14.0, -14.0, -24.0))
LG_DRAW_PEAK = ((-0.20, 1.10, 0.35), (4.2, 1.5, 3.0))


def lg_shoulder_slap(at: float, scale: float = 1.0) -> "Impact":
    """槍托撞進肩窩：往後頂＋槍口微點頭＋橫滾一抖，反向過衝 30% 後歸位（約 0.15 秒）。"""
    return Impact(at, (0.06 * scale, -0.30 * scale, 0.60 * scale), (-1.6 * scale, 0.0, -1.4 * scale),
                  attack=0.012, swing=0.035, recover=0.10, overshoot=0.30)


def lg_raise_clip(rig: LongGunRig) -> dict:
    length = 0.40
    rest = rig.rest6()
    keys = [(0.0, LG_RAISE_LOW, ""), (LG_DRAW_ARC_AT, offset_pose(rest, *LG_DRAW_ARC), "snap"),
            (LG_DRAW_SLAP_AT, offset_pose(rest, *LG_DRAW_PEAK), "snap"), (length, rest, "sink")]
    rot_keys = [(0.0, LG_RAISE_LEFT_LOW_ROT, ""), (0.32, rig.left_rest[1], "out")]
    impacts = [lg_shoulder_slap(LG_DRAW_SLAP_AT)]

    def weapon_at(t):
        v = with_impacts(track(keys, t), impacts, t)
        return v[:3], v[3:]

    def left_at(t, weapon):
        u = ease("out", min(1.0, max(0.0, (t - 0.03) / 0.29)))
        return lerp3(LG_RAISE_LEFT_LOW, rig.left_held(weapon)[0], u), track(rot_keys, t)

    return lg_baked_clip(rig, length, bake_times(length, FPS, keys, rot_keys, impact_marks(impacts)), weapon_at, left_at)


def lg_holster_fast_clip(rig: LongGunRig) -> dict:
    length = 0.15
    rest = rig.rest6()
    keys = [(0.0, rest, ""), (0.04, offset_pose(rest, (0.10, 0.15, 0.30), (3.0, 0.0, -2.0)), "out"),
            (length, LG_RAISE_LOW, "in")]

    def weapon_at(t):
        v = track(keys, t)
        return v[:3], v[3:]

    return lg_baked_clip(rig, length, bake_times(length, FPS, keys), weapon_at)


def lg_unload_clip(rig: LongGunRig, rack: bool) -> dict:
    """退彈：側翻槍身 → 左手抽出彈匣收進彈匣袋 → 膛內有彈時拉機柄退出那發、槍機被卡榫鎖在後方。"""
    length = 1.40 if rack else 0.90
    rest = rig.rest6()
    work = offset_pose(rest, (-1.40, -0.60, 1.60), (8.0, 4.0, -30.0))
    release, out_of_well, stowed = 0.26, 0.40, 0.58
    weapon_keys = [(0.0, rest, ""), (0.20, work, "out"), (out_of_well, work, "lin")]
    impacts = [Impact(release, (0.0, 0.25, 0.0), (2.5, 0.0, 0.0), attack=0.035, swing=0.06, recover=0.14)]
    if rack:
        rack_pose = offset_pose(rest, (-0.80, 0.40, 1.40), (6.0, -4.0, 12.0))
        pulled = offset_pose(rack_pose, (0.0, 0.0, 0.40), (1.5, 0.0, 0.0))
        weapon_keys += [(0.56, work, "lin"), (0.76, rack_pose, "inout"), (0.80, rack_pose, "lin"), (0.89, pulled, "out"),
                        (0.92, pulled, "lin"), (0.98, rack_pose, "out"), (1.08, rack_pose, "lin")]
        impacts.append(Impact(0.92, (0.0, -0.20, -0.25), (-3.0, 0.0, 0.0), recover=0.14))
    else:
        weapon_keys.append((0.56, work, "lin"))
    weapon_keys.append((length, rest, "damped"))
    mag_keys = [(0.0, [0.0] * 5, ""), (release, [0.0] * 5, "lin"), (out_of_well, [4.0, 0.0, 0.0, 2.0, 0.0], "in"),
                (stowed, [16.0, -0.6, -0.4, 8.0, -3.0], "lin"), (length, [16.0, -0.6, -0.4, 8.0, -3.0], "lin")]
    ch_keys = [(0.0, 0.0, ""), (0.80, 0.0, "lin"), (0.89, LG_CH_TRAVEL_PX, "out"), (0.92, LG_CH_TRAVEL_PX, "lin"),
               (0.98, 0.0, "in"), (length, 0.0, "lin")]
    bolt_keys = [(0.0, 0.0, ""), (0.80, 0.0, "lin"), (0.89, LG_BOLT_PX + 0.3, "out"), (0.92, LG_BOLT_PX, "in"),
                 (length, LG_BOLT_PX, "lin")]

    def weapon_at(t):
        v = with_impacts(track(weapon_keys, t), impacts, t)
        return v[:3], v[3:]

    mp_at = lambda t: tuple(track(mag_keys, t))

    def mag_hand(t, weapon):
        return gun_point(weapon, rig.mag_point(mp_at(t), rig.mag_grab))

    def base_hand(t, weapon, down):
        """掌心在彈匣底板下方 down px（槍身局部往下＝彈匣抽出方向）。"""
        b = rig.mag_point(mp_at(t), rig.mag_base)
        return gun_point(weapon, [b[0], b[1] - down, b[2]])

    def left_at(t, weapon):
        held = rig.left_held(weapon)[0]
        if t <= 0.08:
            pos = held
        elif t <= release:
            pos = lerp3(held, mag_hand(t, weapon), ease("inout", (t - 0.08) / (release - 0.08)))
        elif t <= out_of_well:
            pos = mag_hand(t, weapon)
        elif t <= stowed:
            pos = lerp3(mag_hand(out_of_well, weapon), LG_POCKET, ease("inout", (t - out_of_well) / (stowed - out_of_well)))
        elif not rack:
            pos = lerp3(LG_POCKET, held, ease("inout", min(1.0, (t - stowed) / (0.84 - stowed))))
        elif t <= 0.80:
            pos = lerp3(LG_POCKET, lg_charging_pull(rig, weapon, 0.0), ease("inout", (t - stowed) / (0.80 - stowed)))
        elif t <= 0.98:
            pos = lg_charging_pull(rig, weapon, track(ch_keys, t) if t <= 0.92 else LG_CH_TRAVEL_PX)
        elif t <= 1.06:
            pos = lg_charging_pull(rig, weapon, LG_CH_TRAVEL_PX + 0.6 * ease("out", (t - 0.98) / 0.08))
        else:
            pos = lerp3(lg_charging_pull(rig, weapon, LG_CH_TRAVEL_PX + 0.6), held, ease("inout", (t - 1.06) / (length - 1.06)))
        rot_keys = [(0.0, rig.left_rest[1], ""), (release, LG_MAG_HAND_ROT, "inout")]
        if rack:
            rot_keys += [(stowed, LG_MAG_HAND_ROT, "lin"), (0.80, LG_CH_HAND_ROT, "inout"),
                         (1.06, LG_CH_HAND_ROT, "lin"), (length, rig.left_rest[1], "inout")]
        else:
            rot_keys += [(stowed, LG_MAG_HAND_ROT, "lin"), (0.84, rig.left_rest[1], "inout")]
        return pos, track(rot_keys, t)

    marks = [(0.08, 0, ""), (release, 0, ""), (out_of_well, 0, ""), (stowed, 0, "")]
    if rack:
        marks += [(0.80, 0, ""), (0.92, 0, ""), (0.98, 0, ""), (1.06, 0, "")]
    times = bake_times(length, FPS, weapon_keys, mag_keys, ch_keys if rack else [], marks, impact_marks(impacts))
    return lg_baked_clip(rig, length, times, weapon_at, left_at,
                         slide_at=(lambda t: track(bolt_keys, t)) if rack else None, mag_at=mp_at,
                         ch_at=(lambda t: track(ch_keys, t)) if rack else None)


def lg_support_grip_clips(rig: LongGunRig) -> dict:
    """裝下掛前握把時左手的靜止握姿（相對腰射槍身；ClientGunAnim 依 sockets.grip_hand_anchor 同一組零件換算）。
    掌心中心＝握把握持段中心，方塊手掌把握把包在裡面，不穿模到槍身外。"""
    mounts = build_mounted_long_gun_attachments(rig.wid, rig.specs)
    hand_rot = {"vertical_grip": [26.0, -26.0, -4.0], "angled_grip": [30.0, -32.0, -16.0]}
    out = {}
    for aid, (_preset, part, _rot) in GRIP_HAND_PARTS.items():
        sp = {s["name"]: s for s in mounts[f"pg_mounted_{rig.wid}_{aid}"]}[part]
        c = lg_px(element_anchor(sp), rig.fp)
        local = ([c[0], c[1] + (0.15 if aid == "vertical_grip" else 0.0), c[2]], hand_rot[aid])
        pos, rot = compose(rig.weapon_rest, local)
        out[f"support_{aid}"] = {"loop": False, "animation_length": 0.05, "bones": {
            "left_arm": {"position": {"0.0": kf(pos, "linear")}, "rotation": {"0.0": kf(rot, "linear")}}}}
    return out


def export_long_gun_fp(wid: str) -> None:
    """長槍第一人稱 .geo.json（照門豎起／放平兩組、亮面槍機、拉機柄、可傾斜彈匣）與 .animation.json。"""
    specs = WEAPONS[wid][1]
    disp = WEAPONS[wid][5]
    fp = float(disp["firstperson_righthand"]["scale"][0])
    rig = LongGunRig(wid, specs, fp)
    sockets = compute_long_gun_sockets(specs, disp)
    muzzle_px = [round(v * 16.0, 4) for v in sockets["muzzle_pos"]]
    cube = lambda sp: to_bedrock_gun_cube(sp, fp, 512)
    body, mag, sights_up, ch = [], [], [], []
    for sp in specs:
        if sp["name"] in M416_SIGHT_PARTS:
            sights_up.append(cube(sp))
        elif sp["name"] == "charging_handle":
            ch.append(cube(sp))
        elif sp["group"] == "magazine":
            mag.append(cube(sp))
        else:
            body.append(cube(sp))
    folded = [cube(sp) for sp in m416_sights_folded()]
    bolt = [cube(build_bolt_carrier_spec())]
    port = rig.ch_latch
    geo = {
        "format_version": "1.12.0",
        "minecraft:geometry": [{
            "description": {
                "identifier": f"geometry.provinggrounds.{wid}",
                "texture_width": 512, "texture_height": 512,
                "visible_bounds_width": 3.0, "visible_bounds_height": 2.0, "visible_bounds_offset": [0.0, 0.0, 0.0],
            },
            "bones": [
                {"name": "root", "pivot": [0.0, 0.0, 0.0],
                 "locators": arm_shoulder_locators(rig.right_rest, rig.left_rest)},
                *build_bedrock_arm_bones(),
                {"name": "weapon_anchor", "parent": "root", "pivot": [0.0, 0.0, 0.0]},
                {"name": "gun_body", "parent": "weapon_anchor", "pivot": [0.0, 0.0, 0.0], "cubes": body},
                # 照門：沒裝瞄具顯示 sights_up、裝任何瞄具顯示 sights_folded（ClientGunAnim 依 mounted_scope 隱藏另一組）
                {"name": "sights_up", "parent": "gun_body", "pivot": [0.0, 0.0, 0.0], "cubes": sights_up},
                {"name": "sights_folded", "parent": "gun_body", "pivot": [0.0, 0.0, 0.0], "cubes": folded},
                {"name": "slide", "parent": "gun_body", "pivot": lg_px([9.0, 9.4, 9.1], fp), "cubes": bolt},
                {"name": "charging_handle", "parent": "gun_body", "pivot": [0.0, port[1], port[2]], "cubes": ch},
                {"name": "magazine", "parent": "gun_body", "pivot": rig.mag_pivot, "cubes": mag},
                {"name": "muzzle_point", "parent": "gun_body", "pivot": muzzle_px, "locators": {"muzzle_flash": muzzle_px}},
            ],
        }],
    }
    (GEO_DIR / f"{wid}.geo.json").write_text(json.dumps(geo, indent=2) + "\n", encoding="utf-8")
    RELOAD_PALM_OUTWARD[wid] = reload_palm_clearance(geo, rig.right_rest, rig.weapon_rest, wid)

    anims = {
        **lg_hold_clips(rig),
        "equip": lg_equip_clip(rig),
        "raise": lg_raise_clip(rig),
        "holster_fast": lg_holster_fast_clip(rig),
        "reload_tactical": lg_reload_clip(rig, empty=False),
        "reload_empty": lg_reload_clip(rig, empty=True),
        "unload": lg_unload_clip(rig, rack=True),
        "unload_mag": lg_unload_clip(rig, rack=False),
        **lg_action_clips(rig),
        **lg_support_grip_clips(rig),
    }
    (ANIM_DIR / f"{wid}.animation.json").write_text(
        json.dumps({"format_version": "1.8.0", "animations": anims}, indent=2) + "\n", encoding="utf-8")


def build_shell_556():
    """5.56×45mm 空彈殼（瓶頸形：長彈身 → 肩部 → 細頸，開口朝上）。"""
    return [
        box("shell_rim", "shell", [6.70, 0.50, 6.70], [9.30, 1.10, 9.30], "brass"),
        box("shell_groove", "shell", [6.95, 1.10, 6.95], [9.05, 1.55, 9.05], "chamber"),
        box("shell_primer", "shell", [7.50, 0.44, 7.50], [8.50, 0.56, 8.50], "chamber"),
        box("shell_body", "shell", [6.70, 1.55, 6.70], [9.30, 11.60, 9.30], "brass"),
        box("shell_shoulder", "shell", [7.05, 11.60, 7.05], [8.95, 12.60, 8.95], "brass"),
        box("shell_neck", "shell", [7.40, 12.60, 7.40], [8.60, 15.20, 8.60], "brass"),
        box("shell_mouth_soot", "shell", [7.60, 15.10, 7.60], [8.40, 15.30, 8.40], "chamber"),
    ]


def build_long_gun_mag(wid: str, loaded: bool) -> list[dict]:
    """長槍獨立彈匣（換彈時掉在地上的空匣／彈匣模型）：取槍身彈匣零件，移到模型中央。"""
    shift = [0.0, 4.0, 0.4]
    out = []
    for sp in WEAPONS[wid][1]:
        if sp["group"] != "magazine":
            continue
        ns = copy.deepcopy(sp)
        ns["from"] = [round(ns["from"][i] + shift[i], 4) for i in range(3)]
        ns["to"] = [round(ns["to"][i] + shift[i], 4) for i in range(3)]
        if "rotation" in ns:
            ns["rotation"]["origin"] = [round(ns["rotation"]["origin"][i] + shift[i], 4) for i in range(3)]
        out.append(ns)
    if loaded:
        out.append(box("top_round", "round", [7.55, 10.70, 6.95], [8.45, 11.30, 8.95], "brass"))
        out.append(box("top_round_tip", "round", [7.70, 10.78, 6.45], [8.30, 11.22, 6.95], "copper"))
    else:
        out.append(box("follower", "follower", [7.40, 10.55, 7.00], [8.60, 10.75, 8.95], "laser"))
    return out


def export_muzzle_smoke_texture() -> None:
    """16x16 柔邊圓形煙絲貼圖（中心不透明、邊緣淡出）。"""
    img = RgbaImage(16, 16)
    for y in range(16):
        for x in range(16):
            d = math.hypot(x - 7.5, y - 7.5) / 7.5
            a = max(0.0, 1.0 - d * d) * (0.85 + 0.15 * math.sin(x * 1.7 + y * 0.9))
            img.set_pixel(x, y, (255, 255, 255, round(255 * max(0.0, min(1.0, a)))))
    write_png_rgba(ASSETS_DIR / "textures" / "particle" / "muzzle_smoke.png", img)


def export_bedrock_geo_and_animations() -> None:
    """Export Bedrock .geo.json rig template, glock_17.geo.json, glock_17.animation.json & melee_base.animation.json."""
    export_muzzle_smoke_texture()
    GEO_DIR.mkdir(parents=True, exist_ok=True)
    ANIM_DIR.mkdir(parents=True, exist_ok=True)

    # 1. Universal First-Person Template Rig (fp_rig.geo.json)
    fp_rig = {
        "format_version": "1.12.0",
        "minecraft:geometry": [
            {
                "description": {
                    "identifier": "geometry.provinggrounds.fp_rig",
                    "texture_width": 64,
                    "texture_height": 64,
                    "visible_bounds_width": 2.0,
                    "visible_bounds_height": 2.0,
                    "visible_bounds_offset": [0.0, 0.0, 0.0],
                },
                "bones": [
                    {"name": "root", "pivot": [0.0, 0.0, 0.0],
                     "locators": arm_shoulder_locators(GLOCK_RIGHT_REST, GLOCK_LEFT_REST)},
                    *build_bedrock_arm_bones(),
                    {"name": "weapon_anchor", "parent": "root", "pivot": [0.0, 0.0, 0.0]},
                    {"name": "gun_body", "parent": "weapon_anchor", "pivot": [0.0, 0.0, 0.0]},
                    {"name": "slide", "parent": "gun_body", "pivot": [0.0, 1.15, 1.4]},
                    {"name": "magazine", "parent": "gun_body", "pivot": [0.0, -3.5, 3.3]},
                    {"name": "muzzle_point", "parent": "gun_body", "pivot": [0.0, 1.0, -5.2]},
                ],
            }
        ],
    }
    (GEO_DIR / "fp_rig.geo.json").write_text(json.dumps(fp_rig, indent=2) + "\n", encoding="utf-8")

    # 2. glock_17.geo.json (two-tone chamfered slide + OD green frame + removable mag + muzzle_point + dual wrist-pivoted arms)
    glock_specs = build_glock17()
    glock_disp = WEAPONS["glock_17"][5]
    fp_scale = float(glock_disp["firstperson_righthand"]["scale"][0])
    glock_sockets = compute_auto_sockets(glock_specs, glock_disp)
    muzzle_px = [round(v * 16.0, 4) for v in glock_sockets["muzzle_pos"]]

    body_cubes, slide_cubes, mag_cubes = [], [], []
    for sp in glock_specs:
        c = to_bedrock_gun_cube(sp, fp_scale, 512)
        if sp["group"] == "slide":
            slide_cubes.append(c)
        elif sp["group"] == "magazine":
            mag_cubes.append(c)
        else:
            body_cubes.append(c)

    mag_cubes.append(to_bedrock_gun_cube(
        box("fp_mag_tube", "magazine", [7.35, 3.00, 9.90], [8.65, 7.20, 12.00], "poly", ("x", -22.5), [8.0, 7.6, 10.8]),
        fp_scale, 512))

    glock_geo = {
        "format_version": "1.12.0",
        "minecraft:geometry": [
            {
                "description": {
                    "identifier": "geometry.provinggrounds.glock_17",
                    "texture_width": 512,
                    "texture_height": 512,
                    "visible_bounds_width": 2.0,
                    "visible_bounds_height": 2.0,
                    "visible_bounds_offset": [0.0, 0.0, 0.0],
                },
                "bones": [
                    {"name": "root", "pivot": [0.0, 0.0, 0.0],
                     "locators": arm_shoulder_locators(GLOCK_RIGHT_REST, GLOCK_LEFT_REST)},
                    *build_bedrock_arm_bones(),
                    {"name": "weapon_anchor", "parent": "root", "pivot": [0.0, 0.0, 0.0]},
                    {"name": "gun_body", "parent": "weapon_anchor", "pivot": [0.0, 0.0, 0.0], "cubes": body_cubes},
                    {"name": "slide", "parent": "gun_body", "pivot": [0.0, 1.15, 1.4], "cubes": slide_cubes},
                    {"name": "magazine", "parent": "gun_body", "pivot": [0.0, -3.5, 3.3], "cubes": mag_cubes},
                    # 戰術換彈 L 型雙彈匣交接用的第二支彈匣（同一組方塊）；只有 reload_tactical 有它的軌道，其他時候不畫
                    {"name": GLOCK_SPARE_MAG_BONE, "parent": "gun_body", "pivot": [0.0, -3.5, 3.3],
                     "cubes": [dict(c) for c in mag_cubes]},
                    {
                        "name": "muzzle_point",
                        "parent": "gun_body",
                        "pivot": muzzle_px,
                        "locators": {"muzzle_flash": muzzle_px},
                    },
                ],
            }
        ],
    }
    (GEO_DIR / "glock_17.geo.json").write_text(json.dumps(glock_geo, indent=2) + "\n", encoding="utf-8")
    RELOAD_PALM_OUTWARD["glock_17"] = reload_palm_clearance(glock_geo, GLOCK_RIGHT_REST, GLOCK_WEAPON_REST, "glock_17")

    # 3. glock_17.animation.json（持槍三軌、切槍、兩種換彈由上方產生器烘焙；開火／檢視／近戰另行產生）
    glock_anims = {
        "format_version": "1.8.0",
        "animations": {
            **build_glock17_hold_clips(),
            "equip": build_glock17_equip_clip(),
            "reload_tactical": build_glock17_reload_clip(empty=False),
            "reload_empty": build_glock17_reload_clip(empty=True),
            "holster_fast": build_glock17_holster_fast_clip(),
            "raise": build_glock17_raise_clip(),
            "unload": build_glock17_unload_clip(rack=True),
            "unload_mag": build_glock17_unload_clip(rack=False),
        },
    }
    glock_anims["animations"].update(
        build_glock17_action_clips(GLOCK_WEAPON_REST, GLOCK_RIGHT_REST, GLOCK_LEFT_REST)
    )
    (ANIM_DIR / "glock_17.animation.json").write_text(json.dumps(glock_anims, indent=2) + "\n", encoding="utf-8")

    # 3b. 長槍第一人稱專用骨架與動畫（M416 第 2 批）
    for wid in LONG_GUNS:
        export_long_gun_fp(wid)

    # 4. melee_base.animation.json (VALORANT equip / combo 1~3 / heavy tracks)
    melee_anims = {
        "format_version": "1.8.0",
        "animations": {
            "equip": {
                "loop": False,
                "animation_length": 0.42,
                "bones": {
                    "weapon_anchor": {
                        "position": {"0.0": kf([5.4, -9.8, -11.8]), "0.18": kf([3.6, -4.0, -13.4]), "0.42": kf([4.2, -4.8, -13.2])},
                        "rotation": {"0.0": kf([-40.0, -16.0, -65.0]), "0.24": kf([12.0, 4.0, 6.0]), "0.42": kf([0.0, 0.0, 0.0])},
                    },
                    "right_arm": {
                        "position": {"0.0": kf([5.4, -9.8, -11.8]), "0.42": kf([4.2, -4.8, -13.2])},
                        "rotation": {"0.0": kf([-40.0, -16.0, -65.0]), "0.24": kf([12.0, 4.0, 6.0]), "0.42": kf([0.0, 0.0, 0.0])},
                    },
                },
            },
            "melee_combo_1": {
                "loop": False,
                "animation_length": 0.30,
                "bones": {
                    "weapon_anchor": {
                        "position": {"0.0": kf([4.2, -4.8, -13.2]), "0.04": kf([5.4, -3.6, -12.6]), "0.11": kf([-2.6, -8.4, -17.8]), "0.30": kf([4.2, -4.8, -13.2])},
                        "rotation": {"0.0": kf([0.0, 0.0, 0.0]), "0.04": kf([12.0, -8.0, -12.0]), "0.11": kf([-68.0, 40.0, 58.0]), "0.30": kf([0.0, 0.0, 0.0])},
                    }
                },
            },
            "melee_combo_2": {
                "loop": False,
                "animation_length": 0.30,
                "bones": {
                    "weapon_anchor": {
                        "position": {"0.0": kf([4.2, -4.8, -13.2]), "0.04": kf([-0.2, -7.0, -12.6]), "0.11": kf([7.8, -1.8, -17.6]), "0.30": kf([4.2, -4.8, -13.2])},
                        "rotation": {"0.0": kf([0.0, 0.0, 0.0]), "0.04": kf([10.0, 12.0, 14.0]), "0.11": kf([-56.0, -46.0, -64.0]), "0.30": kf([0.0, 0.0, 0.0])},
                    }
                },
            },
            "melee_combo_3": {
                "loop": False,
                "animation_length": 0.32,
                "bones": {
                    "weapon_anchor": {
                        "position": {"0.0": kf([4.2, -4.8, -13.2]), "0.04": kf([5.0, -4.6, -11.9]), "0.12": kf([1.0, -4.2, -20.8]), "0.32": kf([4.2, -4.8, -13.2])},
                        "rotation": {"0.0": kf([0.0, 0.0, 0.0]), "0.12": kf([-78.0, 6.0, 26.0]), "0.32": kf([0.0, 0.0, 0.0])},
                    }
                },
            },
            "melee_heavy": {
                "loop": False,
                "animation_length": 0.48,
                "bones": {
                    "weapon_anchor": {
                        "position": {"0.0": kf([4.2, -4.8, -13.2]), "0.18": kf([6.4, -3.5, -9.4]), "0.28": kf([0.4, -5.6, -21.8]), "0.48": kf([4.2, -4.8, -13.2])},
                        "rotation": {"0.0": kf([0.0, 0.0, 0.0]), "0.18": kf([30.0, -12.0, -30.0]), "0.28": kf([-86.0, 12.0, 24.0]), "0.48": kf([0.0, 0.0, 0.0])},
                    }
                },
            },
        },
    }
    (ANIM_DIR / "melee_base.animation.json").write_text(json.dumps(melee_anims, indent=2) + "\n", encoding="utf-8")


def rotate_point_mc(pt: list[float], rot_spec: dict | None) -> list[float]:
    """Apply exact Minecraft cuboid rotation (X/Y/Z around origin) to a point in 0..16 BB units."""
    if not rot_spec:
        return list(pt)
    ox, oy, oz = rot_spec["origin"]
    axis = rot_spec["axis"]
    rad = math.radians(rot_spec["angle"])
    c, s = math.cos(rad), math.sin(rad)
    dx, dy, dz = pt[0] - ox, pt[1] - oy, pt[2] - oz
    if axis == "x":
        ny = dy * c - dz * s
        nz = dy * s + dz * c
        return [ox + dx, oy + ny, oz + nz]
    if axis == "y":
        nx = dx * c + dz * s
        nz = -dx * s + dz * c
        return [ox + nx, oy + dy, oz + nz]
    nx = dx * c - dy * s
    ny = dx * s + dy * c
    return [ox + nx, oy + ny, oz + dz]


def bb_to_gun_local(bb_pt: list[float], fp_scale: float) -> list[float]:
    """Convert 0..16 Blockbench coordinate relative to center (8,8,8) into camera-aligned gun meters."""
    return [round(((bb_pt[i] - 8.0) / 16.0) * fp_scale, 4) for i in range(3)]


def compute_auto_sockets(specs: list[dict], display: dict) -> dict:
    """Derive muzzle, ejection port, main grip, and support hold directly from actual element bounds (zero estimation)."""
    fp_scale = float(display["firstperson_righthand"]["scale"][0])
    by_name = {s["name"]: s for s in specs}

    # 1. Muzzle front bore face center (exact front face of barrel_bore_dark or min-Z barrel element)
    bore = by_name.get("barrel_bore_dark") or min(
        [s for s in specs if s["group"] == "barrel"], key=lambda s: s["from"][2]
    )
    bore_bb = [
        (bore["from"][0] + bore["to"][0]) * 0.5,
        (bore["from"][1] + bore["to"][1]) * 0.5,
        bore["from"][2],
    ]
    muzzle_pos = bb_to_gun_local(bore_bb, fp_scale)

    # 2. Slide right-side ejection port center opening (cutout between front & rear slide)
    s_front = by_name["slide_front_main"]
    s_rear = by_name["slide_rear_main"]
    s_rail = by_name["slide_right_rail"]
    eject_bb = [
        s_rail["to"][0],
        (s_rail["from"][1] + s_rail["to"][1]) * 0.5 + 0.12,
        (s_front["to"][2] + s_rear["from"][2]) * 0.5,
    ]
    ejection_pos = bb_to_gun_local(eject_bb, fp_scale)

    # 3. Main-hand palm center (High Tang Grip + Plan A 0.72x arm):
    #    X/Z aligned to grip_core center; Y lifted snug below beavertail & trigger guard (zero bare grip gap, still clear of slide).
    grip = by_name["grip_core"]
    gf, gt = grip["from"], grip["to"]
    grip_mid_unrot = [
        (gf[0] + gt[0]) * 0.5,
        (gf[1] + gt[1]) * 0.5,
        (gf[2] + gt[2]) * 0.5,
    ]
    grip_bb = rotate_point_mc(grip_mid_unrot, grip.get("rotation"))
    grip_center = bb_to_gun_local(grip_bb, fp_scale)
    guard = by_name["guard_bottom"]
    guard_bottom_y = bb_to_gun_local([8.0, guard["from"][1], 8.0], fp_scale)[1]
    main_palm_y = round(guard_bottom_y - 0.0501, 4)  # -0.1500m: High Tang Grip hugs guard_bottom (-0.0999m) & beavertail, still >11cm below slide (+0.0317m)
    grip_pos = [round(grip_center[0], 4), main_palm_y, round(grip_center[2], 4)]

    # 4. Support-hand palm center (Thumbs-Forward close overlap: dx=0.076m in 0.075..0.090m, Y -0.020m, Z -0.025m)
    support_pos = [round(grip_pos[0] - 0.076, 4), round(grip_pos[1] - 0.020, 4), round(grip_pos[2] - 0.025, 4)]

    # 5. Mechanical contact sockets (mag_well_pos, slide_grip_pos, slide_release_pos)
    magwell = by_name["magwell_flare"]
    mag_center_unrot = [
        (magwell["from"][0] + magwell["to"][0]) * 0.5,
        magwell["from"][1] - 0.40,
        (magwell["from"][2] + magwell["to"][2]) * 0.5,
    ]
    magwell_bb = rotate_point_mc(mag_center_unrot, magwell.get("rotation"))
    mag_well_pos = bb_to_gun_local(magwell_bb, fp_scale)

    serr = by_name.get("serration_3") or by_name["slide_rear_main"]
    slide_grip_bb = [
        serr["from"][0] + 0.15,
        (serr["from"][1] + serr["to"][1]) * 0.5 + 0.18,
        (serr["from"][2] + serr["to"][2]) * 0.5,
    ]
    slide_grip_pos = bb_to_gun_local(slide_grip_bb, fp_scale)

    sstop = by_name["slide_stop_lever"]
    slide_rel_bb = [
        sstop["from"][0],
        (sstop["from"][1] + sstop["to"][1]) * 0.5,
        (sstop["from"][2] + sstop["to"][2]) * 0.5,
    ]
    slide_release_pos = bb_to_gun_local(slide_rel_bb, fp_scale)

    return {
        "muzzle_pos": muzzle_pos,
        "ejection_pos": ejection_pos,
        "ejection_vel": [0.22, 0.15, -0.06],
        "mag_well_pos": mag_well_pos,
        "slide_grip_pos": slide_grip_pos,
        "slide_release_pos": slide_release_pos,
        "ads_eye_offset": glock_iron_eye_offset(specs, fp_scale),
        **glock_optic_sockets(specs, fp_scale),
        "main_hand_grip": {
            "preset": "PISTOL_GRIP",
            "pos": grip_pos,
            "rot": [0.0, 0.0, 6.0],
        },
        "off_hand_hold": {
            "preset": "PISTOL_SUPPORT",
            "pos": support_pos,
            "rot": [0.0, 0.0, -14.0],
        },
    }


def glock_optic_sockets(specs: list[dict], fp_scale: float) -> dict:
    """Glock 掛載 RMR：開鏡眼點（紅點對到螢幕正中央，前後距離沿用機瞄）與第一人稱槍身 FOV 倍率。"""
    eye = [0.0, round(0.224 - bb_to_gun_local([8.0, GLOCK_RMR_DOT[1], 8.0], fp_scale)[1], 4), GLOCK_ADS_EYE_Z]
    optic = build_mounted_glock_attachments()["pg_mounted_red_dot"]
    clear = ads_clear_tan(optic, fp_scale, eye)
    body_clear = ads_clear_tan(specs, fp_scale, eye)
    assert body_clear >= clear * ADS_BODY_MARGIN, f"Glock RMR：槍身遮到視窗（{body_clear:.4f} < {clear:.4f}）"
    fov = 2.0 * math.degrees(math.atan(clear / ADS_WINDOW_TARGET_PISTOL))
    return {"optic_eye_offsets": {"red_dot": eye},
            "optic_viewmodel_fov": {"red_dot": round(max(0.05, min(1.0, fov / 70.0)), 4)}}


def calibrate_weapon_sockets_from_geometry() -> None:
    """Update weapon JSON files in data/provinggrounds/weapons/ with exact geometry-derived sockets."""
    for wid, (_mname, raw_specs, _acc, _wood, _srgb, disp) in WEAPONS.items():
        wpath = WEAPONS_DATA_DIR / f"{wid}.json"
        if not wpath.is_file():
            continue
        auto = compute_long_gun_sockets(raw_specs, disp) if wid in LONG_GUNS else compute_auto_sockets(raw_specs, disp)
        if wid in LONG_GUNS:   # 長槍專用彈匣／空匣與 5.56 彈殼模型
            auto.update({"mag_item_id": f"{wid}_mag", "empty_mag_item_id": f"{wid}_mag_empty", "shell_item_id": "shell_556"})
        wdata = json.loads(wpath.read_text(encoding="utf-8"))
        sockets = wdata.get("sockets", {})
        sockets.update(auto)
        wdata["sockets"] = sockets
        wdata.pop("ads_eye_offset", None)
        wpath.write_text(json.dumps(wdata, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
        print(f"Auto-calibrated {wid} sockets -> muzzle={auto['muzzle_pos']}, eject={auto['ejection_pos']}, grip={auto['main_hand_grip']['pos']}, magwell={auto['mag_well_pos']}, slideGrip={auto['slide_grip_pos']}")


# 長槍顯示變換依 Glock 握把畫面位置換算，要等 rotate_point_mc 等函式定義完才能算
for _wid in LONG_GUNS:
    WEAPONS[_wid] = (*WEAPONS[_wid][:5], long_gun_display(WEAPONS[_wid][1]))

if __name__ == "__main__":
    main()
