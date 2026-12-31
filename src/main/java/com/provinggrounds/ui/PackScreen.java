package com.provinggrounds.ui;

import com.provinggrounds.block.PackMenu;
import com.provinggrounds.compat.GunClass;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.network.DetachAttachmentPacket;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.modes.br.Capacity;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: PackScreen.java（只在客戶端）
 * 目的: 仿 PUBG 的背包畫面（計劃書 34，0.68.0）。三欄：左＝附近（所有物資箱與地面物品，依群組分段）、中＝自己的背包清單、
 *   右＝裝備（防具 4、主武器 2、近戰、背包欄、特殊道具欄）與容量條。
 *   操作：拖曳一列到另一欄＝移動整疊（附近↔背包自動找位置；到裝備格＝放進該格）；雙擊一列＝移到另一欄；
 *   右鍵一列（背包或裝備）＝丟到地上；拖出視窗外＝丟棄；滾輪捲動清單；滑過顯示原版物品提示；數字鍵照原版換到快捷欄。
 *   所有操作都送一般的 clicked（PICKUP／QUICK_MOVE），規則與容量由伺服器判定。格子在選單裡都放在畫面外，這裡自己排版。
 */
public class PackScreen extends AbstractContainerScreen<PackMenu> {

    private static final int W = 558, H = 224, ROW = 18, TOP = 26;
    private static final int AX = 0, AW = 118, BX = 122, BW = 118, CX = 244, CW = 156, EX = 404, EW = 150, WH = 34;
    private static final String[] ATT_TYPES = { "SCOPE", "MUZZLE", "GRIP", "LASER", "STOCK", "EXTENDED_MAG" };
    private static final String[] ATT_NAMES = { "瞄準鏡", "槍口", "握把", "雷射", "槍托", "擴容彈匣" };
    private static final int PANEL_NEAR = 0, PANEL_PACK = 1, PANEL_EQUIP = 2;
    private static final int BG = 0xC0101620, HEAD = 0xFFE8D060, DIM = 0xFFA0A8B8, HOVER = 0x40FFFFFF, ROWBG = 0x30FFFFFF;

    /** 一個可點的格子或群組標題（slot 為 null 就是標題）。 */
    private record Cell(@Nullable Slot slot, List<Slot> all, int x, int y, int w, int h, int panel, String label) {
        Cell(@Nullable Slot slot, int x, int y, int w, int h, int panel, String label) {
            this(slot, slot == null ? List.of() : List.of(slot), x, y, w, h, panel, label);
        }

        boolean has(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }

        /** 合併列的總數量（單格就是那格的數量）。 */
        int total() {
            int n = 0;
            for (Slot s : all) n += s.getItem().getCount();
            return n;
        }
    }

    /** 同種可堆疊物品合併成一列（顯示總數；不可堆疊的每格各一列）。 */
    private static List<Cell> merged(List<Slot> slots, int w, int panel) {
        List<List<Slot>> groups = new ArrayList<>();
        for (Slot s : slots) {
            if (!s.hasItem()) continue;
            ItemStack st = s.getItem();
            List<Slot> into = null;
            if (st.getMaxStackSize() > 1) {
                for (List<Slot> g : groups) if (g.get(0).getItem().getMaxStackSize() > 1 && ItemStack.isSameItemSameTags(g.get(0).getItem(), st)) { into = g; break; }
            }
            if (into == null) { into = new ArrayList<>(); groups.add(into); }
            into.add(s);
        }
        List<Cell> out = new ArrayList<>();
        for (List<Slot> g : groups) out.add(new Cell(g.get(0), g, 0, 0, w, ROW, panel, ""));
        return out;
    }

    private int scrollA, scrollB, countA, countB;

    private static final String[] PACK_SECTIONS = { "回復", "投擲物", "配件", "彈藥", "其他" };
    private static final String[] NEAR_SECTIONS = { "槍", "彈藥", "回復", "投擲物", "配件", "其他" };

    /** 附近清單分區：0 槍／近戰、1 彈藥、2 回復、3 投擲物、4 配件、5 其他。 */
    private static int nearSection(ItemStack st) {
        if (GunCompat.classify(st) != GunClass.NONE || st.is(GunCompat.MELEE)) return 0;
        if (st.is(GunCompat.AMMO)) return 1;
        int p = packSection(st);
        return p == 0 ? 2 : p == 1 ? 3 : p == 2 ? 4 : 5;
    }

    /** 讀玩家自訂的分區順序（客戶端設定）；格式不對就用預設。 */
    private static int[] order(boolean pack) {
        int n = pack ? 5 : 6;
        int[] d = new int[n];
        for (int i = 0; i < n; i++) d[i] = i;
        try {
            String s = (pack ? com.provinggrounds.config.PGClientConfig.CLIENT.packOrder : com.provinggrounds.config.PGClientConfig.CLIENT.nearOrder).get();
            String[] parts = s.split(",");
            if (parts.length != n) return d;
            int[] o = new int[n];
            boolean[] seen = new boolean[n];
            for (int i = 0; i < n; i++) {
                int v = Integer.parseInt(parts[i].trim());
                if (v < 0 || v >= n || seen[v]) return d;
                seen[v] = true;
                o[i] = v;
            }
            return o;
        } catch (RuntimeException e) {
            return d;
        }
    }

    /** 附近清單目前生效的順序：玩家沒自訂且身上已有兩把槍時，槍不置頂（排在可使用類別之後）；否則照設定。 */
    private int[] nearOrderNow() {
        int[] o = order(false);
        boolean isDefault = true;
        boolean shortGuns = minecraft != null && minecraft.player != null && gunCount() < 2;
        boolean on = true;
        try { on = com.provinggrounds.config.PGClientConfig.CLIENT.nearGunFirst.get(); } catch (RuntimeException ignored) { /* 設定未載入 */ }
        for (int i = 0; i < o.length; i++) if (o[i] != i) isDefault = false;
        if (isDefault && shortGuns && !on) return new int[] { 1, 2, 3, 4, 0, 5 }; // 關閉「缺槍置頂」：槍照一般順位排後面
        if (isDefault && minecraft != null && minecraft.player != null && gunCount() >= 2) return new int[] { 1, 2, 3, 4, 0, 5 };
        return o;
    }

    private static int posOf(int[] ord, int sec) {
        for (int i = 0; i < ord.length; i++) if (ord[i] == sec) return i;
        return sec;
    }

    /** 標題列代表哪個分區（不是分區標題回 -1）。 */
    private static int sectionOf(Cell c) {
        if (c.slot != null || c.panel == PANEL_EQUIP) return -1;
        String[] names = c.panel == PANEL_PACK ? PACK_SECTIONS : NEAR_SECTIONS;
        for (int i = 0; i < names.length; i++) if (names[i].equals(c.label)) return i;
        return -1;
    }

    /** 把某分區往前（dir＝-1）或往後（+1）移一格，跳過目前沒出現的分區，存進客戶端設定。 */
    private void moveSection(int panel, int sec, int dir) {
        boolean pack = panel == PANEL_PACK;
        int[] ord = order(pack);
        java.util.Set<Integer> present = new java.util.HashSet<>();
        for (Cell c : cells()) if (c.panel == panel) { int s = sectionOf(c); if (s >= 0) present.add(s); }
        if (!pack) ord = nearOrderNow(); // 以目前畫面上的順序為準，存檔後即成為自訂順序
        int i = posOf(ord, sec);
        int j = i + dir;
        while (j >= 0 && j < ord.length && !present.contains(ord[j])) j += dir;
        if (j < 0 || j >= ord.length) return;
        int t = ord[i]; ord[i] = ord[j]; ord[j] = t;
        StringBuilder sb = new StringBuilder();
        for (int k = 0; k < ord.length; k++) sb.append(k == 0 ? "" : ",").append(ord[k]);
        var v = pack ? com.provinggrounds.config.PGClientConfig.CLIENT.packOrder : com.provinggrounds.config.PGClientConfig.CLIENT.nearOrder;
        v.set(sb.toString());
        v.save();
        scrollA = scrollA; // 版面由 cells() 每次重算
    }

    /** 自己背包的分區：0 回復（電池、核心、繃帶、針頭、補品）、1 投擲物、2 配件、3 彈藥、4 其他。 */
    private static int packSection(ItemStack st) {
        net.minecraft.world.item.Item it = st.getItem();
        if (it instanceof com.provinggrounds.item.ArmorBatteryItem || it instanceof com.provinggrounds.item.EvolutionCoreItem
            || com.provinggrounds.modes.br.HotbarRules.kind(st) == com.provinggrounds.modes.br.HotbarRules.Kind.HEALING) return 0;
        if (com.provinggrounds.modes.br.HotbarRules.kind(st) == com.provinggrounds.modes.br.HotbarRules.Kind.THROWABLE) return 1;
        if (GunCompat.isAttachment(st)) return 2;
        if (st.is(GunCompat.AMMO)) return 3;
        return 4;
    }

    // ── 附近欄分類與排序（0.88.17）──
    private static final String[] FILTERS = { "全", "武", "彈", "補", "投", "配" };
    private static final String[] FILTER_NAMES = { "全部", "武器", "彈藥", "補給", "投擲", "配件" };
    private int filter; // 每次開畫面預設「全部」
    private final java.util.IdentityHashMap<ItemStack, Integer> rankCache = new java.util.IdentityHashMap<>();

    private boolean inFilter(ItemStack st) {
        if (filter == 0) return true;
        boolean weapon = GunCompat.classify(st) != GunClass.NONE || st.is(GunCompat.MELEE);
        boolean ammo = st.is(GunCompat.AMMO), att = GunCompat.isAttachment(st);
        boolean thr = com.provinggrounds.modes.br.HotbarRules.kind(st) == com.provinggrounds.modes.br.HotbarRules.Kind.THROWABLE;
        return switch (filter) {
            case 1 -> weapon;
            case 2 -> ammo;
            case 3 -> !weapon && !ammo && !att && !thr; // 補品、電池、核心、護甲、背包、其他
            case 4 -> thr;
            default -> att;
        };
    }

    /** 0.89.5 附近排序：身上槍未滿兩把時槍排第一、我的槍吃的子彈第二，其餘照 rank（有用／一般／用不到）。 */
    private int sortKey(ItemStack st) {
        if (minecraft == null || minecraft.player == null) return rank(st);
        if (GunCompat.classify(st) != GunClass.NONE && gunCount() < 2) return 5;
        if (st.is(GunCompat.AMMO) && rank(st) == 2) return 4;
        return rank(st);
    }

    private int gunCountCache = -1, gunCountTick = -1;
    private int gunCount() {
        int t = minecraft.player.tickCount;
        if (t != gunCountTick) {
            int n = 0;
            for (int i = 0; i < 36; i++) if (GunCompat.classify(minecraft.player.getInventory().getItem(i)) != GunClass.NONE) n++;
            gunCountCache = n; gunCountTick = t;
        }
        return gunCountCache;
    }

    /** 2＝有用（我的槍吃的子彈、我的槍裝得上的配件、比身上好的護甲／背包）、0＝用不到（沒有對應槍的子彈、裝不上的配件、較差的護甲／背包）、1＝一般。 */
    private int rank(ItemStack st) {
        if (minecraft == null || minecraft.player == null) return 1;
        if (rankCache.size() > 600) rankCache.clear();
        Integer hit = rankCache.get(st);
        if (hit != null) return hit;
        int r = 1;
        net.minecraft.world.entity.player.Player me = minecraft.player;
        if (st.is(GunCompat.AMMO) || GunCompat.isAttachment(st)) {
            boolean any = false, used = false;
            for (int i = 0; i < 36; i++) {
                ItemStack gun = me.getInventory().getItem(i);
                if (GunCompat.classify(gun) == GunClass.NONE) continue;
                any = true;
                if (st.is(GunCompat.AMMO) ? com.provinggrounds.compat.AmmoCategories.usesAmmo(gun, st) : GunCompat.canAttach(gun, st)) { used = true; break; }
            }
            r = used ? 2 : 0;
            if (!any && !used) r = 0;
        } else if (st.getItem() instanceof com.provinggrounds.item.BackpackItem || (st.getItem() instanceof net.minecraft.world.item.ArmorItem ar
                && ar.getEquipmentSlot() == net.minecraft.world.entity.EquipmentSlot.CHEST)) {
            r = betterGear(st, me.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST), com.provinggrounds.modes.br.Backpack.level(me)) ? 2 : 0;
        }
        rankCache.put(st, r);
        return r;
    }

    private void setFilter(int f) {
        filter = f;
        scrollA = 0;
        rankCache.clear();
    }

    private static final int FX = 32, FW = 14;

    /** 團隊模式沒有搜刮：附近沒有任何掉落物時整個「附近」欄不顯示（大逃殺照舊一直顯示）。 */
    private boolean nearHidden() {
        if (com.provinggrounds.modes.br.Backpack.clientRulesActive) return false; // 大逃殺：附近欄一直顯示（創造模式與團隊模式才依有無掉落物）
        PackMenu m = menu;
        for (int g = 0; g < m.groups.size(); g++) {
            if (!m.groups.get(g).ground() && m.kind(g) != 0) return false;
            int start = m.groupStart(g);
            for (int i = 0; i < m.groups.get(g).size(); i++) if (m.groups.get(g).ground() && m.slots.get(start + i).hasItem()) return false;
        }
        return true;
    }

    /** 有容量限制：只有大逃殺（非創造）。其他模式、創造模式容量無限。 */
    private boolean limited() {
        return com.provinggrounds.modes.br.Backpack.clientRulesActive && minecraft.player != null && !minecraft.player.isCreative();
    }

    private boolean creativeBtnHas(double mx, double my) {
        return mx >= leftPos + CX + CW - 66 && mx < leftPos + CX + CW - 4 && my >= topPos + 4 && my < topPos + 18;
    }

    /** 「原版背包」鈕（切成原版物品欄並記住）：創造模式排在「創造物品」左邊，其他模式放在右上角。 */
    private int vanillaBtnLeft() {
        return CX + CW - (minecraft.player != null && minecraft.player.isCreative() ? 120 : 66);
    }

    private boolean vanillaBtnHas(double mx, double my) {
        int l = leftPos + vanillaBtnLeft();
        return mx >= l && mx < l + 52 + (minecraft.player != null && minecraft.player.isCreative() ? 0 : 10) && my >= topPos + 4 && my < topPos + 18;
    }

    private int filterAt(double mx, double my) {
        if (nearHidden()) return -1;
        if (my < topPos + 4 || my >= topPos + 18) return -1;
        for (int i = 0; i < FILTERS.length; i++) {
            int x0 = leftPos + AX + FX + i * FW;
            if (mx >= x0 && mx < x0 + FW - 1) return i;
        }
        return -1;
    }
    @Nullable private Cell dragCell;
    /** 從槍上的配件格開始拖的配件（0.72.11）。 */
    @Nullable private Box dragBox;
    private double dragX, dragY;
    private long lastClickAt;
    @Nullable private Slot lastClickSlot;

    public PackScreen(PackMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageWidth = W;
        this.imageHeight = H;
    }

    // ── 排版 ────────────────────────────────────────────────────────────────

    private int visibleRows() { return (H - 8 - TOP - 32) / ROW; }

    /** 左側「附近」整個高度都能用。 */
    private int visibleRowsA() { return (H - 8 - TOP) / ROW; }

    private List<Cell> cells() {
        List<Cell> out = new ArrayList<>();
        PackMenu m = menu;
        // 左：附近
        List<Cell> a = new ArrayList<>();
        int crateN = 0;
        // 附近有兩個以上容器（箱子、墓碑）時合併成一份清單，依物品分類統一顯示；
        // 每一格仍是原來那個容器的 Slot，拿取走原本的點擊流程，所以一定對應到正確的箱子或墓碑（容器消失時該格自然從清單消失）。
        int containerGroups = 0;
        for (int g = 0; g < m.groups.size(); g++) if (!m.groups.get(g).ground() && m.kind(g) != 0) containerGroups++;
        boolean mergeNear = containerGroups >= 2;
        if (mergeNear) {
            List<Cell> items = new ArrayList<>();
            int nonEmptyAll = 0;
            for (int g = 0; g < m.groups.size(); g++) {
                if (!m.groups.get(g).ground() && m.kind(g) == 0) continue;
                int start = m.groupStart(g);
                for (int i = 0; i < m.groups.get(g).size(); i++) {
                    Slot sl = m.slots.get(start + i);
                    if (!sl.hasItem()) continue;
                    nonEmptyAll++;
                    if (inFilter(sl.getItem())) items.add(new Cell(sl, 0, 0, AW, ROW, PANEL_NEAR, ""));
                }
            }
            int[] ordM = nearOrderNow();
            items.sort((x, y) -> {
                int sx = posOf(ordM, nearSection(x.slot.getItem())), sy = posOf(ordM, nearSection(y.slot.getItem()));
                if (sx != sy) return Integer.compare(sx, sy);
                return Integer.compare(sortKey(y.slot.getItem()), sortKey(x.slot.getItem()));
            });
            a.add(new Cell(null, 0, 0, AW, ROW, PANEL_NEAR, "附近物品（" + containerGroups + " 個容器）" + (nonEmptyAll == 0 ? "（空）" : "")));
            int lastM = -1;
            for (Cell it : items) {
                int ns = nearSection(it.slot.getItem());
                if (ns != lastM) { a.add(new Cell(null, 0, 0, AW, ROW, PANEL_NEAR, NEAR_SECTIONS[ns])); lastM = ns; }
                a.add(it);
            }
        }
        for (int g = 0; g < m.groups.size() && !mergeNear; g++) {
            int start = m.groupStart(g);
            boolean ground = m.groups.get(g).ground();
            int kind = ground ? 3 : m.kind(g);
            if (kind == 0) continue; // 沒綁到箱子的欄位不顯示
            List<Slot> gs = new ArrayList<>();
            for (int i = 0; i < m.groups.get(g).size(); i++) gs.add(m.slots.get(start + i));
            // 0.88.17：附近一格一列不合併；依分類篩選；有用的排前面、用不到的排後面（同等級維持原順序）
            List<Cell> items = new ArrayList<>();
            for (Slot s : gs) if (s.hasItem() && inFilter(s.getItem())) items.add(new Cell(s, 0, 0, AW, ROW, PANEL_NEAR, ""));
            int[] ordN = nearOrderNow();
            items.sort((x, y) -> {
                int sx = posOf(ordN, nearSection(x.slot.getItem())), sy = posOf(ordN, nearSection(y.slot.getItem()));
                if (sx != sy) return Integer.compare(sx, sy);
                return Integer.compare(sortKey(y.slot.getItem()), sortKey(x.slot.getItem()));
            });
            List<Cell> withHeads = new ArrayList<>();
            int lastNs = -1;
            for (Cell it : items) {
                int ns = nearSection(it.slot.getItem());
                if (ns != lastNs) { withHeads.add(new Cell(null, 0, 0, AW, ROW, PANEL_NEAR, NEAR_SECTIONS[ns])); lastNs = ns; }
                withHeads.add(it);
            }
            items = withHeads;
            String title = ground ? "地面物品" : kind == 1 ? "物資箱 " + (++crateN) : "墓碑";
            if (filter != 0 && items.isEmpty()) continue;
            boolean noItems = items.isEmpty();
            a.add(new Cell(null, 0, 0, AW, ROW, PANEL_NEAR, title + (noItems ? "（空）" : "")));
            a.addAll(items);
        }
        if (m.groups.isEmpty()) a.add(new Cell(null, 0, 0, AW, ROW, PANEL_NEAR, "附近沒有東西"));
        if (nearHidden()) a.clear();
        countA = a.size();
        place(out, a, leftPos + AX, scrollA, visibleRowsA());
        // 中：背包（主背包＋快捷欄 3～8；1、2 槍與近戰顯示在裝備欄）
        List<Cell> b = new ArrayList<>();
        List<Slot> bs = new ArrayList<>();
        for (int i = 0; i < 27; i++) bs.add(m.slots.get(PackMenu.MAIN + i));
        for (int i = 3; i < 5; i++) bs.add(m.slots.get(PackMenu.HOTBAR + i));
        // 0.89.5：自己背包分區塊帶小標題，戰鬥中能用的在前：回復→投擲物→配件→彈藥→其他（區內能用的排前）
        int[] ordP = order(true);
        List<Cell> mine = merged(bs, BW, PANEL_PACK);
        mine.sort((x, y) -> {
            int sx = posOf(ordP, packSection(x.slot.getItem())), sy = posOf(ordP, packSection(y.slot.getItem()));
            if (sx != sy) return Integer.compare(sx, sy);
            return Integer.compare(rank(y.slot.getItem()), rank(x.slot.getItem()));
        });
        int lastSec = -1;
        for (Cell c : mine) {
            int sec = packSection(c.slot.getItem());
            if (sec != lastSec) { b.add(new Cell(null, 0, 0, BW, ROW, PANEL_PACK, PACK_SECTIONS[sec])); lastSec = sec; }
            b.add(c);
        }
        countB = b.size();
        place(out, b, leftPos + BX, scrollB, visibleRows());
        // 背包欄底下：快捷欄 6～9 四格（可拖進來；停在背包物品上按 6～9 也能直接放進去）
        for (int i = 5; i < 9; i++) {
            out.add(new Cell(m.slots.get(PackMenu.HOTBAR + i), leftPos + BX + 4 + (i - 5) * 28, topPos + H - 6 - 29, 24, 24, PANEL_EQUIP, String.valueOf(i + 1)));
        }
        // 中：角色預覽左側由上到下＝頭盔、背包、防彈背心；右側＝特殊道具在上、護腿與靴子在下（仿 PUBG 截圖）
        int cy = topPos + TOP + 4, lx = leftPos + CX + 3, rx = leftPos + CX + CW - 25;
        // 護甲只留胸甲一格（換一格＝全身替換，頭盔／護腿／靴子由伺服器跟著胸甲同階）
        if (!com.provinggrounds.modes.br.Backpack.clientRulesActive) {
            // 團隊模式與創造模式：沒有背包等級（容量固定），改列出頭盔、胸甲、護腿、靴子四格（商店是單件購買）
            String[] an = { "盔", "甲", "腿", "靴" };
            for (int i = 0; i < 4; i++) out.add(new Cell(m.slots.get(PackMenu.ARMOR + i), lx, cy + 26 + i * 26, 22, 22, PANEL_EQUIP, an[i]));
        } else {
            out.add(new Cell(m.slots.get(PackMenu.BACKPACK), lx, cy + 52, 22, 22, PANEL_EQUIP, "包"));
            out.add(new Cell(m.slots.get(PackMenu.ARMOR + 1), lx, cy + 78, 22, 22, PANEL_EQUIP, "甲"));
        }
        // 右：主武器 1、2（高格，下面一排配件格）、近戰在最下
        for (int i = 0; i < 2; i++) {
            out.add(new Cell(m.slots.get(PackMenu.HOTBAR + i), leftPos + EX, topPos + TOP + i * (WH + 26), EW, WH, PANEL_EQUIP, (i + 1) + "  主武器"));
        }
        out.add(new Cell(m.slots.get(PackMenu.HOTBAR + 2), leftPos + EX, topPos + TOP + 2 * (WH + 26) + 6, EW / 2 - 2, ROW + 6, PANEL_EQUIP, "3  近戰"));
        out.add(new Cell(m.slots.get(PackMenu.SPECIAL), leftPos + EX + EW / 2 + 2, topPos + TOP + 2 * (WH + 26) + 6, EW / 2 - 2, ROW + 6, PANEL_EQUIP, "特殊道具"));
        return out;
    }

    private void place(List<Cell> out, List<Cell> list, int x, int scroll, int vis) {
        for (int i = 0; i < vis && scroll + i < list.size(); i++) {
            Cell c = list.get(scroll + i);
            out.add(new Cell(c.slot, c.all, x, topPos + TOP + i * ROW, c.w, c.h - 1, c.panel, c.label));
        }
    }

    @Nullable
    private Cell cellAt(double mx, double my) {
        for (Cell c : cells()) if (c.has(mx, my)) return c;
        return null;
    }

    private int panelAt(double mx) {
        if (mx < leftPos + BX - 2) return PANEL_NEAR;
        if (mx < leftPos + CX - 2) return PANEL_PACK;
        return PANEL_EQUIP;
    }

    // ── 配件格（每把槍下面一排，仿 PUBG）──────────────────────────────────────

    private boolean isMyGun(@Nullable Slot s) {
        return s != null && s.hasItem() && s.container == minecraft.player.getInventory() && GunCompat.classify(s.getItem()) != GunClass.NONE;
    }

    /** 一個配件格：哪把槍、哪個部位、位置。 */
    private record Box(Slot gun, int type, int x, int y) {
        boolean has(double mx, double my) { return mx >= x && mx < x + 23 && my >= y && my < y + 22; }
    }

    private List<Box> boxes() {
        List<Box> out = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            int y = topPos + TOP + i * (WH + 26) + WH + 2;
            Slot gun = menu.slots.get(PackMenu.HOTBAR + i);
            if (!isMyGun(gun)) continue;
            for (int t = 0; t < ATT_TYPES.length; t++) out.add(new Box(gun, t, leftPos + EX + t * 24, y + 1));
        }
        return out;
    }

    @Nullable
    private Box boxAt(double mx, double my) {
        for (Box b : boxes()) if (b.has(mx, my)) return b;
        return null;
    }

    /** 拖著（或拿著）的配件；沒有回空。 */
    private ItemStack heldAttachment() {
        if (dragBox != null) return GunCompat.installedAttachmentStack(dragBox.gun.getItem(), ATT_TYPES[dragBox.type]);
        ItemStack held = menu.getCarried().isEmpty() && dragCell != null && dragCell.slot != null ? dragCell.slot.getItem() : menu.getCarried();
        return !held.isEmpty() && GunCompat.isAttachment(held) ? held : ItemStack.EMPTY;
    }

    private void drawBoxes(GuiGraphics g, int mx, int my) {
        ItemStack held = heldAttachment();
        String heldType = held.isEmpty() ? null : GunCompat.attachmentType(held);
        for (Box b : boxes()) {
            ItemStack gun = b.gun.getItem();
            boolean allowed = GunCompat.allowedAttachmentTypes(gun).contains(ATT_TYPES[b.type]);
            ItemStack inst = GunCompat.installedAttachmentStack(gun, ATT_TYPES[b.type]);
            int bg = allowed ? (b.has(mx, my) ? 0x60FFFFFF : ROWBG) : 0x10FFFFFF;
            if (!held.isEmpty() && allowed && ATT_TYPES[b.type].equals(heldType)) bg = GunCompat.canAttach(gun, held) ? 0x9040C060 : 0x60C04040;
            g.fill(b.x, b.y, b.x + 22, b.y + 21, bg);
            if (b.has(mx, my) && allowed) glow(g, b.x, b.y, 22, 21, true);
            if (inst.isEmpty()) {
                String nm = ATT_NAMES[b.type];
                int col = allowed ? DIM : 0xFF505868;
                if (nm.length() <= 2) g.drawCenteredString(font, nm, b.x + 11, b.y + 7, col);
                else { // 超過兩字分兩行（瞄準／鏡、擴容／彈匣）
                    int cut = nm.length() / 2;
                    g.drawCenteredString(font, nm.substring(0, cut), b.x + 11, b.y + 2, col);
                    g.drawCenteredString(font, nm.substring(cut), b.x + 11, b.y + 11, col);
                }
            }
            else g.renderItem(inst, b.x + 3, b.y + 3);
        }
    }

    /** 把背包或附近的配件裝到槍上：拿起 → 右鍵點槍（伺服器處理，換下的舊配件在游標上）→ 剩下的放回原格。 */
    private void installTo(Slot src, Slot gun) {
        ItemStack att = src.getItem();
        if (!isMyGun(gun)) return;
        if (!GunCompat.canAttach(gun.getItem(), att)) {
            if (minecraft.player != null) minecraft.player.displayClientMessage(Component.literal("這把槍不能裝這個配件").withStyle(net.minecraft.ChatFormatting.RED), true);
            return;
        }
        click(src, ClickType.PICKUP);
        slotClicked(gun, gun.index, 1, ClickType.PICKUP);
        click(src, ClickType.PICKUP);
    }

    // ── 繪製 ────────────────────────────────────────────────────────────────

    @Override
    protected void renderBg(GuiGraphics g, float partial, int mx, int my) {
        g.fill(leftPos - 4, topPos - 4, leftPos + W + 4, topPos + H + 4, 0xFF2A3344);
        g.fill(leftPos - 3, topPos - 3, leftPos + W + 3, topPos + H + 3, 0xF00A0E16);
        boolean hideNear = nearHidden();
        if (!hideNear) panel(g, AX, AW, "附近");
        for (int i = 0; i < FILTERS.length && !hideNear; i++) {
            int x0 = leftPos + AX + FX + i * FW;
            boolean on = i == filter, over = filterAt(mx, my) == i;
            g.fill(x0, topPos + 5, x0 + FW - 1, topPos + 17, on ? 0xB0E8D060 : over ? 0x60FFFFFF : ROWBG);
            g.drawCenteredString(font, FILTERS[i], x0 + (FW - 1) / 2, topPos + 7, on ? 0xFF101010 : 0xFFFFFFFF);
        }
        panel(g, BX, BW, "背包");
        panel(g, CX, CW, "裝備");
        panel(g, EX, EW, "武器");
        drawPreview(g, mx, my);
        drawBoxes(g, mx, my);
        for (Cell c : cells()) {
            boolean hover = c.has(mx, my);
            if (c.slot == null) { // 群組標題
                g.drawString(font, c.label, c.x + 3, c.y + 5, HEAD, false);
                if (sectionOf(c) >= 0) { // 分區標題：右側 ▲▼ 調整順序
                    g.drawString(font, "▲", c.x + c.w - 24, c.y + 5, DIM, false);
                    g.drawString(font, "▼", c.x + c.w - 12, c.y + 5, DIM, false);
                }
                continue;
            }
            ItemStack st = c.slot.getItem();
            int nearRank = c.panel == PANEL_NEAR && !st.isEmpty() ? rank(st) : 1;
            g.fill(c.x, c.y, c.x + c.w, c.y + c.h, hover ? 0x60FFFFFF : nearRank == 2 ? 0x50E8D060 : ROWBG);
            if (hover && !st.isEmpty()) glow(g, c.x, c.y, c.w, c.h, isGunOrAtt(st));
            if (c.panel == PANEL_EQUIP && c.w < 30) { // 只有圖示的方格
                if (st.isEmpty()) g.drawCenteredString(font, c.label, c.x + c.w / 2, c.y + 7, DIM);
                else g.renderItem(st, c.x + 3, c.y + 3);
            } else if (c.panel == PANEL_EQUIP) {
                g.drawString(font, c.label, c.x + 3, c.y + (c.h - 8) / 2, st.isEmpty() ? DIM : 0xFF707888, false);
                if (!st.isEmpty()) {
                    if (c.h >= 30) { // 主武器大格：圖示放大
                        g.pose().pushPose();
                        g.pose().translate(c.x + c.w - 40, c.y + 1, 0);
                        g.pose().scale(2f, 2f, 1f);
                        g.renderItem(st, 0, 0);
                        g.pose().popPose();
                    } else {
                        g.renderItem(st, c.x + c.w - 18, c.y + (c.h - 16) / 2);
                        g.renderItemDecorations(font, st, c.x + c.w - 18, c.y + (c.h - 16) / 2);
                    }
                }
            } else {
                boolean usingRow = minecraft.player != null && c.panel == PANEL_PACK && minecraft.player.isUsingItem()
                    && ItemStack.isSameItemSameTags(minecraft.player.getUseItem(), st);
                int useDur = usingRow ? minecraft.player.getUseItem().getUseDuration() : 0;
                if (usingRow && useDur > 0 && useDur < 2000) { // 正在使用的物品列：由左往右填滿進度，右側秒數
                    float remain = minecraft.player.getUseItemRemainingTicks() - minecraft.getFrameTime();
                    float prog = Math.max(0f, Math.min(1f, 1f - remain / useDur));
                    g.fill(c.x, c.y, c.x + (int) (c.w * prog), c.y + c.h, 0x6040C0FF);
                } else usingRow = false;
                g.renderItem(st, c.x + 1, c.y + 1);
                int tot = Math.max(st.getCount(), c.total());
                String cnt = tot > 1 ? "×" + tot : "";
                double w = Capacity.weightOf(st) * tot;
                String wt = usingRow ? String.format("%.1fs", Math.max(0f, minecraft.player.getUseItemRemainingTicks() / 20f)) : limited() ? (int) Math.ceil(w) + "" : "";
                int right = c.x + c.w - 3;
                g.drawString(font, wt, right - font.width(wt), c.y + 5, DIM, false);
                if (!cnt.isEmpty()) g.drawString(font, cnt, right - font.width(wt) - 4 - font.width(cnt), c.y + 5, 0xFFFFFFFF, false);
                int nameW = c.w - 20 - font.width(wt) - font.width(cnt) - 10;
                g.drawString(font, font.plainSubstrByWidth(st.getHoverName().getString(), Math.max(10, nameW)), c.x + 20, c.y + 5, 0xFFFFFFFF, false);
                // 0.89.5：附近的物品背包裝不下（一個都放不進去）就變暗並標紅字；不相容的配件不再變暗，只排後面
                if (c.panel == PANEL_NEAR && minecraft.player != null && Capacity.fits(minecraft.player, st) <= 0) {
                    if (!hover) g.fill(c.x, c.y, c.x + c.w, c.y + c.h, 0x90101620);
                    g.drawString(font, "放不下", right - font.width(wt) - 4 - font.width(cnt) - 6 - font.width("放不下"), c.y + 5, 0xFFFF6060, false);
                }
            }
        }
        drawHints(g, mx, my);
        { // 切成原版物品欄（記住選擇，所有模式都有）
            boolean over = vanillaBtnHas(mx, my);
            int l = leftPos + vanillaBtnLeft(), w = 52 + (minecraft.player.isCreative() ? 0 : 10);
            g.fill(l, topPos + 4, l + w, topPos + 18, over ? 0xB0E8D060 : 0x60FFFFFF);
            g.drawCenteredString(font, "原版背包", l + w / 2, topPos + 7, over ? 0xFF101010 : 0xFFFFFFFF);
        }
        if (minecraft.player.isCreative()) { // 創造模式：切換到原版創造物品清單
            boolean over = creativeBtnHas(mx, my);
            g.fill(leftPos + CX + CW - 66, topPos + 4, leftPos + CX + CW - 4, topPos + 18, over ? 0xB0E8D060 : 0x60FFFFFF);
            g.drawCenteredString(font, "創造物品", leftPos + CX + CW - 35, topPos + 7, over ? 0xFF101010 : 0xFFFFFFFF);
        }
        // 容量條（只有大逃殺有容量限制；其他模式與創造模式容量無限，不顯示）
        if (limited()) {
            double used = Capacity.used(minecraft.player);
            int cap = Capacity.capacity(minecraft.player);
            int by = topPos + H - 14;
            g.fill(leftPos + CX + 4, by, leftPos + CX + CW - 4, by + 5, 0xFF303844);
            g.fill(leftPos + CX + 4, by, leftPos + CX + 4 + (int) ((CW - 8) * Math.min(1.0, used / cap)), by + 5, used > cap ? 0xFFE04040 : 0xFF4CC864);
            g.drawString(font, String.format("容量 %d／%d", (int) Math.ceil(used), cap), leftPos + CX + 4, by - 10, used > cap ? 0xFFFF5555 : 0xFFFFFFFF, false);
        }
        g.drawString(font, "拖曳或雙擊移動　左鍵點補品／投擲物直接使用　右鍵丟棄　滾輪捲動清單　停在物品上按 6～9 放入快捷欄　背包鍵關閉", leftPos + AX, topPos + H, DIM, false);
    }

    /** 黃色外框（兩格粗），最後一輪畫，不會被後面的格子蓋掉。 */
    private void outline(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x - 2, y - 2, x + w + 2, y, color);
        g.fill(x - 2, y + h, x + w + 2, y + h + 2, color);
        g.fill(x - 2, y, x, y + h, color);
        g.fill(x + w, y, x + w + 2, y + h, color);
    }

    /**
     * 可安裝提示（仿 PUBG）：停在槍上，清單裡裝得上的配件亮黃框；停在（或拖著）配件上，裝得上的槍與對應配件格亮黃框。
     * 滑鼠停留的槍與配件本身也在最上層畫黃框，不會被相鄰列蓋掉。
     */
    /** 這件背包或胸甲比身上的高階。 */
    private static boolean betterGear(ItemStack st, ItemStack wornChest, int myPackLevel) {
        if (st.getItem() instanceof com.provinggrounds.item.BackpackItem b) return b.level() > myPackLevel;
        if (st.getItem() instanceof net.minecraft.world.item.ArmorItem a && a.getEquipmentSlot() == net.minecraft.world.entity.EquipmentSlot.CHEST)
            return com.provinggrounds.core.EvoShieldSystem.tierOf(st).ordinal() > com.provinggrounds.core.EvoShieldSystem.tierOf(wornChest).ordinal();
        return false;
    }

    private void drawHints(GuiGraphics g, int mx, int my) {
        final int YEL = 0xFFFFE070;
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        boolean dragging = dragCell != null && dragCell.slot != null && Math.hypot(mx - dragX, my - dragY) > 5;
        Cell hc = cellAt(mx, my);
        ItemStack hs = dragging ? dragCell.slot.getItem() : !menu.getCarried().isEmpty() ? menu.getCarried()
            : hc != null && hc.slot != null ? hc.slot.getItem() : ItemStack.EMPTY;
        if (hc != null && hc.slot != null && !dragging && hc.slot.hasItem() && isGunOrAtt(hc.slot.getItem())) outline(g, hc.x, hc.y, hc.w, hc.h, YEL);
        // 背包、胸甲：比身上高階的，該列與身上對應格畫黃框
        if (minecraft.player != null) {
            ItemStack wornChest = minecraft.player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST);
            int myPack = com.provinggrounds.modes.br.Backpack.level(minecraft.player);
            List<Cell> all = cells();
            if (hc != null && hc.slot != null && hc.panel != PANEL_EQUIP && hc.slot.hasItem() && !dragging && betterGear(hc.slot.getItem(), wornChest, myPack))
                outline(g, hc.x, hc.y, hc.w, hc.h, YEL);
            if (!hs.isEmpty() && betterGear(hs, wornChest, myPack)) {
                for (Cell c : all) {
                    if (c.slot == null || c.panel != PANEL_EQUIP) continue;
                    boolean isPack = hs.getItem() instanceof com.provinggrounds.item.BackpackItem;
                    if ((isPack && c.slot.index == PackMenu.BACKPACK) || (!isPack && c.slot.index == PackMenu.ARMOR + 1)) outline(g, c.x, c.y, c.w, c.h, YEL);
                }
            }
        }
        Box hb = boxAt(mx, my);
        if (hb != null && GunCompat.allowedAttachmentTypes(hb.gun.getItem()).contains(ATT_TYPES[hb.type])) outline(g, hb.x, hb.y, 22, 21, YEL);
        if (!hs.isEmpty()) {
            if (GunCompat.classify(hs) != GunClass.NONE) {
                for (Cell c : cells()) {
                    if (c.slot == null || c.panel == PANEL_EQUIP || !c.slot.hasItem()) continue;
                    ItemStack st = c.slot.getItem();
                    if (GunCompat.isAttachment(st) && GunCompat.canAttach(hs, st)) outline(g, c.x, c.y, c.w, c.h, YEL);
                }
            } else if (GunCompat.isAttachment(hs)) {
                String type = GunCompat.attachmentType(hs);
                for (Cell c : cells()) {
                    if (c.slot == null || c.panel != PANEL_EQUIP || !isMyGun(c.slot)) continue;
                    if (GunCompat.canAttach(c.slot.getItem(), hs)) outline(g, c.x, c.y, c.w, c.h, YEL);
                }
                for (Box b : boxes()) {
                    if (ATT_TYPES[b.type].equals(type) && GunCompat.canAttach(b.gun.getItem(), hs)) outline(g, b.x, b.y, 22, 21, YEL);
                }
            }
        }
        g.pose().popPose();
    }

    private boolean isGunOrAtt(ItemStack st) {
        return GunCompat.classify(st) != GunClass.NONE || GunCompat.isAttachment(st);
    }

    /** 滑鼠停在上面時發光：外圈金色邊框＋內側亮光；槍與配件更亮。 */
    private void glow(GuiGraphics g, int x, int y, int w, int h, boolean strong) {
        int edge = strong ? 0xFFFFE070 : 0xB0FFFFFF;
        g.fill(x, y, x + w, y + h, strong ? 0x40FFE070 : 0x20FFFFFF);
        g.fill(x - 1, y - 1, x + w + 1, y, edge);
        g.fill(x - 1, y + h, x + w + 1, y + h + 1, edge);
        g.fill(x - 1, y, x, y + h, edge);
        g.fill(x + w, y, x + w + 1, y + h, edge);
    }

    private void drawPreview(GuiGraphics g, int mx, int my) {
        int cx = leftPos + CX + CW / 2, base = topPos + TOP + 140;
        g.fill(leftPos + CX + 28, topPos + TOP + 2, leftPos + CX + CW - 28, topPos + TOP + 150, 0x30000000);
        net.minecraft.client.gui.screens.inventory.InventoryScreen.renderEntityInInventoryFollowsMouse(g, cx, base, 58, cx - mx, base - 52 - my, minecraft.player);
    }

    /** 不要原版的變暗背景：半透明面板直接蓋在遊戲畫面上（遊戲不暫停）。 */
    @Override
    public void renderBackground(GuiGraphics g) {}

    private void panel(GuiGraphics g, int x, int w, String title) {
        g.fill(leftPos + x, topPos, leftPos + x + w, topPos + H - 6, BG);
        g.drawString(font, title, leftPos + x + 4, topPos + 8, HEAD, false);
        g.fill(leftPos + x + 2, topPos + 20, leftPos + x + w - 2, topPos + 21, 0xFF2A3344);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mx, int my) {}

    // ── 全螢幕縮放：版面用固定的設計座標（W×H），畫面依視窗大小整體放大或縮小並置中 ──
    private float sc = 1f, ox, oy;

    private void fitScale() {
        sc = Math.max(0.5f, Math.min(2.6f, Math.min(width / (float) (W + 16), height / (float) (H + 24))));
        ox = (width - W * sc) / 2f;
        oy = (height - H * sc) / 2f;
    }

    @Override
    protected void init() {
        super.init();
        leftPos = 0;
        topPos = 0;
        fitScale();
    }

    @Override
    public void render(GuiGraphics g, int rmx, int rmy, float partial) {
        fitScale();
        g.fill(0, 0, width, height, 0x99060A12); // 全螢幕半透明深色底（仍看得到外面）
        int mx = (int) ((rmx - ox) / sc), my = (int) ((rmy - oy) / sc);
        hoveredSlot = null;
        g.pose().pushPose();
        g.pose().translate(ox, oy, 0);
        g.pose().scale(sc, sc, 1f);
        super.render(g, mx, my, partial);
        drawDialog(g, mx, my);
        boolean dragging = dragCell != null && dragCell.slot != null && Math.hypot(mx - dragX, my - dragY) > 5;
        if (dragging) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 400);
            g.renderItem(dragCell.slot.getItem(), mx - 8, my - 8);
            g.pose().popPose();
        }
        if (dragBox != null && Math.hypot(mx - dragX, my - dragY) > 5) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 400);
            g.renderItem(GunCompat.installedAttachmentStack(dragBox.gun.getItem(), ATT_TYPES[dragBox.type]), mx - 8, my - 8);
            g.pose().popPose();
            dragging = true;
        }
        g.pose().popPose();
        if (!dragging) {
            Cell c = cellAt(mx, my);
            hoveredSlot = c == null ? null : c.slot; // 原版的 findSlot 是 private，這裡自己設定懸停格再畫提示（提示用真實座標，才不會超出畫面）
            Box bx = boxAt(mx, my);
            ItemStack inst = bx != null ? GunCompat.installedAttachmentStack(bx.gun.getItem(), ATT_TYPES[bx.type]) : ItemStack.EMPTY;
            int fh = filterAt(mx, my);
            if (fh >= 0) g.renderTooltip(font, Component.literal(FILTER_NAMES[fh]), rmx, rmy);
            else if (!inst.isEmpty()) g.renderTooltip(font, inst, rmx, rmy);
            else renderTooltip(g, rmx, rmy);
        }
    }

    // ── 操作 ────────────────────────────────────────────────────────────────

    private void click(Slot s, ClickType t) {
        slotClicked(s, s.index, 0, t);
    }

    private void moveBetween(Slot from, Slot to) {
        click(from, ClickType.PICKUP);
        click(to, ClickType.PICKUP);
        if (!menu.getCarried().isEmpty()) click(from, ClickType.PICKUP); // 放不進去：放回原格
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        mx = (mx - ox) / sc;
        my = (my - oy) / sc;
        if (dialogCell != null) return dialogClick(mx, my);
        if (button == 0 && minecraft.player != null && vanillaBtnHas(mx, my)) {
            ClientNearbyOpen.switchToVanilla();
            return true;
        }
        if (button == 0 && minecraft.player != null && minecraft.player.isCreative() && creativeBtnHas(mx, my)) {
            ClientNearbyOpen.openCreative();
            return true;
        }
        int fi = button == 0 ? filterAt(mx, my) : -1;
        if (fi >= 0) { setFilter(fi); return true; }
        Box bx = boxAt(mx, my);
        if (bx != null && button == 0) { // 點配件格：拆下那個部位的配件放進背包
            if (!GunCompat.installedAttachmentStack(bx.gun.getItem(), ATT_TYPES[bx.type]).isEmpty()) {
                dragBox = bx; // 點一下＝拆下（放開時判斷）；拖到另一把槍＝搬過去或交換
                dragX = mx;
                dragY = my;
            }
            return true;
        }
        Cell c = cellAt(mx, my);
        if (c != null && c.slot == null && button == 0 && sectionOf(c) >= 0 && mx >= c.x + c.w - 26) {
            moveSection(c.panel, sectionOf(c), mx < c.x + c.w - 13 ? -1 : 1);
            return true;
        }
        if (c == null || c.slot == null || !c.slot.hasItem()) return false;
        if (button == 1) { // 右鍵丟棄一組（附近清單的不丟）；Shift＋右鍵選丟棄數量
            if (c.panel == PANEL_NEAR) return true;
            if (c.panel == PANEL_EQUIP) { // 裝備格：照舊整件丟
                click(c.slot, ClickType.PICKUP);
                slotClicked(null, -999, 0, ClickType.PICKUP);
            } else if (c.total() > 1) { // 總數大於 1：開拉桿選數量（預設拉滿）；總數 1 直接丟
                dialogCell = c;
                dialogQty = c.total();
            } else {
                dropAmount(c, 1);
            }
            return true;
        }
        if (button != 0) return false;
        long now = Util.getMillis();
        if (lastClickSlot == c.slot && now - lastClickAt < 300 && !clickUses(c)) { // 雙擊：移到另一欄（補品／投擲物單擊就有動作，不支援雙擊）
            lastClickSlot = null;
            dragCell = null;
            quickMove(c);
            return true;
        }
        lastClickSlot = c.slot;
        lastClickAt = now;
        dragCell = c;
        dragX = mx;
        dragY = my;
        return true;
    }

    private void quickMove(Cell c) {
        if (c.panel == PANEL_EQUIP) { // 脫下：放到背包空格
            Slot e = firstEmpty(PackMenu.MAIN, PackMenu.MAIN + 27, c.slot.getItem());
            if (e != null) moveBetween(c.slot, e);
        } else {
            for (Slot s : c.all) click(s, ClickType.QUICK_MOVE); // 合併列：整組一起移
        }
    }

    /** 從這一列丟出 n 個（跨多格時依序扣）；伺服器一次一格，丟成一個掉落物。 */
    private void dropAmount(Cell c, int n) {
        int left = n;
        for (Slot s : c.all) {
            if (left <= 0) break;
            int take = Math.min(left, s.getItem().getCount());
            if (take <= 0) continue;
            PGNetwork.sendToServer(new com.provinggrounds.network.DropAmountPacket(menu.containerId, s.index, take));
            left -= take;
        }
    }

    // ── 丟棄數量視窗（Shift＋右鍵）──
    @Nullable private Cell dialogCell;
    private int dialogQty;
    private static final int DLG_W = 170, DLG_H = 64;

    private int dlgX() { return leftPos + (W - DLG_W) / 2; }
    private int dlgY() { return topPos + (H - DLG_H) / 2; }

    private boolean dialogDragging;

    private int trackX0() { return dlgX() + 10; }
    private int trackX1() { return dlgX() + DLG_W - 10; }

    private void setQtyFromMouse(double mx) {
        int tot = dialogCell.total();
        double f = (mx - trackX0()) / (double) (trackX1() - trackX0());
        dialogQty = Math.max(1, Math.min(tot, 1 + (int) Math.round(f * (tot - 1))));
    }

    private void drawDialog(GuiGraphics g, int mx, int my) {
        if (dialogCell == null) return;
        int tot = dialogCell.total();
        if (tot < 1 || !dialogCell.slot.hasItem()) { dialogCell = null; return; } // 東西被用掉或搬走了
        dialogQty = Math.max(1, Math.min(tot, dialogQty));
        int x = dlgX(), y = dlgY();
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        g.fill(x - 2, y - 2, x + DLG_W + 2, y + DLG_H + 2, 0xFF2A3344);
        g.fill(x, y, x + DLG_W, y + DLG_H, 0xF0101620);
        g.drawString(font, "丟棄 " + dialogCell.slot.getItem().getHoverName().getString(), x + 6, y + 5, HEAD, false);
        g.drawCenteredString(font, dialogQty + " ／ " + tot, x + DLG_W / 2, y + 18, 0xFFFFFFFF);
        // 水平拉桿（1～總數）
        int x0 = trackX0(), x1 = trackX1();
        g.fill(x0, y + 37, x1, y + 41, 0xFF303844);
        int hx = x0 + (tot <= 1 ? (x1 - x0) : (int) ((x1 - x0) * (dialogQty - 1) / (double) (tot - 1)));
        g.fill(x0, y + 37, hx, y + 41, 0xFF4CC864);
        g.fill(hx - 3, y + 32, hx + 3, y + 46, 0xFFFFFFFF);
        g.fill(x + 6, y + 48, x + 80, y + 60, mx >= x + 6 && mx < x + 80 && my >= y + 48 && my < y + 60 ? 0xB040C060 : 0x7040C060);
        g.drawCenteredString(font, "丟棄", x + 43, y + 50, 0xFFFFFFFF);
        g.fill(x + 90, y + 48, x + 164, y + 60, mx >= x + 90 && mx < x + 164 && my >= y + 48 && my < y + 60 ? 0xB0C04040 : 0x70C04040);
        g.drawCenteredString(font, "取消", x + 127, y + 50, 0xFFFFFFFF);
        g.pose().popPose();
    }

    /** 視窗開著時吃掉所有點擊。 */
    private boolean dialogClick(double mx, double my) {
        int x = dlgX(), y = dlgY();
        if (my >= y + 30 && my < y + 47 && mx >= trackX0() - 6 && mx <= trackX1() + 6) {
            dialogDragging = true;
            setQtyFromMouse(mx);
        } else if (my >= y + 48 && my < y + 60) {
            if (mx >= x + 6 && mx < x + 80) { dropAmount(dialogCell, dialogQty); dialogCell = null; }
            else if (mx >= x + 90 && mx < x + 164) dialogCell = null;
        } else if (mx < x || mx > x + DLG_W || my < y || my > y + DLG_H) {
            dialogCell = null;
        }
        return true;
    }

    // ── 左鍵單擊直接使用（計畫書 45）──

    private boolean brAlive() {
        return ClientPackUse.playing();
    }

    /** 這一列單擊會動作：背包清單或快捷欄 6～9 格裡的補品、電池、核心、投擲物（只限大逃殺存活時）。 */
    private boolean clickUses(@Nullable Cell c) {
        if (c == null || c.slot == null || !c.slot.hasItem() || !brAlive()) return false;
        if (c.panel != PANEL_PACK && !(c.panel == PANEL_EQUIP && c.slot.container == minecraft.player.getInventory() && c.slot.getContainerSlot() >= 5 && c.slot.getContainerSlot() <= 8)) return false;
        var k = com.provinggrounds.modes.br.HotbarRules.kind(c.slot.getItem());
        return k == com.provinggrounds.modes.br.HotbarRules.Kind.HEALING || k == com.provinggrounds.modes.br.HotbarRules.Kind.THROWABLE;
    }

    private void onSingleClick(Cell c) {
        if (!clickUses(c)) return;
        var player = minecraft.player;
        if (player == null) return;
        boolean heal = com.provinggrounds.modes.br.HotbarRules.kind(c.slot.getItem()) == com.provinggrounds.modes.br.HotbarRules.Kind.HEALING;
        int target = heal ? com.provinggrounds.modes.br.HotbarRules.HEAL : com.provinggrounds.modes.br.HotbarRules.THROW;
        Slot pick = null;
        for (Slot s : c.all) {
            if (s.container != player.getInventory() || !s.hasItem()) continue;
            if (s.getContainerSlot() == target) { pick = s; break; }
            if (pick == null) pick = s;
        }
        if (pick == null) return;
        ItemStack st = pick.getItem();
        if (heal && player.isUsingItem() && ItemStack.isSameItemSameTags(player.getUseItem(), st)) { // 讀條中再點同一個物品＝取消
            PGNetwork.sendToServer(new com.provinggrounds.network.WheelSelectPacket(target, com.provinggrounds.network.WheelSelectPacket.OPENED));
            player.stopUsingItem();
            return;
        }
        PGNetwork.sendToServer(new com.provinggrounds.network.WheelSelectPacket(target, pick.getContainerSlot()));
        if (heal) ClientPackUse.begin(target, st); // 換好格之後自動開始使用，背包不關
    }

    @Nullable
    private Slot firstEmpty(int from, int to, ItemStack stack) {
        for (int i = from; i < to; i++) {
            Slot s = menu.slots.get(i);
            if (!s.hasItem() && s.mayPlace(stack)) return s;
        }
        return null;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (dialogCell != null) {
            if (key == 256) dialogCell = null; // Esc 只關視窗
            else if (key == 257 || key == 335) { dropAmount(dialogCell, dialogQty); dialogCell = null; }
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        mx = (mx - ox) / sc;
        my = (my - oy) / sc;
        dx /= sc;
        dy /= sc;
        if (dialogCell != null && dialogDragging) { setQtyFromMouse(mx); return true; }
        return dragCell != null || dragBox != null || super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        mx = (mx - ox) / sc;
        my = (my - oy) / sc;
        if (dialogDragging) { dialogDragging = false; return true; }
        if (dragBox != null && button == 0) {
            Box from = dragBox;
            dragBox = null;
            String type = ATT_TYPES[from.type];
            if (Math.hypot(mx - dragX, my - dragY) <= 5) { // 只是點一下：拆下放進背包
                PGNetwork.sendToServer(new DetachAttachmentPacket(menu.containerId, from.gun.index, type));
                return true;
            }
            Slot dst = null;
            Box tb = boxAt(mx, my);
            if (tb != null) dst = tb.gun;
            else { Cell tc = cellAt(mx, my); if (tc != null && isMyGun(tc.slot)) dst = tc.slot; }
            if (dst != null && dst != from.gun) {
                PGNetwork.sendToServer(new com.provinggrounds.network.MoveAttachmentPacket(menu.containerId, from.gun.index, dst.index, type));
            } else if (dst == null && panelAt(mx) == PANEL_PACK) { // 拖回背包清單：拆下
                PGNetwork.sendToServer(new DetachAttachmentPacket(menu.containerId, from.gun.index, type));
            }
            return true;
        }
        Cell src = dragCell;
        dragCell = null;
        if (src == null || button != 0 || src.slot == null) return super.mouseReleased(mx, my, button);
        if (Math.hypot(mx - dragX, my - dragY) <= 5) { onSingleClick(src); return true; } // 只是點一下（雙擊在按下時處理）
        if (!src.slot.hasItem()) return true;
        if (GunCompat.isAttachment(src.slot.getItem())) { // 配件拖到槍或配件欄：裝上去
            Slot gun = null;
            Box bx = boxAt(mx, my);
            if (bx != null) gun = bx.gun;
            else { Cell tc = cellAt(mx, my); if (tc != null && isMyGun(tc.slot)) gun = tc.slot; }
            if (gun != null) { installTo(src.slot, gun); return true; }
        }
        boolean outside = mx < leftPos - 4 || mx > leftPos + W + 4 || my < topPos - 4 || my > topPos + H + 4;
        if (outside) {
            if (src.panel == PANEL_PACK && src.total() > 1) { dialogCell = src; dialogQty = src.total(); return true; }
            if (src.panel != PANEL_NEAR) {
                click(src.slot, ClickType.PICKUP);
                slotClicked(null, -999, 0, ClickType.PICKUP);
            }
            return true;
        }
        Cell t = cellAt(mx, my);
        if (t != null && t.panel == PANEL_EQUIP && t.slot != null) {
            if (t.slot != src.slot) moveBetween(src.slot, t.slot);
            return true;
        }
        int panel = t != null ? t.panel : panelAt(mx);
        if (panel == src.panel || panel == PANEL_EQUIP) return true;
        if (panel == PANEL_NEAR) {
            // 0.88.14：拖到左邊「附近」欄一律整組丟到地上（不論有沒有開箱子；要放進箱子用 Shift 點擊或雙擊）。原本不能丟的照舊（伺服器的 mayPickup／丟棄規則）
            if (src.panel == PANEL_PACK) dropAmount(src, src.total());
            else if (src.panel != PANEL_NEAR) {
                click(src.slot, ClickType.PICKUP);
                slotClicked(null, -999, 0, ClickType.PICKUP);
            }
        } else { // 到背包欄
            if (src.panel == PANEL_NEAR) { for (Slot gs : src.all) click(gs, ClickType.QUICK_MOVE); }
            else {
                Slot e = firstEmpty(PackMenu.MAIN, PackMenu.MAIN + 27, src.slot.getItem());
                if (e != null) moveBetween(src.slot, e);
            }
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        mx = (mx - ox) / sc;
        my = (my - oy) / sc;
        if (dialogCell != null) { dialogQty = Math.max(1, Math.min(dialogCell.total(), dialogQty + (delta > 0 ? 1 : -1))); return true; } // 滾輪微調 1
        int vis = visibleRows();
        int d = delta > 0 ? -1 : 1;
        if (panelAt(mx) == PANEL_NEAR) scrollA = Math.max(0, Math.min(Math.max(0, countA - visibleRowsA()), scrollA + d));
        else if (panelAt(mx) == PANEL_PACK) scrollB = Math.max(0, Math.min(Math.max(0, countB - vis), scrollB + d));
        return true;
    }
}
