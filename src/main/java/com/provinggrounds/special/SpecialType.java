package com.provinggrounds.special;

/**
 * 檔案: SpecialType.java
 * 目的: 全部特殊道具的清單（計畫書 4、6、9，共 103 種）。
 *   每一種：物品 ID（provinggrounds:<id>）、繁體中文名稱、英文名稱、說明、占位貼圖的主色。
 *   箱子出現的權重寫在資料檔 data/br/loot_tables/special.json（改權重不用改程式）。
 */
public enum SpecialType {
    BLIND_ORB("blind_orb", "致盲珠", "Blinding Orb", "往前方推出一團 3×3 黑霧（可穿牆），碰到的人致盲 5 秒", 0x202020),
    ADRENALINE("adrenaline", "強心劑", "Stimulant", "使用時自己受到 10 傷害（不會致死）；15 秒內移動速度 +50%（不和拿刀的速度疊加）；期間倒地的話，倒地後前 5 秒可以使用任何物品", 0xE04040),
    INVIS_CLOAK("invis_cloak", "隱形斗篷", "Invisibility Cloak", "5 秒隱身、移動速度 +25%；期間不能開箱、不能使用任何物品", 0x8080C0),
    SPRING_SHOES("spring_shoes", "彈簧鞋", "Spring Shoes", "朝面向方向衝刺（任何方向，包含往上），可用 2 次：第一次 60% 強度、第二次 40% 強度", 0x40C040),
    ENEMY_SCANNER_BASIC("enemy_scanner_basic", "簡略的敵人偵測器", "Basic Enemy Scanner", "5 秒內顯示最近敵人的方位（只有你看得到）", 0x40A0E0),
    ENEMY_SCANNER("enemy_scanner", "敵人偵測器", "Enemy Scanner", "5 秒內顯示最近敵人的方位與水平距離（只有你看得到）", 0x2080E0),
    ENEMY_SCANNER_PLUS("enemy_scanner_plus", "敵人偵測器加強版", "Enemy Scanner+", "5 秒內顯示最近敵人的方位、水平距離與高度差（只有你看得到）", 0x1050C0),
    SNOW_WALL("snow_wall", "臨時雪牆", "Snow Wall", "發射雪球（可反彈牆壁 1 次，落地馬上觸發），飛過的地面升起最高 4 格的雪牆，45 秒後消失（可被打壞）（可以用 2 次）", 0xF0F8FF),
    KNOCKBACK_SHIELD("knockback_shield", "擊退盾", "Knockback Shield", "第一次使用：舉起擊退盾；再次使用：向前衝撞，撞到人或牆就釋放衝擊波", 0x806040),
    WIND_BOMB("wind_bomb", "擊退風暴彈", "Wind Bomb", "投出風彈（可反彈牆壁 1 次，落地馬上觸發），觸發處產生衝擊波", 0xA0E0E0),
    FAKE_CRATE_LOW("fake_crate_low", "假的普通箱", "Fake Common Crate", "在前方放一個假的普通箱；打開的人會受傷、發光、震盪", 0xA07040),
    FAKE_CRATE_MID("fake_crate_mid", "假的中階箱", "Fake Mid Crate", "在前方放一個假的中階箱；打開的人會受傷、發光、震盪", 0x8090A0),
    FAKE_CRATE_HIGH("fake_crate_high", "假的高階箱", "Fake High Crate", "在前方放一個假的高階箱；打開的人會受傷、發光、震盪", 0xE0B030),
    RECON_MINE("recon_mine", "偵查地雷", "Recon Mine", "敵人靠近時，讓附近的敵人發光並顯示在地圖上（你看得到）（可以用 2 次）", 0x3070F0),
    LAND_MINE("land_mine", "地雷", "Land Mine", "敵人靠近時爆炸，附近所有人受傷並緩速（可以用 2 次）", 0x704020),
    FIRE_MINE("fire_mine", "燃燒地雷", "Fire Mine", "敵人靠近時，附近所有人燃燒 5 秒（可以用 2 次）", 0xF06020),
    SHOCK_MINE("shock_mine", "震爆地雷", "Shock Mine", "敵人靠近時產生衝擊波（可以用 2 次）", 0xF0F0F0),
    FLARE_GUN("flare_gun", "信號槍", "Flare Gun", "在你的位置召喚一個空投（會通知全體玩家）", 0xF04040),
    BLAST_SCANNER_BASIC("blast_scanner_basic", "簡略的爆破敵人偵測器", "Basic Blast Scanner", "5 秒內讓其他隊伍看到「離你最近的敵人」的方位（被偵測的那隊只收到警告）", 0xE0A040),
    BLAST_SCANNER("blast_scanner", "爆破敵人偵測器", "Blast Scanner", "5 秒內讓其他隊伍看到「離你最近的敵人」的方位（被偵測的那隊只收到警告）與水平距離", 0xE08020),
    BLAST_SCANNER_PLUS("blast_scanner_plus", "爆破敵人偵測器加強版", "Blast Scanner+", "5 秒內讓其他隊伍看到「離你最近的敵人」的方位（被偵測的那隊只收到警告）、水平距離與高度差", 0xC05010),
    SMOKE_BURST("smoke_burst", "煙幕彈", "Smoke Burst", "以自己為中心放出半徑 8 格的平放圓柱形煙霧", 0x909090),
    TOTEM("totem", "不死圖騰", "Totem", "15 秒內副手有不死圖騰：受到致命傷時不死也不倒地，回到 50 血、額外生命 +25、恢復效果 10 秒", 0xF0D040),
    SHIELD_BUBBLE("shield_bubble", "護盾泡泡", "Shield Bubble", "15 秒內第一次受到傷害時完全擋下，並獲得 25 額外生命值與 10 秒加速", 0x60C0FF),
    WARP_PEARL("warp_pearl", "傳送珠", "Warp Pearl", "丟出不受重力的珍珠，再按一次使用鍵或飛到盡頭時，傳送到它正下方", 0x20A080),
    SILENT_BOOTS("silent_boots", "靜音靴", "Silent Boots", "15 秒內移動不會發出聲音、移動速度 +100%（不和拿刀、強心劑的速度疊加）", 0x404060),
    GAS_GRENADE("gas_grenade", "毒氣彈", "Gas Grenade", "投出毒氣彈（可反彈牆壁 1 次，落地馬上觸發），範圍內的敵人視野模糊、咳嗽、中毒", 0x60C020),
    FIRST_AID_SHOT("first_aid_shot", "急救針", "First Aid Shot", "扶隊友時：立刻扶起並回滿血｜自己倒地時：10 秒後自救｜沒倒地時：立刻回復 25 血", 0xF0F0F0),
    ARMOR_REPAIR("armor_repair", "鳳凰修復包", "Phoenix Repair Kit", "讀條 6 秒（被打中中斷、讀條時移動變慢）：自己的血量與護盾全部補滿", 0x6080A0),
    ARMOR_REPAIR_PLUS("armor_repair_plus", "鳳凰團隊修復包", "Phoenix Team Repair Kit", "讀條 8 秒（被打中中斷、讀條時移動變慢）：自己和 3 格內的隊友血量與護盾全部補滿", 0x4060C0),
    ZONE_SHELTER("zone_shelter", "圈外庇護", "Zone Shelter", "15 秒內不受圈外傷害，在圈外時移動速度 +25%", 0xC0F0C0),
    RADAR_PULSE("radar_pulse", "雷達脈衝", "Radar Pulse", "掃描 40 格內的敵人，讓他們發光並顯示在地圖上 3 秒（只有你看得到）", 0x40F0A0),
    DECOY("decoy", "殘影分身", "Decoy", "產生一個跟你一模一樣的分身，往前奔跑 10 秒（可以用 2 次）", 0xA0A0F0),
    // ── 計畫書 6 E 章 ──
    BRAINWASH("brainwash", "不可控的洗腦工具", "Uncontrollable Brainwasher", "自身半徑 25 格內所有玩家（包括自己）15 秒內不能開物品欄、不能按 F 互動、不能切換快捷欄，並失去方向感", 0xC040C0),
    ROOT_ORB("root_orb", "定身球", "Root Orb", "投出（可反彈牆壁 1 次，落地馬上觸發），觸發後半徑 4.5 格內所有玩家（包括自己）3 秒不能移動（可以轉視角）", 0x50E0B0),
    FIRE_DRILL("fire_drill", "火焰鑽頭", "Fire Drill", "投出、不受重力；鑽穿方塊（最厚 7 格）到對面後持續 7 秒，對面扇形範圍內所有玩家每秒灼燒 5 點（持續 3 秒）", 0xF07020),
    RECALL("recall", "回溯點", "Recall Point", "第一次使用：記錄位置（不消耗）；20 秒內再用一次回到記錄的位置（位置有特效，所有人都看得到）。20 秒沒用自動消失", 0x40C0F0),
    GAMBLER_ROD("gambler_rod", "賭徒釣竿", "Gambler's Rod", "各 25%：掉 1 個特殊道具＋最大生命 +5｜掉 2 個＋最大生命 +10｜受 25 傷害、最大生命 -5、震盪 5 秒｜受 75 傷害、最大生命 -10、震盪 5 秒", 0xD0A040),
    RECALL_PLUS("recall_plus", "回溯點加強版", "Recall Point+", "同回溯點（20 秒內可用），另外記錄血量：回去時血量恢復成記錄時的值", 0x2080F0),
    GAMBLER_ROD_PLUS("gambler_rod_plus", "沒救的賭徒釣竿", "Hopeless Gambler's Rod", "各 25%：掉 2 個特殊道具＋最大生命 +10｜掉 4 個＋最大生命 +20｜受 50 傷害、最大生命 -10、震盪 5 秒｜受 100 傷害、最大生命 -20、震盪 5 秒", 0xB02020),
    THOR_HAMMER("thor_hammer", "雷神錘", "Thor's Hammer", "準心指的地點水平半徑 10 格內每 0.2 秒隨機落 3 道雷，持續 5 秒（包括自己）", 0x80A0FF),
    THOR_HAMMER_PLUS("thor_hammer_plus", "雷神錘加強版", "Thor's Hammer+", "準心指的地點水平半徑 10 格內的所有玩家，每 0.5 秒被雷打中一次，持續 5 秒（包括自己）", 0x4060FF),
    RESKYDIVE("reskydive", "重新跳傘器", "Re-Skydiver", "把自己傳送到目前位置上方 300 格，重新跳傘（所有模式皆可使用）", 0x60B0E0),
    RESKYDIVE_GROUP("reskydive_group", "多人重新跳傘器", "Group Re-Skydiver", "自身半徑 5 格內所有玩家（包括自己）傳送到你上方 300 格，重新跳傘（所有模式皆可使用）", 0x3090C0),
    RESKYDIVE_TARGET("reskydive_target", "多人重新跳傘指定器", "Targeted Re-Skydiver", "準心指的地點水平半徑 5 格內所有玩家傳送到你上方 300 格，重新跳傘（所有模式皆可使用）", 0x2070A0),
    // ── 計畫書 9：新增 17 種特殊道具 ──
    LOOK_UP_ONE("look_up_one", "欸你看", "Hey Look!", "強制以自身半徑 20 格內距離自己最近的敵人看向最上方", 0xF0D060),
    LOOK_UP_ALL("look_up_all", "欸你們看", "Hey Everyone Look!", "強制以自身半徑 20 格內所有人（包含自己）看向最上方", 0xE0B030),
    COCKROACH("cockroach", "欸幹你手上有蟑螂", "Bug On Your Hand!", "強制以自身半徑 20 格內距離自己最近的敵人丟出手上物品", 0x784828),
    DOMAIN_EXPANSION("domain_expansion", "領域展開:刀戰", "Domain Expansion: Knife Fight", "展開半徑 20 格封閉領域 15 秒（出入禁止、無法破壞、子彈進不去）；95% 沒抓到訣竅沒收所有人除刀外物品，5% 抓到訣竅自己不沒收，結束後歸還", 0x7030B0),
    FRIEND_OR_FOE("friend_or_foe", "敵我不分", "Friend or Foe", "半徑 20 格內所有玩家（含自己）15 秒內互看變史蒂夫、隱藏頭頂 ID 與隊友標記、強制開啟友軍誤傷", 0xD05080),
    PARANOIA("paranoia", "被害妄想症", "Paranoia", "半徑 20 格內所有玩家（含自己）15 秒內隨機顯示受傷方向提示與假敵人地圖紅點", 0xB02040),
    RED_LIGHT("red_light", "123木頭人", "Red Light Green Light", "半徑 20 格內所有玩家（含自己）15 秒內隨機同步倒數 3、2、1、0，數到 0 時還在移動的人受 25 傷害", 0xE06020),
    MAGNET_GRENADE("magnet_grenade", "磁人手榴彈", "Magnet Grenade", "投出（可反彈牆壁 1 次，落地馬上觸發），觸發後將半徑 5 格內的玩家吸到中心點", 0x30A0F0),
    MISFIRE_CURSE("misfire_curse", "走火詛咒", "Misfire Curse", "半徑 20 格內所有玩家（含自己）15 秒內只要拿著槍就會強制開火", 0xF05020),
    CRUDE_SWAPPER("crude_swapper", "簡陋的空間交換器", "Crude Space Swapper", "將自身半徑 20 格內的隨機兩位玩家交換位置", 0x40C0D0),
    SPACE_SWAPPER("space_swapper", "空間交換器", "Space Swapper", "將自身半徑 20 格內的所有玩家（含自己）的位置隨機交換", 0x2080E0),
    ICE_SKATES("ice_skates", "一雙溜冰鞋", "Ice Skates", "15 秒內放開方向鍵一路滑行且速度線性上漲，撞到牆壁才停下，速度過快撞牆會依速度比例受傷", 0x80E0FF),
    ICE_SKATES_ALL("ice_skates_all", "送大家一雙溜冰鞋", "Ice Skates For All", "半徑 20 格內所有玩家（含自己）15 秒內一路滑行且速度線性上漲，速度過快撞牆會依速度比例受傷", 0x50B8F0),
    HUD_JAMMER("hud_jammer", "顯示干擾器", "HUD Jammer", "半徑 20 格內所有玩家（含自己）15 秒內隱藏準心、血條、彈藥數、快捷欄、小地圖等所有抬頭顯示器", 0x505060),
    OVERHEAT_CURSE("overheat_curse", "過熱詛咒", "Overheat Curse", "半徑 20 格內所有玩家（含自己）15 秒內持續拿著同一格快捷欄物品超過 3 秒就會灼傷並震盪", 0xF08020),
    ETHEREAL("ethereal", "無實體化", "Ethereal", "5 秒內進入半透明幽靈狀態，無法攻擊也不受傷害，但可以直接穿過厚度 1 格的任何方塊", 0xB0E0FF),
    MIMIC("mimic", "擬態", "Mimic", "自動對準最近方塊中心並隨機變成一種物資箱，受到傷害或移動時自動解除，最多持續 60 秒", 0xC09040),
    // ── 批 9：機動、變身類（新種類一律加在最後面，順序會存進地雷與封包） ──
    DASH("dash", "DASH", "DASH", "朝面向的水平方向高速衝刺約 10 格，撞到牆就停（可以用 2 次）", 0x40E0FF),
    GRAPPLE_HOOK("grapple_hook", "鉤索", "Grapple Hook", "朝準心射出 15 格鉤索：撞到牆或沒中扣耐久（共 3 次）；鉤中敵人把他拉到面前，鉤索用掉", 0xA0A0A8),
    GIANT_FORM("giant_form", "巨大化", "Giant Form", "10 秒內體型放大 30 倍、最大生命 10 倍並回滿血、移動速度 -50%；大逃殺會炸掉並撞碎周圍方塊，其他模式只震飛敵人", 0xE08030),
    SHRINK_FORM("shrink_form", "縮小化", "Shrink Form", "10 秒內體型縮成三十分之一、最大生命變十分之一、移動速度與跳躍力 +200%，結束回滿血", 0x80E060),
    UPDRAFT("updraft", "升空風場", "Updraft", "投出（一直反彈到碰地板），落地處升起 17 格高的上升氣流 12 秒，進去的人被往上吹", 0x80E0E0),
    SPRING_PAD("spring_pad", "彈簧跳板", "Spring Pad", "投出（一直反彈到碰地板），落地處放一塊跳板 15 秒，踩上去的人被彈到約 16 格高、落地不摔傷", 0x60E060),
    PHASE_TUNNEL("phase_tunnel", "穿牆術", "Phase Tunnel", "對著 3 格內的牆（厚度 12 格以下）在牆上開一條 8 秒的通道，所有人都能走過，時間到牆恢復原狀", 0x8060C0),
    // ── 批 14：攻擊、控場（新的一律加在最後：地雷與封包存的是順序） ──
    BOMB_PACK("bomb_pack", "炸彈包", "Satchel Charge", "丟出會黏住的炸彈包，再按特殊道具鍵遙控引爆，把半徑 4 格內所有人彈飛，不會受傷（共 2 顆）", 0x506030),
    DRAGON_BOMB("dragon_bomb", "龍息彈", "Dragon Breath Bomb", "投出（可反彈牆壁 1 次，落地馬上觸發），留下 8 秒龍息火場，踏進去持續灼燒傷害（可以用 2 次）", 0xA040E0),
    CHICKEN_STRIKE("chicken_strike", "阿拉花瓜", "Alahuakbar", "朝準心標記一個點（最遠 25 格），在標點上方 10 格用降落傘召喚 5 隻爆炸小村民，落地後追最近的敵人，貼身自爆（大逃殺才會炸地形）；自爆前被打死就沒事", 0xFFF0C0),
    BLACK_HOLE("black_hole", "微型黑洞", "Micro Black Hole", "投出一顆不受重力、慢慢前進的黑洞（碰到東西就停）；2 秒後開始把半徑 8.5 格內的人與掉落物吸過去，10 秒後消失", 0x302040),
    FREEZE_BOMB("freeze_bomb", "冰凍彈", "Freeze Bomb", "投出反彈落地後凍結半徑 5 格地面 8 秒，使範圍內目標進入慣性滑行狀態（離開範圍即解除）", 0x80C0FF),
    FIRE_WALL("fire_wall", "火牆", "Fire Wall", "沿準心方向在地上往前燒出 15 格長、4 格高的火牆（每秒 8 格，延伸時轉視角會跟著轉），整道成形後維持 12 秒；擋住視線，穿過的人灼燒 3 秒", 0xF06000),
    STATIC_COIL("static_coil", "靜電線圈", "Static Coil", "投出（一直反彈到碰地板），落地待機；敵人靠近就展開半徑 6 格的電弧領域 10 秒，每秒電人、打斷打藥與救援（線圈可被打掉）（可以用 2 次）", 0x40C0F0),
    SONIC_BOMB("sonic_bomb", "震盪聲波彈", "Sonic Bomb", "投出（撞到任何東西就觸發，不反彈），半徑 8 格內所有人螢幕震盪 3 秒、耳鳴 10 秒（聽不到聲音）", 0xC0C0FF),
    SLOW_BALL("slow_ball", "緩速球", "Slow Ball", "投出（可反彈牆壁 1 次，落地馬上觸發），形成持續 10 秒的緩速區域（半徑 5 格），裡面的人緩速 IV（可以用 2 次）", 0x7090B0),
    STINK_BOMB("stink_bomb", "臭臭彈", "Stink Bomb", "投出（可反彈牆壁 1 次，落地馬上觸發），形成持續 10 秒的臭氣區域（半徑 5 格），裡面的人反胃（可以用 2 次）", 0x909020),
    ACID_RAIN("acid_rain", "硫酸雨", "Acid Rain", "以自己為中心半徑 35 格下 12 秒酸雨，頭上沒有遮蔽的人每 0.5 秒受 2 傷害", 0x80E020),
    SNOW_STORM("snow_storm", "這是我50年不洗頭為你積的一場雪", "Fifty Years Of Dandruff", "以自己為中心半徑 50 格下起 15 秒超大暴雪，範圍內看不遠", 0xE8F4FF),
    QUICK_CEMENT("quick_cement", "快乾水泥", "Quick Cement", "投出（一直反彈到碰地板），落地處築起寬 4 格、高 2 格的水泥矮牆 40 秒（可被打壞）（只佔空位，不破壞建築）", 0x909090),
    FLASH_TRIPWIRE("flash_tripwire", "閃光絆線", "Flash Tripwire", "投出兩個節點（碰到方塊就黏住），10 格內連成雷射絆線；敵人碰到絆線，在他面前 0.5 秒後炸出一顆閃光彈（可以放 2 條、共投 4 次；第一條放置失敗全額返還，第二條失敗返還一半）", 0xFF4040),
    QUAKE_TRIPWIRE("quake_tripwire", "震盪絆線", "Quake Tripwire", "投出兩個節點（碰到方塊就黏住），10 格內連成雷射絆線；敵人碰到絆線，在他腳下往下丟出一顆震盪聲波彈（可以放 2 條、共投 4 次；第一條放置失敗全額返還，第二條失敗返還一半）", 0xA070F0),
    ROOT_TRIPWIRE("root_tripwire", "定身絆線", "Root Tripwire", "投出兩個節點（碰到方塊就黏住），10 格內連成雷射絆線；敵人碰到絆線，在他腳下往下丟出一顆定身球（可以放 2 條、共投 4 次；第一條放置失敗全額返還，第二條失敗返還一半）", 0x50E0B0),
    // ── 批 15：偵測、欺敵、防護 ──
    DRONE("drone", "無人偵察機", "Recon Drone", "放出一台可遙控的偵察機（75 血，最多飛 10 秒；跳躍上升、蹲下下降、再按特殊道具鍵 1 秒後引爆，期間本體強制蹲下不動）：看到的敵人被標記發光 1 秒（只有你與隊友看得到）；被打爆時延遲 1 秒爆炸", 0x60A060),
    XRAY("xray", "X 光透視眼鏡", "X-Ray Goggles", "20 秒內可以隔牆看到半徑 20 格內正在移動的人的輪廓（AI 也獲得同樣的感知）", 0xE0E0E0),
    FAKE_CORPSE("fake_corpse", "死屍偽裝", "Play Dead", "原地留下一座假墓碑並廣播假的陣亡訊息，自己隱身 5 秒、移動速度 +40%（開槍、使用物品或時間到就現形）；敵人打開假墓碑會發光 3 秒並震盪", 0x806060),
    FAKE_FLARE("fake_flare", "信號槍", "Flare Gun", "在你的位置召喚一個空投（會通知全體玩家）", 0xF04040), // 刻意跟真的信號槍一模一樣：投下來的是假空投箱（打開會受傷、發光、震盪）
    FAKE_SOUND("fake_sound", "假聲產生器", "Fake Sound Box", "放在原地 15 秒，在周圍 15 格內隨機位置播放腳步聲、落地聲、換彈聲、打藥聲，誘導敵人與 AI 轉向假方位", 0xD0A060),
    REFLECT_SHIELD("reflect_shield", "全反擊護盾", "Reflect Shield", "舉起變色護盾 5 秒，正面打來的子彈與投擲物傷害完全無效，並全額反彈給攻擊者", 0x60C0FF),
    AIMBOT("aimbot", "這不是外掛?", "Not A Cheat?", "7 秒內開鏡時視角自動鎖定 50 格內最近敵人的頭（無視牆壁）", 0xFF3030),
    // 批 16：干擾類
    BIG_HEAD("big_head", "大頭模式", "Big Head Mode", "半徑 20 格內所有人（含自己）8 秒內頭放大 3 倍，爆頭判定也跟著變大", 0xF0B080),
    KEYBOARD_WET("keyboard_wet", "你的鍵盤進水了", "Wet Keyboard", "15 格內最近的敵人 6 秒內移動、跳蹲按鍵全部反過來", 0x60A0D0),
    GO_TO_SLEEP("go_to_sleep", "GO TO SLEEP", "GO TO SLEEP", "半徑 8 格內所有人（含自己）7 秒內眼皮越來越重（畫面漸黑）、被強制趴下無法起身", 0x302060),
    BLIND_SNIPER("blind_sniper", "盲狙大師", "Blind Sniper", "半徑 15 格內所有人（含自己）8 秒內不能開鏡，只能腰射", 0x909090),
    HEAVY_GUN("heavy_gun", "這把槍太重了", "This Gun Is Heavy", "15 格內最近的敵人 6 秒內開鏡速度慢 3 倍、移動速度 -30%", 0x707070),
    EMPTY_MAG("empty_mag", "你媽有告訴你你忘記換彈了嗎", "Forgot To Reload", "15 格內最近的敵人手上那把槍的子彈瞬間清空，必須換彈", 0xB09060),
    HIGH_SENSITIVITY("high_sensitivity", "高敏手感好", "High Sensitivity", "半徑 20 格內所有人（含自己）10 秒內滑鼠靈敏度強制拉到最高", 0xFF60A0),
    FLOOR_LOOK("floor_look", "ㄟ你踩到...地板了", "You Stepped On The Floor", "強制半徑 20 格內最近的敵人看向地板，1 秒內抬不起頭", 0x907050),
    SERVER_LAG("server_lag", "欸伺服器卡了", "Server Lag", "場上所有人 5 秒內無法操作、視角固定、沒有走路晃動、照最後方向一直走，時間到全部瞬間回到原位", 0x707888),
    SHOELACE("shoelace", "你的褲子脫線鉤到我的鞋子了", "Loose Thread", "15 秒內顯示一條通往 45 格內最近敵人腳下的毛線（只有你和隊友看得到）；附近沒有敵人也能使用", 0xF040C0),
    VIEW_SWAP("view_swap", "這不是我的視角", "Not My View", "25 格內最近的敵人，6 秒內你們的畫面互相對調，但各自的鍵盤滑鼠仍然控制自己原本的身體", 0x80A0FF),
    // ── 計畫書 20～29：蓋東西類（新道具只能加在最後，順序會存檔）──
    FOLD_COVER("fold_cover", "摺疊防彈掩體", "Folding Cover", "拿起後右鍵：在面前 2 格築起寬 4 格、高 1.5 格的深板岩磚弧形掩體（沒有玻璃）60 秒；蹲下可以完全遮住，站著能從上方觀察射擊；可被打壞", 0x4A4A55),
    STRUCTURAL_FOAM("structural_foam", "結構修補泡沫", "Structural Foam", "投出，碰到方塊就在半徑 2.5 格內填滿淺灰色泡沫 40 秒（可封門、補牆、填彈坑；不覆蓋人與箱子；可被打壞，可以用 2 次）", 0xD0D0D0),
    SKY_BRIDGE("sky_bridge", "戰術空橋", "Tactical Skybridge", "拿起後右鍵：朝面向的方向（四方向）架出長 10 格、寬 2 格的鐵活板門空橋 45 秒，兩側有鐵柵欄護欄；遇到牆就停，只拆被打壞的格（可被打壞）", 0x8090A0),
    QUICK_TOWER("quick_tower", "速成戰術鷹架", "Quick Scaffold Tower", "在自己腳下搭起 3×3 高 5 格的木製鷹架並把你傳上平台 60 秒（頭上要有 6 格空間）；斷 3 根支柱整座坍塌（可被打壞）", 0xB08850),
    BLAST_BUNKER("blast_bunker", "防爆沙包碉堡", "Blast Bunker", "投出，落地築起開口朝向你的 U 字形砂岩碉堡 75 秒；爆炸只傷最外層、傷害 2 折（可被打壞）", 0xD0A060),
    ILLEGAL_SHACK("illegal_shack", "違章建築", "Illegal Extension", "投出，落地蓋起 5×5×4 的木板鵝卵石小屋 30 秒（有出口、有蜘蛛網、屋頂缺一角），丟在敵人頭上會罩住對方（可被打壞）", 0x907040),
    GROUND_PILLAR("ground_pillar", "給我上去！", "Get Up There!", "投出，落地 0.5 秒後長出 2×2 高 6 格的圓石泥土柱 30 秒，正上方的人被往上頂（可被打壞）", 0x707068),
    ROADWORKS("roadworks", "前方道路施工", "Road Works Ahead", "投出，落地擺出寬 7 格的路障組（三角錐、鐵柵欄拒馬、砂礫堆、鵝卵石墩）45 秒，每一欄都擋路（可被打壞，可以用 2 次）", 0xF08020),
    HOGWARTS_STAIRS("hogwarts_stairs", "霍格華茲樓梯", "Hogwarts Stairs", "投出，落地長出 4×4 高 8 格的混亂螺旋樓梯塔 45 秒，保證有一條路能走上去（可被打壞）", 0x8060A0),
    HEDGE_MAZE("hedge_maze", "鬼打牆", "Ghost Wall Maze", "投出，落地長出 39×39、高 7 格（爬不上去、跟著地形高低）的樹葉迷宮 40 秒（保證有出口、有死路）；擋視線和人，子彈穿過並打壞樹葉（約 2 發一格，可被打壞）", 0x30A030);

    public final String id, zh, en, desc;
    public final int color;

    SpecialType(String id, String zh, String en, String desc, int color) {
        this.id = id;
        this.zh = zh;
        this.en = en;
        this.desc = desc;
        this.color = color;
    }

    public static SpecialType byId(String id) {
        for (SpecialType t : values()) if (t.id.equals(id)) return t;
        return null;
    }

    /** 丟出、碰到方塊就蓋東西的結構類（計畫書 22、24～29）。 */
    public boolean isStructureThrow() {
        return this == STRUCTURAL_FOAM || this == BLAST_BUNKER || this == ILLEGAL_SHACK || this == GROUND_PILLAR
            || this == ROADWORKS || this == HOGWARTS_STAIRS || this == HEDGE_MAZE;
    }

    public boolean isFakeCrate() { return this == FAKE_CRATE_LOW || this == FAKE_CRATE_MID || this == FAKE_CRATE_HIGH; }

    /** 可以用幾次，剩餘次數存在物品 NBT pg_uses。炸彈包 4 = 丟、引爆各兩次；絆線 4 = 兩條，各兩個節點。 */
    public int maxUses() {
        return switch (this) {
            case BOMB_PACK, FLASH_TRIPWIRE, QUAKE_TRIPWIRE, ROOT_TRIPWIRE -> 4;
            case GRAPPLE_HOOK -> 3;
            case SNOW_WALL, SPRING_SHOES, DECOY, DASH, RECON_MINE, LAND_MINE, FIRE_MINE, SHOCK_MINE,
                 STATIC_COIL, STINK_BOMB, DRAGON_BOMB, SLOW_BALL, STRUCTURAL_FOAM, ROADWORKS -> 2;
            default -> 1;
        };
    }

    /** 兩個節點連成雷射線的絆線。 */
    public boolean isTripwire() { return this == FLASH_TRIPWIRE || this == QUAKE_TRIPWIRE || this == ROOT_TRIPWIRE; }

    /** 放在場上、敵人靠近才發動，而且可以被打掉的裝置（靜電線圈與絆線；一般地雷打不掉）。 */
    public boolean isDevice() { return this == STATIC_COIL || isTripwire(); }

    public boolean isMine() { return this == RECON_MINE || this == LAND_MINE || this == FIRE_MINE || this == SHOCK_MINE; }

    /** 可以丟出、碰到牆壁會反彈、落地馬上觸發的球類特殊道具（計畫書 9）。 */
    public boolean isBounceBall() {
        return this == SNOW_WALL || this == WIND_BOMB || this == GAS_GRENADE || this == ROOT_ORB || this == MAGNET_GRENADE
            || this == STINK_BOMB || this == DRAGON_BOMB || this == SLOW_BALL || bouncesUntilLanding();
    }

    /** 撞牆、天花板會一直反彈，碰到地板才觸發的球類（其他球類只反彈 1 次）。 */
    public boolean bouncesUntilLanding() { 
        return this == UPDRAFT || this == SPRING_PAD || this == QUICK_CEMENT || this == FREEZE_BOMB || this == STATIC_COIL;
    }
}
