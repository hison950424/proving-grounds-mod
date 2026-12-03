# 檔案: make_special_icons.py
# 目的: 產生特殊物品（第四份計畫書）的 16x16 占位貼圖，以及特殊物品欄的提示圖示 slot_special。
#       每種物品依「類型」用一個形狀（珠子、偵測器、地雷、箱子、針筒…），再用 SpecialType 裡的主色上色。
#       之後有正式美術時，直接覆蓋 src/main/resources/assets/provinggrounds/textures/item/<id>.png 即可。
# 用法: python tools/make_special_icons.py
import os, re, struct, zlib

ROOT = os.path.join(os.path.dirname(__file__), "..", "src", "main")
OUT = os.path.join(ROOT, "resources", "assets", "provinggrounds", "textures", "item")
GUI = os.path.join(ROOT, "resources", "assets", "provinggrounds", "textures", "gui")

# 形狀：# = 主色、o = 深色外框、+ = 亮部、w = 白、k = 黑、. = 透明
SHAPES = {
"orb": """
................
.....oooooo.....
...oo######oo...
..o####++###o...
..o###++####o...
.o###++######o..
.o###+#######o..
.o###########o..
.o###########o..
.o###########o..
..o#########o...
..o#########o...
...oo#####oo....
.....ooooo......
................
................""",
"scanner": """
................
...oooooooooo...
...o########o...
...o#kkkkkk#o...
...o#kwkkkk#o...
...o#kkkk+k#o...
...o#kkkkkk#o...
...o########o...
...o#w#w#w##o...
...o########o...
...o#w#w#w##o...
...o########o...
...oooooooooo...
.....o....o.....
................
................""",
"mine": """
................
................
................
................
.......oo.......
......o++o......
......o##o......
...oooooooooo...
..o##########o..
.o####++######o.
.o############o.
..o##########o..
...oooooooooo...
................
................
................""",
"crate": """
................
................
..oooooooooooo..
..o##########o..
..o#oooooooo#o..
..o##########o..
..o#o######o#o..
..o##o####o##o..
..o###o##o###o..
..o####oo####o..
..o###o##o###o..
..o##########o..
..oooooooooooo..
................
................
................""",
"syringe": """
................
.............ok.
............ok..
...........oo...
..........o+o...
.........o##o...
........o##o....
.......o##o.....
......o##o......
.....o##o.......
....oooo........
...oo.o.........
..o.............
.o..............
................
................""",
"boots": """
................
................
....oooo........
....o##o........
....o##o........
....o##o........
....o##o........
....o##o........
....o##ooooo....
...o#########o..
...o##++######o.
...o##########o.
...oooooooooooo.
....w..w..w.....
................
................""",
"cloak": """
................
......oooo......
.....o####o.....
.....o#kk#o.....
....o##kk##o....
....o######o....
...o###++###o...
...o###+####o...
..o##########o..
..o##########o..
.o############o.
.o############o.
.oo#oo#oo#oo#oo.
................
................
................""",
"shield": """
................
..oooooooooooo..
..o##########o..
..o##++######o..
..o#+####ww##o..
..o#####wwww#o..
..o######ww##o..
..o##########o..
...o########o...
...o########o...
....o######o....
.....o####o.....
......o##o......
.......oo.......
................
................""",
"totem": """
................
.....oooooo.....
....o######o....
....o#kk#kk#o...
....o######o....
....o#kkkk#o....
..ooo######ooo..
.o###########o..
..ooo######ooo..
....o######o....
....o##++##o....
....o######o....
.....o####o.....
......oooo......
................
................""",
"snow": """
................
.......o........
....o..o..o.....
.....o.o.o......
......ooo.......
..o..o###o..o...
...oo#+#+#oo....
.oooo#####oooo..
...oo#+#+#oo....
..o..o###o..o...
......ooo.......
.....o.o.o......
....o..o..o.....
.......o........
................
................""",
"gun": """
................
................
................
..ooooooooooooo.
..o#++########o.
..o###########o.
..ooooo##ooooo..
......o##o......
......o##o......
.....o###o......
.....o##o.......
.....oooo.......
................
................
................
................""",
"kit": """
................
................
...oooooooooo...
...o########o...
..oooooooooooo..
..o##########o..
..o####ww####o..
..o####ww####o..
..o##wwwwww##o..
..o##wwwwww##o..
..o####ww####o..
..o####ww####o..
..oooooooooooo..
................
................
................""",
"ring": """
................
.....oooooo.....
...oo######oo...
..o##oooooo##o..
..o#o......o#o..
.o#o........o#o.
.o#o...++...o#o.
.o#o..+##+..o#o.
.o#o...++...o#o.
.o#o........o#o.
..o#o......o#o..
..o##oooooo##o..
...oo######oo...
.....oooooo.....
................
................""",
"person": """
................
......oooo......
.....o####o.....
.....o####o.....
......oooo......
....oo####oo....
...o########o...
...o#o####o#o...
...o#o####o#o...
.....o####o.....
.....o#oo#o.....
.....o#oo#o.....
.....o#oo#o.....
.....oo..oo.....
................
................""",
"star": """
................
.......oo.......
.......oo.......
......o##o......
......o##o......
.oooooo##oooooo.
..o##########o..
...o########o...
....o######o....
....o##oo##o....
...o##o..o##o...
...o#o....o#o...
..oo........oo..
................
................
................""",
"drill": """
................
................
..........oo....
.........o++o...
........o+##o...
.......o###o....
......o###o.....
.....o###o......
....okk#o.......
...okkkko.......
..okkkko........
.okkkko.........
.okkko..........
..ooo...........
................
................""",
"rod": """
................
.............oo.
............o+o.
...........o#o..
..........o#o.w.
.........o#o..w.
........o#o...w.
.......o#o....w.
......o#o.....w.
.....okko.....w.
....okko......w.
...okko.....oo#o
..okko......o##o
..ooo........oo.
................
................""",
"hammer": """
................
....oooooooo....
...o++######o...
...o+#######o...
...o########o...
...o########o...
....oooo#ooo....
.......okko.....
.......okko.....
.......okko.....
.......okko.....
.......okko.....
.......okko.....
.......o##o.....
........oo......
................""",
"clock": """
................
.....oooooo.....
...oo######oo...
..o###wwww###o..
..o##w#kk#w##o..
.o##w##kk##w##o.
.o##w##kk##w##o.
.o##w##kkkkw##o.
.o##w######w##o.
.o###w####w###o.
..o###wwww###o..
..o##########o..
...oo######oo...
.....oooooo.....
................
................""",
"brain": """
................
................
....oooooooo....
...o+#+##+##o...
..o##+##+##+#o..
..o#+##o##+##o..
..o##+#o#+##+o..
..o#+##o##+##o..
..o##+#o#+##+o..
...o###o###+o...
....ooo#oooo....
......o#o.......
......okko......
.....okkkko.....
.....oooooo.....
................""",
"chute": """
................
.....oooooo.....
...oo######oo...
..o##+####+##o..
.o###+####+###o.
.oooooooooooooo.
.w....w..w....w.
..w...w..w...w..
...w..w..w..w...
....w.w..w.w....
.....w.ww.w.....
......oooo......
......o##o......
......o##o......
.......oo.......
................""",
}

CATEGORY = {
    "blind_orb": "orb", "wind_bomb": "orb", "warp_pearl": "orb", "gas_grenade": "orb", "smoke_burst": "orb",
    "shield_bubble": "ring", "zone_shelter": "ring", "radar_pulse": "ring",
    "enemy_scanner_basic": "scanner", "enemy_scanner": "scanner", "enemy_scanner_plus": "scanner",
    "blast_scanner_basic": "scanner", "blast_scanner": "scanner", "blast_scanner_plus": "scanner",
    "recon_mine": "mine", "land_mine": "mine", "fire_mine": "mine", "shock_mine": "mine",
    "fake_crate_low": "crate", "fake_crate_mid": "crate", "fake_crate_high": "crate",
    "adrenaline": "syringe", "first_aid_shot": "syringe",
    "spring_shoes": "boots", "silent_boots": "boots",
    "invis_cloak": "cloak", "knockback_shield": "shield", "knockback_shield_held": "shield",
    "totem": "totem", "snow_wall": "snow", "flare_gun": "gun",
    "armor_repair": "kit", "armor_repair_plus": "kit", "decoy": "person",
    # 計畫書 6 E 章
    "brainwash": "brain", "root_orb": "orb", "fire_drill": "drill", "recall": "clock", "recall_plus": "clock",
    "gambler_rod": "rod", "gambler_rod_plus": "rod", "thor_hammer": "hammer", "thor_hammer_plus": "hammer",
    "reskydive": "chute", "reskydive_group": "chute", "reskydive_target": "chute",
    # 計畫書 9：17 種新特殊道具
    "look_up_one": "star", "look_up_all": "star", "cockroach": "mine",
    "domain_expansion": "ring", "friend_or_foe": "person", "paranoia": "brain",
    "red_light": "clock", "magnet_grenade": "orb", "misfire_curse": "gun",
    "crude_swapper": "ring", "space_swapper": "ring",
    "ice_skates": "boots", "ice_skates_all": "boots",
    "hud_jammer": "scanner", "overheat_curse": "drill",
    "ethereal": "cloak", "mimic": "crate",
    # v0.44.0 第七項
    "view_swap": "star",
    "drone": "scanner",
    # v0.44.0 第七項
    "fake_flare": "gun",
    # v0.44.0 第七項
    "chicken_strike": "person",
    # v0.44.0 第七項
    "flash_tripwire": "mine", "quake_tripwire": "mine", "root_tripwire": "mine",
    # v0.44.0 第七項
    "fake_corpse": "person",
    "xray": "scanner",
    # v0.44.0 第七項
    "fire_wall": "drill",
    "phase_tunnel": "cloak",
    "static_coil": "mine",
    "reflect_shield": "shield",
    # v0.44.0 第七項
    "updraft": "chute",
    "quick_cement": "crate",
    "spring_pad": "boots",
    "freeze_bomb": "orb",
    "fake_sound": "ring",
    "black_hole": "ring",
    # v0.44.0 第七項
    "big_head": "person",
    "keyboard_wet": "scanner",
    "go_to_sleep": "brain",
    "sonic_bomb": "orb",
    "blind_sniper": "scanner",
    "heavy_gun": "gun",
    "empty_mag": "kit",
    # v0.44.0 第七項
    "high_sensitivity": "brain",
    "floor_look": "star",
    "stink_bomb": "orb",
    "giant_form": "person",
    "shrink_form": "person",
    "snow_storm": "snow",
    "dragon_bomb": "orb",
    "dash": "boots",
    "bomb_pack": "mine",
    "slow_ball": "orb",
    "grapple_hook": "rod",
    "aimbot": "scanner",
    "shoelace": "ring",
    "acid_rain": "drill",
    "server_lag": "clock",
}


# ── 計畫書 H 一-2：專屬形狀（程式繪製；g = 16x16 的字元格，# 主色 o 外框 + 亮 w 白 k 黑） ──
def _new():
    return [["."] * 16 for _ in range(16)]

def _set(g, x, y, c):
    if 0 <= x < 16 and 0 <= y < 16: g[y][x] = c

def _rect(g, x0, y0, x1, y1, c):
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1): _set(g, x, y, c)

def _box(g, x0, y0, x1, y1, fill, edge="o"):
    _rect(g, x0, y0, x1, y1, edge); _rect(g, x0 + 1, y0 + 1, x1 - 1, y1 - 1, fill)

def _line(g, x0, y0, x1, y1, c):
    n = max(abs(x1 - x0), abs(y1 - y0), 1)
    for i in range(n + 1): _set(g, round(x0 + (x1 - x0) * i / n), round(y0 + (y1 - y0) * i / n), c)

def _disc(g, cx, cy, r, fill, edge="o"):
    for y in range(16):
        for x in range(16):
            d = (x - cx) ** 2 + (y - cy) ** 2
            if d <= r * r: _set(g, x, y, fill)
            if r * r - r * 1.6 < d <= r * r + 0.5: _set(g, x, y, edge)

def g_villager_chute():
    g = _new()
    _disc(g, 8, 4, 4, "#"); _rect(g, 4, 5, 12, 5, "o")
    _line(g, 4, 5, 6, 9, "w"); _line(g, 12, 5, 10, 9, "w"); _line(g, 8, 5, 8, 9, "w")
    _box(g, 5, 9, 10, 14, "#"); _rect(g, 6, 11, 7, 11, "k"); _rect(g, 8, 11, 9, 11, "k"); _rect(g, 7, 12, 8, 12, "o")
    _rect(g, 6, 8, 9, 8, "w")
    return g

def g_tripwire():
    g = _new()
    _disc(g, 3, 9, 2, "#"); _disc(g, 12, 9, 2, "#")
    _line(g, 5, 9, 10, 9, "w"); _set(g, 3, 9, "+"); _set(g, 12, 9, "+")
    _line(g, 7, 5, 8, 7, "+"); _line(g, 8, 5, 7, 7, "+"); _line(g, 2, 12, 2, 14, "o"); _line(g, 13, 12, 13, 14, "o")
    return g

def g_reload():
    g = _new()
    _box(g, 5, 2, 10, 13, "#"); _rect(g, 6, 4, 9, 4, "k"); _rect(g, 6, 6, 9, 6, "k"); _rect(g, 6, 8, 9, 8, "k")
    _line(g, 1, 6, 1, 10, "w"); _line(g, 1, 6, 3, 5, "w"); _line(g, 1, 6, 3, 7, "w")
    _line(g, 14, 5, 14, 9, "w"); _line(g, 14, 9, 12, 8, "w"); _line(g, 14, 9, 12, 10, "w")
    return g

def g_empty_mag():
    g = _new()
    _box(g, 5, 2, 10, 13, "#"); _line(g, 6, 3, 9, 12, "k"); _line(g, 9, 3, 6, 12, "k")
    return g

def g_ice():
    g = _new()
    for i in range(8): _line(g, 8, 1, 8 + (i - 3.5) * 0 + 0, 14, "#") if False else None
    _line(g, 8, 1, 8, 14, "+"); _line(g, 2, 8, 14, 8, "+"); _line(g, 3, 3, 13, 13, "#"); _line(g, 13, 3, 3, 13, "#")
    _disc(g, 8, 8, 2, "w", "#")
    _line(g, 8, 1, 6, 3, "#"); _line(g, 8, 1, 10, 3, "#"); _line(g, 8, 14, 6, 12, "#"); _line(g, 8, 14, 10, 12, "#")
    return g

def g_brick():
    g = _new()
    _rect(g, 1, 3, 14, 12, "o")
    for r, y in enumerate((4, 7, 10)):
        _rect(g, 2, y, 13, y + 1, "#")
        off = 0 if r % 2 == 0 else 3
        for x in (4 + off, 9 + off):
            if 2 <= x <= 13: _rect(g, x, y, x, y + 1, "o")
    _rect(g, 2, 4, 5, 4, "+")
    return g

def g_springpad():
    g = _new()
    _box(g, 1, 11, 14, 14, "#")
    for x in range(2, 14, 2): _set(g, x, 12, "k")
    _line(g, 5, 10, 10, 10, "w"); _line(g, 4, 9, 11, 9, "w"); _line(g, 5, 8, 10, 8, "w")
    _line(g, 8, 1, 8, 6, "+"); _line(g, 8, 1, 6, 3, "+"); _line(g, 8, 1, 10, 3, "+")
    return g

def g_tunnel():
    g = _new()
    _box(g, 1, 1, 14, 14, "#")
    _rect(g, 5, 5, 10, 10, ".")
    for x in range(5, 11, 2):
        _set(g, x, 5, "w"); _set(g, x, 10, "w")
    for y in range(5, 11, 2):
        _set(g, 5, y, "w"); _set(g, 10, y, "w")
    _line(g, 0, 7, 3, 7, "+"); _line(g, 12, 7, 15, 7, "+")
    return g

def g_firewall():
    g = _new()
    _rect(g, 0, 13, 15, 14, "o")
    for x, h in ((1, 6), (4, 10), (7, 8), (10, 11), (13, 7)):
        _rect(g, x, 13 - h, x + 1, 12, "#"); _rect(g, x, 13 - h + 3, x, 12, "+"); _set(g, x, 13 - h, "w")
    return g

def g_blackhole():
    g = _new()
    _disc(g, 8, 8, 6, "o", "#"); _disc(g, 8, 8, 3, "k", "o")
    _line(g, 1, 3, 4, 5, "w"); _line(g, 14, 12, 11, 10, "w"); _line(g, 3, 14, 5, 11, "w"); _line(g, 13, 2, 11, 5, "w")
    return g

def g_updraft():
    g = _new()
    for x in (3, 8, 12):
        _line(g, x, 14, x, 3, "#"); _line(g, x, 2, x - 2, 5, "+"); _line(g, x, 2, x + 2, 5, "+")
    return g

def g_coil():
    g = _new()
    _line(g, 8, 1, 4, 6, "+"); _line(g, 4, 6, 10, 8, "+"); _line(g, 10, 8, 6, 14, "+")
    _line(g, 9, 1, 5, 6, "w"); _line(g, 5, 6, 11, 8, "w"); _line(g, 11, 8, 7, 14, "w")
    _box(g, 1, 12, 14, 14, "#")
    return g

def g_bullettime():
    g = _new()
    _disc(g, 8, 8, 6, "#", "o"); _disc(g, 8, 8, 4, ".", "o")
    _rect(g, 2, 7, 9, 8, "w"); _rect(g, 10, 7, 12, 8, "+")
    return g

def g_fakesound():
    g = _new()
    _box(g, 2, 5, 5, 10, "#"); _line(g, 6, 4, 9, 2, "o"); _line(g, 6, 11, 9, 13, "o"); _rect(g, 6, 4, 6, 11, "o")
    for r in (3, 5, 7):
        _line(g, 9 + r // 2, 8 - r, 9 + r // 2 + 1, 8 - r + 1, "w"); _line(g, 9 + r // 2 + 1, 8 + r - 1, 9 + r // 2, 8 + r, "w")
        _line(g, 9 + r // 2 + 1, 8 - r + 1, 9 + r // 2 + 1, 8 + r - 1, "w")
    return g

def g_bighead():
    g = _new()
    _box(g, 2, 1, 13, 11, "#"); _rect(g, 4, 5, 6, 6, "k"); _rect(g, 9, 5, 11, 6, "k"); _line(g, 5, 9, 10, 9, "k")
    _box(g, 6, 12, 9, 14, "#")
    return g

def g_keyboard():
    g = _new()
    _box(g, 0, 4, 15, 12, "#")
    for y in (6, 8, 10):
        for x in range(2, 14, 2): _set(g, x, y, "w")
    for x in (3, 5): _set(g, x, 2, "+"); _set(g, x, 3, "+")
    _line(g, 11, 1, 13, 3, "+"); _set(g, 12, 2, "+")
    return g

def g_sleep():
    g = _new()
    for (x, y, s) in ((2, 8, 6), (9, 2, 4)):
        _line(g, x, y, x + s, y, "w"); _line(g, x + s, y, x, y + s, "w"); _line(g, x, y + s, x + s, y + s, "w")
    _disc(g, 12, 12, 2, "#")
    return g

def g_sonic():
    g = _new()
    _disc(g, 4, 8, 2, "#")
    for r in (4, 7, 10):
        for dy in range(-r // 2, r // 2 + 1):
            _set(g, 4 + int((r * r - 4 * dy * dy) ** 0.5) if r * r >= 4 * dy * dy else 4, 8 + dy, "w")
    return g

def g_sniper():
    g = _new()
    _disc(g, 8, 8, 6, ".", "#"); _line(g, 8, 0, 8, 15, "k"); _line(g, 0, 8, 15, 8, "k"); _disc(g, 8, 8, 1, "w", "w")
    _rect(g, 6, 6, 10, 10, ".") if False else None
    return g

def g_heavy():
    g = _new()
    _rect(g, 4, 2, 11, 3, "o"); _line(g, 8, 4, 8, 4, "o")
    _line(g, 4, 4, 1, 13, "o"); _line(g, 11, 4, 14, 13, "o"); _rect(g, 1, 13, 14, 14, "o")
    _rect(g, 3, 5, 12, 12, "#"); _rect(g, 7, 7, 8, 11, "k"); _rect(g, 5, 9, 10, 10, "k")
    return g

def g_sens():
    g = _new()
    _box(g, 1, 2, 14, 13, "#"); _line(g, 4, 10, 6, 5, "w"); _line(g, 6, 5, 9, 9, "w"); _line(g, 9, 9, 12, 4, "w")
    return g

def g_floorlook():
    g = _new()
    _rect(g, 0, 11, 15, 14, "o"); _rect(g, 0, 11, 15, 11, "#")
    _line(g, 8, 1, 8, 8, "+"); _line(g, 8, 9, 5, 6, "+"); _line(g, 8, 9, 11, 6, "+")
    return g

def g_stink():
    g = _new()
    _disc(g, 5, 10, 3, "#"); _disc(g, 10, 9, 4, "#"); _disc(g, 8, 5, 3, "#")
    for x in (3, 7, 11): _line(g, x, 1, x + 1, 3, "k"); _line(g, x + 1, 3, x, 5, "k")
    return g

def g_giant():
    g = _new()
    _disc(g, 8, 3, 2, "#"); _box(g, 5, 5, 10, 11, "#"); _rect(g, 6, 12, 7, 15, "o"); _rect(g, 8, 12, 9, 15, "o")
    _line(g, 1, 14, 1, 1, "w"); _line(g, 1, 1, 0, 3, "w"); _line(g, 1, 1, 2, 3, "w")
    return g

def g_shrink():
    g = _new()
    _disc(g, 8, 9, 1, "#"); _box(g, 7, 10, 9, 12, "#"); _rect(g, 7, 13, 7, 14, "o"); _rect(g, 9, 13, 9, 14, "o")
    _line(g, 2, 2, 5, 5, "w"); _line(g, 13, 2, 10, 5, "w"); _line(g, 2, 14, 5, 11, "w"); _line(g, 13, 14, 10, 11, "w")
    return g

def g_snowflake():
    g = _new()
    for (a, b, c, d) in ((8, 1, 8, 14), (1, 8, 14, 8), (2, 2, 13, 13), (13, 2, 2, 13)): _line(g, a, b, c, d, "#")
    _disc(g, 8, 8, 1, "w", "w")
    return g

def g_dragon():
    g = _new()
    _disc(g, 7, 9, 5, "#"); _line(g, 5, 4, 3, 1, "o"); _line(g, 10, 4, 12, 1, "o")
    _rect(g, 5, 7, 6, 8, "k"); _rect(g, 9, 7, 10, 8, "k"); _line(g, 12, 11, 15, 13, "+"); _line(g, 12, 12, 15, 14, "w")
    return g

def g_dash():
    g = _new()
    _box(g, 8, 4, 14, 11, "#")
    for y in (5, 7, 9): _line(g, 0, y, 6, y, "w")
    return g

def g_bombpack():
    g = _new()
    _box(g, 3, 5, 12, 14, "#"); _rect(g, 3, 8, 12, 8, "o"); _line(g, 8, 4, 10, 1, "o"); _set(g, 10, 1, "+"); _set(g, 11, 0, "w")
    _rect(g, 6, 10, 9, 12, "w")
    return g

def g_slowball():
    g = _new()
    _disc(g, 8, 8, 5, "#"); _line(g, 4, 6, 12, 6, "w"); _line(g, 4, 10, 12, 10, "w"); _line(g, 8, 3, 8, 13, "w")
    return g

def g_grapple():
    g = _new()
    _line(g, 1, 14, 9, 6, "o"); _line(g, 2, 14, 10, 6, "w")
    _line(g, 10, 6, 14, 2, "#"); _line(g, 10, 6, 14, 6, "#"); _line(g, 10, 6, 10, 2, "#"); _set(g, 14, 2, "+")
    return g

def g_aimbot():
    g = _new()
    _disc(g, 8, 8, 6, ".", "#"); _disc(g, 8, 8, 3, ".", "#"); _rect(g, 8, 0, 8, 15, "o"); _rect(g, 0, 8, 15, 8, "o"); _set(g, 8, 8, "+")
    return g

def g_shoelace():
    g = _new()
    _line(g, 3, 3, 12, 12, "#"); _line(g, 12, 3, 3, 12, "#")
    _disc(g, 4, 3, 2, ".", "#"); _disc(g, 11, 3, 2, ".", "#"); _line(g, 12, 12, 14, 15, "o"); _line(g, 3, 12, 1, 15, "o")
    return g

def g_acid():
    g = _new()
    _disc(g, 8, 4, 3, "o", "o"); _rect(g, 4, 3, 12, 5, "o")
    for x in (3, 6, 9, 12): _line(g, x, 8, x, 11, "#"); _set(g, x, 12, "+")
    _rect(g, 0, 14, 15, 14, "#")
    return g

def g_lag():
    g = _new()
    _disc(g, 8, 8, 6, ".", "#"); _line(g, 8, 8, 8, 4, "w"); _line(g, 8, 8, 11, 8, "w")
    _rect(g, 4, 12, 5, 13, "k"); _rect(g, 7, 12, 8, 13, "k"); _rect(g, 10, 12, 11, 13, "k"); _line(g, 1, 1, 14, 14, "w")
    return g

# ── 特殊道具修復計畫 05：舊道具的專屬形狀 ──
def _mine_base(g):
    _disc(g, 8, 10, 5, "#", "o"); _rect(g, 4, 12, 12, 13, "o")
    for x in (3, 8, 13): _rect(g, x, 4 if x == 8 else 6, x, 6 if x == 8 else 7, "o")
    return g

def g_mine_recon():
    g = _mine_base(_new()); _disc(g, 8, 10, 2, "w", "k"); _set(g, 8, 10, "k"); _line(g, 8, 5, 8, 1, "w"); _set(g, 7, 1, "w"); _set(g, 9, 1, "w")
    return g

def g_mine_land():
    g = _mine_base(_new()); _line(g, 6, 8, 10, 12, "k"); _line(g, 10, 8, 6, 12, "k"); _rect(g, 8, 4, 8, 5, "w")
    return g

def g_mine_fire():
    g = _mine_base(_new())
    _line(g, 8, 3, 6, 7, "w"); _line(g, 8, 3, 10, 7, "w"); _line(g, 8, 5, 8, 8, "+"); _rect(g, 7, 7, 9, 9, "+")
    return g

def g_mine_shock():
    g = _mine_base(_new())
    _line(g, 9, 2, 6, 8, "w"); _line(g, 6, 8, 10, 8, "w"); _line(g, 10, 8, 7, 13, "w")
    return g

def _scanner(bars, blast):
    g = _new()
    _box(g, 3, 6, 12, 14, "#"); _rect(g, 5, 8, 10, 11, "k")
    for i in range(bars): _rect(g, 5 + i * 2, 12 - i, 5 + i * 2, 11, "w") if False else _rect(g, 5 + i * 2, 11 - i, 5 + i * 2, 11, "w")
    _line(g, 8, 6, 8, 2, "o"); _disc(g, 8, 2, 1, "w", "o")
    if blast: _disc(g, 13, 13, 2, "k", "w"); _set(g, 14, 11, "+")
    return g

def g_scan_b1(): return _scanner(1, False)
def g_scan_b2(): return _scanner(2, False)
def g_scan_b3(): return _scanner(3, False)
def g_blast_b1(): return _scanner(1, True)
def g_blast_b2(): return _scanner(2, True)
def g_blast_b3(): return _scanner(3, True)

def _crate(stars):
    g = _new()
    _box(g, 2, 4, 13, 13, "#")
    _rect(g, 2, 8, 13, 8, "o"); _rect(g, 7, 4, 8, 13, "o")
    for i in range(stars): _set(g, 4 + i * 3, 6, "w") if False else _set(g, 4 + i * 3, 6, "+")
    _set(g, 7, 2, "w"); _set(g, 8, 2, "w"); _set(g, 8, 3, "w")
    return g

def g_crate_low(): return _crate(1)
def g_crate_mid(): return _crate(2)
def g_crate_high(): return _crate(3)

def _syringe(cross):
    g = _new()
    _line(g, 2, 13, 6, 9, "w"); _line(g, 3, 14, 7, 10, "w")
    _box(g, 6, 3, 11, 9, "w", "o") if False else None
    for i in range(6): _line(g, 5 + i, 10 - i, 6 + i, 11 - i, "#")
    _line(g, 5, 11, 12, 4, "o"); _line(g, 12, 3, 14, 1, "w"); _line(g, 10, 3, 14, 7, "k")
    if cross:
        _rect(g, 8, 7, 10, 7, "+"); _rect(g, 9, 6, 9, 8, "+")
    else:
        _set(g, 8, 8, "+"); _set(g, 9, 7, "+")
    return g

def g_adrenaline(): return _syringe(False)
def g_firstaid(): return _syringe(True)

def g_gas():
    g = _new()
    _box(g, 5, 4, 10, 14, "#"); _rect(g, 6, 2, 9, 3, "o"); _rect(g, 7, 1, 8, 1, "w")
    _disc(g, 12, 5, 2, "+", "#"); _disc(g, 3, 6, 2, "+", "#"); _disc(g, 12, 10, 1, "+", "#")
    _rect(g, 6, 8, 9, 9, "k"); _set(g, 7, 11, "w"); _set(g, 8, 11, "w")
    return g

def g_smoke():
    g = _new()
    _disc(g, 5, 9, 4, "w", "#"); _disc(g, 10, 7, 4, "w", "#"); _disc(g, 9, 11, 3, "w", "#"); _rect(g, 2, 14, 14, 14, "o")
    return g

def g_snowwall():
    g = _new()
    _rect(g, 1, 3, 14, 5, "w"); _rect(g, 1, 6, 14, 13, "o")
    for y in (7, 10): _rect(g, 2, y, 13, y + 1, "#")
    for x in (5, 10): _rect(g, x, 6, x, 13, "o")
    _set(g, 3, 2, "w"); _set(g, 8, 1, "w"); _set(g, 12, 2, "w")
    return g

def g_ghost():
    g = _new()
    _disc(g, 8, 7, 5, "w", "#"); _rect(g, 3, 8, 13, 13, "w"); _rect(g, 3, 13, 13, 13, "#")
    for x in (3, 7, 11): _rect(g, x, 13, x + 1, 14, ".")
    _rect(g, 6, 6, 6, 8, "k"); _rect(g, 10, 6, 10, 8, "k"); _rect(g, 7, 10, 9, 10, "k")
    return g

def _skate(x):
    g_ = []
    return g_

def g_skate():
    g = _new()
    _rect(g, 4, 2, 7, 9, "#"); _rect(g, 4, 9, 13, 11, "#"); _rect(g, 3, 12, 14, 12, "w"); _rect(g, 12, 12, 14, 13, "w")
    _rect(g, 4, 2, 7, 3, "o"); _line(g, 4, 13, 13, 13, "+"); _set(g, 14, 12, "w")
    return g

def g_skate_all():
    g = _new()
    for dx in (0, 5):
        _rect(g, 1 + dx, 2, 3 + dx, 8, "#"); _rect(g, 1 + dx, 8, 7 + dx, 10, "#"); _rect(g, 0 + dx, 11, 8 + dx, 11, "w")
    _set(g, 14, 2, "+"); _set(g, 13, 3, "+"); _set(g, 15, 3, "+"); _set(g, 14, 4, "+")
    return g

GEN = {
    "chicken_strike": g_villager_chute, "flash_tripwire": g_tripwire, "quake_tripwire": g_tripwire, "root_tripwire": g_tripwire, "empty_mag": g_empty_mag,
    "freeze_bomb": g_ice, "quick_cement": g_brick, "spring_pad": g_springpad, "phase_tunnel": g_tunnel,
    "fire_wall": g_firewall, "black_hole": g_blackhole, "updraft": g_updraft, "static_coil": g_coil,
    "fake_sound": g_fakesound, "big_head": g_bighead, "keyboard_wet": g_keyboard,
    "go_to_sleep": g_sleep, "sonic_bomb": g_sonic, "blind_sniper": g_sniper, "heavy_gun": g_heavy,
    "high_sensitivity": g_sens, "floor_look": g_floorlook, "stink_bomb": g_stink, "giant_form": g_giant,
    "shrink_form": g_shrink, "snow_storm": g_snowflake, "dragon_bomb": g_dragon, "dash": g_dash,
    "bomb_pack": g_bombpack, "slow_ball": g_slowball, "grapple_hook": g_grapple, "aimbot": g_aimbot,
    "shoelace": g_shoelace, "acid_rain": g_acid, "server_lag": g_lag,
    "recon_mine": g_mine_recon, "land_mine": g_mine_land, "fire_mine": g_mine_fire, "shock_mine": g_mine_shock,
    "enemy_scanner_basic": g_scan_b1, "enemy_scanner": g_scan_b2, "enemy_scanner_plus": g_scan_b3,
    "blast_scanner_basic": g_blast_b1, "blast_scanner": g_blast_b2, "blast_scanner_plus": g_blast_b3,
    "fake_crate_low": g_crate_low, "fake_crate_mid": g_crate_mid, "fake_crate_high": g_crate_high,
    "adrenaline": g_adrenaline, "first_aid_shot": g_firstaid, "gas_grenade": g_gas, "smoke_burst": g_smoke,
    "snow_wall": g_snowwall, "ethereal": g_ghost, "ice_skates": g_skate, "ice_skates_all": g_skate_all,
}

def shade(rgb, f):
    return tuple(max(0, min(255, int(c * f))) for c in rgb)

def png(path, rows, size=16):
    raw = b"".join(b"\x00" + b"".join(struct.pack("BBBB", *px) for px in row) for row in rows)
    def chunk(t, d):
        return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xffffffff)
    data = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", size, size, 8, 6, 0, 0, 0)) \
        + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b"")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(data)

def render(shape, rgb, alpha=255):
    if shape in GEN:
        lines = ["".join(r) for r in GEN[shape]()]
    else:
        lines = [l for l in SHAPES[shape].strip("\n").split("\n")]
    assert len(lines) == 16, shape
    pal = {"#": rgb, "o": shade(rgb, 0.35), "+": shade(rgb, 1.6) if max(rgb) < 160 else (255, 255, 255),
           "w": (245, 245, 245), "k": (20, 20, 24)}
    rows = []
    for l in lines:
        l = l.ljust(16, ".")[:16]
        rows.append([(0, 0, 0, 0) if ch == "." else (*pal[ch], alpha) for ch in l])
    return rows

def main():
    src = open(os.path.join(ROOT, "java", "com", "provinggrounds", "special", "SpecialType.java"), encoding="utf-8").read()
    items = re.findall(r'^\s+[A-Z_]+\("([a-z_]+)", "[^"]+", "[^"]+", "[^"]+", 0x([0-9A-F]+)\)', src, re.M)
    # knockback_shield_held 用原版盾牌模型（ShieldItemRenderer），不需要貼圖
    for iid, hexcol in items:
        v = int(hexcol, 16)
        rgb = ((v >> 16) & 255, (v >> 8) & 255, v & 255)
        if max(rgb) < 60: rgb = (70, 70, 80)  # 太暗的顏色（致盲珠）稍微提亮，外框才看得出來
        png(os.path.join(OUT, iid + ".png"), render(iid if iid in GEN else CATEGORY[iid], rgb))
    # 效果圖示（18x18，畫在物品欄的效果清單）
    effects = {"concussion": ("star", (190, 190, 190)), "cloak": ("cloak", (128, 128, 192)), "adrenaline": ("syringe", (224, 64, 64)),
               "silent": ("boots", (64, 64, 96)), "shield_bubble": ("ring", (96, 192, 255)), "bubble_speed": ("ring", (96, 192, 255)),
               "zone_shelter": ("ring", (192, 240, 192)), "gassed": ("orb", (96, 192, 32)), "totem_held": ("totem", (240, 208, 64)),
               "brainwash": ("brain", (192, 64, 192)), "downed": ("person", (160, 40, 40)), "stim_free": ("syringe", (224, 64, 64)), "rooted": ("orb", (80, 224, 176)),
               "friend_or_foe": ("person", (208, 80, 128)), "paranoia": ("brain", (176, 32, 64)), "misfire": ("gun", (240, 80, 32)),
               "ice_skates": ("boots", (128, 224, 255)), "hud_jam": ("scanner", (80, 80, 96)), "overheat": ("drill", (240, 128, 32)),
               "ethereal": ("cloak", (176, 224, 255)), "mimic": ("crate", (192, 144, 64)),
               "hypersense": ("brain", (255, 96, 160)),
               "floor_lock": ("star", (144, 112, 80)),
               "giant": ("person", (224, 128, 48)),
               "shrunk": ("person", (128, 224, 96)),
               "blizzard": ("snow", (232, 244, 255)),
               "aimbot": ("scanner", (255, 48, 48)),
               "server_lag": ("clock", (112, 120, 136)),
               "big_head": ("person", (240, 176, 128)),
               "key_invert": ("scanner", (96, 160, 208)),
               "sleepy": ("brain", (48, 32, 96)),
               "no_ads": ("scanner", (144, 144, 144)),
               "heavy_gun": ("gun", (112, 112, 112)),
               "reflect_shield": ("shield", (96, 192, 255)),
               "view_swap": ("star", (128, 160, 255)),
               "drone_ctrl": ("scanner", (96, 160, 96))}
    for name, (shape, rgb) in effects.items():
        rows = [[(0, 0, 0, 0)] * 18] + [[(0, 0, 0, 0)] + r + [(0, 0, 0, 0)] for r in render(shape, rgb)] + [[(0, 0, 0, 0)] * 18]
        png(os.path.join(ROOT, "resources", "assets", "provinggrounds", "textures", "mob_effect", name + ".png"), rows, 18)
    # 特殊物品欄的提示圖示：淡淡的星形
    png(os.path.join(GUI, "slot_special.png"), render("star", (200, 200, 210), 110))
    print("ok", len(items))

main()
