#!/usr/bin/env python3
"""
Proving Grounds (v0.52.0) Realistic 128x128 Procedural Item Texture Upgrader.
Upgrades EVERY non-3D-atlas item texture under assets/provinggrounds/textures/item/*.png
to crisp, non-cartoon 128x128 RGBA with metallic/polymer/nylon/glass physical shading and ZERO black outlines.
"""

import math
import struct
import zlib
from pathlib import Path
import sys

_SCRATCH_PYDEPS = Path(
    r"C:\Users\assas\.gemini\antigravity\brain\beee76df-3f18-4b28-b06c-377cd7b188f8\scratch\pydeps"
)
if _SCRATCH_PYDEPS.exists() and str(_SCRATCH_PYDEPS) not in sys.path:
    sys.path.insert(0, str(_SCRATCH_PYDEPS))

import numpy as np

ROOT = Path(__file__).resolve().parent.parent
TEX_DIR = ROOT / "src" / "main" / "resources" / "assets" / "provinggrounds" / "textures" / "item"

# Precompute 128x128 normalized pixel coordinate grids (-1..1 centered at 63.5)
YY, XX = np.mgrid[0:128, 0:128].astype(np.float64)
NX = (XX - 63.5) / 64.0
NY = (YY - 63.5) / 64.0


def write_png_rgba(path: Path, rgba: np.ndarray) -> None:
    h, w, c = rgba.shape
    assert h == 128 and w == 128 and c == 4
    raw = b"".join(b"\x00" + rgba[y].tobytes() for y in range(h))

    def chunk(tag: bytes, data: bytes) -> bytes:
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

    png_bytes = (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0))
        + chunk(b"IDAT", zlib.compress(raw, level=9))
        + chunk(b"IEND", b"")
    )
    path.write_bytes(png_bytes)


def sd_box(px, py, cx, cy, rx, ry, radius=0.04):
    qx = np.abs(px - cx) - rx + radius
    qy = np.abs(py - cy) - ry + radius
    out = np.sqrt(np.maximum(qx, 0.0) ** 2 + np.maximum(qy, 0.0) ** 2) + np.minimum(np.maximum(qx, qy), 0.0) - radius
    return out


def sd_circle(px, py, cx, cy, r):
    return np.hypot(px - cx, py - cy) - r


def sd_segment(px, py, ax, ay, bx, by, r):
    pax = px - ax
    pay = py - ay
    bax = bx - ax
    bay = by - ay
    h = np.clip((pax * bax + pay * bay) / max(1e-6, bax * bax + bay * bay), 0.0, 1.0)
    return np.hypot(pax - bax * h, pay - bay * h) - r


def rot_coords(px, py, cx, cy, deg):
    rad = math.radians(deg)
    c, s = math.cos(rad), math.sin(rad)
    dx, dy = px - cx, py - cy
    return cx + dx * c - dy * s, cy + dx * s + dy * c


def composite(canvas: np.ndarray, sdf: np.ndarray, rgb, metal=0.6, weave=False, glass=False,
              emissive=False, alpha_scale=1.0, seed=0):
    """Shades an SDF shape onto RGBA float canvas [0..255] with smooth anti-aliased edge and zero black outline."""
    cov = np.clip(0.5 - sdf * 42.0, 0.0, 1.0) * alpha_scale
    if not np.any(cov > 0.005):
        return
    # Estimate smooth surface normal from interior distance curvature
    gy, gx = np.gradient(sdf)
    nz = np.clip(-sdf * 10.0, 0.25, 1.0)
    nlen = np.sqrt(gx * gx + gy * gy + nz * nz) + 1e-6
    nx, ny, nz = gx / nlen, gy / nlen, nz / nlen

    # Directional studio key light (-0.52, -0.72, 0.45) + rim highlight
    lx, ly, lz = -0.52, -0.72, 0.45
    diff = np.clip(nx * lx + ny * ly + nz * lz, -0.2, 1.0)
    hx, hy, hz = -0.28, -0.40, 0.87
    spec_pow = 28.0 if (metal > 0.5 or glass) else 10.0
    spec = np.power(np.clip(nx * hx + ny * hy + nz * hz, 0.0, 1.0), spec_pow)
    edge_bevel = np.clip(1.0 + sdf * 14.0, 0.0, 1.0) * 0.22

    # Micro surface texture (brushed metal or ballistic nylon weave)
    rng = np.random.default_rng(1000 + seed)
    micro = rng.normal(0.0, 2.8, (128, 128))
    if weave:
        twill = (((XX + YY) % 6) < 3).astype(np.float64) * 9.0 - 4.5
        micro = micro * 0.7 + twill
    elif metal > 0.5:
        brushed = np.sin(YY * 1.15 + XX * 0.12) * 4.0
        micro = micro * 0.55 + brushed

    r0, g0, b0 = rgb
    if emissive:
        shade = 0.88 + 0.25 * np.clip(-sdf * 12.0, 0.0, 1.0)
        sr = np.clip(r0 * shade + 28 * spec, 0, 255)
        sg = np.clip(g0 * shade + 28 * spec, 0, 255)
        sb = np.clip(b0 * shade + 28 * spec, 0, 255)
    elif glass:
        fresnel = np.power(1.0 - np.clip(nz, 0.0, 1.0), 1.8)
        glare = spec * 150.0 + fresnel * 55.0 + edge_bevel * 90.0
        sr = np.clip(r0 * (0.65 + 0.4 * diff) + glare, 0, 255)
        sg = np.clip(g0 * (0.65 + 0.4 * diff) + glare, 0, 255)
        sb = np.clip(b0 * (0.65 + 0.4 * diff) + glare, 0, 255)
    else:
        lit = 0.54 + 0.58 * np.maximum(diff, 0.0) - 0.14 * np.maximum(-diff, 0.0) + edge_bevel * 0.35
        spec_amt = (72.0 * metal + 18.0) * spec
        sr = np.clip(r0 * lit + spec_amt + micro, 0, 255)
        sg = np.clip(g0 * lit + spec_amt + micro, 0, 255)
        sb = np.clip(b0 * lit + spec_amt + micro, 0, 255)

    # Porter-Duff Over blend onto canvas
    sa = cov
    da = canvas[:, :, 3]
    out_a = sa + da * (1.0 - sa)
    safe_a = np.maximum(out_a, 1e-6)
    canvas[:, :, 0] = (sr * sa + canvas[:, :, 0] * da * (1.0 - sa)) / safe_a
    canvas[:, :, 1] = (sg * sa + canvas[:, :, 1] * da * (1.0 - sa)) / safe_a
    canvas[:, :, 2] = (sb * sa + canvas[:, :, 2] * da * (1.0 - sa)) / safe_a
    canvas[:, :, 3] = out_a


def new_canvas():
    return np.zeros((128, 128, 4), dtype=np.float64)


def draw_ammo_box(kind: str):
    c = new_canvas()
    palette = {
        "light_ammo":   ((62, 68, 76),   (202, 166, 78), (218, 146, 54)),
        "heavy_ammo":   ((56, 72, 54),   (194, 152, 62), (176, 114, 52)),
        "sniper_ammo":  ((48, 56, 68),   (186, 146, 58), (82, 168, 232)),
        "shotgun_ammo": ((66, 46, 48),   (188, 46, 46),  (198, 164, 72)),
    }[kind]
    body_rgb, stripe_rgb, tip_rgb = palette
    composite(c, sd_box(NX, NY, 0.0, 0.08, 0.62, 0.50, 0.08), body_rgb, metal=0.65, seed=1)
    composite(c, sd_box(NX, NY, 0.0, -0.30, 0.65, 0.14, 0.05), (44, 48, 54), metal=0.75, seed=2)
    composite(c, sd_box(NX, NY, 0.0, 0.10, 0.56, 0.10, 0.02), stripe_rgb, metal=0.45, seed=3)
    # Visible 3 brass cartridges along top window
    for k in (-0.28, 0.0, 0.28):
        composite(c, sd_box(NX, NY, k, -0.50, 0.075, 0.18, 0.03), (196, 162, 74), metal=0.88, seed=10 + int(k * 10))
        composite(c, sd_circle(NX, NY, k, -0.68, 0.072), tip_rgb, metal=0.82, seed=20 + int(k * 10))
    composite(c, sd_box(NX, NY, 0.0, -0.14, 0.18, 0.06, 0.02), (156, 164, 174), metal=0.90, seed=4)
    return c


def draw_battery(charge_frac: float, accent=(62, 186, 255), plus=False):
    c = new_canvas()
    # Heavy titanium armor battery cell pack
    composite(c, sd_box(NX, NY, 0.0, 0.04, 0.52, 0.64, 0.10), (50, 56, 66), metal=0.72, seed=31)
    composite(c, sd_box(NX, NY, -0.26, -0.62, 0.12, 0.08, 0.02), (168, 174, 182), metal=0.90, seed=32)
    composite(c, sd_box(NX, NY, 0.26, -0.62, 0.12, 0.08, 0.02), (168, 174, 182), metal=0.90, seed=33)
    composite(c, sd_box(NX, NY, 0.0, 0.04, 0.42, 0.50, 0.06), (30, 34, 42), metal=0.35, seed=34)
    # Armored cooling fins on sides
    for fy in (-0.30, -0.12, 0.06, 0.24):
        composite(c, sd_box(NX, NY, -0.49, fy, 0.06, 0.04, 0.01), (86, 94, 108), metal=0.82, seed=35)
        composite(c, sd_box(NX, NY, 0.49, fy, 0.06, 0.04, 0.01), (86, 94, 108), metal=0.82, seed=36)
    # Glowing segmented charge bar
    segs = max(1, min(4, round(charge_frac * 4)))
    for i in range(4):
        sy = 0.34 - i * 0.20
        lit = i < segs
        col = accent if lit else (22, 26, 32)
        composite(c, sd_box(NX, NY, 0.0, sy, 0.28, 0.065, 0.02), col, metal=0.2, emissive=lit, seed=40 + i)
    if plus:
        composite(c, sd_box(NX, NY, 0.28, -0.34, 0.12, 0.04, 0.01), (255, 212, 82), emissive=True)
        composite(c, sd_box(NX, NY, 0.28, -0.34, 0.04, 0.12, 0.01), (255, 212, 82), emissive=True)
    return c


def draw_medkit(kind: str):
    c = new_canvas()
    if kind == "ai2":
        composite(c, sd_box(NX, NY, 0.0, 0.02, 0.56, 0.52, 0.10), (222, 104, 34), metal=0.25, seed=51)
        composite(c, sd_box(NX, NY, 0.0, -0.46, 0.22, 0.08, 0.03), (48, 52, 58), metal=0.4, seed=52)
        composite(c, sd_box(NX, NY, 0.0, 0.06, 0.24, 0.07, 0.02), (242, 245, 248), metal=0.1, seed=53)
        composite(c, sd_box(NX, NY, 0.0, 0.06, 0.07, 0.24, 0.02), (242, 245, 248), metal=0.1, seed=54)
    elif kind == "carfak":
        composite(c, sd_box(NX, NY, 0.0, 0.06, 0.58, 0.52, 0.12), (168, 36, 42), metal=0.15, weave=True, seed=55)
        composite(c, sd_box(NX, NY, 0.0, -0.52, 0.24, 0.09, 0.04), (36, 38, 44), metal=0.3, seed=56)
        composite(c, sd_box(NX, NY, 0.0, -0.18, 0.56, 0.03, 0.01), (32, 34, 38), metal=0.6, seed=57)
        composite(c, sd_box(NX, NY, 0.0, 0.12, 0.24, 0.075, 0.02), (246, 248, 250), metal=0.05, seed=58)
        composite(c, sd_box(NX, NY, 0.0, 0.12, 0.075, 0.24, 0.02), (246, 248, 250), metal=0.05, seed=59)
    elif kind == "surv12":
        composite(c, sd_box(NX, NY, 0.0, 0.04, 0.68, 0.50, 0.08), (74, 88, 64), metal=0.35, seed=60)
        composite(c, sd_box(NX, NY, 0.0, -0.46, 0.26, 0.08, 0.03), (38, 42, 46), metal=0.5, seed=61)
        for lx in (-0.42, 0.42):
            composite(c, sd_box(NX, NY, lx, -0.34, 0.07, 0.12, 0.02), (164, 170, 178), metal=0.85, seed=62)
        composite(c, sd_box(NX, NY, 0.0, 0.08, 0.22, 0.22, 0.04), (234, 238, 242), metal=0.1, seed=63)
        composite(c, sd_box(NX, NY, 0.0, 0.08, 0.15, 0.05, 0.01), (192, 42, 46), metal=0.1, seed=64)
        composite(c, sd_box(NX, NY, 0.0, 0.08, 0.05, 0.15, 0.01), (192, 42, 46), metal=0.1, seed=65)
    else:  # adrenaline / first_aid_shot auto-injector
        rx, ry = rot_coords(NX, NY, 0.0, 0.0, -38.0)
        composite(c, sd_box(rx, ry, 0.0, -0.58, 0.03, 0.16, 0.01), (200, 208, 218), metal=0.95)
        composite(c, sd_box(rx, ry, 0.0, -0.04, 0.14, 0.42, 0.05), (210, 224, 234), glass=True, alpha_scale=0.88)
        liquid = (74, 212, 134) if kind == "adrenaline" else (218, 62, 68)
        composite(c, sd_box(rx, ry, 0.0, 0.04, 0.10, 0.26, 0.03), liquid, metal=0.2, emissive=True, alpha_scale=0.88)
        composite(c, sd_box(rx, ry, 0.0, 0.44, 0.17, 0.14, 0.03), (52, 56, 64), metal=0.75)
        composite(c, sd_box(rx, ry, 0.0, 0.62, 0.22, 0.05, 0.02), (174, 182, 192), metal=0.85)
    return c


def draw_grenade(kind: str, accent=(92, 114, 72)):
    c = new_canvas()
    if kind in ("m67", "rgn", "frag"):
        composite(c, sd_box(NX, NY, 0.0, -0.52, 0.16, 0.14, 0.03), (92, 98, 108), metal=0.85, seed=71)
        pin_ring = np.maximum(sd_circle(NX, NY, 0.22, -0.48, 0.13), -sd_circle(NX, NY, 0.22, -0.48, 0.068))
        composite(c, pin_ring, (192, 198, 208), metal=0.92, seed=72)
        composite(c, sd_circle(NX, NY, 0.0, 0.10, 0.48), accent, metal=0.55, seed=73)
        composite(c, sd_box(NX, NY, -0.26, -0.10, 0.07, 0.42, 0.04), (112, 120, 130), metal=0.82, seed=74)
        composite(c, sd_box(NX, NY, 0.0, 0.10, 0.46, 0.055, 0.02), (218, 178, 62), metal=0.5, seed=75)
    elif kind == "molotov":
        composite(c, sd_box(NX, NY, 0.0, -0.60, 0.10, 0.18, 0.04), (214, 194, 162), weave=True, metal=0.05, seed=76)
        composite(c, sd_box(NX, NY, 0.0, -0.34, 0.13, 0.20, 0.04), (66, 112, 68), glass=True, alpha_scale=0.82, seed=77)
        composite(c, sd_circle(NX, NY, 0.0, 0.02, 0.34), (66, 112, 68), glass=True, alpha_scale=0.82, seed=78)
        composite(c, sd_box(NX, NY, 0.0, 0.28, 0.34, 0.38, 0.10), (66, 112, 68), glass=True, alpha_scale=0.84, seed=79)
        composite(c, sd_box(NX, NY, 0.0, 0.32, 0.29, 0.30, 0.07), (224, 132, 42), metal=0.1, glass=True, alpha_scale=0.90, seed=80)
        composite(c, sd_box(NX, NY, 0.0, -0.68, 0.09, 0.09, 0.04), (255, 164, 52), emissive=True, seed=81)
    else:  # cylindrical flashbang / smoke canister
        composite(c, sd_box(NX, NY, 0.0, -0.58, 0.15, 0.14, 0.03), (124, 132, 142), metal=0.85, seed=82)
        composite(c, sd_circle(NX, NY, 0.24, -0.52, 0.12), (186, 194, 204), metal=0.9, seed=83)
        composite(c, sd_box(NX, NY, 0.0, 0.10, 0.32, 0.56, 0.08), (74, 80, 88), metal=0.78, seed=84)
        composite(c, sd_box(NX, NY, 0.0, -0.02, 0.32, 0.10, 0.01), accent, metal=0.35, seed=85)
        composite(c, sd_box(NX, NY, -0.34, -0.04, 0.06, 0.44, 0.03), (138, 146, 156), metal=0.85, seed=86)
        composite(c, sd_box(NX, NY, 0.0, -0.44, 0.34, 0.05, 0.02), (146, 152, 162), metal=0.88, seed=87)
    return c


def draw_melee(kind: str):
    c = new_canvas()
    rx, ry = rot_coords(NX, NY, 0.0, 0.0, -40.0)
    if kind == "tactical_dagger":
        blade = np.maximum(sd_box(rx, ry, 0.0, -0.22, 0.10, 0.46, 0.02),
                           np.abs(rx) - np.clip((ry + 0.68) * 0.42, 0.01, 0.11))
        composite(c, blade, (176, 184, 196), metal=0.92, seed=91)
        composite(c, sd_box(rx, ry, 0.0, -0.18, 0.022, 0.24, 0.01), (78, 84, 94), metal=0.80, seed=92)
        composite(c, sd_box(rx, ry, 0.0, 0.24, 0.22, 0.045, 0.02), (48, 52, 60), metal=0.80, seed=93)
        composite(c, sd_box(rx, ry, 0.0, 0.48, 0.09, 0.22, 0.03), (38, 42, 48), weave=True, metal=0.15, seed=94)
        composite(c, sd_box(rx, ry, 0.0, 0.72, 0.11, 0.04, 0.02), (112, 118, 128), metal=0.88, seed=95)
    elif kind == "karambit":
        arc = np.maximum(sd_circle(NX, NY, 0.18, 0.02, 0.56), -sd_circle(NX, NY, 0.26, 0.18, 0.44))
        arc = np.maximum(arc, NY - 0.15)
        composite(c, arc, (158, 166, 178), metal=0.94, seed=96)
        composite(c, sd_box(rx, ry, 0.0, 0.28, 0.11, 0.24, 0.05), (40, 44, 52), weave=True, metal=0.2, seed=97)
        ring = np.maximum(sd_circle(NX, NY, -0.44, 0.46, 0.17), -sd_circle(NX, NY, -0.44, 0.46, 0.08))
        composite(c, ring, (64, 70, 82), metal=0.85, seed=98)
    else:  # baseball_bat
        taper = np.clip(0.14 - (ry + 0.68) * 0.065, 0.045, 0.15)
        bat = sd_box(rx, ry, 0.0, -0.02, 0.15, 0.72, 0.05)
        bat = np.maximum(bat, np.abs(rx) - taper)
        composite(c, bat, (166, 122, 76), metal=0.22, seed=99)
        composite(c, sd_box(rx, ry, 0.0, -0.20, 0.125, 0.04, 0.01), (156, 164, 174), metal=0.88, seed=100)
        composite(c, np.maximum(bat, -ry + 0.30), (36, 38, 44), weave=True, metal=0.1, seed=101)
    return c


def draw_backpack(tier: int):
    c = new_canvas()
    base = {1: (92, 86, 68), 2: (56, 68, 86), 3: (42, 46, 54)}[tier]
    trim = {1: (64, 58, 46), 2: (40, 50, 64), 3: (196, 162, 68)}[tier]
    composite(c, sd_box(NX, NY, 0.0, -0.58, 0.20, 0.10, 0.04), (36, 38, 42), metal=0.2, weave=True)
    composite(c, sd_box(NX, NY, 0.0, 0.02, 0.54, 0.58, 0.14), base, weave=True, metal=0.18, seed=110 + tier)
    composite(c, sd_box(NX, NY, 0.0, 0.18, 0.44, 0.30, 0.09), trim, weave=True, metal=0.22, seed=115 + tier)
    for my in (-0.28, -0.16, 0.06, 0.18):
        composite(c, sd_box(NX, NY, 0.0, my, 0.36, 0.028, 0.01), (32, 36, 40), metal=0.2, weave=True)
    for bx in (-0.22, 0.22):
        composite(c, sd_box(NX, NY, bx, -0.02, 0.06, 0.09, 0.02), (168, 174, 184), metal=0.88)
    return c


def draw_shield(accent=(84, 178, 255), frame_rgb=(54, 60, 70)):
    c = new_canvas()
    composite(c, sd_box(NX, NY, 0.0, 0.02, 0.50, 0.72, 0.12), frame_rgb, metal=0.78, seed=120)
    composite(c, sd_box(NX, NY, 0.0, -0.26, 0.32, 0.16, 0.04), (110, 176, 220), glass=True, alpha_scale=0.85, seed=121)
    composite(c, sd_box(NX, NY, -0.28, -0.48, 0.08, 0.05, 0.02), accent, emissive=True, seed=122)
    composite(c, sd_box(NX, NY, 0.28, -0.48, 0.08, 0.05, 0.02), accent, emissive=True, seed=123)
    composite(c, sd_box(NX, NY, 0.0, 0.26, 0.22, 0.12, 0.02), (82, 90, 102), metal=0.84, seed=124)
    return c


def draw_parachute(canopy: bool):
    c = new_canvas()
    if canopy:
        dome = np.maximum(sd_circle(NX, NY, 0.0, 0.12, 0.68), NY + 0.05)
        composite(c, dome, (56, 134, 198), weave=True, metal=0.15, seed=130)
        for sx in (-0.36, -0.12, 0.12, 0.36):
            composite(c, sd_segment(NX, NY, sx, -0.05, sx * 0.25, 0.64, 0.015), (210, 214, 220), metal=0.3)
    else:
        composite(c, sd_box(NX, NY, 0.0, 0.04, 0.48, 0.56, 0.12), (58, 72, 92), weave=True, metal=0.22, seed=131)
        composite(c, sd_box(NX, NY, 0.0, -0.20, 0.42, 0.14, 0.05), (216, 128, 42), weave=True, metal=0.2)
        composite(c, sd_box(NX, NY, 0.0, 0.18, 0.12, 0.12, 0.03), (186, 192, 202), metal=0.88)
    return c


def draw_tablet_or_card(name: str):
    c = new_canvas()
    h = abs(hash(name))
    accent = (74 + (h % 140), 140 + ((h >> 4) % 100), 170 + ((h >> 8) % 80))
    if "revive_card" in name:
        composite(c, sd_box(NX, NY, 0.0, 0.0, 0.48, 0.66, 0.08), (182, 190, 200), metal=0.90, seed=140)
        composite(c, sd_box(NX, NY, -0.18, -0.22, 0.12, 0.10, 0.02), (214, 174, 68), metal=0.92, seed=141)
        composite(c, sd_box(NX, NY, 0.0, 0.18, 0.30, 0.06, 0.02), (62, 212, 134), emissive=True)
        composite(c, sd_box(NX, NY, 0.0, 0.34, 0.24, 0.04, 0.01), (62, 68, 78), metal=0.7)
    else:
        composite(c, sd_box(NX, NY, 0.0, 0.0, 0.66, 0.52, 0.08), (44, 48, 56), metal=0.72, seed=h & 255)
        composite(c, sd_box(NX, NY, 0.0, 0.0, 0.52, 0.36, 0.03), (18, 30, 42), glass=True, seed=(h >> 3) & 255)
        composite(c, sd_circle(NX, NY, 0.0, 0.0, 0.20), accent, emissive=True, alpha_scale=0.65)
        composite(c, sd_box(NX, NY, 0.0, 0.0, 0.36, 0.02, 0.01), accent, emissive=True)
        composite(c, sd_box(NX, NY, 0.0, 0.0, 0.02, 0.24, 0.01), accent, emissive=True)
    return c


def draw_slot_placeholder(name: str):
    c = new_canvas()
    composite(c, sd_box(NX, NY, 0.0, 0.02, 0.54, 0.34, 0.07), (58, 64, 74), metal=0.82, seed=150)
    composite(c, sd_box(NX, NY, 0.0, -0.04, 0.36, 0.14, 0.03), (96, 104, 118), metal=0.88, seed=151)
    composite(c, sd_box(NX, NY, 0.0, 0.26, 0.42, 0.06, 0.02), (34, 38, 44), metal=0.75, seed=152)
    return c


def draw_generic_tactical(name: str):
    c = new_canvas()
    h = sum((i + 1) * ord(ch) for i, ch in enumerate(name))
    # Pick thematic tactical accent
    if any(k in name for k in ("fire", "molotov", "overheat", "red", "blast", "bomb", "misfire", "dragon")):
        accent = (224, 88, 46)
    elif any(k in name for k in ("freeze", "ice", "snow", "scan", "sonar", "xray", "radar", "phase", "warp", "dash", "updraft")):
        accent = (68, 186, 242)
    elif any(k in name for k in ("poison", "gas", "acid", "stink", "root", "totem")):
        accent = (94, 206, 98)
    elif any(k in name for k in ("shock", "static", "thor", "coil", "quake")):
        accent = (232, 198, 66)
    elif any(k in name for k in ("invis", "shadow", "ethereal", "black_hole", "blind", "domain", "paranoia")):
        accent = (162, 102, 232)
    else:
        accent = (88, 178, 224)

    n = h % 5
    if any(k in name for k in ("mine", "tripwire", "pad", "cement")):
        # Low-profile pressure tactical mine / tripwire spool
        composite(c, sd_box(NX, NY, 0.0, 0.14, 0.62, 0.32, 0.12), (56, 62, 70), metal=0.78, seed=h)
        composite(c, sd_circle(NX, NY, 0.0, 0.10, 0.22), (82, 90, 100), metal=0.84, seed=h + 1)
        composite(c, sd_circle(NX, NY, 0.0, 0.10, 0.08), accent, emissive=True, seed=h + 2)
    elif any(k in name for k in ("boots", "skates", "shoes", "cloak", "shoelace")):
        # Tactical footwear / exo-gear / weave garment
        composite(c, sd_box(NX, NY, -0.06, -0.10, 0.24, 0.42, 0.08), (48, 54, 62), weave=True, metal=0.25, seed=h)
        composite(c, sd_box(NX, NY, 0.08, 0.32, 0.44, 0.18, 0.08), (34, 38, 44), metal=0.55, seed=h + 1)
        composite(c, sd_box(NX, NY, 0.06, 0.18, 0.36, 0.04, 0.02), accent, emissive=True, seed=h + 2)
    elif any(k in name for k in ("gun", "grapple", "hook", "hammer", "rod", "wand")):
        # Mechanical launcher / grappling tool
        rx, ry = rot_coords(NX, NY, 0.0, 0.0, -30.0)
        composite(c, sd_box(rx, ry, 0.0, -0.08, 0.15, 0.56, 0.04), (68, 76, 86), metal=0.88, seed=h)
        composite(c, sd_box(rx, ry, 0.0, 0.36, 0.12, 0.24, 0.04), (36, 40, 46), weave=True, metal=0.2, seed=h + 1)
        composite(c, sd_circle(rx, ry, 0.0, -0.58, 0.14), accent, metal=0.8, emissive=True, seed=h + 2)
    elif n in (0, 2):
        # Precision cylindrical tactical module / canister
        composite(c, sd_box(NX, NY, 0.0, 0.02, 0.36, 0.58, 0.10), (54, 60, 70), metal=0.82, seed=h)
        composite(c, sd_box(NX, NY, 0.0, -0.54, 0.22, 0.10, 0.04), (146, 154, 166), metal=0.92, seed=h + 1)
        composite(c, sd_box(NX, NY, 0.0, 0.02, 0.36, 0.11, 0.02), accent, metal=0.35, emissive=True, seed=h + 2)
        composite(c, sd_box(NX, NY, 0.0, 0.48, 0.38, 0.08, 0.03), (84, 92, 104), metal=0.86, seed=h + 3)
    else:
        # Armored tactical beacon / glass-core containment orb
        composite(c, sd_circle(NX, NY, 0.0, 0.02, 0.52), (56, 64, 76), metal=0.86, seed=h)
        composite(c, sd_circle(NX, NY, 0.0, 0.02, 0.34), accent, glass=True, emissive=True, alpha_scale=0.90, seed=h + 1)
        composite(c, sd_box(NX, NY, 0.0, 0.02, 0.54, 0.07, 0.02), (128, 136, 148), metal=0.90, seed=h + 2)
    return c


def render_item(stem: str):
    if stem in ("light_ammo", "heavy_ammo", "sniper_ammo", "shotgun_ammo"):
        return draw_ammo_box(stem)
    if stem == "armor_battery":
        return draw_battery(1.0, (66, 206, 255))
    if stem == "armor_battery_high":
        return draw_battery(0.75, (72, 152, 255))
    if stem == "armor_battery_mid":
        return draw_battery(0.50, (242, 198, 62))
    if stem == "armor_battery_low":
        return draw_battery(0.25, (238, 68, 62))
    if stem in ("armor_repair", "armor_repair_plus"):
        return draw_battery(1.0, (82, 232, 154), plus=("plus" in stem))
    if stem in ("ai2", "carfak", "surv12", "adrenaline", "first_aid_shot"):
        return draw_medkit(stem)
    if stem in ("m67", "rgn", "molotov", "flash_grenade", "smoke_grenade"):
        acc = {"m67": (86, 108, 64), "rgn": (72, 80, 92), "molotov": (224, 132, 42),
               "flash_grenade": (72, 178, 236), "smoke_grenade": (176, 184, 192)}[stem]
        return draw_grenade(stem, acc)
    if stem in ("tactical_dagger", "karambit", "baseball_bat"):
        return draw_melee(stem)
    if stem == "backpack_1":
        return draw_backpack(1)
    if stem == "backpack_2":
        return draw_backpack(2)
    if stem == "backpack_3":
        return draw_backpack(3)
    if stem in ("flash_shield", "knockback_shield", "reflect_shield", "shield_bubble"):
        acc = {"flash_shield": (255, 240, 148), "knockback_shield": (238, 142, 52),
               "reflect_shield": (104, 212, 255), "shield_bubble": (82, 174, 246)}[stem]
        return draw_shield(acc)
    if stem in ("parachute", "parachute_canopy"):
        return draw_parachute("canopy" in stem)
    if stem in ("revive_card", "ai_tactical_analyzer", "spawn_placer", "spawn_remover", "spawn_viewer",
                "building_placer", "building_undo", "crate_converter", "float_text", "map_painter",
                "text_eraser", "text_undo", "enemy_scanner", "enemy_scanner_basic", "enemy_scanner_plus",
                "blast_scanner", "blast_scanner_basic", "blast_scanner_plus", "radar_pulse",
                "xray", "hud_jammer", "floor_look", "look_up_all", "look_up_one", "view_swap"):
        return draw_tablet_or_card(stem)
    if stem in ("pg_scope", "pg_muzzle", "pg_grip", "pg_magazine", "pg_stock"):
        return draw_slot_placeholder(stem)
    return draw_generic_tactical(stem)


def main() -> None:
    skip_prefixes = ("glock_17", "pg_att_")
    skip_exact = {"ammo_9mm", "shell_9mm"}
    upgraded = 0
    for png in sorted(TEX_DIR.glob("*.png")):
        stem = png.stem
        if stem.startswith(skip_prefixes) or stem in skip_exact:
            continue
        canvas = render_item(stem)
        # canvas[:,:,3] 內部混合為 [0.0, 1.0] 覆蓋率，必須轉回 [0, 255] PNG Alpha 通道
        canvas[:, :, 3] = np.clip(canvas[:, :, 3] * 255.0, 0.0, 255.0)
        rgba = np.clip(np.round(canvas), 0, 255).astype(np.uint8)
        max_a = int(rgba[:, :, 3].max())
        nz_a = int((rgba[:, :, 3] > 128).sum())
        assert max_a >= 200 and nz_a >= 400, f"Texture {png.name} appears blank/transparent (max_a={max_a}, nz={nz_a})"
        write_png_rgba(png, rgba)
        upgraded += 1
    print(f"Upgraded {upgraded} remaining item textures to realistic 128x128 RGBA PNGs cleanly.")


if __name__ == "__main__":
    main()
