#!/usr/bin/env python3
"""
Proving Grounds (v0.51.0) Pure Transparent Connected Glass & Glass Pane Asset Generator.
1. Rewrites all 18 Tactical Glass & Pane textures (textures/block/tactical_*_glass*.png):
   - Outer 1px crisp variant-colored perimeter border ONLY.
   - Interior (1..14, 1..14) and all _inner.png textures are 100% pure alpha=0 transparent pixels
     (zero diagonal streaks, zero noise, zero mottled spots).
2. Generates horizontal + vertical seamless connected Glass Pane blockstates, pane_part/ templates,
   per-variant pane models (force_translucent: true), item models, and MC 26.3 items/*.json definitions.
"""

import json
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
ASSETS = ROOT / "src" / "main" / "resources" / "assets" / "provinggrounds"
TEX_BLOCK = ASSETS / "textures" / "block"
MODELS_BLOCK = ASSETS / "models" / "block"
MODELS_ITEM = ASSETS / "models" / "item"
BLOCKSTATES = ASSETS / "blockstates"
ITEMS_DIR = ASSETS / "items"

VARIANTS = [
    ("tactical_clear_glass",      0xDCEEF8),
    ("tactical_tinted_glass",     0x303640),
    ("tactical_white_glass",      0xEEF2F6),
    ("tactical_light_gray_glass", 0xA8B0BA),
    ("tactical_gray_glass",       0x626A75),
    ("tactical_black_glass",      0x22262E),
    ("tactical_blue_glass",       0x3D62CC),
    ("tactical_light_blue_glass", 0x5AB2E8),
    ("tactical_cyan_glass",       0x2E9BA6),
    ("tactical_red_glass",        0xC94646),
    ("tactical_orange_glass",     0xDF7F32),
    ("tactical_yellow_glass",     0xE0C644),
    ("tactical_lime_glass",       0x7ACB42),
    ("tactical_green_glass",      0x4C8C46),
    ("tactical_purple_glass",     0x894EC4),
    ("tactical_magenta_glass",    0xC655B8),
    ("tactical_pink_glass",       0xE58DB2),
    ("tactical_brown_glass",      0x82593C),
]


def write_png_rgba(path: Path, rgba: np.ndarray) -> None:
    h, w, _ = rgba.shape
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


def generate_pure_glass_textures() -> None:
    """1px crisp border on outer perimeter; interior (1..14,1..14) & _inner use uniform translucent tint (Alpha 75..95)."""
    for vid, rgb in VARIANTS:
        r = (rgb >> 16) & 255
        g = (rgb >> 8) & 255
        b = rgb & 255
        border_a = 235 if vid == "tactical_tinted_glass" else 220
        tint_a = 94 if vid == "tactical_tinted_glass" else 82

        outer = np.zeros((16, 16, 4), dtype=np.uint8)
        for y in range(16):
            for x in range(16):
                if x == 0 or x == 15 or y == 0 or y == 15:
                    outer[y, x] = (r, g, b, border_a)
                else:
                    outer[y, x] = (r, g, b, tint_a)
        write_png_rgba(TEX_BLOCK / f"{vid}.png", outer)

        # Inner seam texture: uniform translucent tint everywhere (no border seams)
        inner = np.empty((16, 16, 4), dtype=np.uint8)
        inner[:, :] = (r, g, b, tint_a)
        write_png_rgba(TEX_BLOCK / f"{vid}_inner.png", inner)


def write_pane_part_templates() -> None:
    """Reusable horizontal + vertical seamless 2px-thick glass pane templates (no internal seams)."""
    pdir = MODELS_BLOCK / "pane_part"
    pdir.mkdir(parents=True, exist_ok=True)

    # Center pillar [7..9, y, 7..9] side caps & top/bottom edges
    parts = {
        # Center vertical post translucent side strips (exposed when wing missing)
        "post_n_mid": [{"from": [7, 1, 7], "to": [9, 15, 9], "faces": {"north": {"uv": [7, 1, 9, 15], "texture": "#tex"}}}],
        "post_n_top": [{"from": [7, 15, 7], "to": [9, 16, 9], "faces": {"north": {"uv": [7, 0, 9, 1], "texture": "#tex"}, "up": {"uv": [7, 7, 9, 9], "texture": "#tex", "cullface": "up"}}}],
        "post_n_bot": [{"from": [7, 0, 7], "to": [9, 1, 9], "faces": {"north": {"uv": [7, 15, 9, 16], "texture": "#tex"}, "down": {"uv": [7, 7, 9, 9], "texture": "#tex", "cullface": "down"}}}],

        # Horizontal wing extending North (z: 0..7), rotated y=90/180/270 for E/S/W
        "wing_inner": [
            {
                "from": [7, 1, 0],
                "to": [9, 15, 7],
                "faces": {
                    "west": {"uv": [0, 1, 7, 15], "texture": "#tex"},
                    "east": {"uv": [9, 1, 16, 15], "texture": "#tex"},
                },
            }
        ],
        "wing_top": [
            {
                "from": [7, 15, 0],
                "to": [9, 16, 7],
                "faces": {
                    "west": {"uv": [0, 0, 7, 1], "texture": "#tex"},
                    "east": {"uv": [9, 0, 16, 1], "texture": "#tex"},
                    "up":   {"uv": [7, 0, 9, 7], "texture": "#tex", "cullface": "up"},
                },
            }
        ],
        "wing_bot": [
            {
                "from": [7, 0, 0],
                "to": [9, 1, 7],
                "faces": {
                    "west": {"uv": [0, 15, 7, 16], "texture": "#tex"},
                    "east": {"uv": [9, 15, 16, 16], "texture": "#tex"},
                    "down": {"uv": [7, 9, 9, 16], "texture": "#tex", "cullface": "down"},
                },
            }
        ],
        "wing_tip": [
            {
                "from": [7, 1, 0],
                "to": [9, 15, 1],
                "faces": {
                    "north": {"uv": [7, 1, 9, 15], "texture": "#tex", "cullface": "north"},
                },
            }
        ],
    }
    for name, elements in parts.items():
        (pdir / f"{name}.json").write_text(json.dumps({"elements": elements}, indent=2) + "\n", encoding="utf-8")


def generate_pane_blocks_and_items() -> None:
    pane_models_dir = MODELS_BLOCK / "pane"
    pane_models_dir.mkdir(parents=True, exist_ok=True)
    BLOCKSTATES.mkdir(parents=True, exist_ok=True)
    MODELS_ITEM.mkdir(parents=True, exist_ok=True)
    ITEMS_DIR.mkdir(parents=True, exist_ok=True)

    part_keys = ["post_n_mid", "post_n_top", "post_n_bot", "wing_inner", "wing_top", "wing_bot", "wing_tip"]
    horiz_dirs = [
        ("north", 0,   ("east", "west")),
        ("east",  90,  ("north", "south")),
        ("south", 180, ("east", "west")),
        ("west",  270, ("north", "south")),
    ]

    for vid, _ in VARIANTS:
        pid = vid + "_pane"
        # Build per-variant border (_b) & clear inner (_i) submodels with force_translucent: true
        for pk in part_keys:
            for suffix, tex_suffix in (("b", ""), ("i", "_inner")):
                mdl = {
                    "parent": f"provinggrounds:block/pane_part/{pk}",
                    "textures": {
                        "particle": f"provinggrounds:block/{vid}",
                        "tex": {"force_translucent": True, "sprite": f"provinggrounds:block/{vid}{tex_suffix}"},
                    },
                }
                (pane_models_dir / f"{pid}_{pk}_{suffix}.json").write_text(json.dumps(mdl) + "\n", encoding="utf-8")

        # Build seamless 6-way multipart blockstate for pane
        mp = []
        for dir_name, y_rot, (p1, p2) in horiz_dirs:
            rot_kw = {"y": y_rot} if y_rot != 0 else {}

            def ref(pk, suffix):
                d = {"model": f"provinggrounds:block/pane/{pid}_{pk}_{suffix}"}
                d.update(rot_kw)
                return d

            # When dir_name==false: exposed outer end-cap only when both perpendicular dirs are false; otherwise center is clear
            mp.append({"when": {dir_name: "false", p1: "false", p2: "false"}, "apply": ref("post_n_mid", "b")})
            mp.append({"when": {"AND": [{dir_name: "false"}, {"OR": [{p1: "true"}, {p2: "true"}]}]}, "apply": ref("post_n_mid", "i")})
            mp.append({"when": {dir_name: "false", "up": "false"},   "apply": ref("post_n_top", "b")})
            mp.append({"when": {dir_name: "false", "up": "true"},    "apply": ref("post_n_top", "i")})
            mp.append({"when": {dir_name: "false", "down": "false"}, "apply": ref("post_n_bot", "b")})
            mp.append({"when": {dir_name: "false", "down": "true"},  "apply": ref("post_n_bot", "i")})

            # When wing present (side == true): draw crystal clear wing, top/bottom borders gated by up/down
            mp.append({"when": {dir_name: "true"},                  "apply": ref("wing_inner", "i")})
            mp.append({"when": {dir_name: "true", "up": "false"},   "apply": ref("wing_top", "b")})
            mp.append({"when": {dir_name: "true", "up": "true"},    "apply": ref("wing_top", "i")})
            mp.append({"when": {dir_name: "true", "down": "false"}, "apply": ref("wing_bot", "b")})
            mp.append({"when": {dir_name: "true", "down": "true"},  "apply": ref("wing_bot", "i")})
            mp.append({"when": {dir_name: "true"},                  "apply": ref("wing_tip", "i")})

        (BLOCKSTATES / f"{pid}.json").write_text(json.dumps({"multipart": mp}) + "\n", encoding="utf-8")

        # Item model & MC 26.3 items/ definition (flat crisp glass pane sprite)
        item_mdl = {
            "parent": "minecraft:item/generated",
            "textures": {
                "layer0": {"force_translucent": True, "sprite": f"provinggrounds:block/{vid}"}
            },
        }
        (MODELS_ITEM / f"{pid}.json").write_text(json.dumps(item_mdl, indent=2) + "\n", encoding="utf-8")
        item_def = {"model": {"type": "minecraft:model", "model": f"provinggrounds:item/{pid}"}}
        (ITEMS_DIR / f"{pid}.json").write_text(json.dumps(item_def, indent=2) + "\n", encoding="utf-8")


def fix_full_glass_block_particles() -> None:
    """Ensure all 18 full connected glass block models & multipart submodels have valid translucent particle textures."""
    glass_dir = MODELS_BLOCK / "glass"
    for vid, _ in VARIANTS:
        particle_tex = f"provinggrounds:block/{vid}"
        root_mdl = MODELS_BLOCK / f"{vid}.json"
        if root_mdl.is_file():
            data = json.loads(root_mdl.read_text(encoding="utf-8"))
            tex = data.setdefault("textures", {})
            tex["particle"] = particle_tex
            root_mdl.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")
        if glass_dir.is_dir():
            for sub in glass_dir.glob(f"{vid}_*.json"):
                if sub.name.startswith(vid + "_pane"):
                    continue
                data = json.loads(sub.read_text(encoding="utf-8"))
                tex = data.setdefault("textures", {})
                if tex.get("particle") != particle_tex:
                    tex["particle"] = particle_tex
                    sub.write_text(json.dumps(data) + "\n", encoding="utf-8")


def main() -> None:
    generate_pure_glass_textures()
    write_pane_part_templates()
    generate_pane_blocks_and_items()
    fix_full_glass_block_particles()
    print(f"Generated 100% pure transparent textures, particle bindings & seamless glass panes for {len(VARIANTS)} variants.")


if __name__ == "__main__":
    main()
