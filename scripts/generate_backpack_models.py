#!/usr/bin/env python3
"""
三種背包的 3D 物品模型與 128x128 材質圖（只用標準函式庫）。

輸出：assets/provinggrounds/models/item/backpack_{1,2,3}.json、textures/item/backpack_{1,2,3}.png
重生：py scripts/generate_backpack_models.py

座標：0..16 模型單位，正面（外袋）朝 -Z（north），背帶朝 +Z（貼背面）。
辨識設計：
  一級＝卡其淺色、窄而薄、單一前袋；
  二級＝鋼藍色、兩側各一個外掛側袋（正面輪廓呈「凸」字）、掀蓋主袋＋MOLLE 織帶；
  三級＝碳黑配橘、寬厚大主倉＋頂包＋底部睡墊捲＋外背架。
胸前的識別牌橫條數＝等級。
"""

import json
from pathlib import Path

from generate_gun_models import RgbaImage, clamp_rgb, noise_values, write_png_rgba

ASSETS = Path(__file__).resolve().parent.parent / "src" / "main" / "resources" / "assets" / "provinggrounds"

TEX_SIZE = 128
TILE_PX = TEX_SIZE // 4
TILE_NAMES = (
    "body", "shade", "panel", "molle",
    "strap", "buckle", "zipper", "accent",
    "patch", "frame", "roll", "lid",
)

PALETTES = {
    # body 主布料、shade 暗部、strap 背帶織帶、accent 識別色
    1: {"body": (196, 166, 112), "shade": (160, 132, 86), "strap": (96, 70, 44), "accent": (236, 224, 190)},
    2: {"body": (52, 104, 168), "shade": (34, 70, 120), "strap": (26, 34, 50), "accent": (112, 208, 232)},
    3: {"body": (44, 46, 52), "shade": (26, 27, 31), "strap": (78, 80, 88), "accent": (240, 128, 28)},
}


def tile_uv(name: str) -> list[float]:
    i = TILE_NAMES.index(name)
    u, v = (i % 4) * 4, (i // 4) * 4
    return [u + 0.125, v + 0.125, u + 3.875, v + 3.875]


def tile_pixel(name: str, x: int, y: int, n: int, pal: dict, tier: int):
    """單一材質格 (x, y) 的顏色；n 是 -5..5 雜訊。"""
    edge = x <= 1 or y <= 1 or x >= TILE_PX - 2 or y >= TILE_PX - 2
    stitch = (x in (3, TILE_PX - 4) or y in (3, TILE_PX - 4)) and (x + y) % 4 < 2 and 2 < x < TILE_PX - 3 and 2 < y < TILE_PX - 3
    weave = 6 if (x + y) % 4 < 2 else -4
    light = 10 - y * 0.6  # 上亮下暗

    def shade(rgb, d):
        return clamp_rgb(rgb[0] + d, rgb[1] + d, rgb[2] + d)

    if name in ("body", "shade", "lid"):
        base = pal["shade" if name == "shade" else "body"]
        d = weave + n * 1.2 + light + (-22 if edge else 0)
        if name == "lid" and y >= TILE_PX - 6:
            return shade(pal["accent"], n - 6) if y < TILE_PX - 3 else shade(pal["shade"], -14)
        return shade(base, d)
    if name == "panel":
        if stitch:
            return shade(pal["accent"], -30)
        return shade(pal["body"], weave * 0.6 + n + light + 12 + (-30 if edge else 0))
    if name == "molle":
        row = y % 8
        if row >= 5:
            return shade(pal["shade"], n - 14)
        if x % 10 == 0:
            return shade(pal["strap"], -10)
        return shade(pal["strap"], (22 if row == 0 else 6) + n)
    if name == "strap":
        return shade(pal["strap"], (14 if x % 4 < 2 else -8) + n + (-14 if edge else 0))
    if name == "buckle":
        slot = 11 <= y <= 20 and 7 <= x <= 24
        rim = 30 if (x <= 2 or y <= 2) else 0
        return shade((34, 36, 40), (60 if slot and y <= 14 else -14 if slot else 0) + rim + n)
    if name == "zipper":
        if 13 <= y <= 18:
            return shade((168, 172, 180), (36 if x % 4 < 2 else -50) + n)
        return shade(pal["shade"], n - 10 + (-12 if y in (11, 12, 19, 20) else 0))
    if name == "accent":
        return shade(pal["accent"], weave + n + light + (-34 if edge else 0))
    if name == "patch":
        bar_h, gap = 5, 3
        top = (TILE_PX - (tier * bar_h + (tier - 1) * gap)) // 2
        rel = y - top
        if 5 <= x <= TILE_PX - 6 and 0 <= rel < tier * (bar_h + gap) - gap and rel % (bar_h + gap) < bar_h:
            return shade(pal["accent"], n + 8)
        return shade((22, 23, 26), n + (50 if edge else 0))
    if name == "frame":
        return shade((128, 134, 144), (44 if 6 <= x <= 11 else -26 if x >= 24 else 0) + n)
    # roll：捲起的睡墊，橫向圓柱高光＋兩條束帶
    if x in range(7, 11) or x in range(21, 25):
        return shade((30, 32, 36), n + (20 if y <= 8 else 0))
    return shade(pal["accent"], 24 - abs(y - 9) * 4 + n * 1.5)


def build_atlas(tier: int) -> RgbaImage:
    img = RgbaImage(TEX_SIZE, TEX_SIZE)
    noise = noise_values(4100 + tier, TEX_SIZE * TEX_SIZE)
    pal = PALETTES[tier]
    for ty in range(4):
        for tx in range(4):
            i = ty * 4 + tx
            name = TILE_NAMES[i] if i < len(TILE_NAMES) else "body"
            for y in range(TILE_PX):
                for x in range(TILE_PX):
                    gx, gy = tx * TILE_PX + x, ty * TILE_PX + y
                    img.set_pixel(gx, gy, tile_pixel(name, x, y, noise[gy * TEX_SIZE + gx], pal, tier))
    return img


def box(frm, to, tile, faces=None, rot=None):
    """一個長方體；faces 覆寫個別面的材質，rot=(軸, 角度) 繞自身中心。"""
    for a, b in zip(frm, to):
        assert -16 <= a < b <= 32, f"bad box {frm} {to}"
    faces = faces or {}
    el = {
        "from": list(frm),
        "to": list(to),
        "faces": {f: {"uv": tile_uv(faces.get(f, tile)), "texture": "#pack"}
                  for f in ("north", "east", "south", "west", "up", "down")},
    }
    if rot:
        axis, angle = rot
        assert angle in (-45, -22.5, 22.5, 45)
        el["rotation"] = {"origin": [round((a + b) / 2, 3) for a, b in zip(frm, to)], "axis": axis, "angle": angle}
    return el


def pair(frm, to, tile, **kw):
    """以 x=8 左右對稱的一對長方體。"""
    return [box(frm, to, tile, **kw), box([16 - to[0], frm[1], frm[2]], [16 - frm[0], to[1], to[2]], tile, **kw)]


def tier1() -> list[dict]:
    """輕型：窄、薄、俐落。寬 7.6／高 11／厚約 4。"""
    return [
        box([4.4, 2.5, 6.6], [11.6, 11.8, 9.8], "body"),                      # 主袋
        box([4.9, 11.8, 6.9], [11.1, 12.8, 9.5], "lid"),                       # 圓弧頂（收窄一階）
        box([5.0, 2.0, 6.9], [11.0, 2.5, 9.5], "shade"),                       # 底
        box([5.2, 3.2, 5.5], [10.8, 7.6, 6.6], "panel"),                       # 前袋
        box([5.4, 7.0, 5.25], [10.6, 7.5, 5.5], "zipper"),
        box([4.9, 10.2, 6.35], [11.1, 10.8, 6.6], "zipper"),                   # 主拉鍊
        box([7.7, 3.4, 5.2], [8.3, 11.4, 5.45], "strap", rot=("z", -22.5)),    # 斜向壓縮帶
        box([7.3, 6.0, 4.9], [8.7, 7.0, 5.3], "buckle"),
        box([6.6, 8.4, 6.2], [9.4, 10.0, 6.6], "patch"),                       # 識別牌：1 條
        *pair([6.4, 12.8, 7.8], [6.9, 14.0, 8.4], "strap"),                    # 提把
        box([6.4, 13.6, 7.8], [9.6, 14.1, 8.4], "strap"),
        *pair([5.0, 4.0, 10.4], [6.4, 12.4, 11.1], "strap"),                   # 肩帶
        *pair([5.0, 12.0, 9.5], [6.4, 12.9, 11.1], "strap"),
        *pair([5.0, 3.2, 9.8], [6.4, 4.2, 11.1], "strap"),
        *pair([5.2, 6.4, 11.1], [6.2, 7.4, 11.4], "buckle"),
    ]


def tier2() -> list[dict]:
    """中型：主袋＋左右外掛側袋＋掀蓋＋兩排 MOLLE。"""
    return [
        box([4.0, 2.0, 6.0], [12.0, 12.6, 10.4], "body"),                      # 主袋
        box([4.4, 1.4, 6.4], [11.6, 2.0, 10.0], "shade"),
        box([3.8, 11.0, 5.4], [12.2, 13.6, 10.6], "lid"),                      # 掀蓋
        box([4.6, 2.4, 4.4], [11.4, 8.4, 6.0], "panel"),                       # 前袋第一層
        box([5.4, 3.0, 3.4], [10.6, 6.4, 4.4], "shade", faces={"north": "molle"}),  # 前袋第二層＋MOLLE
        box([4.9, 7.8, 4.15], [11.1, 8.3, 4.4], "zipper"),
        box([4.2, 9.0, 5.7], [11.8, 10.6, 6.0], "molle"),
        box([6.4, 11.4, 5.1], [9.6, 13.2, 5.4], "patch"),                      # 識別牌：2 條
        *pair([5.0, 8.4, 4.9], [5.7, 11.6, 5.4], "strap"),                     # 掀蓋扣帶
        *pair([4.75, 8.8, 4.5], [5.95, 9.9, 4.9], "buckle"),
        *pair([1.2, 2.4, 6.4], [4.0, 9.4, 10.0], "body"),                      # 雙側袋
        *pair([1.0, 8.6, 6.2], [4.0, 10.2, 10.2], "lid"),
        *pair([1.0, 4.2, 6.2], [4.0, 5.0, 10.2], "strap"),
        *pair([2.0, 8.0, 5.9], [3.0, 9.2, 6.2], "buckle"),
        *pair([6.2, 13.6, 7.9], [6.8, 14.8, 8.7], "strap"),                    # 提把
        box([6.2, 14.4, 7.9], [9.8, 15.0, 8.7], "strap"),
        *pair([4.6, 3.6, 11.0], [6.4, 12.8, 11.9], "strap"),                   # 肩帶
        *pair([4.6, 12.4, 10.4], [6.4, 13.4, 11.9], "strap"),
        *pair([4.6, 2.6, 10.4], [6.4, 3.8, 11.9], "strap"),
        box([6.4, 8.8, 11.3], [9.6, 9.5, 11.7], "strap"),                      # 胸扣帶
        box([7.3, 8.6, 11.7], [8.7, 9.7, 12.0], "buckle"),
        box([3.4, 2.0, 9.8], [12.6, 3.4, 11.0], "shade"),                      # 腰帶
    ]


def tier3() -> list[dict]:
    """重型：大主倉＋頂包＋底部睡墊捲＋外背架＋大側袋。"""
    return [
        box([3.0, 2.4, 5.0], [13.0, 12.4, 11.4], "body"),                      # 大主倉
        box([3.6, 12.4, 5.4], [12.4, 13.0, 11.0], "shade"),
        box([3.4, 13.0, 5.2], [12.6, 15.6, 11.0], "lid"),                      # 頂包
        box([4.4, 15.6, 5.8], [11.6, 16.4, 10.4], "body"),
        box([4.2, 14.2, 4.95], [11.8, 14.7, 5.2], "zipper"),
        *pair([4.6, 10.8, 4.6], [5.6, 15.8, 5.2], "accent"),                   # 頂包固定帶
        *pair([4.35, 11.2, 4.0], [5.85, 12.6, 4.6], "buckle"),
        box([3.8, 6.8, 3.6], [12.2, 10.8, 5.0], "panel"),                      # 上前袋
        box([4.2, 10.1, 3.35], [11.8, 10.6, 3.6], "zipper"),
        *pair([3.8, 2.8, 3.2], [7.7, 6.4, 5.0], "shade", faces={"north": "molle"}),   # 雙彈匣袋
        *pair([3.7, 5.6, 2.9], [7.8, 6.8, 5.0], "lid"),
        *pair([5.2, 5.2, 2.6], [6.3, 6.4, 2.9], "buckle"),
        box([6.2, 7.2, 3.3], [9.8, 9.9, 3.6], "patch"),                        # 識別牌：3 條
        box([3.4, 11.0, 4.7], [12.6, 11.7, 5.0], "accent"),                    # 橘色識別橫帶
        *pair([0.2, 3.0, 5.8], [3.0, 10.2, 10.6], "body"),                     # 大側袋
        *pair([0.0, 9.4, 5.6], [3.0, 11.0, 10.8], "lid"),
        *pair([0.0, 5.6, 5.6], [3.0, 6.4, 10.8], "accent"),
        *pair([1.0, 8.8, 5.3], [2.2, 10.0, 5.6], "buckle"),
        box([1.6, 0.0, 5.4], [14.4, 2.4, 8.6], "roll", faces={"east": "shade", "west": "shade"}),  # 睡墊捲
        *pair([4.2, 0.0, 5.2], [5.2, 2.8, 8.8], "strap"),
        *pair([3.2, 1.0, 11.8], [4.2, 17.4, 12.6], "frame"),                   # 外背架立柱（高出頂包）
        box([4.2, 16.4, 11.8], [11.8, 17.2, 12.6], "frame"),
        box([4.2, 8.0, 11.4], [11.8, 8.8, 12.4], "frame"),
        *pair([4.6, 3.8, 12.4], [6.8, 13.2, 13.4], "strap"),                   # 加厚肩帶
        *pair([4.6, 12.6, 11.4], [6.8, 13.8, 13.4], "strap"),
        *pair([4.6, 2.8, 11.4], [6.8, 4.0, 13.4], "strap"),
        box([6.8, 9.6, 12.8], [9.2, 10.4, 13.2], "strap"),
        box([7.2, 9.4, 13.2], [8.8, 10.6, 13.5], "buckle"),
        box([2.4, 2.4, 10.6], [13.6, 4.4, 12.0], "shade"),                     # 寬腰帶
    ]


def display(gui_scale: float, gui_y: float, ground_scale: float, held_scale: float) -> dict:
    def tr(rotation, translation, scale):
        return {"rotation": rotation, "translation": translation, "scale": [scale] * 3}

    return {
        # 正面朝 -Z：轉 180° 面向鏡頭，再偏 30° 露出側面厚度
        "gui": tr([18, 210, 0], [0, gui_y, 0], gui_scale),
        "ground": tr([0, 0, 0], [0, 3, 0], ground_scale),
        "fixed": tr([0, 0, 0], [0, 0, 0], ground_scale + 0.3),
        "thirdperson_righthand": tr([75, 45, 0], [0, 2.5, 0], held_scale),
        "thirdperson_lefthand": tr([75, 45, 0], [0, 2.5, 0], held_scale),
        "firstperson_righthand": tr([0, 200, 0], [1.0, 2.0, 0], held_scale),
        "firstperson_lefthand": tr([0, 160, 0], [1.0, 2.0, 0], held_scale),
    }


BACKPACKS = {
    1: (tier1, display(1.05, 0.1, 0.50, 0.36)),
    2: (tier2, display(0.92, -0.1, 0.58, 0.42)),
    3: (tier3, display(0.82, -0.5, 0.68, 0.48)),
}


def main() -> None:
    for tier, (build, disp) in BACKPACKS.items():
        name = f"backpack_{tier}"
        write_png_rgba(ASSETS / "textures" / "item" / f"{name}.png", build_atlas(tier))
        elements = build()
        model = {
            "texture_size": [TEX_SIZE, TEX_SIZE],
            "gui_light": "side",
            "textures": {"pack": f"provinggrounds:item/{name}", "particle": f"provinggrounds:item/{name}"},
            "elements": elements,
            "display": disp,
        }
        (ASSETS / "models" / "item" / f"{name}.json").write_text(
            json.dumps(model, indent=2) + "\n", encoding="utf-8")
        print(f"Exported {name}: {len(elements)} elements, {TEX_SIZE}x{TEX_SIZE}")


if __name__ == "__main__":
    main()
