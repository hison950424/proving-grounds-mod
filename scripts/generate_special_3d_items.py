#!/usr/bin/env python3
"""
Distinct 3D Model Builders & Color Specs for ALL 103 SpecialType items + Tactical Rope Ladder.
Every cuboid stays within MC's valid [-16..32] bounds and {-45, -22.5, 0, 22.5, 45} rotation grid,
producing immediately recognizable 3D silhouettes (syringes w/ glowing liquid, Shooter's Cut armor plates,
translucent pill bottles, folding-antenna scanners, quad-rotor drones, Tesla coils, tripwires, etc.).
"""

from generate_gun_models import box


# ── Medical / Armor Repair / Syringes / Consumables ──────────────────────────────────────────────

def build_syringe():
    """Translucent glass barrel + glowing serum fluid + 3 ml tick marks + needle + plunger."""
    return [
        box("barrel_glass", "glass", [6.8, 4.4, 6.8], [9.2, 11.4, 9.2], "lens"),
        box("serum_core", "serum", [7.25, 4.9, 7.25], [8.75, 10.6, 8.75], "tritium"),
        box("collar_cap", "body", [6.55, 10.9, 6.55], [9.45, 12.1, 9.45], "slide"),
        box("needle_hub", "needle", [7.55, 12.0, 7.55], [8.45, 12.9, 8.45], "chamber"),
        box("needle_tip", "needle", [7.88, 12.8, 7.88], [8.12, 15.5, 8.12], "slide"),
        box("finger_flange", "grip", [5.7, 4.0, 7.1], [10.3, 4.7, 8.9], "redmark"),
        box("plunger_rod", "grip", [7.55, 1.5, 7.55], [8.45, 4.1, 8.45], "chamber"),
        box("plunger_thumb", "grip", [6.5, 0.9, 6.5], [9.5, 1.7, 9.5], "rail"),
        box("tick_1", "marks", [6.65, 6.0, 7.6], [6.9, 6.35, 8.4], "rail"),
        box("tick_2", "marks", [6.65, 7.8, 7.6], [6.9, 8.15, 8.4], "rail"),
        box("tick_3", "marks", [6.65, 9.6, 7.6], [6.9, 9.95, 8.4], "rail"),
    ]


def build_armor_plate(plus: bool = False):
    """Shooter's Cut chamfered ceramic armor plate with tactical tool pouch & optional +LED status bar."""
    e = [
        box("plate_base", "plate", [4.2, 2.2, 6.6], [11.8, 9.6, 9.4], "receiver"),
        box("plate_upper_mid", "plate", [5.2, 9.5, 6.7], [10.8, 13.4, 9.3], "receiver"),
        box("cut_left", "plate", [4.3, 9.2, 6.75], [6.0, 12.4, 9.25], "receiver", ("z", 22.5), [5.2, 9.6, 8.0]),
        box("cut_right", "plate", [10.0, 9.2, 6.75], [11.7, 12.4, 9.25], "receiver", ("z", -22.5), [10.8, 9.6, 8.0]),
        box("strike_face_pad", "trim", [4.9, 3.0, 6.35], [11.1, 10.6, 6.8], "carbon"),
        box("strap_left", "strap", [4.7, 1.9, 6.45], [5.8, 10.2, 9.55], "poly"),
        box("strap_right", "strap", [10.2, 1.9, 6.45], [11.3, 10.2, 9.55], "poly"),
        box("wrench_clip", "tool", [7.1, 4.0, 5.95], [8.9, 8.8, 6.45], "slide"),
        box("wrench_jaw", "tool", [6.6, 8.3, 5.9], [9.4, 9.4, 6.5], "barrel"),
    ]
    if plus:
        e.append(box("diag_bar_glow", "led", [5.9, 10.8, 6.3], [10.1, 12.0, 6.8], "tritium"))
        e.append(box("bolt_crown", "trim", [7.2, 13.2, 7.2], [8.8, 14.0, 8.8], "brass"))
    else:
        e.append(box("badge_plate", "led", [6.1, 10.9, 6.35], [9.9, 11.8, 6.75], "rail"))
    return e


def build_pill_bottle():
    """Translucent orange/mint Rx prescription bottle + white child-safety cap & medical label."""
    return [
        box("bottle_body", "glass", [5.2, 2.2, 5.2], [10.8, 10.4, 10.8], "lens"),
        box("pills_inside", "pills", [5.7, 2.7, 5.7], [10.3, 6.8, 10.3], "tritium"),
        box("rx_label", "label", [5.05, 4.6, 5.1], [10.95, 8.8, 10.9], "redmark"),
        box("rx_stripe", "label", [4.95, 6.2, 6.3], [5.25, 7.3, 9.7], "laser"),
        box("neck_ring", "cap", [5.8, 10.3, 5.8], [10.2, 11.1, 10.2], "poly"),
        box("safety_cap", "cap", [4.8, 11.0, 4.8], [11.2, 13.4, 11.2], "redmark"),
        box("cap_grip_n", "cap", [5.4, 11.2, 4.6], [10.6, 13.2, 5.0], "serr"),
    ]


def build_energy_can():
    """Grooved metallic energy drink / overdrive canister w/ pull tab."""
    return [
        box("can_base", "body", [5.4, 2.2, 5.4], [10.6, 3.1, 10.6], "chamber"),
        box("can_body", "body", [5.2, 3.0, 5.2], [10.8, 11.4, 10.8], "receiver"),
        box("can_band", "trim", [5.1, 5.6, 5.1], [10.9, 8.8, 10.9], "tritium"),
        box("can_shoulder", "body", [5.5, 11.3, 5.5], [10.5, 12.4, 10.5], "slide"),
        box("can_rim", "trim", [5.3, 12.3, 5.3], [10.7, 13.0, 10.7], "chamber"),
        box("pull_tab", "tab", [7.2, 12.9, 6.8], [8.8, 13.4, 9.4], "brass"),
    ]


def build_hard_case():
    """Field medical/shelter hard case w/ twin handle arches & glowing status indicator."""
    return [
        box("case_lower", "case", [3.0, 3.2, 4.2], [13.0, 7.4, 11.8], "receiver"),
        box("case_upper", "case", [3.0, 7.6, 4.2], [13.0, 11.2, 11.8], "receiver"),
        box("seal_seam", "trim", [2.9, 7.25, 4.1], [13.1, 7.75, 11.9], "poly"),
        box("latch_l", "trim", [4.4, 6.3, 3.8], [5.8, 8.6, 4.3], "brass"),
        box("latch_r", "trim", [10.2, 6.3, 3.8], [11.6, 8.6, 4.3], "brass"),
        box("top_handle_l", "handle", [5.4, 11.2, 7.3], [6.4, 12.8, 8.7], "poly"),
        box("top_handle_r", "handle", [9.6, 11.2, 7.3], [10.6, 12.8, 8.7], "poly"),
        box("top_handle_bar", "handle", [5.4, 12.4, 7.2], [10.6, 13.5, 8.8], "barrel"),
        box("status_core", "led", [6.4, 11.0, 6.4], [9.6, 11.6, 9.6], "tritium"),
    ]


# ── Electronics / Scanners / Jammers / Drones / Coils / Visors ──────────────────────────────────

def build_scanner_unit(tier: int = 2):
    """Tactical folding-antenna scanner/radar: tier 1 (1 antenna), 2 (2 antennas), 3 (tripod + dish)."""
    e = [
        box("chassis", "body", [4.4, 3.6, 5.6], [11.6, 9.8, 10.4], "receiver"),
        box("bumper_top", "trim", [4.1, 9.4, 5.3], [11.9, 10.4, 10.7], "poly"),
        box("screen", "screen", [5.1, 4.8, 5.35], [10.9, 9.0, 5.7], "tritium"),
        box("radar_ring", "screen", [6.6, 5.7, 5.2], [9.4, 8.1, 5.45], "lens"),
        box("keypad_left", "trim", [5.2, 3.9, 5.35], [7.6, 4.6, 5.75], "rail"),
        box("ant_main", "ant", [10.2, 10.2, 7.4], [11.0, 15.0, 8.2], "barrel", ("z", -22.5), [10.6, 10.4, 7.8]),
        box("ant_tip", "ant", [11.3, 14.4, 7.3], [12.3, 15.4, 8.3], "laser"),
    ]
    if tier >= 2:
        e.append(box("ant_sec", "ant", [5.0, 10.2, 7.4], [5.8, 14.4, 8.2], "barrel", ("z", 22.5), [5.4, 10.4, 7.8]))
    if tier >= 3:
        e.append(box("tripod_fl", "legs", [5.2, 1.0, 5.8], [6.2, 4.0, 6.8], "chamber", ("z", 22.5), [5.8, 3.8, 6.3]))
        e.append(box("tripod_fr", "legs", [9.8, 1.0, 5.8], [10.8, 4.0, 6.8], "chamber", ("z", -22.5), [10.2, 3.8, 6.3]))
        e.append(box("tripod_b", "legs", [7.5, 1.0, 9.6], [8.5, 4.0, 10.6], "chamber", ("x", 22.5), [8.0, 3.8, 10.0]))
        e.append(box("dish_mast", "dish", [7.4, 10.2, 8.2], [8.6, 12.6, 9.4], "slide"))
        e.append(box("dish_bowl", "dish", [6.1, 12.2, 7.4], [9.9, 14.8, 8.8], "slide", ("x", -22.5), [8.0, 12.8, 8.4]))
        e.append(box("dish_feed", "dish", [7.6, 13.0, 6.1], [8.4, 13.8, 7.8], "tritium"))
    return e


def build_jammer_box():
    """4-antenna tactical electronic warfare jammer cube with cooling fins & LED matrix."""
    return [
        box("jammer_core", "body", [4.2, 2.8, 4.6], [11.8, 9.4, 11.4], "receiver"),
        box("heatsink_l", "trim", [3.7, 3.4, 5.2], [4.3, 8.8, 10.8], "serr"),
        box("heatsink_r", "trim", [11.7, 3.4, 5.2], [12.3, 8.8, 10.8], "serr"),
        box("front_panel", "trim", [5.2, 4.2, 4.35], [10.8, 8.4, 4.75], "poly"),
        box("led_bar", "led", [5.8, 6.8, 4.25], [10.2, 7.8, 4.5], "laser"),
        box("ant_fl", "ant", [4.6, 9.3, 5.0], [5.3, 14.8, 5.7], "barrel", ("z", 22.5), [5.0, 9.5, 5.4]),
        box("ant_fr", "ant", [10.7, 9.3, 5.0], [11.4, 14.8, 5.7], "barrel", ("z", -22.5), [11.0, 9.5, 5.4]),
        box("ant_bl", "ant", [4.6, 9.3, 10.3], [5.3, 14.8, 11.0], "barrel", ("z", 22.5), [5.0, 9.5, 10.6]),
        box("ant_br", "ant", [10.7, 9.3, 10.3], [11.4, 14.8, 11.0], "barrel", ("z", -22.5), [11.0, 9.5, 10.6]),
    ]


def build_speaker_box():
    """Acoustic decoy sound generator box w/ recessed speaker cone, grille & handle."""
    return [
        box("cab_body", "body", [4.0, 2.6, 4.8], [12.0, 11.2, 11.2], "receiver"),
        box("grille_rim", "trim", [4.6, 3.4, 4.5], [11.4, 10.4, 4.95], "poly"),
        box("woofer_cone", "speaker", [5.5, 4.3, 4.25], [10.5, 9.3, 4.7], "carbon"),
        box("tweeter_led", "led", [7.0, 9.5, 4.35], [9.0, 10.2, 4.65], "tritium"),
        box("handle_top", "handle", [5.6, 11.2, 7.2], [10.4, 12.6, 8.8], "barrel"),
    ]


def build_static_coil():
    """Stacked Tesla arc discharge coil pylon w/ copper primary & glowing crown."""
    return [
        box("base_plinth", "base", [4.4, 1.8, 4.4], [11.6, 3.4, 11.6], "poly"),
        box("copper_winding", "coil", [5.4, 3.4, 5.4], [10.6, 8.6, 10.6], "copper"),
        box("insulator_1", "trim", [4.8, 4.8, 4.8], [11.2, 5.6, 11.2], "slide"),
        box("insulator_2", "trim", [4.8, 7.0, 4.8], [11.2, 7.8, 11.2], "slide"),
        box("arc_neck", "coil", [6.6, 8.6, 6.6], [9.4, 10.8, 9.4], "chamber"),
        box("torus_ring", "crown", [4.5, 10.6, 4.5], [11.5, 12.4, 11.5], "tritium"),
        box("arc_horn_l", "crown", [4.2, 12.2, 7.4], [5.3, 14.8, 8.6], "slide", ("z", 22.5), [4.8, 12.4, 8.0]),
        box("arc_horn_r", "crown", [10.7, 12.2, 7.4], [11.8, 14.8, 8.6], "slide", ("z", -22.5), [11.2, 12.4, 8.0]),
    ]


def build_visor_goggles():
    """Night-vision / X-Ray / Neural-link dual-tube tactical goggle headset."""
    return [
        box("head_strap_l", "strap", [3.0, 7.0, 5.6], [4.2, 9.0, 12.6], "poly"),
        box("head_strap_r", "strap", [11.8, 7.0, 5.6], [13.0, 9.0, 12.6], "poly"),
        box("head_strap_b", "strap", [3.6, 7.2, 12.0], [12.4, 8.8, 13.2], "carbon"),
        box("visor_bridge", "mount", [3.8, 7.1, 4.8], [12.2, 9.2, 6.2], "receiver"),
        box("tube_left", "optic", [4.6, 6.7, 2.2], [7.2, 9.3, 5.4], "barrel"),
        box("tube_right", "optic", [8.8, 6.7, 2.2], [11.4, 9.3, 5.4], "barrel"),
        box("lens_left", "lens", [4.9, 7.0, 1.9], [6.9, 9.0, 2.4], "tritium"),
        box("lens_right", "lens", [9.1, 7.0, 1.9], [11.1, 9.0, 2.4], "tritium"),
    ]


def build_recon_drone():
    """Quad-rotor tactical recon drone w/ carbon body, 4 diagonal X-arms & camera gimbal."""
    return [
        box("fuselage", "body", [6.1, 6.2, 4.6], [9.9, 8.6, 11.4], "receiver"),
        box("battery_top", "body", [6.6, 8.5, 6.0], [9.4, 9.6, 10.6], "carbon"),
        box("gimbal_cam", "optic", [6.9, 4.7, 4.2], [9.1, 6.4, 6.4], "poly"),
        box("cam_lens", "optic", [7.3, 5.1, 3.9], [8.7, 6.1, 4.4], "tritium"),
        box("arm_fl", "arms", [2.6, 7.0, 2.4], [6.6, 7.9, 6.2], "barrel", ("y", 45), [5.8, 7.4, 5.0]),
        box("arm_fr", "arms", [9.4, 7.0, 2.4], [13.4, 7.9, 6.2], "barrel", ("y", -45), [10.2, 7.4, 5.0]),
        box("arm_bl", "arms", [2.6, 7.0, 9.8], [6.6, 7.9, 13.6], "barrel", ("y", -45), [5.8, 7.4, 11.0]),
        box("arm_br", "arms", [9.4, 7.0, 9.8], [13.4, 7.9, 13.6], "barrel", ("y", 45), [10.2, 7.4, 11.0]),
        box("rotor_fl", "rotors", [1.6, 8.0, 1.6], [4.6, 8.5, 4.6], "slide"),
        box("rotor_fr", "rotors", [11.4, 8.0, 1.6], [14.4, 8.5, 4.6], "slide"),
        box("rotor_bl", "rotors", [1.6, 8.0, 11.4], [4.6, 8.5, 14.4], "slide"),
        box("rotor_br", "rotors", [11.4, 8.0, 11.4], [14.4, 8.5, 14.4], "slide"),
    ]


# ── Firearms / Weapons / Tools / Gadgets ────────────────────────────────────────────────────────

def build_flare_gun():
    """Break-action signal flare pistol w/ wide flared barrel & checkered grip."""
    return [
        box("grip", "grip", [6.7, 2.4, 9.6], [9.3, 7.6, 12.2], "stipple", ("x", -22.5), [8.0, 5.0, 10.9]),
        box("frame", "body", [6.8, 7.2, 6.4], [9.2, 9.2, 12.4], "receiver"),
        box("trigger_guard", "trim", [7.3, 5.2, 7.0], [8.7, 7.4, 9.8], "poly"),
        box("trigger", "trim", [7.65, 5.7, 8.0], [8.35, 7.2, 8.8], "barrel"),
        box("barrel_tube", "barrel", [6.5, 8.8, 1.6], [9.5, 11.6, 9.6], "receiver"),
        box("muzzle_flare", "barrel", [6.15, 8.45, 1.0], [9.85, 11.95, 2.3], "laser"),
        box("hammer", "trim", [7.4, 8.9, 12.2], [8.6, 10.6, 13.4], "chamber"),
        box("front_sight", "sight", [7.6, 11.5, 1.6], [8.4, 12.4, 2.5], "tritium"),
    ]


def build_breach_drill():
    """Thermal breaching drill lance w/ spiral bore cone & pressurized gas tank."""
    return [
        box("motor_body", "body", [5.6, 5.8, 6.6], [10.4, 10.2, 13.0], "receiver"),
        box("rear_handle", "grip", [6.8, 2.6, 10.6], [9.2, 6.4, 12.8], "stipple"),
        box("side_handle", "grip", [3.6, 7.0, 7.4], [5.8, 8.6, 9.2], "poly"),
        box("chuck", "drill", [6.3, 6.6, 4.8], [9.7, 9.4, 6.8], "chamber"),
        box("bit_base", "drill", [6.8, 7.0, 2.4], [9.2, 9.0, 5.0], "serr"),
        box("bit_tip", "drill", [7.4, 7.4, 0.2], [8.6, 8.6, 2.6], "brass"),
        box("flame_nozzle", "trim", [7.1, 10.0, 7.0], [8.9, 11.2, 11.4], "laser"),
    ]


def build_war_hammer(plus: bool = False):
    """Storm war hammer w/ rune plates, lightning core & long leather-wrapped shaft."""
    e = [
        box("shaft_pommel", "grip", [7.1, 0.8, 7.1], [8.9, 2.0, 8.9], "brass"),
        box("shaft_main", "grip", [7.35, 1.9, 7.35], [8.65, 11.6, 8.65], "accent"),
        box("shaft_wrap", "grip", [7.2, 3.0, 7.2], [8.8, 7.2, 8.8], "carbon"),
        box("hammer_head", "head", [4.0, 10.6, 5.6], [12.0, 14.6, 10.4], "slide"),
        box("striker_l", "head", [3.3, 10.2, 5.2], [4.3, 15.0, 10.8], "brass"),
        box("striker_r", "head", [11.7, 10.2, 5.2], [12.7, 15.0, 10.8], "brass"),
        box("rune_core", "led", [6.4, 11.4, 5.35], [9.6, 13.8, 10.65], "tritium"),
    ]
    if plus:
        e.append(box("crown_spire", "crown", [7.2, 14.5, 7.2], [8.8, 15.9, 8.8], "tritium"))
    return e


def build_fishing_rod(plus: bool = False):
    """Tactical supply/gambler rod w/ spinning reel & hanging crate charm."""
    e = [
        box("handle_grip", "grip", [7.2, 1.0, 7.2], [8.8, 5.2, 8.8], "carbon"),
        box("reel_body", "reel", [6.7, 4.4, 5.4], [9.3, 6.2, 7.6], "brass"),
        box("rod_mid", "rod", [7.5, 5.2, 7.5], [8.5, 10.4, 8.5], "receiver", ("x", -22.5), [8.0, 5.2, 8.0]),
        box("rod_tip", "rod", [7.65, 9.6, 5.2], [8.35, 14.8, 6.2], "slide", ("x", -22.5), [8.0, 9.6, 5.7]),
        box("line_drop", "line", [7.85, 7.4, 3.6], [8.15, 13.8, 3.9], "redmark"),
        box("mystery_lure", "lure", [6.9, 5.2, 2.7], [9.1, 7.4, 4.9], "tritium" if plus else "brass"),
    ]
    return e


# ── Special Grenades / Orbs / Canisters / Traps / Shields / Boots ──────────────────────────────

def build_orb_core(ringed: bool = False):
    """Faceted spherical energy orb (blind_orb, warp_pearl, slow_ball, freeze_bomb, black_hole, root_orb)."""
    e = [
        box("orb_core", "core", [5.2, 4.4, 5.2], [10.8, 10.4, 10.8], "receiver"),
        box("orb_shell_x", "shell", [4.4, 5.4, 5.6], [11.6, 9.4, 10.4], "poly"),
        box("orb_shell_z", "shell", [5.6, 5.4, 4.4], [10.4, 9.4, 11.6], "poly"),
        box("orb_pole", "shell", [5.8, 3.8, 5.8], [10.2, 11.0, 10.2], "tritium"),
    ]
    if ringed:
        e.append(box("gyro_ring", "ring", [3.6, 6.9, 3.6], [12.4, 7.9, 12.4], "brass", ("x", 22.5), [8.0, 7.4, 8.0]))
    return e


def build_turbine_orb():
    """Slotted gyroscopic aero/sonic/magnet orb with radial turbine vanes."""
    return [
        box("turbine_core", "core", [5.2, 4.2, 5.2], [10.8, 10.4, 10.8], "receiver"),
        box("fin_band", "fins", [4.2, 6.2, 4.2], [11.8, 8.4, 11.8], "tritium"),
        box("vane_n", "fins", [7.0, 5.0, 3.4], [9.0, 9.6, 5.4], "slide", ("z", 22.5)),
        box("vane_s", "fins", [7.0, 5.0, 10.6], [9.0, 9.6, 12.6], "slide", ("z", -22.5)),
        box("vane_w", "fins", [3.4, 5.0, 7.0], [5.4, 9.6, 9.0], "slide", ("x", 22.5)),
        box("vane_e", "fins", [10.6, 5.0, 7.0], [12.6, 9.6, 9.0], "slide", ("x", -22.5)),
        box("fuse_pin", "pin", [6.8, 10.3, 6.8], [9.2, 12.2, 9.2], "brass"),
    ]


def build_canister_device(variant: str = "vent"):
    """Slotted chemical/cryo/smoke/cement tactical pressure canister."""
    e = [
        box("cyl_body", "body", [5.1, 2.0, 5.1], [10.9, 11.4, 10.9], "receiver"),
        box("rim_bot", "trim", [4.8, 1.8, 4.8], [11.2, 2.8, 11.2], "barrel"),
        box("rim_top", "trim", [4.8, 10.8, 4.8], [11.2, 11.8, 11.2], "slide"),
        box("hazard_band", "band", [4.95, 5.6, 4.95], [11.05, 8.4, 11.05], "tritium"),
        box("valve_head", "valve", [6.6, 11.7, 6.6], [9.4, 13.6, 9.4], "chamber"),
        box("safety_lever", "spoon", [7.1, 5.4, 4.0], [8.9, 13.0, 5.2], "barrel"),
    ]
    if variant == "prism":
        e.append(box("cryo_rib_1", "trim", [4.4, 3.6, 6.4], [11.6, 10.0, 9.6], "lens"))
        e.append(box("cryo_rib_2", "trim", [6.4, 3.6, 4.4], [9.6, 10.0, 11.6], "lens"))
    else:
        e.append(box("vent_ring", "trim", [4.75, 9.2, 4.75], [11.25, 10.2, 11.25], "serr"))
    return e


def build_landmine():
    """Beveled octagonal pressure-plate tactical mine w/ center switch & status LED."""
    return [
        box("mine_disc_a", "body", [3.6, 2.2, 4.8], [12.4, 5.4, 11.2], "receiver"),
        box("mine_disc_b", "body", [4.8, 2.2, 3.6], [11.2, 5.4, 12.4], "receiver"),
        box("mine_bevel", "trim", [4.4, 5.2, 4.4], [11.6, 6.2, 11.6], "poly"),
        box("pressure_cap", "sensor", [6.0, 6.0, 6.0], [10.0, 7.2, 10.0], "chamber"),
        box("status_led", "led", [7.1, 7.1, 7.1], [8.9, 7.8, 8.9], "tritium"),
        box("lug_fl", "trim", [3.8, 4.6, 4.4], [4.9, 5.8, 5.5], "brass"),
        box("lug_fr", "trim", [11.1, 4.6, 4.4], [12.2, 5.8, 5.5], "brass"),
        box("lug_bl", "trim", [3.8, 4.6, 10.5], [4.9, 5.8, 11.6], "brass"),
        box("lug_br", "trim", [11.1, 4.6, 10.5], [12.2, 5.8, 11.6], "brass"),
    ]


def build_tripwire_kit():
    """Pair of laser anchor stakes + coiled tripwire spool."""
    return [
        box("stake_left", "stake", [4.2, 2.0, 6.8], [5.8, 10.8, 9.2], "receiver"),
        box("lens_left", "led", [5.6, 8.8, 7.3], [6.4, 10.0, 8.7], "tritium"),
        box("stake_right", "stake", [10.2, 2.0, 6.8], [11.8, 10.8, 9.2], "receiver"),
        box("lens_right", "led", [9.6, 8.8, 7.3], [10.4, 10.0, 8.7], "tritium"),
        box("laser_link", "beam", [5.8, 9.1, 7.7], [10.2, 9.7, 8.3], "laser"),
        box("spool_base", "spool", [6.6, 2.2, 6.4], [9.4, 5.2, 9.6], "brass"),
    ]


def build_c4_satchel():
    """Blocky tactical C4 satchel charge w/ antenna clacker & digital LED timer."""
    return [
        box("pack_brick", "body", [3.8, 3.0, 4.8], [12.2, 8.6, 11.2], "receiver"),
        box("strap_a", "trim", [5.2, 2.8, 4.6], [6.4, 8.8, 11.4], "poly"),
        box("strap_b", "trim", [9.6, 2.8, 4.6], [10.8, 8.8, 11.4], "poly"),
        box("detonator_pad", "det", [5.6, 8.5, 5.8], [10.4, 10.4, 10.2], "carbon"),
        box("timer_led", "led", [6.6, 10.2, 6.8], [9.4, 10.8, 9.2], "tritium"),
        box("clacker_ant", "ant", [9.4, 10.2, 8.8], [10.2, 13.8, 9.6], "barrel"),
    ]


def build_jump_pad():
    """Hydraulic spring launch pad w/ diamond tread top & 4 compression coil struts."""
    return [
        box("base_plate", "base", [3.0, 2.0, 3.0], [13.0, 3.4, 13.0], "poly"),
        box("coil_fl", "spring", [4.2, 3.3, 4.2], [5.8, 6.6, 5.8], "serr"),
        box("coil_fr", "spring", [10.2, 3.3, 4.2], [11.8, 6.6, 5.8], "serr"),
        box("coil_bl", "spring", [4.2, 3.3, 10.2], [5.8, 6.6, 11.8], "serr"),
        box("coil_br", "spring", [10.2, 3.3, 10.2], [11.8, 6.6, 11.8], "serr"),
        box("launch_pad", "pad", [2.6, 6.4, 2.6], [13.4, 8.2, 13.4], "receiver"),
        box("chevron_glow", "led", [5.2, 8.1, 5.2], [10.8, 8.6, 10.8], "tritium"),
    ]


def build_riot_shield(reflect: bool = False):
    """Ballistic riot / mirror-deflector shield w/ reinforced frame & armored viewport."""
    return [
        box("shield_lower", "body", [3.6, 1.4, 7.1], [12.4, 9.2, 8.9], "receiver"),
        box("shield_top", "body", [3.6, 11.8, 7.1], [12.4, 14.6, 8.9], "receiver"),
        box("side_l", "frame", [3.4, 8.8, 7.0], [5.0, 12.2, 9.0], "poly"),
        box("side_r", "frame", [11.0, 8.8, 7.0], [12.6, 12.2, 9.0], "poly"),
        box("viewport", "lens", [4.9, 9.1, 7.5], [11.1, 11.9, 8.5], "tritium" if reflect else "lens"),
        box("ram_rib_1", "trim", [4.4, 4.2, 6.7], [11.6, 5.2, 7.2], "slide" if reflect else "barrel"),
        box("ram_rib_2", "trim", [4.4, 6.8, 6.7], [11.6, 7.8, 7.2], "slide" if reflect else "barrel"),
        box("grip_back", "grip", [6.8, 5.6, 8.9], [9.2, 9.4, 10.6], "carbon"),
    ]


def build_tactical_boot(mode: str = "stealth"):
    """3D Tactical combat boot (stealth padded sole / spring heel / cryo ice blade)."""
    e = [
        box("boot_sole", "sole", [5.6, 2.8, 3.6], [10.4, 4.4, 11.8], "poly"),
        box("toe_cap", "body", [5.8, 4.2, 3.7], [10.2, 6.8, 7.8], "receiver"),
        box("ankle_cuff", "body", [6.0, 4.2, 7.6], [10.0, 12.0, 11.6], "receiver"),
        box("lace_collar", "trim", [6.2, 7.0, 7.1], [9.8, 11.6, 7.9], "rail"),
    ]
    if mode == "spring":
        e.append(box("heel_spring", "spring", [6.2, 0.8, 8.2], [9.8, 2.9, 11.4], "tritium"))
        e.append(box("fore_spring", "spring", [6.2, 1.0, 4.0], [9.8, 2.9, 6.4], "brass"))
    elif mode == "skate":
        e.append(box("skate_stanchion_f", "blade", [7.6, 1.8, 4.6], [8.4, 3.0, 6.0], "chamber"))
        e.append(box("skate_stanchion_b", "blade", [7.6, 1.8, 9.4], [8.4, 3.0, 10.8], "chamber"))
        e.append(box("ice_blade", "blade", [7.7, 0.6, 3.0], [8.3, 1.9, 12.4], "slide"))
    else:
        e.append(box("silent_pad", "trim", [5.4, 2.1, 3.4], [10.6, 2.9, 12.0], "carbon"))
    return e


def build_crate_trap(tier: int = 1):
    """Distinct 3D loot crate trap w/ reinforced corners & latch lock."""
    badge = "brass" if tier >= 3 else ("slide" if tier == 2 else "rail")
    return [
        box("crate_body", "body", [3.0, 2.6, 3.6], [13.0, 11.0, 12.4], "receiver"),
        box("crate_lid", "lid", [2.7, 10.6, 3.3], [13.3, 12.6, 12.7], "accent"),
        box("rib_l", "trim", [2.8, 2.5, 3.5], [4.1, 12.7, 12.5], "poly"),
        box("rib_r", "trim", [11.9, 2.5, 3.5], [13.2, 12.7, 12.5], "poly"),
        box("lock_plate", "lock", [6.5, 8.6, 3.1], [9.5, 11.4, 3.7], badge),
        box("hazard_dot", "led", [7.3, 9.5, 2.95], [8.7, 10.5, 3.25], "laser"),
    ]


def build_totem_idol():
    """Sculpted golden tactical undying totem figurine w/ outstretched wings & glowing eyes."""
    return [
        box("torso", "body", [6.0, 2.0, 6.2], [10.0, 9.4, 9.8], "brass"),
        box("head", "head", [5.2, 9.3, 5.6], [10.8, 13.6, 10.4], "brass"),
        box("wing_l", "wings", [2.4, 6.8, 6.8], [6.2, 9.6, 9.2], "brass"),
        box("wing_r", "wings", [9.8, 6.8, 6.8], [13.6, 9.6, 9.2], "brass"),
        box("eye_l", "eyes", [5.9, 10.8, 5.4], [7.2, 12.0, 5.9], "tritium"),
        box("eye_r", "eyes", [8.8, 10.8, 5.4], [10.1, 12.0, 5.9], "tritium"),
        box("chest_gem", "eyes", [7.0, 5.6, 5.9], [9.0, 7.6, 6.4], "tritium"),
    ]


def build_cloak():
    """Hooded stealth/phase cloak draped on tactical mannequin frame."""
    return [
        box("cloak_skirt", "cloak", [3.6, 1.6, 5.4], [12.4, 9.6, 10.6], "receiver"),
        box("shoulder_cape", "cloak", [2.8, 8.6, 5.0], [13.2, 11.4, 11.0], "rail"),
        box("hood_shell", "hood", [5.4, 11.2, 5.4], [10.6, 14.8, 10.8], "receiver"),
        box("hood_shadow", "hood", [6.1, 11.6, 5.1], [9.9, 14.2, 6.2], "poly"),
        box("trim_runes", "led", [7.2, 4.0, 5.2], [8.8, 9.0, 5.6], "tritium"),
    ]


def build_chute_pack(group: bool = False):
    """Tactical skydiving re-deploy parachute pack w/ harness straps & beacon."""
    e = [
        box("pack_main", "body", [4.4, 2.8, 5.4], [11.6, 12.2, 10.6], "receiver"),
        box("reserve_chute", "body", [4.8, 2.2, 4.6], [11.2, 6.2, 5.8], "accent"),
        box("strap_l", "strap", [4.6, 2.4, 10.4], [6.0, 12.0, 11.6], "poly"),
        box("strap_r", "strap", [10.0, 2.4, 10.4], [11.4, 12.0, 11.6], "poly"),
        box("ripcord", "handle", [11.2, 7.6, 6.8], [12.6, 9.4, 8.6], "laser"),
        box("beacon", "led", [7.1, 12.1, 7.1], [8.9, 13.4, 8.9], "tritium"),
    ]
    if group:
        e.append(box("side_pod_l", "pod", [3.1, 5.4, 6.4], [4.5, 10.8, 9.6], "rail"))
        e.append(box("side_pod_r", "pod", [11.5, 5.4, 6.4], [12.9, 10.8, 9.6], "rail"))
    return e


def build_chrono_puck(plus: bool = False):
    """Chrono-anchor / spatial swapper disc puck w/ glowing telemetry core."""
    e = [
        box("puck_base", "body", [4.2, 3.0, 4.2], [11.8, 5.6, 11.8], "receiver"),
        box("puck_bevel", "trim", [5.0, 5.5, 5.0], [11.0, 6.8, 11.0], "chamber"),
        box("chrono_core", "core", [6.2, 6.6, 6.2], [9.8, 8.8, 9.8], "tritium"),
        box("fin_1", "fins", [3.6, 3.6, 7.2], [4.6, 6.6, 8.8], "brass"),
        box("fin_2", "fins", [11.4, 3.6, 7.2], [12.4, 6.6, 8.8], "brass"),
    ]
    if plus:
        e.append(box("orbit_halo", "halo", [4.4, 9.4, 4.4], [11.6, 10.6, 11.6], "tritium"))
    return e


def build_beacon_pod():
    """Compact tactical projector/beacon/signal pod w/ rotating strobe dome."""
    return [
        box("pod_base", "body", [4.6, 2.2, 4.6], [11.4, 5.4, 11.4], "poly"),
        box("pod_collar", "trim", [5.2, 5.3, 5.2], [10.8, 7.8, 10.8], "receiver"),
        box("emitter_dome", "led", [5.8, 7.7, 5.8], [10.2, 11.6, 10.2], "tritium"),
        box("cage_l", "trim", [4.8, 7.6, 7.4], [5.7, 12.0, 8.6], "slide"),
        box("cage_r", "trim", [10.3, 7.6, 7.4], [11.2, 12.0, 8.6], "slide"),
        box("cage_top", "trim", [5.0, 11.7, 7.3], [11.0, 12.5, 8.7], "slide"),
    ]


def build_hex_emitter():
    """Shield bubble / phase tunnel energy emitter pylon."""
    return [
        box("emit_foot", "base", [4.8, 2.0, 4.8], [11.2, 3.8, 11.2], "chamber"),
        box("emit_col", "body", [5.8, 3.8, 5.8], [10.2, 10.2, 10.2], "receiver"),
        box("shield_orb", "led", [5.0, 9.8, 5.0], [11.0, 14.2, 11.0], "tritium"),
        box("fin_l", "trim", [4.2, 5.4, 7.2], [5.9, 10.8, 8.8], "slide"),
        box("fin_r", "trim", [10.1, 5.4, 7.2], [11.8, 10.8, 8.8], "slide"),
    ]


def build_grapple_tool():
    """Folding 3-prong grappling hook claw + tactical winch drum."""
    return [
        box("shaft", "body", [7.1, 1.8, 7.1], [8.9, 11.8, 8.9], "chamber"),
        box("rope_drum", "rope", [6.2, 3.2, 6.2], [9.8, 6.4, 9.8], "brass"),
        box("claw_n", "claw", [7.3, 9.2, 3.4], [8.7, 12.2, 7.4], "slide", ("x", 45), [8.0, 11.4, 7.2]),
        box("claw_w", "claw", [3.4, 9.2, 7.3], [7.4, 12.2, 8.7], "slide", ("z", -45), [7.2, 11.4, 8.0]),
        box("claw_e", "claw", [8.6, 9.2, 7.3], [12.6, 12.2, 8.7], "slide", ("z", 45), [8.8, 11.4, 8.0]),
        box("hook_eye", "trim", [7.0, 0.8, 7.0], [9.0, 2.0, 9.0], "brass"),
    ]


def build_periscope():
    """Brass/polymer articulated optical periscope tube."""
    return [
        box("bot_lens_housing", "body", [6.6, 2.2, 4.4], [9.4, 4.8, 9.2], "receiver"),
        box("bot_lens", "lens", [7.0, 2.6, 4.1], [9.0, 4.4, 4.6], "lens"),
        box("stalk", "tube", [6.9, 4.8, 6.9], [9.1, 12.2, 9.1], "brass"),
        box("top_hood", "body", [6.6, 11.8, 3.8], [9.4, 14.4, 9.2], "receiver"),
        box("top_lens", "lens", [7.0, 12.2, 3.5], [9.0, 14.0, 4.0], "tritium"),
    ]


def build_specimen_jar():
    """Translucent glass containment jar w/ dark tactical bug figure inside."""
    return [
        box("jar_glass", "glass", [5.0, 2.0, 5.0], [11.0, 11.2, 11.0], "lens"),
        box("bug_body", "bug", [6.8, 4.2, 6.0], [9.2, 6.0, 10.0], "barrel"),
        box("bug_legs", "bug", [5.8, 3.6, 6.8], [10.2, 4.8, 9.2], "poly"),
        box("jar_lid", "cap", [4.8, 11.0, 4.8], [11.2, 13.0, 11.2], "brass"),
    ]


def build_shrine_box():
    """Cursed katana domain expansion shrine torii/seal artifact."""
    return [
        box("seal_pedestal", "base", [3.8, 1.8, 5.4], [12.2, 4.2, 10.6], "poly"),
        box("pillar_l", "pillars", [4.4, 4.2, 6.8], [6.0, 12.2, 9.2], "laser"),
        box("pillar_r", "pillars", [10.0, 4.2, 6.8], [11.6, 12.2, 9.2], "laser"),
        box("lintel_low", "top", [3.6, 9.8, 6.5], [12.4, 11.0, 9.5], "poly"),
        box("lintel_top", "top", [2.6, 12.0, 6.2], [13.4, 13.6, 9.8], "laser"),
        box("talisman", "seal", [7.2, 5.6, 7.4], [8.8, 9.8, 8.6], "tritium"),
    ]


def build_mask_module():
    """Dual-tone tactical Friend-or-Foe deception mask."""
    return [
        box("mask_left", "mask", [4.2, 3.2, 6.2], [8.0, 12.6, 9.4], "receiver"),
        box("mask_right", "mask", [8.0, 3.2, 6.2], [11.8, 12.6, 9.4], "redmark"),
        box("eye_slot_l", "eye", [5.0, 8.2, 5.9], [7.2, 9.8, 6.4], "tritium"),
        box("eye_slot_r", "eye", [8.8, 8.2, 5.9], [11.0, 9.8, 6.4], "laser"),
        box("mouth_grill", "trim", [5.8, 4.4, 5.9], [10.2, 6.2, 6.5], "serr"),
    ]


def build_signal_baton():
    """Traffic-command 3-lens signal baton (Red-Yellow-Green)."""
    return [
        box("baton_grip", "grip", [7.0, 1.2, 7.0], [9.0, 5.4, 9.0], "carbon"),
        box("housing", "body", [6.3, 5.4, 6.3], [9.7, 14.2, 9.7], "poly"),
        box("light_green", "led", [6.6, 6.2, 5.9], [9.4, 8.0, 10.1], "tritium"),
        box("light_amber", "led", [6.6, 8.9, 5.9], [9.4, 10.7, 10.1], "brass"),
        box("light_red", "led", [6.6, 11.6, 5.9], [9.4, 13.4, 10.1], "laser"),
    ]


def build_weight_trap():
    """Heavy cast-iron gravity / gun-ballast clamp weight."""
    return [
        box("weight_block", "body", [4.2, 2.2, 5.0], [11.8, 9.2, 11.0], "chamber"),
        box("handle_l", "handle", [5.4, 9.2, 7.2], [6.6, 12.2, 8.8], "chamber"),
        box("handle_r", "handle", [9.4, 9.2, 7.2], [10.6, 12.2, 8.8], "chamber"),
        box("handle_bar", "handle", [5.4, 11.8, 7.1], [10.6, 13.2, 8.9], "barrel"),
        box("warn_stripe", "trim", [4.1, 4.8, 4.9], [11.9, 6.4, 11.1], "brass"),
    ]


def build_thruster_pack():
    """Dual-nozzle compressed gas dash booster."""
    return [
        box("tank_l", "tank", [4.6, 3.2, 6.2], [7.6, 12.2, 9.8], "receiver"),
        box("tank_r", "tank", [8.4, 3.2, 6.2], [11.4, 12.2, 9.8], "receiver"),
        box("manifold", "trim", [5.0, 8.4, 6.6], [11.0, 10.4, 9.4], "chamber"),
        box("nozzle_l", "noz", [5.0, 1.8, 6.6], [7.2, 3.4, 9.4], "tritium"),
        box("nozzle_r", "noz", [8.8, 1.8, 6.6], [11.0, 3.4, 9.4], "tritium"),
    ]


def build_spool_reel():
    """Hi-vis pink tactical cord spool w/ central hub."""
    return [
        box("flange_bot", "spool", [4.2, 3.2, 4.2], [11.8, 4.4, 11.8], "poly"),
        box("cord_wrap", "cord", [4.8, 4.4, 4.8], [11.2, 9.6, 11.2], "receiver"),
        box("flange_top", "spool", [4.2, 9.6, 4.2], [11.8, 10.8, 11.8], "poly"),
        box("hub_axis", "trim", [6.8, 2.2, 6.8], [9.2, 11.8, 9.2], "slide"),
        box("cord_tail", "cord", [10.6, 5.6, 7.4], [13.2, 7.2, 8.6], "tritium"),
    ]


def build_keypad_trap():
    """Shorted spill-alert tactical keypad module."""
    return [
        box("board", "body", [3.0, 2.6, 5.4], [13.0, 4.4, 10.6], "receiver"),
        box("keys_a", "keys", [3.8, 4.3, 6.2], [12.2, 5.2, 7.6], "serr"),
        box("keys_b", "keys", [3.8, 4.3, 8.4], [12.2, 5.2, 9.8], "serr"),
        box("spill_puddle", "water", [5.6, 4.5, 6.0], [10.8, 5.4, 10.2], "lens"),
        box("spark_led", "led", [9.4, 4.5, 5.6], [11.6, 5.6, 6.8], "tritium"),
    ]


def build_headstone():
    """Tactical memorial dog-tag gravestone for Fake Corpse."""
    return [
        box("plinth", "base", [3.8, 1.8, 5.4], [12.2, 3.8, 10.6], "poly"),
        box("slab", "stone", [4.6, 3.8, 6.4], [11.4, 12.4, 9.6], "receiver"),
        box("arch_top", "stone", [5.4, 12.2, 6.6], [10.6, 13.8, 9.4], "receiver"),
        box("dogtag", "tag", [6.8, 7.2, 6.0], [9.2, 10.4, 6.6], "slide"),
    ]


def build_rope_ladder():
    """Task 10: Tactical Deployable Rope Ladder (folding 3-prong grapple + braided rope coils + wooden/composite rungs)."""
    return [
        box("coil_bottom", "rope", [5.4, 2.0, 5.4], [10.6, 5.6, 10.6], "copper"),
        box("rung_1", "rung", [3.8, 3.0, 7.2], [12.2, 4.2, 8.8], "accent"),
        box("rung_2", "rung", [3.8, 6.0, 7.2], [12.2, 7.2, 8.8], "accent"),
        box("rung_3", "rung", [3.8, 9.0, 7.2], [12.2, 10.2, 8.8], "accent"),
        box("rope_l", "rope", [4.6, 2.8, 7.4], [5.4, 11.2, 8.6], "copper"),
        box("rope_r", "rope", [10.6, 2.8, 7.4], [11.4, 11.2, 8.6], "copper"),
        box("hook_shaft", "hook", [7.2, 9.8, 7.2], [8.8, 13.8, 8.8], "barrel"),
        box("prong_l", "hook", [4.4, 12.6, 7.4], [7.6, 14.0, 8.6], "slide", ("z", 22.5), [7.6, 13.4, 8.0]),
        box("prong_r", "hook", [8.4, 12.6, 7.4], [11.6, 14.0, 8.6], "slide", ("z", -22.5), [8.4, 13.4, 8.0]),
        box("prong_f", "hook", [7.4, 12.6, 4.4], [8.6, 14.0, 7.6], "slide", ("x", -22.5), [8.0, 13.4, 7.6]),
    ]


# ── Registry Mapping ALL 103 SpecialType IDs ─────────────────────────────────────────────────────

def hex_rgb(val: int) -> tuple[int, int, int]:
    return ((val >> 16) & 0xFF, (val >> 8) & 0xFF, val & 0xFF)


def build_special_registry() -> list[tuple[str, list[dict], tuple[int, int, int], tuple[int, int, int], tuple[int, int, int]]]:
    """Return list of (item_id, elements, primary_rgb, secondary_rgb, glow_rgb) for all 103 SpecialTypes."""
    def entry(item_id, specs, primary, secondary, glow=(72, 224, 255)):
        return (item_id, specs, primary, secondary, glow)

    return [
        entry("blind_orb",            build_orb_core(False),         (36, 38, 46),    (72, 48, 108),  (160, 72, 235)),
        entry("adrenaline",           build_syringe(),               (204, 48, 48),   (48, 52, 60),   (255, 64, 52)),
        entry("invis_cloak",          build_cloak(),                 (116, 126, 184), (72, 82, 132),  (160, 210, 255)),
        entry("spring_shoes",         build_tactical_boot("spring"), (62, 142, 68),   (42, 46, 52),   (84, 240, 110)),
        entry("enemy_scanner_basic",  build_scanner_unit(1),         (52, 132, 198),  (42, 46, 54),   (64, 210, 255)),
        entry("enemy_scanner",        build_scanner_unit(2),         (38, 108, 194),  (42, 46, 54),   (56, 224, 255)),
        entry("enemy_scanner_plus",   build_scanner_unit(3),         (28, 82, 178),   (36, 40, 48),   (92, 245, 255)),
        entry("snow_wall",            build_canister_device("prism"),(206, 228, 245), (124, 178, 216),(164, 238, 255)),
        entry("knockback_shield",     build_riot_shield(False),      (112, 84, 58),   (46, 48, 54),   (220, 160, 72)),
        entry("wind_bomb",            build_turbine_orb(),           (132, 206, 214), (62, 112, 128), (156, 248, 255)),
        entry("fake_crate_low",       build_crate_trap(1),           (136, 94, 56),   (76, 54, 34),   (225, 96, 42)),
        entry("fake_crate_mid",       build_crate_trap(2),           (108, 122, 136), (58, 66, 76),   (235, 110, 48)),
        entry("fake_crate_high",      build_crate_trap(3),           (196, 152, 48),  (92, 72, 34),   (255, 76, 42)),
        entry("recon_mine",           build_landmine(),              (52, 106, 196),  (44, 48, 56),   (64, 210, 255)),
        entry("land_mine",            build_landmine(),              (96, 68, 42),    (58, 48, 36),   (255, 68, 44)),
        entry("fire_mine",            build_landmine(),              (198, 82, 38),   (54, 44, 40),   (255, 132, 36)),
        entry("shock_mine",           build_landmine(),              (186, 192, 204), (68, 72, 82),   (112, 220, 255)),
        entry("flare_gun",            build_flare_gun(),             (212, 54, 48),   (44, 46, 52),   (255, 96, 48)),
        entry("blast_scanner_basic",  build_scanner_unit(1),         (196, 138, 52),  (46, 44, 42),   (255, 178, 52)),
        entry("blast_scanner",        build_scanner_unit(2),         (198, 112, 36),  (46, 44, 42),   (255, 148, 36)),
        entry("blast_scanner_plus",   build_scanner_unit(3),         (176, 74, 24),   (42, 40, 42),   (255, 108, 28)),
        entry("smoke_burst",          build_canister_device("vent"), (126, 132, 140), (68, 72, 78),   (186, 224, 240)),
        entry("totem",                build_totem_idol(),            (218, 178, 52),  (168, 128, 34), (56, 255, 120)),
        entry("shield_bubble",        build_hex_emitter(),           (86, 168, 232),  (48, 82, 124),  (96, 232, 255)),
        entry("warp_pearl",           build_orb_core(True),          (34, 142, 118),  (24, 78, 74),   (76, 248, 198)),
        entry("silent_boots",         build_tactical_boot("stealth"),(62, 66, 92),    (36, 38, 48),   (126, 168, 255)),
        entry("gas_grenade",          build_canister_device("vent"), (96, 164, 44),   (46, 58, 38),   (156, 245, 56)),
        entry("first_aid_shot",       build_syringe(),               (224, 228, 236), (198, 44, 44),  (64, 236, 255)),
        entry("armor_repair",         build_armor_plate(False),      (88, 116, 146),  (48, 56, 68),   (88, 196, 255)),
        entry("armor_repair_plus",    build_armor_plate(True),       (56, 92, 176),   (38, 48, 72),   (72, 240, 255)),
        entry("zone_shelter",         build_hard_case(),             (132, 196, 142), (56, 78, 62),   (124, 255, 152)),
        entry("radar_pulse",          build_scanner_unit(3),         (52, 186, 132),  (38, 54, 48),   (82, 255, 182)),
        entry("decoy",                build_beacon_pod(),            (132, 136, 212), (48, 52, 74),   (148, 178, 255)),
        entry("brainwash",            build_jammer_box(),            (164, 56, 172),  (58, 38, 64),   (236, 92, 248)),
        entry("root_orb",             build_orb_core(True),          (72, 186, 146),  (38, 78, 66),   (92, 255, 196)),
        entry("fire_drill",           build_breach_drill(),          (208, 96, 34),   (56, 48, 44),   (255, 136, 42)),
        entry("recall",               build_chrono_puck(False),      (58, 164, 216),  (42, 62, 78),   (86, 228, 255)),
        entry("gambler_rod",          build_fishing_rod(False),      (176, 136, 56),  (68, 54, 34),   (248, 206, 86)),
        entry("recall_plus",          build_chrono_puck(True),       (38, 114, 216),  (34, 48, 78),   (82, 198, 255)),
        entry("gambler_rod_plus",     build_fishing_rod(True),       (162, 38, 38),   (52, 28, 28),   (255, 72, 72)),
        entry("thor_hammer",          build_war_hammer(False),       (108, 136, 218), (52, 58, 82),   (132, 210, 255)),
        entry("thor_hammer_plus",     build_war_hammer(True),        (64, 92, 224),   (38, 44, 86),   (112, 236, 255)),
        entry("reskydive",            build_chute_pack(False),       (82, 148, 196),  (44, 58, 72),   (112, 216, 255)),
        entry("reskydive_group",      build_chute_pack(True),        (52, 126, 174),  (40, 52, 68),   (92, 208, 255)),
        entry("reskydive_target",     build_chute_pack(True),        (38, 98, 148),   (36, 46, 62),   (255, 112, 72)),
        entry("look_up_one",          build_periscope(),             (204, 176, 78),  (82, 72, 42),   (255, 224, 96)),
        entry("look_up_all",          build_periscope(),             (196, 152, 48),  (74, 58, 34),   (255, 192, 64)),
        entry("cockroach",            build_specimen_jar(),          (108, 66, 38),   (64, 44, 28),   (196, 142, 76)),
        entry("domain_expansion",     build_shrine_box(),            (102, 46, 164),  (46, 32, 68),   (186, 86, 255)),
        entry("friend_or_foe",        build_mask_module(),           (178, 74, 112),  (58, 44, 58),   (248, 112, 176)),
        entry("paranoia",             build_beacon_pod(),            (156, 34, 62),   (54, 28, 38),   (255, 58, 88)),
        entry("red_light",            build_signal_baton(),          (198, 88, 36),   (44, 46, 52),   (76, 245, 92)),
        entry("magnet_grenade",       build_turbine_orb(),           (48, 138, 216),  (42, 56, 82),   (92, 216, 255)),
        entry("misfire_curse",        build_jammer_box(),            (204, 72, 34),   (58, 38, 34),   (255, 112, 44)),
        entry("crude_swapper",        build_chrono_puck(False),      (62, 168, 184),  (44, 62, 68),   (108, 238, 248)),
        entry("space_swapper",        build_chrono_puck(True),       (44, 116, 206),  (38, 52, 78),   (86, 204, 255)),
        entry("ice_skates",           build_tactical_boot("skate"),  (112, 196, 232), (56, 82, 98),   (168, 244, 255)),
        entry("ice_skates_all",       build_tactical_boot("skate"),  (76, 158, 216),  (48, 68, 92),   (142, 232, 255)),
        entry("hud_jammer",           build_jammer_box(),            (76, 80, 94),    (38, 40, 48),   (255, 76, 76)),
        entry("overheat_curse",       build_energy_can(),            (208, 108, 36),  (62, 40, 32),   (255, 136, 42)),
        entry("ethereal",             build_cloak(),                 (146, 192, 232), (76, 104, 128), (186, 238, 255)),
        entry("mimic",                build_crate_trap(2),           (166, 126, 58),  (82, 64, 38),   (112, 224, 136)),
        entry("high_sensitivity",     build_energy_can(),            (218, 86, 142),  (58, 38, 52),   (255, 124, 192)),
        entry("floor_look",           build_weight_trap(),           (126, 98, 72),   (56, 48, 40),   (216, 164, 96)),
        entry("stink_bomb",           build_canister_device("vent"), (126, 128, 36),  (58, 58, 32),   (186, 208, 48)),
        entry("giant_form",           build_pill_bottle(),           (204, 112, 44),  (68, 48, 36),   (255, 162, 56)),
        entry("shrink_form",          build_pill_bottle(),           (108, 196, 84),  (48, 68, 44),   (146, 248, 112)),
        entry("snow_storm",           build_canister_device("prism"),(196, 216, 236), (112, 148, 178),(216, 245, 255)),
        entry("dragon_bomb",          build_canister_device("vent"), (138, 56, 198),  (58, 34, 72),   (208, 92, 255)),
        entry("dash",                 build_thruster_pack(),         (58, 194, 224),  (42, 62, 74),   (108, 244, 255)),
        entry("bomb_pack",            build_c4_satchel(),            (78, 92, 50),    (44, 48, 38),   (255, 68, 48)),
        entry("slow_ball",            build_orb_core(False),         (96, 126, 156),  (48, 62, 78),   (136, 198, 248)),
        entry("grapple_hook",         build_grapple_tool(),          (134, 140, 150), (54, 58, 66),   (92, 218, 255)),
        entry("aimbot",               build_visor_goggles(),         (212, 46, 46),   (44, 38, 42),   (255, 58, 58)),
        entry("shoelace",             build_spool_reel(),            (218, 64, 168),  (64, 38, 56),   (255, 112, 216)),
        entry("acid_rain",            build_canister_device("vent"), (112, 196, 36),  (48, 68, 32),   (156, 255, 56)),
        entry("server_lag",           build_jammer_box(),            (102, 110, 126), (48, 52, 62),   (248, 186, 62)),
        entry("big_head",             build_pill_bottle(),           (214, 152, 108), (68, 54, 44),   (255, 196, 136)),
        entry("keyboard_wet",         build_keypad_trap(),           (86, 142, 188),  (44, 58, 74),   (112, 216, 255)),
        entry("go_to_sleep",          build_syringe(),               (52, 38, 86),    (32, 26, 46),   (138, 108, 248)),
        entry("sonic_bomb",           build_turbine_orb(),           (166, 172, 224), (58, 62, 86),   (198, 216, 255)),
        entry("blind_sniper",         build_jammer_box(),            (126, 130, 136), (48, 50, 54),   (232, 92, 92)),
        entry("heavy_gun",            build_weight_trap(),           (96, 98, 104),   (46, 48, 52),   (224, 158, 62)),
        entry("empty_mag",            build_c4_satchel(),            (156, 128, 84),  (58, 50, 38),   (255, 172, 64)),
        entry("updraft",              build_turbine_orb(),           (112, 198, 204), (52, 84, 88),   (148, 255, 248)),
        entry("quick_cement",         build_canister_device("prism"),(128, 132, 136), (68, 70, 74),   (216, 220, 226)),
        entry("spring_pad",           build_jump_pad(),              (86, 196, 86),   (44, 68, 44),   (126, 255, 112)),
        entry("freeze_bomb",          build_orb_core(True),          (112, 168, 228), (52, 74, 104),  (164, 232, 255)),
        entry("fake_sound",           build_speaker_box(),           (182, 138, 84),  (64, 52, 38),   (248, 196, 96)),
        entry("black_hole",           build_orb_core(True),          (44, 34, 58),    (28, 22, 36),   (178, 76, 255)),
        entry("fire_wall",            build_canister_device("vent"), (216, 88, 22),   (64, 38, 28),   (255, 132, 32)),
        entry("phase_tunnel",         build_hex_emitter(),           (112, 84, 168),  (48, 38, 74),   (186, 132, 255)),
        entry("static_coil",          build_static_coil(),           (62, 164, 216),  (42, 62, 82),   (96, 238, 255)),
        entry("reflect_shield",       build_riot_shield(True),       (92, 174, 228),  (48, 72, 98),   (136, 240, 255)),
        entry("fake_corpse",          build_headstone(),             (114, 88, 88),   (54, 44, 44),   (216, 112, 112)),
        entry("xray",                 build_visor_goggles(),         (196, 202, 212), (62, 68, 76),   (112, 248, 255)),
        entry("flash_tripwire",       build_tripwire_kit(),          (216, 62, 58),   (54, 38, 38),   (255, 228, 148)),
        entry("chicken_strike",       build_beacon_pod(),            (226, 208, 162), (178, 84, 48),  (255, 112, 56)),
        entry("fake_flare",           build_flare_gun(),             (212, 54, 48),   (44, 46, 52),   (255, 96, 48)),
        entry("view_swap",            build_visor_goggles(),         (112, 142, 224), (48, 56, 82),   (168, 198, 255)),
        entry("drone",                build_recon_drone(),           (86, 142, 88),   (42, 48, 44),   (96, 255, 128)),
        entry("quake_tripwire",       build_tripwire_kit(),          (142, 98, 216),  (48, 38, 72),   (198, 136, 255)),
        entry("root_tripwire",        build_tripwire_kit(),          (72, 198, 156),  (38, 68, 58),   (112, 255, 206)),
    ]
