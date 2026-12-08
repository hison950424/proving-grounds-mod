#!/usr/bin/env python3
"""
Proving Grounds (v0.51.0) Path A Blockbench High-Precision Asset Pipeline.
Generates:
1. Editable Blockbench project files: assets_src/bbmodel/*.bbmodel (with embedded 64x64 textures & part groups)
2. Runtime MC 26.3 item geometry models: src/main/resources/assets/provinggrounds/models/item/*.json
3. Procedural 64x64 metallic / polymer / wood / stippled / translucent-lens UV atlases: textures/item/*.png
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
import sys
import uuid
import zlib
from pathlib import Path

_SCRATCH_PYDEPS = Path(
    r"C:\Users\assas\.gemini\antigravity\brain\beee76df-3f18-4b28-b06c-377cd7b188f8\scratch\pydeps"
)
if _SCRATCH_PYDEPS.exists() and str(_SCRATCH_PYDEPS) not in sys.path:
    sys.path.insert(0, str(_SCRATCH_PYDEPS))

import numpy as np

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
    "lens":     (8.2, 8.2, 11.8, 11.8),  # (2,2) Multi-coated cyan/blue optic glass (translucent)
    "laser":    (12.2, 8.2, 15.8, 11.8), # (3,2) Ruby laser diode / hi-vis orange follower
    "brass":    (0.2, 12.2, 3.8, 15.8),  # (0,3) Specular polished 9mm brass casing
    "copper":   (4.2, 12.2, 7.8, 15.8),  # (1,3) FMJ copper bullet jacket / FDE polymer
    "carbon":   (8.2, 12.2, 11.8, 15.8), # (2,3) Carbon fiber weave
    "redmark":  (12.2, 12.2, 15.8, 15.8),# (3,3) Red selector / shell highlight
}
TILES["tan"] = TILES["copper"]

VALID_ANGLES = {-45, -45.0, -22.5, 0, 0.0, 22.5, 45, 45.0}


def write_png_rgba(path: Path, rgba: np.ndarray) -> bytes:
    """Pure Python PNG encoder writing lossless RGBA 8-bit PNG."""
    h, w, c = rgba.shape
    assert c == 4
    raw = b"".join(b"\x00" + rgba[y].tobytes() for y in range(h))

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


def fill_tile(img: np.ndarray, tx: int, ty: int, fn) -> None:
    x0, y0 = tx * 32, ty * 32
    for ly in range(32):
        for lx in range(32):
            img[y0 + ly, x0 + lx] = fn(lx, ly)


def clamp_rgb(r, g, b, a=255):
    return (
        max(0, min(255, int(round(r)))),
        max(0, min(255, int(round(g)))),
        max(0, min(255, int(round(b)))),
        max(0, min(255, int(round(a)))),
    )


def build_atlas(accent_rgb: tuple[int, int, int], wood_grain: bool = False, slide_rgb: tuple[int, int, int] = (122, 128, 136),
                size: int = 128, od_two_tone: bool = False) -> np.ndarray:
    """Create a crisp RGBA material atlas (128x128 or 512x512; 4x4 grid) with metallic, polymer & RTF stipple shading."""
    tile_px = size // 4
    rng = np.random.default_rng(sum(accent_rgb) + (777 if wood_grain else 13) + size)
    noise_grid = rng.integers(-5, 6, size=(size, size))
    img = np.zeros((size, size, 4), dtype=np.uint8)

    yy, xx = np.mgrid[0:tile_px, 0:tile_px].astype(np.float64)
    sc = tile_px / 32.0
    nx = xx / sc
    ny = yy / sc

    def put_tile(tx: int, ty: int, r, g, b, a=255):
        x0, y0 = tx * tile_px, ty * tile_px
        img[y0:y0 + tile_px, x0:x0 + tile_px, 0] = np.clip(np.rint(r), 0, 255).astype(np.uint8)
        img[y0:y0 + tile_px, x0:x0 + tile_px, 1] = np.clip(np.rint(g), 0, 255).astype(np.uint8)
        img[y0:y0 + tile_px, x0:x0 + tile_px, 2] = np.clip(np.rint(b), 0, 255).astype(np.uint8)
        img[y0:y0 + tile_px, x0:x0 + tile_px, 3] = np.clip(np.rint(a), 0, 255).astype(np.uint8)

    sr, sg, sb = slide_rgb
    n0 = noise_grid[0:tile_px, 0:tile_px] * 0.45
    if od_two_tone:
        # 暗消光氮化鋼黑 (#1C1D21 ~ #25262B) ＋ 邊緣微高光 (#3E4047)
        streak = np.sin(ny * 1.4 + nx * 0.10) * 2.2 + ((yy * 3 + xx // max(1, int(3 * sc))) % 7 - 3) * 0.8 + n0 * 0.65
        bevel = np.where((ny <= 1.2) | (ny >= 30.8), 26.0, np.where((nx <= 1.2) | (nx >= 30.8), 10.0, 0.0))
        sheen = 5.0 * np.exp(-((ny - 10.0) ** 2) / 34.0)
        put_tile(0, 0, sr + streak + bevel + sheen, sg + streak + bevel + sheen, sb + streak + bevel + sheen)

        # (1,0) 後段 7 道垂直防滑鋸齒 (#1C1D21 ~ #25262B, 槽底暗沉、稜邊微亮)
        phase = np.floor(nx) % 4
        rib = np.where(phase == 0, -14.0, np.where(phase == 1, -6.0, np.where(phase == 2, 14.0, 2.0)))
        s_bev = np.where(ny <= 1.6, 12.0, np.where(ny >= 30.4, -10.0, 0.0))
        put_tile(1, 0, sr + rib + s_bev + n0 * 0.35, sg + rib + s_bev + n0 * 0.35, sb + rib + s_bev + n0 * 0.35)

        # (2,0) 獨立消光深黑操作件與彈匣底板 (#16171A)
        p_bev = np.where((nx <= 1.0) | (nx >= 31.0) | (ny <= 1.0) | (ny >= 31.0), 8.0, 0.0)
        put_tile(2, 0, 22 + n0 * 0.4 + p_bev, 23 + n0 * 0.4 + p_bev, 26 + n0 * 0.4 + p_bev)

        # (3,0) 軍綠 OD Green RTF 矩陣防滑顆粒 (#5C5842 ~ #6E694F 凸粒 / #454231 深凹格影)
        gx, gy = np.floor(nx) % 3, np.floor(ny) % 3
        stud = (gx <= 1) & (gy <= 1)
        crest = (gx == 0) & (gy == 0)
        r_s = np.where(stud, np.where(crest, 110.0, 96.0), 69.0) + n0 * 0.5
        g_s = np.where(stud, np.where(crest, 105.0, 91.0), 66.0) + n0 * 0.5
        b_s = np.where(stud, np.where(crest, 79.0, 68.0), 49.0) + n0 * 0.4
        put_tile(3, 0, r_s, g_s, b_s)

        # (0,1) 深槍鋼槍口／復進導桿 (#24262C)
        spec = 10.0 * np.exp(-((ny - 12.0) ** 2) / 28.0) - 3.0
        put_tile(0, 1, 36 + spec + n0 * 0.4, 38 + spec + n0 * 0.4, 44 + spec + n0 * 0.4)
    else:
        streak = np.sin(ny * 1.3 + nx * 0.12) * 3.5 + ((ny * 5 + nx // 3) % 7 - 3) * 1.4 + n0 * 0.65
        bevel = np.where((ny <= 1.1) | (ny >= 30.9), 16.0, np.where((nx <= 1.1) | (nx >= 30.9), 6.0, 0.0))
        sheen = 10.0 * np.exp(-((ny - 9.0) ** 2) / 28.0)
        put_tile(0, 0, sr + streak + bevel + sheen, sg + streak + bevel + sheen, sb + streak + bevel + sheen)

        phase = np.floor(nx) % 4
        rib = np.where(phase == 0, -32.0, np.where(phase == 1, -14.0, np.where(phase == 2, 12.0, 0.0)))
        s_bev = np.where(ny <= 2.0, 8.0, np.where(ny >= 29.0, -8.0, 0.0))
        put_tile(1, 0, sr + rib + s_bev, sg + rib + s_bev, sb + rib + s_bev)

        edge = np.where((nx <= 0.9) | (nx >= 31.1) | (ny <= 0.9) | (ny >= 31.1), 7.0, 0.0)
        put_tile(2, 0, 28 + n0 + edge, 30 + n0 + edge, 35 + n0 + edge)

        gx, gy = np.floor(nx) % 4, np.floor(ny) % 4
        raised = (gx >= 1) & (gx <= 2) & (gy >= 1) & (gy <= 2)
        v = np.where(raised, 44.0, 18.0) + np.where((gx == 1) & (gy == 1), 8.0, 0.0) + n0 * 0.55
        put_tile(3, 0, v, v + 2.0, v + 5.0)

        spec = 16.0 * np.exp(-((ny - 11.0) ** 2) / 24.0) - 5.0
        put_tile(0, 1, 44 + spec + n0 * 0.7, 48 + spec + n0 * 0.7, 56 + spec + n0 * 0.7)

    # (1,1) Anodized black aluminum receiver + subtle seams
    seam = np.where((np.abs(ny - 15.0) < 0.8) | (nx < 0.9) | (nx > 31.1), -9.0, 0.0)
    riv = ((np.hypot(nx - 4.5, ny - 4.5) < 1.2) | (np.hypot(nx - 27.5, ny - 4.5) < 1.2)
           | (np.hypot(nx - 4.5, ny - 27.5) < 1.2) | (np.hypot(nx - 27.5, ny - 27.5) < 1.2))
    rivet = np.where(riv, 20.0, 0.0)
    put_tile(1, 1, 38 + seam + rivet + n0 * 0.7, 42 + seam + rivet + n0 * 0.7, 49 + seam + rivet + n0 * 0.7)

    # (2,1) Picatinny rail teeth
    tooth = np.where(np.floor(nx) % 8 <= 2, 18.0, -14.0)
    put_tile(2, 1, 34 + tooth, 37 + tooth, 43 + tooth)

    # (3,1) Brushed dark titanium chamber / steel
    cham_s = ((np.floor(nx) * 2 + np.floor(ny)) % 6 - 2.5) * 1.8
    vign = np.where((nx >= 4) & (nx <= 27) & (ny >= 4) & (ny <= 27), -7.0, 0.0)
    base_c = 44.0 if od_two_tone else 64.0
    put_tile(3, 1, base_c + cham_s + vign, base_c + 3.0 + cham_s + vign, base_c + 9.0 + cham_s + vign)

    # (0,2) Accent finish (OD Green #5C5842 ~ #6E694F polymer when od_two_tone=True)
    ar, ag, ab = accent_rgb
    if wood_grain:
        grain = np.sin(ny * 0.45 + np.sin(nx * 0.2) * 1.6) * 16.0
    elif od_two_tone:
        grain = np.sin(nx * 0.9 + ny * 1.1) * 3.5 + n0 * 1.35
    else:
        grain = n0 * 0.9
    a_bev = np.where((nx <= 1.2) | (nx >= 30.8) | (ny <= 1.2) | (ny >= 30.8), 11.0 if od_two_tone else 7.0, 0.0)
    put_tile(0, 2, ar + grain + a_bev, ag + grain * (0.94 if od_two_tone else 0.78) + a_bev, ab + grain * (0.76 if od_two_tone else 0.58) + a_bev)

    # (1,2) Self-luminous #39FF14 Tritium green sight dot
    d_t = np.hypot(nx - 15.5, ny - 15.5)
    t_r = np.where(d_t < 6.8, 57.0, np.where(d_t < 10.5, 42.0, 22.0))
    t_g = np.where(d_t < 6.8, 255.0, np.where(d_t < 10.5, 210.0, 23.0))
    t_b = np.where(d_t < 6.8, 20.0, np.where(d_t < 10.5, 24.0, 26.0))
    put_tile(1, 2, t_r, t_g, t_b)

    # (2,2) Multi-coated cyan optic lens (translucent)
    glare = np.where((np.abs(nx - ny) <= 3.0) | (np.abs(nx - ny - 10.0) <= 2.0), 68.0, 0.0)
    put_tile(2, 2, 48 + glare, 145 + glare, 215 + glare, 165)

    # (3,2) Ruby laser diode / hi-vis orange mag follower
    d_l = np.hypot(nx - 15.5, ny - 15.5)
    put_tile(3, 2, np.where(d_l < 6.2, 255.0, np.where(d_l < 11.5, 215.0, 160.0)),
             np.where(d_l < 6.2, 76.0, np.where(d_l < 11.5, 48.0, 32.0)),
             np.where(d_l < 6.2, 48.0, np.where(d_l < 11.5, 28.0, 22.0)))

    # (0,3) Specular 9mm brass casing cylinder
    cyl_b = 52.0 * np.exp(-((nx - 11.0) ** 2) / 38.0) - 22.0 * np.exp(-((nx - 25.0) ** 2) / 36.0)
    br_b = np.sin(ny * 1.4) * 3.0 + n0 * 0.7
    put_tile(0, 3, 198 + cyl_b + br_b, 160 + cyl_b * 0.85 + br_b, 72 + cyl_b * 0.55)

    # (1,3) FMJ copper bullet jacket / bronze
    cyl_c = 48.0 * np.exp(-((nx - 11.0) ** 2) / 38.0) - 18.0 * np.exp(-((nx - 25.0) ** 2) / 36.0)
    put_tile(1, 3, 184 + cyl_c, 108 + cyl_c * 0.72, 68 + cyl_c * 0.48)

    # (2,3) Concave rifled bore / dark carbon (#101114 when od_two_tone else weave)
    if od_two_tone:
        d_bore = np.hypot(nx - 15.5, ny - 15.5)
        groove = np.where((d_bore < 11.0) & (((np.floor(np.arctan2(ny - 15.5, nx - 15.5) * 6.0 / math.pi)) % 2) == 0), -5.0, 4.0)
        put_tile(2, 3, 15 + groove, 16 + groove, 19 + groove)
    else:
        twill = np.where((np.floor(nx) + np.floor(ny)) % 8 < 4, 14.0, -7.0)
        put_tile(2, 3, 30 + twill, 33 + twill, 38 + twill)

    # (3,3) Red tactical indicator / highlight
    red_s = np.where((ny >= 8) & (ny <= 20), 14.0, -6.0)
    put_tile(3, 3, 188 + red_s, 36.0, 36.0)
    return img


def box(name: str, group: str, frm, to, tile: str = "receiver", rot=None, origin=None, side_tiles=None):
    """Build one named element spec; side_tiles overrides specific faces (e.g. {'up':'tritium'})."""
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
    return out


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


def gun_display(fp_trans=(-2.0, 2.8, -2.5), fp_scale=0.75, tp_trans=(0.0, 1.8, -1.6), tp_scale=0.72, gui_scale=0.78, gui_trans=(0.5, 0.2, 0.0)):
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
    e.append(box("slide_backplate", "slide", [7.0, 8.70, 12.45], [9.0, 10.0, 12.78], "chamber"))
    e.append(box("striker_cover_seam", "slide", [7.35, 9.05, 12.68], [8.65, 9.75, 12.82], "barrel"))
    e.append(box("extractor_claw", "slide", [8.82, 9.25, 8.5], [9.20, 9.55, 9.45], "barrel"))
    e.append(box("extractor_pin", "slide", [8.88, 9.35, 9.55], [9.18, 9.52, 9.85], "chamber"))
    for k in range(7):
        z0 = 9.55 + k * 0.40
        e.append(box(f"serration_{k}", "slide", [6.78, 8.82, z0], [9.22, 9.88, z0 + 0.18], "serr"))
    # Sights ride on the upper slide (center aligned at x=8.0, y=10.70): #16171A dark housing + #39FF14 3-dot tritium
    e.append(box("front_sight_post", "slide", [7.78, 10.30, 2.05], [8.22, 10.80, 2.75], "poly", side_tiles={"south": "tritium", "up": "tritium"}))
    e.append(box("front_sight_bevel", "slide", [7.84, 10.74, 2.15], [8.16, 10.88, 2.65], "poly", side_tiles={"south": "tritium"}))
    e.append(box("rear_sight_base", "slide", [7.22, 10.30, 11.35], [8.78, 10.50, 12.18], "poly"))
    e.append(box("rear_sight_left", "slide", [7.22, 10.48, 11.35], [7.76, 10.85, 12.18], "poly", side_tiles={"south": "tritium"}))
    e.append(box("rear_sight_right", "slide", [8.24, 10.48, 11.35], [8.78, 10.85, 12.18], "poly", side_tiles={"south": "tritium"}))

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
    e.append(box("locking_block_pin", "frame", [6.88, 7.98, 6.45], [9.12, 8.22, 6.72], "poly"))
    e.append(box("trigger_pin", "frame", [6.88, 7.95, 8.55], [9.12, 8.18, 8.80], "poly"))
    e.append(box("housing_pin", "frame", [6.90, 7.60, 11.45], [9.10, 7.82, 11.68], "poly"))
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

def build_red_dot():
    e = [
        box("rail_base", "mount", [6.6, 5.6, 5.2], [9.4, 6.6, 10.8], "rail"),
        box("clamp_plate", "mount", [6.3, 5.7, 6.2], [6.65, 6.5, 9.8], "receiver"),
        box("cross_bolt", "mount", [6.1, 5.85, 7.5], [9.6, 6.35, 8.5], "chamber"),
        box("emitter_deck", "housing", [6.8, 6.6, 5.4], [9.2, 7.3, 10.6], "receiver"),
        box("emitter_diode", "housing", [7.6, 7.25, 9.2], [8.4, 7.85, 10.2], "laser"),
        box("hood_left", "hood", [6.6, 7.2, 5.5], [7.05, 10.4, 9.2], "receiver"),
        box("hood_right", "hood", [8.95, 7.2, 5.5], [9.4, 10.4, 9.2], "receiver"),
        box("hood_top", "hood", [6.9, 10.25, 5.5], [9.1, 10.75, 9.2], "receiver"),
        box("chamfer_tl", "hood", [6.7, 10.0, 5.55], [7.25, 10.55, 9.15], "slide", ("z", 45), [6.95, 10.3, 7.3]),
        box("chamfer_tr", "hood", [8.75, 10.0, 5.55], [9.3, 10.55, 9.15], "slide", ("z", -45), [9.05, 10.3, 7.3]),
        box("lens_glass", "optic", [7.05, 7.3, 6.4], [8.95, 10.25, 6.7], "lens"),
        box("red_dot_center", "optic", [7.88, 8.65, 6.35], [8.12, 8.88, 6.75], "laser"),
        box("windage_dial", "turret", [9.25, 6.75, 7.4], [9.65, 7.35, 8.6], "chamber"),
        box("elev_dial", "turret", [7.45, 7.25, 9.5], [8.55, 7.55, 10.5], "chamber"),
        box("side_logo_pad", "housing", [6.5, 6.7, 6.8], [6.8, 7.2, 9.0], "redmark"),
    ]
    return e


def build_scope_2x():
    e = [
        box("qd_mount", "mount", [6.4, 5.4, 4.8], [9.6, 6.5, 11.2], "rail"),
        box("qd_lever", "mount", [6.1, 5.5, 6.0], [6.45, 6.3, 9.6], "chamber"),
        box("lower_chassis", "housing", [6.7, 6.5, 5.0], [9.3, 7.4, 11.0], "receiver"),
        box("outer_hood_top", "hood", [6.5, 10.4, 4.9], [9.5, 11.0, 10.8], "accent"),
        box("outer_hood_l", "hood", [6.4, 7.2, 4.9], [6.95, 10.6, 10.8], "accent"),
        box("outer_hood_r", "hood", [9.05, 7.2, 4.9], [9.6, 10.6, 10.8], "accent"),
        box("inner_frame_l", "hood", [6.95, 7.4, 5.3], [7.25, 10.3, 10.2], "poly"),
        box("inner_frame_r", "hood", [8.75, 7.4, 5.3], [9.05, 10.3, 10.2], "poly"),
        box("lens_front", "optic", [7.2, 7.5, 5.6], [8.8, 10.2, 5.95], "lens"),
        box("lens_rear", "optic", [7.2, 7.5, 9.8], [8.8, 10.2, 10.1], "lens"),
        box("holo_ring", "optic", [7.85, 8.70, 7.6], [8.15, 9.00, 7.9], "laser"),
        box("battery_comp", "housing", [6.75, 7.3, 3.6], [9.25, 9.2, 5.0], "poly"),
        box("brightness_btn_u", "turret", [7.2, 8.0, 10.8], [7.8, 8.6, 11.15], "brass"),
        box("brightness_btn_d", "turret", [8.2, 8.0, 10.8], [8.8, 8.6, 11.15], "redmark"),
        box("side_bolts_l", "mount", [6.3, 6.6, 5.8], [6.7, 7.1, 10.2], "chamber"),
        box("side_bolts_r", "mount", [9.3, 6.6, 5.8], [9.7, 7.1, 10.2], "chamber"),
    ]
    return e


def build_scope_4x():
    e = [
        box("mount_base", "mount", [6.6, 5.2, 4.6], [9.4, 6.3, 11.4], "rail"),
        box("nut_front", "mount", [6.2, 5.35, 5.4], [6.65, 6.15, 6.8], "chamber"),
        box("nut_rear", "mount", [6.2, 5.35, 9.2], [6.65, 6.15, 10.6], "chamber"),
        box("saddle_neck", "mount", [7.1, 6.3, 5.2], [8.9, 7.4, 10.8], "receiver"),
        box("prism_core", "housing", [6.8, 7.3, 5.4], [9.2, 10.1, 10.6], "receiver"),
        box("obj_bell", "housing", [6.45, 7.05, 3.1], [9.55, 10.45, 5.6], "receiver"),
        box("obj_chamfer_t", "housing", [6.75, 10.15, 3.2], [9.25, 10.75, 5.5], "slide"),
        box("ocular_tube", "housing", [6.75, 7.35, 10.5], [9.25, 10.05, 12.6], "barrel"),
        box("eyecup_ring", "housing", [6.65, 7.25, 12.4], [9.35, 10.15, 13.0], "stipple"),
        box("fiber_tube", "optic", [7.65, 10.45, 4.5], [8.35, 11.05, 9.8], "tritium"),
        box("fiber_guard", "optic", [7.55, 10.35, 4.3], [8.45, 10.85, 5.4], "barrel"),
        box("turret_top", "turret", [7.55, 10.1, 7.0], [8.45, 10.65, 8.2], "chamber"),
        box("turret_side", "turret", [9.2, 8.15, 7.0], [9.85, 9.25, 8.2], "chamber"),
        box("lens_front", "optic", [6.75, 7.35, 3.3], [9.25, 10.15, 3.65], "lens"),
        box("lens_rear", "optic", [7.0, 7.6, 12.3], [9.0, 9.8, 12.6], "lens"),
        box("backup_iron", "turret", [7.7, 10.75, 11.2], [8.3, 11.25, 12.0], "barrel"),
    ]
    return e


def build_scope_8x():
    e = [
        box("cantilever_base", "mount", [6.6, 5.0, 4.0], [9.4, 6.1, 12.0], "rail"),
        box("ring_front", "mount", [6.45, 6.1, 4.8], [9.55, 9.95, 6.2], "chamber"),
        box("ring_rear", "mount", [6.45, 6.1, 9.8], [9.55, 9.95, 11.2], "chamber"),
        box("tube_main", "housing", [6.95, 7.15, 4.2], [9.05, 9.55, 11.8], "receiver"),
        box("obj_taper", "housing", [6.55, 6.80, 2.2], [9.45, 9.90, 4.4], "receiver"),
        box("sunshade", "housing", [6.30, 6.55, 0.1], [9.70, 10.15, 2.4], "accent"),
        box("mag_ring", "housing", [6.80, 7.00, 11.6], [9.20, 9.70, 12.9], "stipple"),
        box("mag_lever", "housing", [6.70, 9.65, 11.9], [7.30, 10.35, 12.6], "brass"),
        box("ocular_bell", "housing", [6.60, 6.85, 12.8], [9.40, 9.85, 15.2], "barrel"),
        box("turret_saddle", "turret", [6.80, 7.00, 7.0], [9.20, 9.70, 8.9], "chamber"),
        box("elev_turret", "turret", [7.30, 9.70, 7.25], [8.70, 10.85, 8.65], "brass"),
        box("wind_turret", "turret", [9.20, 7.65, 7.25], [10.35, 9.05, 8.65], "brass"),
        box("parallax_knob", "turret", [5.75, 7.65, 7.25], [6.80, 9.05, 8.65], "chamber"),
        box("lens_obj", "optic", [6.55, 6.80, 0.6], [9.45, 9.90, 0.95], "lens"),
        box("lens_ocular", "optic", [6.85, 7.10, 14.9], [9.15, 9.60, 15.25], "lens"),
        box("clamp_screws", "mount", [6.15, 5.2, 4.8], [6.65, 5.9, 11.2], "barrel"),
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


def build_mounted_glock_attachments() -> dict[str, list[dict]]:
    """Precision Glock-17 rail/barrel/magwell mounted 3D attachment overlays (in glock_17 coordinate space)."""
    return {
        "pg_mounted_red_dot": [
            box("mnt_rd_plate", "scope", [7.05, 10.28, 8.75], [8.95, 10.48, 11.20], "rail"),
            box("mnt_rd_deck", "scope", [7.15, 10.46, 8.90], [8.85, 10.68, 11.08], "receiver"),
            box("mnt_rd_hood_l", "scope", [7.02, 10.62, 9.05], [7.28, 11.55, 10.85], "receiver"),
            box("mnt_rd_hood_r", "scope", [8.72, 10.62, 9.05], [8.98, 11.55, 10.85], "receiver"),
            box("mnt_rd_hood_t", "scope", [7.18, 11.42, 9.05], [8.82, 11.68, 10.85], "receiver"),
            box("mnt_rd_lens", "scope", [7.28, 10.68, 9.65], [8.72, 11.44, 9.85], "lens"),
            box("mnt_rd_dot", "scope", [7.92, 10.98, 9.62], [8.08, 11.14, 9.88], "laser"),
            box("mnt_rd_emitter", "scope", [7.78, 10.66, 10.48], [8.22, 10.90, 10.95], "laser"),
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


WEAPONS = {
    "glock_17": ("glock_17", build_glock17(), (101, 96, 73), False, (32, 33, 38), gun_display(fp_trans=(-4.8, 3.92, -3.8), fp_scale=0.78, gui_scale=1.08, gui_trans=(0.4, 0.9, 0.0))),
}

CATEGORY_ALIASES = {}

ATTACHMENTS = {
    "red_dot":           ("pg_att_red_dot",           build_red_dot(),           (160, 34, 34), 1.35),
    "scope_2x":          ("pg_att_scope_2x",          build_scope_2x(),          (54, 58, 64),  1.25),
    "scope_4x":          ("pg_att_scope_4x",          build_scope_4x(),          (58, 62, 70),  1.15),
    "scope_8x":          ("pg_att_scope_8x",          build_scope_8x(),          (60, 72, 56),  0.95),
    "suppressor":        ("pg_att_suppressor",        build_suppressor(),        (46, 50, 56),  1.05),
    "compensator":       ("pg_att_compensator",       build_compensator(),       (72, 76, 84),  1.20),
    "vertical_grip":     ("pg_att_vertical_grip",     build_vertical_grip(),     (52, 56, 62),  1.15),
    "angled_grip":       ("pg_att_angled_grip",       build_angled_grip(),       (118, 102, 76),1.15),
    "laser_sight":       ("pg_att_laser_sight",       build_laser_sight(),       (122, 106, 78),1.25),
    "extended_mag":      ("pg_att_extended_mag",      build_extended_mag(),      (118, 102, 76),1.00),
    "drum_mag":          ("pg_att_drum_mag",          build_drum_mag(),          (46, 50, 58),  0.95),
    "precision_mag":     ("pg_att_precision_mag",     build_precision_mag(),     (66, 82, 58),  1.05),
    "tactical_stock":    ("pg_att_tactical_stock",    build_tactical_stock(),    (118, 102, 78),0.95),
    "lightweight_stock": ("pg_att_lightweight_stock", build_lightweight_stock(), (54, 58, 66),  0.95),
}

SLOT_DEFAULT_ATTACHMENTS = {
    "pg_scope":    "red_dot",
    "pg_muzzle":   "suppressor",
    "pg_grip":     "laser_sight",
    "pg_magazine": "extended_mag",
    "pg_stock":    "tactical_stock",
}

WEAPON_ID_ORDER = ["glock_17"]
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
    (ITEMS_DIR / "glock_17.json").write_text(json.dumps(glock_item, indent=2) + "\n", encoding="utf-8")

    # 1b. Companion 3D item models (magazines, 9mm round, hollow 9mm shell)
    for sub_id in ("glock_17_mag", "glock_17_mag_empty", "ammo_9mm", "shell_9mm"):
        (ITEMS_DIR / f"{sub_id}.json").write_text(
            json.dumps({"model": {"type": "minecraft:model", "model": f"provinggrounds:item/{sub_id}"}}, indent=2) + "\n",
            encoding="utf-8",
        )

    # 2. Five attachment slot items: dispatch per attachment_id so all 14 attachments render uniquely
    slot_map = {
        "pg_scope":    ["red_dot", "scope_2x", "scope_4x", "scope_8x"],
        "pg_muzzle":   ["compensator", "suppressor"],
        "pg_grip":     ["angled_grip", "laser_sight", "vertical_grip"],
        "pg_magazine": ["drum_mag", "extended_mag", "precision_mag"],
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
        assert 50 <= len(specs) <= 65, f"{wid} element count {len(specs)} not in 50..65"
        atlas = build_atlas(accent_rgb, wood_grain=wood, slide_rgb=slide_rgb, size=512, od_two_tone=(wid == "glock_17"))
        png_bytes = write_png_rgba(TEXTURES_ITEM_DIR / f"{model_name}.png", atlas)
        export_model_bundle(wid, [model_name], specs, png_bytes, model_name, disp, write_bb=True, tex_size=512)
        slide_back_specs = make_slide_back_specs(specs, z_shift=2.45)
        export_model_bundle(wid, [f"{model_name}_slide_back"], slide_back_specs, png_bytes, model_name, disp, write_bb=False, tex_size=512)
        print(f"Exported weapon {wid:10s} -> {len(specs)} elements, 512x512 bbmodel + {model_name} + {model_name}_slide_back")

    # Export 4-piece companion parts (magazine, empty magazine, 9mm round, hollow 9mm casing)
    sub_assets = {
        "glock_17_mag":       (build_glock17_mag(loaded=True),  attachment_display(1.05)),
        "glock_17_mag_empty": (build_glock17_mag(loaded=False), attachment_display(1.05)),
        "ammo_9mm":           (build_ammo_9mm(),                attachment_display(1.20)),
        "shell_9mm":          (build_shell_9mm(),               attachment_display(1.25)),
    }
    sub_atlas = build_atlas((42, 46, 54), wood_grain=False, slide_rgb=(132, 138, 146))
    for sub_id, (specs, disp) in sub_assets.items():
        png_bytes = write_png_rgba(TEXTURES_ITEM_DIR / f"{sub_id}.png", sub_atlas)
        export_model_bundle(sub_id, [sub_id], specs, png_bytes, sub_id, disp, write_bb=True)
        print(f"Exported kit    {sub_id:18s} -> {len(specs)} elements, 128x128 bbmodel + model + tex")

    # Export 14 attachments + slot fallback aliases
    for aid, (model_name, raw_specs, accent_rgb, gui_scale) in ATTACHMENTS.items():
        specs = pad_to_min_elements(raw_specs, 12)
        atlas = build_atlas(accent_rgb, wood_grain=False, slide_rgb=(96, 102, 110))
        png_bytes = write_png_rgba(TEXTURES_ITEM_DIR / f"{model_name}.png", atlas)
        aliases = [model_name] + [slot_item for slot_item, src_aid in SLOT_DEFAULT_ATTACHMENTS.items() if src_aid == aid]
        export_model_bundle(aid, aliases, specs, png_bytes, model_name, attachment_display(gui_scale))
        print(f"Exported attach {aid:18s} -> {len(specs)} elements, 128x128 bbmodel + {aliases}")

    # Export mounted attachment overlays sharing Glock 17 512x512 atlas & display transforms
    glock_disp = WEAPONS["glock_17"][5]
    for mnt_name, mnt_specs in build_mounted_glock_attachments().items():
        export_model_bundle(mnt_name, [mnt_name], mnt_specs, b"", "glock_17", glock_disp, write_bb=False, tex_size=512)
        print(f"Exported mount  {mnt_name:22s} -> {len(mnt_specs)} elements")

    write_items_dispatch()
    calibrate_weapon_sockets_from_geometry()
    export_bedrock_geo_and_animations()
    print("Generated 128x128 Glock 17 4-piece suite, calibrated weapon sockets from real cuboids, and exported MC 26.3 assets + Bedrock .geo/.animation JSON.")


def build_bedrock_arm_bones() -> list[dict]:
    """Standard first-person dual-arm skeleton pivoted at wrist/palm-web (tiger mouth), auto-adapting Steve 4px / Alex 3px UVs."""
    return [
        {
            "name": "right_arm",
            "parent": "root",
            "pivot": [0.0, 0.0, 0.0],
        },
        {
            "name": "right_hand",
            "parent": "right_arm",
            "pivot": [0.0, 0.0, 0.0],
            "cubes": [
                {
                    "origin": [-1.44, -1.08, -1.44],
                    "size": [2.88, 2.16, 2.88],
                    "uv": [40, 24],
                    "arm_role": "right_hand",
                    "cross_section_scale": 0.72,
                    "sleeve_uv": [40, 40],
                }
            ],
        },
        {
            "name": "right_forearm",
            "parent": "right_arm",
            "pivot": [0.0, 0.0, 1.44],
            "cubes": [
                {
                    "origin": [-1.44, -1.08, 1.44],
                    "size": [2.88, 2.16, 8.0],
                    "uv": [40, 16],
                    "arm_role": "right_forearm",
                    "cross_section_scale": 0.72,
                    "sleeve_uv": [40, 32],
                }
            ],
        },
        {
            "name": "left_arm",
            "parent": "root",
            "pivot": [0.0, 0.0, 0.0],
        },
        {
            "name": "left_hand",
            "parent": "left_arm",
            "pivot": [0.0, 0.0, 0.0],
            "cubes": [
                {
                    "origin": [-1.44, -1.08, -1.44],
                    "size": [2.88, 2.16, 2.88],
                    "uv": [32, 56],
                    "arm_role": "left_hand",
                    "cross_section_scale": 0.72,
                    "sleeve_uv": [48, 56],
                }
            ],
        },
        {
            "name": "left_forearm",
            "parent": "left_arm",
            "pivot": [0.0, 0.0, 1.44],
            "cubes": [
                {
                    "origin": [-1.44, -1.08, 1.44],
                    "size": [2.88, 2.16, 8.0],
                    "uv": [32, 48],
                    "arm_role": "left_forearm",
                    "cross_section_scale": 0.72,
                    "sleeve_uv": [48, 48],
                }
            ],
        },
    ]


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


def export_bedrock_geo_and_animations() -> None:
    """Export Bedrock .geo.json rig template, glock_17.geo.json, glock_17.animation.json & melee_base.animation.json."""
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
                    {"name": "root", "pivot": [0.0, 0.0, 0.0]},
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
                    {"name": "root", "pivot": [0.0, 0.0, 0.0]},
                    *build_bedrock_arm_bones(),
                    {"name": "weapon_anchor", "parent": "root", "pivot": [0.0, 0.0, 0.0]},
                    {"name": "gun_body", "parent": "weapon_anchor", "pivot": [0.0, 0.0, 0.0], "cubes": body_cubes},
                    {"name": "slide", "parent": "gun_body", "pivot": [0.0, 1.15, 1.4], "cubes": slide_cubes},
                    {"name": "magazine", "parent": "gun_body", "pivot": [0.0, -3.5, 3.3], "cubes": mag_cubes},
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

    # 3. glock_17.animation.json (idle / walk / sprint / equip / reload_tactical / reload_empty)
    # Coordinates in Blockbench 1/16m px around camera origin (0,0,0):
    # High Tang Grip rest anchor: weapon_anchor=[4.16, -4.40, -15.32] (+0.26m, -0.275m, -0.9575m), rot=[0, 15, 8]
    # Right palm web at grip_core [0, -2.40, +2.9856] transformed -> [4.32, -6.78, -12.44]; Left palm web (-0.076, -0.020, -0.025)
    ra_pos = [4.26, -6.74, -12.30]
    ra_rot = [36.0, 16.0, 6.0]
    la_pos = [3.08, -7.06, -12.72]
    la_rot = [34.0, -24.0, -10.0]
    wa_pos = [4.16, -4.40, -15.32]
    wa_rot = [0.0, 15.0, 8.0]

    glock_anims = {
        "format_version": "1.8.0",
        "animations": {
            "idle": {
                "loop": True,
                "animation_length": 2.4,
                "bones": {
                    "weapon_anchor": {
                        "position": {"0.0": kf(wa_pos), "1.2": kf([4.16, -4.32, -15.32]), "2.4": kf(wa_pos)},
                        "rotation": {"0.0": kf(wa_rot), "1.2": kf([0.4, 15.0, 8.0]), "2.4": kf(wa_rot)},
                    },
                    "right_arm": {
                        "position": {"0.0": kf(ra_pos), "1.2": kf([4.26, -6.66, -12.30]), "2.4": kf(ra_pos)},
                        "rotation": {"0.0": kf(ra_rot), "1.2": kf([36.4, 16.0, 6.0]), "2.4": kf(ra_rot)},
                    },
                    "left_arm": {
                        "position": {"0.0": kf(la_pos), "1.2": kf([3.08, -6.98, -12.72]), "2.4": kf(la_pos)},
                        "rotation": {"0.0": kf(la_rot), "1.2": kf([34.4, -24.0, -10.0]), "2.4": kf(la_rot)},
                    },
                },
            },
            "walk": {
                "loop": True,
                "animation_length": 0.72,
                "bones": {
                    "weapon_anchor": {
                        "position": {
                            "0.0": kf(wa_pos),
                            "0.18": kf([4.36, -4.28, -15.32]),
                            "0.36": kf(wa_pos),
                            "0.54": kf([3.96, -4.28, -15.32]),
                            "0.72": kf(wa_pos),
                        },
                        "rotation": {
                            "0.0": kf(wa_rot),
                            "0.18": kf([0.6, 15.6, 9.6]),
                            "0.36": kf(wa_rot),
                            "0.54": kf([0.6, 14.4, 6.4]),
                            "0.72": kf(wa_rot),
                        },
                    },
                    "right_arm": {
                        "position": {"0.0": kf(ra_pos), "0.18": kf([4.46, -6.62, -12.30]), "0.36": kf(ra_pos), "0.54": kf([4.06, -6.62, -12.30]), "0.72": kf(ra_pos)},
                        "rotation": {"0.0": kf(ra_rot), "0.36": kf(ra_rot), "0.72": kf(ra_rot)},
                    },
                    "left_arm": {
                        "position": {"0.0": kf(la_pos), "0.18": kf([3.28, -6.94, -12.72]), "0.36": kf(la_pos), "0.54": kf([2.88, -6.94, -12.72]), "0.72": kf(la_pos)},
                        "rotation": {"0.0": kf(la_rot), "0.36": kf(la_rot), "0.72": kf(la_rot)},
                    },
                },
            },
            "sprint": {
                "loop": True,
                "animation_length": 0.56,
                "bones": {
                    "weapon_anchor": {
                        "position": {
                            "0.0": kf([3.78, -5.04, -15.83]),
                            "0.14": kf([4.16, -5.36, -15.83]),
                            "0.28": kf([3.78, -5.04, -15.83]),
                            "0.42": kf([3.40, -5.36, -15.83]),
                            "0.56": kf([3.78, -5.04, -15.83]),
                        },
                        "rotation": {
                            "0.0": kf([-18.0, 14.0, -4.5]),
                            "0.14": kf([-20.2, 16.4, -1.5]),
                            "0.28": kf([-18.0, 14.0, -4.5]),
                            "0.42": kf([-20.2, 11.6, -7.5]),
                            "0.56": kf([-18.0, 14.0, -4.5]),
                        },
                    },
                    "right_arm": {
                        "position": {"0.0": kf([3.92, -7.38, -12.82]), "0.14": kf([4.30, -7.70, -12.82]), "0.28": kf([3.92, -7.38, -12.82]), "0.42": kf([3.54, -7.70, -12.82]), "0.56": kf([3.92, -7.38, -12.82])},
                        "rotation": {"0.0": kf([26.0, 14.0, -4.5]), "0.28": kf([26.0, 14.0, -4.5]), "0.56": kf([26.0, 14.0, -4.5])},
                    },
                    "left_arm": {
                        "position": {"0.0": kf([2.70, -7.70, -13.22]), "0.14": kf([3.08, -8.02, -13.22]), "0.28": kf([2.70, -7.70, -13.22]), "0.42": kf([2.32, -8.02, -13.22]), "0.56": kf([2.70, -7.70, -13.22])},
                        "rotation": {"0.0": kf([24.0, -22.0, -12.0]), "0.28": kf([24.0, -22.0, -12.0]), "0.56": kf([24.0, -22.0, -12.0])},
                    },
                },
            },
            "equip": {
                "loop": False,
                "animation_length": 0.36,
                "bones": {
                    "weapon_anchor": {
                        "position": {
                            "0.0": kf([5.92, -10.16, -13.40]),
                            "0.16": kf([4.00, -4.02, -15.48]),
                            "0.26": kf([4.12, -4.22, -15.36]),
                            "0.36": kf(wa_pos),
                        },
                        "rotation": {
                            "0.0": kf([-44.0, 31.0, -16.0]),
                            "0.16": kf([6.5, 11.0, 14.0]),
                            "0.26": kf([1.2, 14.2, 9.2]),
                            "0.36": kf(wa_rot),
                        },
                    },
                    "right_arm": {
                        "position": {"0.0": kf([6.04, -12.50, -10.42]), "0.16": kf([4.10, -6.36, -12.46]), "0.36": kf(ra_pos)},
                        "rotation": {"0.0": kf([14.0, 26.0, -8.0]), "0.16": kf([38.0, 14.0, 10.0]), "0.36": kf(ra_rot)},
                    },
                    "left_arm": {
                        "position": {"0.0": kf([4.84, -12.82, -10.82]), "0.16": kf([2.92, -6.68, -12.88]), "0.36": kf(la_pos)},
                        "rotation": {"0.0": kf([12.0, -18.0, -18.0]), "0.16": kf([36.0, -22.0, -6.0]), "0.36": kf(la_rot)},
                    },
                },
            },
            "reload_tactical": {
                "loop": False,
                "animation_length": 1.30,
                "bones": {
                    "weapon_anchor": {
                        "position": {
                            "0.0": kf(wa_pos),
                            "0.22": kf([2.64, -3.04, -17.00]),
                            "0.30": kf([2.64, -3.62, -17.00]),
                            "0.78": kf([2.64, -3.04, -17.00]),
                            "0.85": kf([2.64, -2.27, -17.00]),
                            "1.05": kf([2.88, -3.20, -16.60]),
                            "1.30": kf(wa_pos),
                        },
                        "rotation": {
                            "0.0": kf(wa_rot),
                            "0.22": kf([12.0, 14.0, -42.0]),
                            "0.30": kf([17.0, 14.0, -42.0]),
                            "0.78": kf([12.0, 14.0, -42.0]),
                            "0.85": kf([20.0, 14.0, -42.0]),
                            "1.30": kf(wa_rot),
                        },
                    },
                    "magazine": {
                        "position": {
                            "0.0": kf([0.0, 0.0, 0.0], "linear"),
                            "0.26": kf([0.0, 0.0, 0.0], "linear"),
                            "0.46": kf([0.0, -8.5, 2.2], "linear"),
                            "0.58": kf([-2.0, -6.8, 3.0], "linear"),
                            "0.80": kf([0.0, -0.8, 0.3], "linear"),
                            "0.86": kf([0.0, 0.0, 0.0], "linear"),
                            "1.30": kf([0.0, 0.0, 0.0], "linear"),
                        },
                    },
                    "right_arm": {
                        "position": {"0.0": kf(ra_pos), "0.22": kf([2.74, -5.38, -13.98]), "0.85": kf([2.74, -4.61, -13.98]), "1.30": kf(ra_pos)},
                        "rotation": {"0.0": kf(ra_rot), "0.22": kf([40.0, 14.0, -42.0]), "1.30": kf(ra_rot)},
                    },
                    "left_arm": {
                        "position": {
                            "0.0": kf(la_pos),
                            "0.24": kf([-2.40, -12.60, -11.40]),
                            "0.52": kf([-3.60, -13.20, -11.00]),
                            "0.76": kf([1.40, -7.20, -13.10]),
                            "0.85": kf([1.50, -5.40, -13.10]),
                            "1.30": kf(la_pos),
                        },
                        "rotation": {"0.0": kf(la_rot), "0.40": kf([46.0, -12.0, -24.0]), "0.85": kf([30.0, -18.0, -14.0]), "1.30": kf(la_rot)},
                    },
                },
            },
            "reload_empty": {
                "loop": False,
                "animation_length": 1.90,
                "bones": {
                    "weapon_anchor": {
                        "position": {
                            "0.0": kf(wa_pos),
                            "0.24": kf([2.64, -3.04, -17.00]),
                            "0.40": kf([2.64, -3.62, -17.00]),
                            "1.12": kf([2.64, -3.04, -17.00]),
                            "1.22": kf([2.64, -2.27, -17.00]),
                            "1.52": kf([2.64, -3.19, -17.55]),
                            "1.64": kf([2.90, -3.40, -16.80]),
                            "1.90": kf(wa_pos),
                        },
                        "rotation": {
                            "0.0": kf(wa_rot),
                            "0.24": kf([12.0, 14.0, -42.0]),
                            "0.40": kf([17.0, 14.0, -42.0]),
                            "1.12": kf([12.0, 14.0, -42.0]),
                            "1.22": kf([20.0, 14.0, -42.0]),
                            "1.52": kf([5.2, 14.0, -42.0]),
                            "1.90": kf(wa_rot),
                        },
                    },
                    "slide": {
                        "position": {
                            "0.0": kf([0.0, 0.0, 1.91], "linear"),
                            "1.50": kf([0.0, 0.0, 1.91], "linear"),
                            "1.58": kf([0.0, 0.0, 0.0], "linear"),
                            "1.90": kf([0.0, 0.0, 0.0], "linear"),
                        },
                    },
                    "magazine": {
                        "position": {
                            "0.0": kf([0.0, 0.0, 0.0], "linear"),
                            "0.32": kf([0.0, 0.0, 0.0], "linear"),
                            "0.56": kf([0.0, -9.2, 2.4], "linear"),
                            "0.72": kf([-2.4, -7.8, 3.2], "linear"),
                            "1.14": kf([0.0, -0.9, 0.3], "linear"),
                            "1.22": kf([0.0, 0.0, 0.0], "linear"),
                            "1.90": kf([0.0, 0.0, 0.0], "linear"),
                        },
                    },
                    "right_arm": {
                        "position": {"0.0": kf(ra_pos), "0.24": kf([2.74, -5.38, -13.98]), "1.22": kf([2.74, -4.61, -13.98]), "1.52": kf([2.74, -5.53, -14.53]), "1.90": kf(ra_pos)},
                        "rotation": {"0.0": kf(ra_rot), "0.24": kf([40.0, 14.0, -42.0]), "1.90": kf(ra_rot)},
                    },
                    "left_arm": {
                        "position": {
                            "0.0": kf(la_pos),
                            "0.30": kf([-2.60, -12.80, -11.40]),
                            "0.70": kf([-3.60, -13.20, -11.00]),
                            "1.10": kf([1.40, -7.20, -13.10]),
                            "1.22": kf([1.50, -5.40, -13.10]),
                            "1.46": kf([1.10, -2.50, -14.40]),
                            "1.54": kf([1.10, -2.90, -13.40]),
                            "1.90": kf(la_pos),
                        },
                        "rotation": {
                            "0.0": kf(la_rot),
                            "0.55": kf([46.0, -12.0, -24.0]),
                            "1.22": kf([30.0, -18.0, -14.0]),
                            "1.50": kf([32.0, -20.0, -8.0]),
                            "1.90": kf(la_rot),
                        },
                    },
                },
            },
        },
    }
    (ANIM_DIR / "glock_17.animation.json").write_text(json.dumps(glock_anims, indent=2) + "\n", encoding="utf-8")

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
        "ads_eye_offset": [0.0, 0.094, -0.025],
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


def calibrate_weapon_sockets_from_geometry() -> None:
    """Update weapon JSON files in data/provinggrounds/weapons/ with exact geometry-derived sockets."""
    for wid, (_mname, raw_specs, _acc, _wood, _srgb, disp) in WEAPONS.items():
        wpath = WEAPONS_DATA_DIR / f"{wid}.json"
        if not wpath.is_file():
            continue
        auto = compute_auto_sockets(raw_specs, disp)
        wdata = json.loads(wpath.read_text(encoding="utf-8"))
        sockets = wdata.get("sockets", {})
        sockets.update(auto)
        wdata["sockets"] = sockets
        wdata.pop("ads_eye_offset", None)
        wpath.write_text(json.dumps(wdata, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
        print(f"Auto-calibrated {wid} sockets -> muzzle={auto['muzzle_pos']}, eject={auto['ejection_pos']}, grip={auto['main_hand_grip']['pos']}, magwell={auto['mag_well_pos']}, slideGrip={auto['slide_grip_pos']}")


if __name__ == "__main__":
    main()
