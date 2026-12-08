#!/usr/bin/env python3
"""
Proving Grounds (v0.52.5) True 3D Tactical Items & Volumetric Muzzle Flash Generator:
1. Generates 4 high-resolution 128x128 procedural volumetric muzzle flash sprites
   (textures/particle/muzzle_flash_0..3.png) with 3-tier blackbody plasma core -> orange -> amber-red gas.
2. Upgrades all Throwables, Medkits, 4-stage Armor Battery, Melee Weapons, and Ammo Boxes
   to true multi-part 3D polyhedral .bbmodel + MC 26.3 3D item models + direct display.gui 3D icons.
"""

import base64
import json
import math
import struct
import uuid
import zlib
from pathlib import Path
import sys

_SCRATCH_PYDEPS = Path(
    r"C:\Users\assas\.gemini\antigravity\brain\beee76df-3f18-4b28-b06c-377cd7b188f8\scratch\pydeps"
)
if _SCRATCH_PYDEPS.exists() and str(_SCRATCH_PYDEPS) not in sys.path:
    sys.path.insert(0, str(_SCRATCH_PYDEPS))

import numpy as np

from generate_gun_models import (
    ASSETS_DIR,
    BBMODEL_DIR,
    ITEMS_DIR,
    MODELS_ITEM_DIR,
    TEXTURES_ITEM_DIR,
    TILES,
    box,
    fill_tile,
    clamp_rgb,
    to_bbmodel,
    to_mc_element,
    write_png_rgba,
)

TEX_PARTICLE_DIR = ASSETS_DIR / "textures" / "particle"


def generate_muzzle_flash_sprites() -> None:
    """Generate 4 distinct 128x128 irregular multi-lobe volumetric high-temp muzzle flash sprites."""
    TEX_PARTICLE_DIR.mkdir(parents=True, exist_ok=True)
    yy, xx = np.mgrid[0:128, 0:128]
    dx = (xx - 63.5) / 60.0
    dy = (yy - 63.5) / 60.0
    r = np.hypot(dx, dy)
    theta = np.arctan2(dy, dx)

    for variant in range(4):
        rng = np.random.default_rng(5250 + variant * 97)
        # Jagged asymmetric flame lobes + secondary side vents
        lobes = np.zeros_like(theta)
        n_rays = 7 + (variant % 3)
        for k in range(n_rays):
            ang_c = rng.uniform(-math.pi, math.pi)
            width = rng.uniform(0.14, 0.34)
            amp = rng.uniform(0.28, 0.56)
            diff = np.angle(np.exp(1j * (theta - ang_c)))
            lobes += amp * np.exp(-(diff ** 2) / (2.0 * width ** 2))
        turb = (
            0.10 * np.sin(theta * (5 + variant) + variant * 1.4)
            + 0.07 * np.cos(theta * 11.0 - r * 7.5 + variant)
            + rng.normal(0.0, 0.035, size=(128, 128))
        )
        max_r = np.clip(0.38 + lobes + turb, 0.16, 0.98)
        heat = np.clip(1.0 - (r / max_r) ** 1.35, 0.0, 1.0)
        # Secondary high-temp core pulse
        core = np.exp(-(r ** 2) / 0.032) * 0.92
        temp = np.clip(np.maximum(heat, core), 0.0, 1.0)

        rgba = np.zeros((128, 128, 4), dtype=np.uint8)
        # 3-tier blackbody gradient:
        #   0.78..1.00 -> #FFFDF5 white-yellow plasma core
        #   0.38..0.78 -> #FF8C00 bright gold-orange flame tongues
        #   0.04..0.38 -> #D9381E deep amber-red turbulent gas edge
        t_hi = np.clip((temp - 0.72) / 0.28, 0.0, 1.0)
        t_mid = np.clip((temp - 0.30) / 0.42, 0.0, 1.0)

        red = np.where(temp > 0.72, 255.0, 217.0 + 38.0 * t_mid)
        grn = np.where(temp > 0.72, 165.0 + 88.0 * t_hi, 56.0 + 84.0 * t_mid)
        blu = np.where(temp > 0.72, 32.0 + 213.0 * t_hi, 30.0 * (1.0 - t_mid))
        alp = np.clip((temp - 0.03) / 0.55, 0.0, 1.0) ** 1.15 * 255.0

        # Smooth circular perimeter vignette so quad borders never clip visibly
        edge_fade = np.clip((0.98 - r) / 0.18, 0.0, 1.0)
        rgba[..., 0] = np.clip(red, 0, 255).astype(np.uint8)
        rgba[..., 1] = np.clip(grn, 0, 255).astype(np.uint8)
        rgba[..., 2] = np.clip(blu, 0, 255).astype(np.uint8)
        rgba[..., 3] = np.clip(alp * edge_fade, 0, 255).astype(np.uint8)

        write_png_rgba(TEX_PARTICLE_DIR / f"muzzle_flash_{variant}.png", rgba)


def generate_volumetric_smoke_sprite() -> None:
    """Generate a lightweight 128x128 soft multi-lobe volumetric cotton cloud billboard texture."""
    TEX_PARTICLE_DIR.mkdir(parents=True, exist_ok=True)
    n = 128
    yy, xx = np.mgrid[0:n, 0:n]
    dx = (xx - (n - 1) * 0.5) / (n * 0.44)
    dy = (yy - (n - 1) * 0.5) / (n * 0.44)
    rng = np.random.default_rng(5214)
    lobes = [
        (0.00,  0.02, 0.58, 1.00),
        (-0.26, -0.10, 0.42, 0.85),
        (0.28, -0.06, 0.40, 0.82),
        (-0.14,  0.24, 0.38, 0.78),
        (0.20,  0.22, 0.38, 0.80),
        (0.02, -0.28, 0.36, 0.76),
        (-0.34,  0.14, 0.30, 0.62),
        (0.34,  0.12, 0.30, 0.60),
    ]
    density = np.zeros((n, n), dtype=np.float64)
    for cx, cy, sig, w in lobes:
        d2 = ((dx - cx) ** 2 + (dy - cy) ** 2) / (sig ** 2)
        density = np.maximum(density, w * np.exp(-d2 * 1.45))
    r = np.hypot(dx, dy)
    turb = 0.06 * np.sin(dx * 7.5 + dy * 4.0) + 0.05 * np.cos(dy * 9.0 - dx * 5.0) + rng.normal(0.0, 0.018, (n, n))
    alpha_f = np.clip((density + turb * density) * np.clip((1.05 - r) / 0.28, 0.0, 1.0), 0.0, 1.0)
    alpha_f = (alpha_f ** 0.85) * 0.94
    shade = np.clip(0.86 - dy * 0.14 + density * 0.12, 0.68, 1.0)
    rgba = np.zeros((n, n, 4), dtype=np.uint8)
    rgba[..., 0] = np.clip(226.0 * shade + 10.0, 0, 248).astype(np.uint8)
    rgba[..., 1] = np.clip(229.0 * shade + 10.0, 0, 250).astype(np.uint8)
    rgba[..., 2] = np.clip(234.0 * shade + 11.0, 0, 252).astype(np.uint8)
    rgba[..., 3] = np.clip(alpha_f * 255.0, 0, 255).astype(np.uint8)
    write_png_rgba(TEX_PARTICLE_DIR / "tactical_smoke.png", rgba)


def build_tactical_item_atlas(primary: tuple[int, int, int], secondary: tuple[int, int, int],
                              glow: tuple[int, int, int] = (64, 224, 255), metal: tuple[int, int, int] = (72, 78, 86),
                              size: int = 512) -> np.ndarray:
    """512x512 16-tile crisp 3D tactical item material atlas (vectorized, zero black border)."""
    tile_px = size // 4
    rng = np.random.default_rng(sum(primary) * 17 + sum(secondary) * 31 + sum(glow) + size)
    noise_grid = rng.integers(-5, 6, size=(size, size))
    img = np.zeros((size, size, 4), dtype=np.uint8)

    yy, xx = np.mgrid[0:tile_px, 0:tile_px].astype(np.float64)
    sc = tile_px / 32.0
    nx = xx / sc
    ny = yy / sc

    pr, pg, pb = primary
    sr, sg, sb = secondary
    gr, gg, gb = glow
    mr, mg, mb = metal

    def put_tile(tx: int, ty: int, r, g, b, a=255):
        x0, y0 = tx * tile_px, ty * tile_px
        n_loc = noise_grid[y0:y0 + tile_px, x0:x0 + tile_px] * 0.45
        edge = np.where((nx <= 0.75) | (ny <= 0.75), 5.0, np.where((nx >= 31.25) | (ny >= 31.25), -3.5, 0.0))
        img[y0:y0 + tile_px, x0:x0 + tile_px, 0] = np.clip(r + n_loc + edge, 0, 255).astype(np.uint8)
        img[y0:y0 + tile_px, x0:x0 + tile_px, 1] = np.clip(g + n_loc + edge, 0, 255).astype(np.uint8)
        img[y0:y0 + tile_px, x0:x0 + tile_px, 2] = np.clip(b + n_loc + edge, 0, 255).astype(np.uint8)
        img[y0:y0 + tile_px, x0:x0 + tile_px, 3] = np.clip(a, 0, 255) if np.ndim(a) > 0 else int(a)

    aniso = np.sin(ny * 3.1) * 3.0 + np.sin(nx * 0.4) * 2.0
    rib = np.where(np.floor(nx) % 6 < 2, 10.0, -5.0)
    diamond = np.where((((np.floor(nx) + np.floor(ny)) % 4) == 0) ^ (((np.floor(nx) - np.floor(ny)) % 4) == 0), 7.0, -4.0)
    wood = np.sin(ny * 0.55 + np.sin(nx * 0.25) * 1.4) * 13.0
    knit = np.where((np.floor(nx) % 3 == 0) ^ (np.floor(ny) % 3 == 0), 5.0, -3.0)
    glow_rad = np.exp(-((nx - 15.5) ** 2 + (ny - 15.5) ** 2) / 140.0) * 34.0

    put_tile(0, 0, mr + 28 + aniso, mg + 30 + aniso, mb + 33 + aniso)          # slide: brushed stainless
    put_tile(1, 0, mr + rib, mg + rib, mb + rib)                               # serr: heatsink / machined ribs
    put_tile(2, 0, 38 + knit * 0.5, 42 + knit * 0.5, 48 + knit * 0.5)          # poly: matte ABS nylon
    put_tile(3, 0, 48 + diamond, 52 + diamond, 58 + diamond)                   # stipple: knurled diamond grip
    put_tile(0, 1, mr - 14 + aniso, mg - 14 + aniso, mb - 12 + aniso)          # barrel: dark gunmetal
    put_tile(1, 1, pr + knit * 0.7, pg + knit * 0.7, pb + knit * 0.7)          # receiver: primary tactical shell
    put_tile(2, 1, sr + rib * 0.4, sg + rib * 0.4, sb + rib * 0.4)             # rail: secondary trim / bandage stripe
    put_tile(3, 1, 96 + aniso, 102 + aniso, 110 + aniso)                       # chamber: titanium
    put_tile(0, 2, pr + wood, pg + wood * 0.85, pb + wood * 0.7)               # accent: grained handle / polymer
    put_tile(1, 2, gr + glow_rad, gg + glow_rad, gb + glow_rad)                # tritium: self-lit LED / serum
    glare = np.where(np.abs(nx - ny) <= 3.0, 52.0, 0.0)
    put_tile(2, 2, 178 + glare, 208 + glare, 224 + glare, 178)                 # lens: clear / tinted translucent glass
    put_tile(3, 2, 224 + glow_rad * 0.4, 52, 48)                               # laser: crimson medical cross / hazard
    put_tile(0, 3, 208 + aniso, 172 + aniso, 76 + aniso)                       # brass: machined brass
    put_tile(1, 3, 186 + knit, 118 + knit, 72 + knit)                          # copper: braided rope / copper coil
    twill = np.where((np.floor(nx) + np.floor(ny)) % 6 < 3, 9.0, -5.0)
    put_tile(2, 3, 32 + twill, 36 + twill, 42 + twill)                         # carbon: carbon weave grip
    put_tile(3, 3, 240 + knit * 0.4, 242 + knit * 0.4, 246 + knit * 0.4)       # redmark: clean white sterile cloth / emblem
    return img


def item_display(gui_rot=(26, 225, 0), gui_trans=(0.0, 0.4, 0.0), gui_scale=0.95,
                 fp_rot=(-14, -10, 0), fp_trans=(-1.2, 3.2, 0.5), fp_scale=0.68,
                 tp_trans=(0.0, 1.5, 0.5), tp_scale=0.58):
    return {
        "thirdperson_righthand": {"rotation": [0, 0, 0], "translation": list(tp_trans), "scale": [tp_scale, tp_scale, tp_scale]},
        "thirdperson_lefthand":  {"rotation": [0, 0, 0], "translation": list(tp_trans), "scale": [tp_scale, tp_scale, tp_scale]},
        "firstperson_righthand": {"rotation": list(fp_rot), "translation": list(fp_trans), "scale": [fp_scale, fp_scale, fp_scale]},
        "firstperson_lefthand":  {"rotation": [fp_rot[0], -fp_rot[1], -fp_rot[2]], "translation": [-fp_trans[0], fp_trans[1], fp_trans[2]], "scale": [fp_scale, fp_scale, fp_scale]},
        "gui":    {"rotation": list(gui_rot), "translation": list(gui_trans), "scale": [gui_scale, gui_scale, gui_scale]},
        "ground": {"rotation": [0, 0, 0], "translation": [0.0, 2.0, 0.0], "scale": [0.62, 0.62, 0.62]},
        "fixed":  {"rotation": [0, 90, 0], "translation": [0.0, 0.0, 0.0], "scale": [0.90, 0.90, 0.90]},
    }


def export_3d_item(item_id: str, specs: list[dict], primary, secondary, glow=(64, 224, 255),
                   metal=(78, 84, 92), disp=None, write_item_def=True, tex_size: int = 512) -> None:
    atlas = build_tactical_item_atlas(primary, secondary, glow, metal, size=tex_size)
    png_bytes = write_png_rgba(TEXTURES_ITEM_DIR / f"{item_id}.png", atlas)
    BBMODEL_DIR.mkdir(parents=True, exist_ok=True)
    bb_data = to_bbmodel(item_id, specs, png_bytes, item_id, res=tex_size)
    (BBMODEL_DIR / f"{item_id}.bbmodel").write_text(json.dumps(bb_data, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")

    mc_json = {
        "texture_size": [tex_size, tex_size],
        "textures": {
            "item": f"provinggrounds:item/{item_id}",
            "particle": f"provinggrounds:item/{item_id}",
        },
        "elements": [to_mc_element(s, "#item") for s in specs],
        "display": disp or item_display(),
    }
    MODELS_ITEM_DIR.mkdir(parents=True, exist_ok=True)
    (MODELS_ITEM_DIR / f"{item_id}.json").write_text(json.dumps(mc_json, indent=2) + "\n", encoding="utf-8")
    if write_item_def:
        ITEMS_DIR.mkdir(parents=True, exist_ok=True)
        (ITEMS_DIR / f"{item_id}.json").write_text(
            json.dumps({"model": {"type": "minecraft:model", "model": f"provinggrounds:item/{item_id}"}}, indent=2) + "\n",
            encoding="utf-8",
        )


def build_m67():
    return [
        box("sphere_core", "body", [5.2, 3.6, 5.2], [10.8, 9.6, 10.8], "receiver"),
        box("sphere_belt_x", "body", [4.6, 4.6, 5.6], [11.4, 8.6, 10.4], "receiver"),
        box("sphere_belt_z", "body", [5.6, 4.6, 4.6], [10.4, 8.6, 11.4], "receiver"),
        box("fuse_collar", "fuse", [6.7, 9.5, 6.7], [9.3, 11.4, 9.3], "slide"),
        box("fuse_head", "fuse", [6.3, 11.2, 6.4], [9.7, 12.6, 9.6], "brass"),
        box("safety_spoon_top", "spoon", [7.1, 11.6, 5.1], [8.9, 12.8, 8.5], "barrel", ("x", 22.5), [8.0, 12.2, 6.8]),
        box("safety_spoon_arm", "spoon", [7.2, 5.6, 4.1], [8.8, 11.8, 5.2], "barrel", ("x", -22.5), [8.0, 11.6, 4.7]),
        box("pull_ring", "pin", [9.4, 10.2, 7.3], [11.6, 12.4, 8.7], "slide"),
        box("yellow_band", "body", [5.0, 7.6, 5.0], [11.0, 8.3, 11.0], "rail"),
    ]


def build_rgn():
    return [
        box("rgn_core", "body", [5.3, 3.8, 5.3], [10.7, 9.4, 10.7], "receiver"),
        box("rgn_ribs_h", "body", [4.8, 5.0, 4.8], [11.2, 8.2, 11.2], "serr"),
        box("rgn_band", "body", [4.95, 6.1, 4.95], [11.05, 6.9, 11.05], "laser"),
        box("impact_cap", "fuse", [6.6, 9.4, 6.6], [9.4, 12.3, 9.4], "poly"),
        box("impact_crown", "fuse", [6.9, 12.2, 6.9], [9.1, 13.1, 9.1], "chamber"),
        box("rgn_lever", "spoon", [7.2, 5.8, 4.2], [8.8, 12.1, 5.3], "barrel", ("x", -22.5), [8.0, 11.9, 4.8]),
        box("rgn_ring", "pin", [9.2, 10.0, 7.4], [11.5, 12.2, 8.6], "brass"),
    ]


def build_molotov():
    return [
        box("bottle_base", "glass", [5.4, 2.2, 5.4], [10.6, 8.6, 10.6], "lens"),
        box("bottle_fuel", "fuel", [5.9, 2.7, 5.9], [10.1, 7.4, 10.1], "brass"),
        box("bottle_shoulder", "glass", [6.0, 8.4, 6.0], [10.0, 10.2, 10.0], "lens"),
        box("bottle_neck", "glass", [6.8, 10.1, 6.8], [9.2, 13.0, 9.2], "lens"),
        box("tape_wrap", "rag", [6.55, 10.4, 6.55], [9.45, 11.4, 9.45], "rail"),
        box("rag_wick_top", "rag", [7.0, 12.8, 7.0], [9.2, 14.8, 9.2], "copper", ("z", -22.5), [8.0, 13.0, 8.0]),
        box("rag_tail", "rag", [8.6, 11.2, 7.1], [10.8, 13.8, 8.9], "copper", ("z", 45), [9.2, 13.0, 8.0]),
    ]


def build_flash_grenade():
    return [
        box("canister_core", "body", [5.6, 2.6, 5.6], [10.4, 10.8, 10.4], "receiver"),
        box("port_ring_top", "ports", [5.2, 9.6, 5.2], [10.8, 10.8, 10.8], "slide"),
        box("port_ring_bot", "ports", [5.2, 2.6, 5.2], [10.8, 3.8, 10.8], "slide"),
        box("label_band", "body", [5.45, 5.5, 5.45], [10.55, 7.8, 10.55], "tritium"),
        box("fuse_mount", "fuse", [6.6, 10.8, 6.6], [9.4, 12.6, 9.4], "brass"),
        box("spoon", "spoon", [7.1, 4.4, 4.3], [8.9, 12.2, 5.6], "barrel", ("x", 0)),
        box("ring_pin", "pin", [9.2, 10.4, 7.3], [11.6, 12.6, 8.7], "slide"),
    ]


def build_smoke_grenade():
    return [
        box("smoke_cyl", "body", [5.3, 2.0, 5.3], [10.7, 11.4, 10.7], "receiver"),
        box("smoke_band", "body", [5.2, 8.2, 5.2], [10.8, 9.7, 10.8], "tritium"),
        box("smoke_base_rim", "body", [5.1, 1.8, 5.1], [10.9, 2.5, 10.9], "barrel"),
        box("smoke_top_cap", "fuse", [5.9, 11.3, 5.9], [10.1, 12.3, 10.1], "chamber"),
        box("fuse_lever_head", "fuse", [6.8, 12.2, 6.8], [9.2, 13.6, 9.2], "slide"),
        box("lever_arm", "spoon", [7.2, 5.2, 4.2], [8.8, 13.0, 5.3], "barrel"),
        box("pull_ring", "pin", [9.1, 11.4, 7.4], [11.5, 13.4, 8.6], "brass"),
    ]


def build_ai2():
    return [
        box("case_bottom", "case", [3.6, 4.2, 3.6], [12.4, 7.6, 12.4], "receiver"),
        box("case_lid", "case", [3.4, 7.6, 3.4], [12.6, 10.8, 12.6], "receiver"),
        box("latch_front", "trim", [6.2, 6.8, 3.1], [9.8, 8.4, 3.7], "rail"),
        box("rib_1", "trim", [4.4, 10.7, 4.4], [11.6, 11.15, 5.6], "accent"),
        box("rib_2", "trim", [4.4, 10.7, 10.4], [11.6, 11.15, 11.6], "accent"),
        box("cross_h", "emblem", [6.2, 10.75, 7.2], [9.8, 11.2, 8.8], "redmark"),
        box("cross_v", "emblem", [7.2, 10.75, 6.2], [8.8, 11.2, 9.8], "redmark"),
    ]


def build_carfak():
    return [
        box("pouch_body", "pouch", [4.0, 3.0, 4.6], [12.0, 11.6, 11.4], "receiver"),
        box("pouch_pocket", "pouch", [4.4, 3.6, 3.8], [11.6, 10.0, 4.7], "rail"),
        box("bandage_roll", "bandage", [4.6, 11.4, 5.2], [11.4, 13.6, 9.2], "redmark"),
        box("bandage_blue_strip", "bandage", [4.5, 11.9, 6.5], [11.5, 13.1, 7.9], "tritium"),
        box("molle_1", "trim", [4.2, 4.8, 11.3], [11.8, 5.9, 11.8], "poly"),
        box("molle_2", "trim", [4.2, 8.2, 11.3], [11.8, 9.3, 11.8], "poly"),
        box("zip_seam", "trim", [4.1, 11.2, 4.5], [11.9, 11.9, 11.5], "barrel"),
        box("pull_tab", "emblem", [7.2, 11.6, 3.2], [8.8, 14.0, 4.6], "laser"),
        box("med_patch_bg", "emblem", [6.0, 5.4, 3.55], [10.0, 9.2, 3.9], "redmark"),
        box("med_cross_v", "emblem", [7.4, 6.0, 3.40], [8.6, 8.6, 3.65], "laser"),
        box("med_cross_h", "emblem", [6.6, 6.8, 3.40], [9.4, 7.8, 3.65], "laser"),
    ]


def build_surv12():
    return [
        box("hard_shell_bot", "case", [2.6, 3.6, 4.2], [13.4, 7.6, 11.8], "receiver"),
        box("hard_shell_top", "case", [2.6, 7.8, 4.2], [13.4, 11.2, 11.8], "receiver"),
        box("seam_gasket", "trim", [2.5, 7.45, 4.1], [13.5, 7.95, 11.9], "poly"),
        box("clasp_l", "trim", [4.2, 6.5, 3.8], [5.8, 8.8, 4.4], "brass"),
        box("clasp_r", "trim", [10.2, 6.5, 3.8], [11.8, 8.8, 4.4], "brass"),
        box("handle_front", "handle", [5.8, 5.6, 2.8], [10.2, 7.0, 4.2], "barrel"),
        box("handle_top_l", "handle", [4.8, 11.2, 7.3], [5.9, 12.6, 8.7], "poly"),
        box("handle_top_r", "handle", [10.1, 11.2, 7.3], [11.2, 12.6, 8.7], "poly"),
        box("handle_top_bar", "handle", [4.8, 12.3, 7.2], [11.2, 13.3, 8.8], "barrel"),
        box("cross_plate", "emblem", [6.1, 11.15, 6.1], [9.9, 11.55, 9.9], "redmark"),
        box("cross_v", "emblem", [7.5, 11.45, 6.6], [8.5, 11.85, 9.4], "laser"),
        box("cross_h", "emblem", [6.6, 11.45, 7.5], [9.4, 11.85, 8.5], "laser"),
    ]


def build_armor_battery(bars: int, low_warn: bool = False):
    led_tile = "laser" if low_warn else "tritium"
    e = [
        box("cell_core", "body", [5.0, 2.6, 5.0], [11.0, 12.2, 11.0], "chamber"),
        box("poly_base", "cage", [4.6, 1.8, 4.6], [11.4, 3.2, 11.4], "poly"),
        box("poly_collar", "cage", [4.6, 11.6, 4.6], [11.4, 13.0, 11.4], "poly"),
        box("cage_rib_fl", "cage", [4.6, 3.0, 4.6], [5.6, 11.8, 5.6], "receiver"),
        box("cage_rib_fr", "cage", [10.4, 3.0, 4.6], [11.4, 11.8, 5.6], "receiver"),
        box("cage_rib_bl", "cage", [4.6, 3.0, 10.4], [5.6, 11.8, 11.4], "receiver"),
        box("cage_rib_br", "cage", [10.4, 3.0, 10.4], [11.4, 11.8, 11.4], "receiver"),
        box("top_terminal_l", "term", [5.8, 12.9, 7.1], [7.2, 14.2, 8.9], "brass"),
        box("top_terminal_r", "term", [8.8, 12.9, 7.1], [10.2, 14.2, 8.9], "copper"),
    ]
    for i in range(3):
        tile = led_tile if i < bars else "poly"
        y0 = 4.2 + i * 2.4
        e.append(box(f"led_bar_{i}", "led", [6.0, y0, 4.75], [10.0, y0 + 1.4, 5.15], tile))
        e.append(box(f"led_back_{i}", "led", [6.0, y0, 10.85], [10.0, y0 + 1.4, 11.25], tile))
    return e


def build_tactical_dagger():
    return [
        box("grip_core", "grip", [7.20, 1.4, 6.95], [8.80, 5.8, 9.05], "stipple"),
        box("grip_ridge_1", "grip", [7.08, 2.4, 6.85], [8.92, 3.0, 9.15], "poly"),
        box("grip_ridge_2", "grip", [7.08, 4.0, 6.85], [8.92, 4.6, 9.15], "poly"),
        box("pommel", "grip", [7.10, 0.7, 6.75], [8.90, 1.5, 9.25], "barrel"),
        box("pommel_spike", "grip", [7.65, 0.2, 7.55], [8.35, 0.8, 8.45], "chamber"),
        box("crossguard", "guard", [6.5, 5.7, 6.0], [9.5, 6.55, 10.0], "chamber"),
        box("blade_spine", "blade", [7.55, 6.5, 7.25], [8.45, 13.2, 8.70], "barrel"),
        box("blade_fuller", "blade", [7.48, 7.4, 7.65], [8.52, 11.8, 8.30], "chamber"),
        box("blade_edge", "blade", [7.78, 6.5, 6.65], [8.22, 12.8, 7.35], "slide"),
        box("blade_tip", "blade", [7.70, 12.4, 7.05], [8.30, 15.0, 8.45], "slide", ("x", 22.5), [8.0, 13.0, 7.8]),
    ]


def build_karambit():
    return [
        box("ring_top", "ring", [7.35, 1.0, 6.5], [8.65, 3.1, 9.5], "laser"),
        box("ring_hole", "ring", [7.15, 1.4, 7.15], [8.85, 2.6, 8.85], "poly"),
        box("grip_stem", "grip", [7.32, 3.0, 6.85], [8.68, 6.8, 8.95], "stipple", ("x", -22.5), [8.0, 4.8, 7.9]),
        box("jimping_top", "grip", [7.42, 6.4, 7.65], [8.58, 7.4, 8.85], "serr"),
        box("bolster", "guard", [7.05, 6.6, 6.35], [8.95, 7.65, 8.75], "barrel"),
        box("claw_base", "blade", [7.62, 7.4, 6.2], [8.38, 10.6, 8.2], "receiver", ("x", 22.5), [8.0, 8.0, 7.2]),
        box("claw_mid", "blade", [7.68, 9.8, 4.8], [8.32, 12.2, 6.8], "slide", ("x", 45), [8.0, 10.4, 6.2]),
        box("claw_tip", "blade", [7.76, 10.5, 3.1], [8.24, 12.1, 5.1], "slide", ("x", 45), [8.0, 11.0, 4.5]),
        box("crimson_edge", "blade", [7.75, 8.6, 5.15], [8.25, 11.4, 6.1], "laser", ("x", 45), [8.0, 10.2, 5.8]),
    ]


def build_baseball_bat():
    return [
        box("knob", "grip", [6.9, 0.5, 6.9], [9.1, 1.4, 9.1], "chamber"),
        box("handle_tape", "grip", [7.22, 1.4, 7.22], [8.78, 6.3, 8.78], "carbon"),
        box("tape_collar", "trim", [7.10, 5.9, 7.10], [8.90, 6.5, 8.90], "brass"),
        box("taper_neck", "body", [7.00, 6.3, 7.00], [9.00, 9.6, 9.00], "accent"),
        box("barrel_body", "body", [6.60, 9.5, 6.60], [9.40, 14.8, 9.40], "accent"),
        box("barrel_bevel_l", "body", [6.95, 9.7, 6.45], [9.05, 14.6, 9.55], "accent"),
        box("barrel_bevel_x", "body", [6.45, 9.7, 6.95], [9.55, 14.6, 9.05], "accent"),
        box("barrel_cap", "body", [6.85, 14.7, 6.85], [9.15, 15.5, 9.15], "chamber"),
        box("warning_band", "trim", [6.55, 12.6, 6.55], [9.45, 13.4, 9.45], "laser"),
    ]


def build_ammo_box(tile_top: str, tile_band: str, big: bool = False):
    w = 4.6 if big else 3.8
    h = 9.8 if big else 8.8
    e = [
        box("box_core", "box", [8.0 - w, 3.0, 5.2], [8.0 + w, h, 10.8], "receiver"),
        box("box_lid", "box", [7.8 - w, h - 1.2, 5.0], [8.2 + w, h + 0.6, 11.0], tile_top),
        box("box_stripe", "trim", [7.85 - w, 5.2, 5.05], [8.15 + w, 6.8, 10.95], tile_band),
    ]
    for r in range(3):
        rx = 8.0 - w * 0.45 + r * (w * 0.45)
        e.append(box(f"round_vis_{r}", "ammo", [rx - 0.5, h + 0.4, 7.4], [rx + 0.5, h + 1.4, 8.6], "brass"))
    return e


def main() -> None:
    from generate_special_3d_items import build_rope_ladder, build_special_registry

    generate_muzzle_flash_sprites()
    generate_volumetric_smoke_sprite()

    throw_disp = item_display(gui_rot=(26, 225, 0), gui_trans=(0.0, 0.6, 0.0), gui_scale=1.18,
                              fp_rot=(0, -8, 6), fp_trans=(-0.8, 2.6, 0.5), fp_scale=0.62)
    export_3d_item("m67", build_m67(), (74, 92, 56), (176, 158, 52), disp=throw_disp)
    export_3d_item("rgn", build_rgn(), (66, 74, 58), (196, 48, 42), disp=throw_disp)
    export_3d_item("molotov", build_molotov(), (82, 102, 52), (176, 144, 104), disp=throw_disp)
    export_3d_item("flash_grenade", build_flash_grenade(), (92, 98, 108), (225, 228, 234), glow=(120, 215, 255), disp=throw_disp)
    export_3d_item("smoke_grenade", build_smoke_grenade(), (72, 86, 66), (48, 178, 224), glow=(72, 210, 250), disp=throw_disp)
    export_3d_item("rope_ladder", build_rope_ladder(), (124, 92, 56), (168, 132, 84), glow=(72, 218, 255), disp=throw_disp)

    med_disp = item_display(gui_rot=(26, 225, 0), gui_trans=(0.0, 0.5, 0.0), gui_scale=1.08,
                            fp_rot=(0, -14, 0), fp_trans=(-1.0, 2.4, 0.5), fp_scale=0.65)
    export_3d_item("ai2", build_ai2(), (222, 134, 42), (194, 108, 32), disp=med_disp)
    export_3d_item("carfak", build_carfak(), (64, 78, 58), (44, 52, 42), glow=(64, 168, 236), disp=med_disp)
    export_3d_item("surv12", build_surv12(), (54, 76, 52), (38, 44, 40), disp=med_disp)

    bat_disp = item_display(gui_rot=(26, 225, 0), gui_trans=(0.0, 0.2, 0.0), gui_scale=1.10,
                            fp_rot=(0, -10, 0), fp_trans=(-1.2, 2.4, 0.6), fp_scale=0.66)
    export_3d_item("armor_battery",      build_armor_battery(3, False), (42, 66, 86), (56, 218, 245), glow=(68, 236, 255), write_item_def=False, disp=bat_disp)
    export_3d_item("armor_battery_high", build_armor_battery(2, False), (42, 62, 82), (48, 198, 230), glow=(58, 220, 250), write_item_def=False, disp=bat_disp)
    export_3d_item("armor_battery_mid",  build_armor_battery(1, False), (48, 56, 70), (220, 175, 48), glow=(245, 195, 64), write_item_def=False, disp=bat_disp)
    export_3d_item("armor_battery_low",  build_armor_battery(1, True),  (48, 44, 50), (225, 58, 58),  glow=(255, 76, 76),  write_item_def=False, disp=bat_disp)

    melee_disp = item_display(gui_rot=(26, 225, 0), gui_trans=(0.0, 0.2, 0.0), gui_scale=1.05,
                              fp_rot=(-14, 10, -8), fp_trans=(-1.0, 3.6, -0.5), fp_scale=0.82)
    export_3d_item("tactical_dagger", build_tactical_dagger(), (44, 48, 56), (32, 34, 40), disp=melee_disp)
    export_3d_item("karambit",        build_karambit(),        (48, 52, 60), (178, 38, 42), disp=melee_disp)
    export_3d_item("baseball_bat",    build_baseball_bat(),    (142, 92, 54), (92, 58, 34), disp=melee_disp)

    ammo_disp = item_display(gui_rot=(26, 225, 0), gui_trans=(0.0, 0.6, 0.0), gui_scale=1.12,
                             fp_rot=(0, -10, 0), fp_trans=(-1.0, 2.2, 0.5), fp_scale=0.65)
    export_3d_item("light_ammo",   build_ammo_box("redmark", "brass", False), (168, 48, 44), (218, 178, 72), disp=ammo_disp)
    export_3d_item("heavy_ammo",   build_ammo_box("rail", "copper", True),    (62, 82, 54),  (196, 128, 62), disp=ammo_disp)
    export_3d_item("sniper_ammo",  build_ammo_box("accent", "brass", True),   (142, 122, 88), (212, 172, 74), disp=ammo_disp)
    export_3d_item("shotgun_ammo", build_ammo_box("laser", "redmark", False), (42, 46, 52),  (196, 44, 44), disp=ammo_disp)

    special_disp = item_display(gui_rot=(26, 225, 0), gui_trans=(0.0, 0.5, 0.0), gui_scale=1.08,
                                fp_rot=(0, -10, 0), fp_trans=(-1.0, 2.6, 0.5), fp_scale=0.66)
    specials = build_special_registry()
    for item_id, specs, primary, secondary, glow in specials:
        export_3d_item(item_id, specs, primary, secondary, glow=glow, disp=special_disp, write_item_def=True)

    print(f"Generated 4 muzzle sprites, 1 smoke sprite, 20 core 512x512 3D items, and {len(specials)} SpecialType 512x512 3D items.")


if __name__ == "__main__":
    main()
