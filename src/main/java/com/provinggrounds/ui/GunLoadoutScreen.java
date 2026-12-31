package com.provinggrounds.ui;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.provinggrounds.client.ClientArenaState;
import com.provinggrounds.client.ClientBRState;
import com.provinggrounds.client.ClientTrainingState;
import com.provinggrounds.client.ClientGunLoadout;
import com.provinggrounds.client.ClientLobbyData;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.core.LobbyManager;
import com.provinggrounds.modes.arena.GunLoadout;
import com.provinggrounds.modes.arena.TdmArsenal;
import com.provinggrounds.modes.br.RespawnKit;
import com.provinggrounds.network.LobbyActionPacket;
import com.provinggrounds.network.LobbyStatePacket;
import com.provinggrounds.network.MenuRequestPacket;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.TrainingPacket;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 檔案: GunLoadoutScreen.java
 * 目的: 團隊死鬥的選槍畫面。上方頁籤（大槍／小槍／投擲物），左邊清單、中間 3D 預覽、右邊相容配件，
 *       下面固定一列是目前的大槍、小槍、兩種投擲物，點了就跳到那一項。
 *   - PICK    ：大廳選單按「更改配槍」打開。
 *   - FORCED  ：全員準備後跳出，10 秒倒數已經在跑，一邊選槍一邊倒數，不用等全員確認（可按 Esc 關閉，大廳按 M 再開）。
 *   - TRAINING：訓練場按 M 打開，按「領取配槍」把目前配法的槍與投擲物發到身上；進迷你死鬥或離開訓練場就關閉。
 *   - MATCH   ：對戰中按 M 打開，改的內容下次重生套用。
 *   改動每秒最多送一次給伺服器，關閉或確認時立刻送。
 */
public final class GunLoadoutScreen extends Screen {

    public enum Mode { PICK, FORCED, MATCH, TRAINING }

    private static final int BG = 0xEB0F141E, BORDER = 0xFF2A3344, ACCENT = 0xFFE8D060, TEXT = 0xFFFFFFFF, DIM = 0xFFA0A8B8,
        GOOD = 0xFF4CC864, SEL = 0x45E8D060, HOVER = 0x24FFFFFF, CARD = 0xA010141C;
    private static final int ROW_H = 18, HEAD_H = 12, CARD_H = 24;
    private static final int LARGE = 0, SMALL = 1, THROW_A = 2, THROW_B = 3;
    private static final String[] SLOT_NAMES = { "大槍", "小槍", "投擲物 1", "投擲物 2" };

    /** 清單的一列；id 是 null = 分類標題。type 只有配件清單用（id 空字串 = 不裝）。 */
    private record Row(@Nullable String id, @Nullable String type, String label, ItemStack icon) {
        int height() { return id == null ? HEAD_H : ROW_H; }
    }

    private static int slot = LARGE;
    /** 配件分類（SCOPE／EXTENDED_MAG／GRIP／MUZZLE）：右邊一次只列一個分類，跨畫面記住。 */
    private static String attType = "";
    /** 槍種分類（對應左邊清單的分類標題名稱）：空字串 = 全部；跨畫面記住，這把槍欄位沒有該分類就退回全部。 */
    private static String gunCat = "";
    /** 物品圖示快取（槍、配件、投擲物的 ID 不會重複）。 */
    private static final Map<String, ItemStack> ICONS = new HashMap<>();

    private final Mode mode;
    @Nullable private final Screen parent;
    private final TdmArsenal arsenal = ClientGunLoadout.ARSENAL;
    private final GunLoadout loadout = ClientGunLoadout.copy();
    private boolean dirty;
    private List<String> attTypes = List.of(); // 目前這把槍有配件可選的分類
    private int age;

    private int panelW, panelH, left, top, bodyY, bodyH, cardY;
    private int listX, listW, midX, midW, attX, attW, attTop, attH;
    private int listScroll, attScroll;
    /** 左邊槍清單的實際範圍（槍欄位上方多一排槍種分類鈕，投擲物則佔滿整個框）。 */
    private int listTop, listH;
    private final List<Row> list = new ArrayList<>(), attachments = new ArrayList<>();
    private Map<String, String> installed = Map.of(); // 目前這把槍的配件（每次改動重算，畫面每幀直接讀）
    private ItemStack preview = ItemStack.EMPTY;
    private float yaw, pitch = 15f, zoom = 1f;
    private boolean dragging;
    private long touchedAt;

    public GunLoadoutScreen(Mode mode, @Nullable Screen parent) {
        super(Component.literal("選擇配槍"));
        this.mode = mode;
        this.parent = parent;
    }

    private boolean gunSlot() { return slot == LARGE || slot == SMALL; }

    /** 佔點：只有槍與配件是免費配的，投擲物要花錢買，所以沒有投擲物分頁與卡片。 */
    private boolean domMode() {
        if (mode == Mode.TRAINING) return false; // 訓練場不花錢，投擲物也能領
        if (mode == Mode.MATCH) return ClientArenaState.get().kind() == 2;
        LobbyStatePacket lobby = ClientLobbyData.get();
        return lobby != null && lobby.gameModeOrdinal() == com.provinggrounds.core.GameManager.GameMode.DOM.ordinal();
    }

    private int slotCount() { return domMode() ? 2 : 4; }

    private String current(int s) {
        return switch (s) {
            case LARGE -> loadout.large;
            case SMALL -> loadout.small;
            case THROW_A -> loadout.throwA;
            default -> loadout.throwB;
        };
    }

    private static ItemStack icon(String id) {
        ItemStack s = ICONS.get(id);
        if (s != null) return s;
        if (GunLoadout.THROWABLES.contains(id)) s = RespawnKit.parse(id);
        else {
            var rl = net.minecraft.resources.ResourceLocation.tryParse(id);
            s = rl == null || id.isEmpty() ? ItemStack.EMPTY : GunCompat.createGun(rl);
        }
        if (!s.isEmpty()) ICONS.put(id, s);
        return s;
    }

    @Override
    protected void init() {
        panelW = Math.min(540, width - 12);
        panelH = Math.min(310, height - 12);
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;
        bodyY = top + 42;
        cardY = top + panelH - 24 - CARD_H - 4;
        bodyH = cardY - 6 - bodyY;
        listX = left + 8;
        listW = (int) (panelW * 0.27);
        attW = (int) (panelW * 0.29);
        attX = left + panelW - 8 - attW;
        midX = listX + listW + 6;
        midW = attX - 6 - midX;

        attTop = bodyY;
        attH = bodyH;
        listTop = bodyY;
        listH = bodyH;
        int tx = left + 8;
        String[] tabs = domMode() ? new String[] { "大槍", "小槍" } : new String[] { "大槍", "小槍", "投擲物" };
        if (slot >= slotCount()) slot = LARGE;
        for (int i = 0; i < tabs.length; i++) {
            final int target = i;
            boolean on = i == THROW_A ? !gunSlot() : slot == i;
            addRenderableWidget(new PGButton(tx, top + 22, 62, 15, Component.literal(tabs[i]), on, false, () -> select(target)));
            tx += 66;
        }

        int by = top + panelH - 21;
        if (mode == Mode.FORCED) {
            addRenderableWidget(new PGButton(left + 8, by, 82, 16, Component.literal("取消準備"), false, false, () -> {
                PGNetwork.sendToServer(new LobbyActionPacket(LobbyManager.Action.TOGGLE_READY, 0));
                onClose();
            }));
            addRenderableWidget(new PGButton(left + panelW - 84, by, 76, 16, Component.literal("先關閉"), true, false, this::onClose));
        } else {
            if (mode == Mode.TRAINING) {
                addRenderableWidget(new PGButton(left + 8, by, 58, 16, Component.literal("選單"), false, false, () -> {
                    MainMenuScreen.openVenuesView(); // 訓練場的選單直接進場地選擇
                    PGNetwork.sendToServer(new MenuRequestPacket());
                    minecraft.setScreen(new MainMenuScreen());
                }));
                addRenderableWidget(new PGButton(left + 70, by, 72, 16, Component.literal("領取配槍"), true, false, () -> {
                    save(); // 先把改動送出去，伺服器才用最新配法發槍
                    PGNetwork.sendToServer(new TrainingPacket(true, false));
                }));
                if (left + 146 + 62 <= left + panelW - 90)
                    addRenderableWidget(new PGButton(left + 146, by, 62, 16, Component.literal("HUD 設定"), false, false,
                        () -> minecraft.setScreen(new HudEditScreen(this))));
            }
            if (mode == Mode.MATCH) {
                addRenderableWidget(new PGButton(left + 8, by, 58, 16, Component.literal("選單"), false, false, () -> {
                    MainMenuScreen.openLobbyView();
                    PGNetwork.sendToServer(new MenuRequestPacket());
                    minecraft.setScreen(new MainMenuScreen());
                }));
                addRenderableWidget(new PGButton(left + 70, by, 62, 16, Component.literal("HUD 設定"), false, false,
                    () -> minecraft.setScreen(new HudEditScreen(this))));
            }
            addRenderableWidget(new PGButton(left + panelW - 84, by, 76, 16, Component.literal("完成"), true, false, this::onClose));
        }
        if (gunSlot()) {
            computeAttTypes();
            int perRow = Math.max(1, (attW - 4) / 36);
            int nRows = (attTypes.size() + perRow - 1) / perRow;
            if (nRows > 0) {
                int bw = (attW - 4 - (perRow - 1) * 2) / perRow;
                for (int i = 0; i < attTypes.size(); i++) {
                    final String t = attTypes.get(i);
                    int bx = attX + 2 + (i % perRow) * (bw + 2), byy = bodyY + 2 + (i / perRow) * 17;
                    addRenderableWidget(new PGButton(bx, byy, bw, 15, Component.literal(GunLoadout.ATTACH_NAMES.get(t)), t.equals(attType), false, () -> {
                        if (!t.equals(attType)) { attType = t; attScroll = 0; rebuildWidgets(); }
                    }));
                }
                attTop = bodyY + 4 + nRows * 17;
                attH = Math.max(10, bodyY + bodyH - attTop);
            }
            addGunCategoryButtons();
            addRenderableWidget(new PGButton(midX + midW / 2 - 44, bodyY + bodyH - 18, 88, 15, Component.literal("恢復預設配件"), false, false, () -> {
                loadout.resetAttachments(current(slot));
                changed();
            }));
        }
        rebuildRows();
    }

    /** 左邊清單上方的槍種分類鈕：全部＋這個欄位有的每一種槍（沿用 TACZ 的槍種，與清單分類標題同一份資料）。 */
    private void addGunCategoryButtons() {
        List<String> cats = new ArrayList<>(arsenal.guns(slot == LARGE).keySet());
        if (!gunCat.isEmpty() && !cats.contains(gunCat)) gunCat = "";
        cats.add(0, "");
        int perRow = 3, gap = 2;
        int bw = (listW - 4 - (perRow - 1) * gap) / perRow;
        for (int i = 0; i < cats.size(); i++) {
            final String c = cats.get(i);
            int bx = listX + 2 + (i % perRow) * (bw + gap), by = bodyY + 2 + (i / perRow) * 17;
            String label = c.isEmpty() ? "全部" : shortCat(c);
            addRenderableWidget(new PGButton(bx, by, bw, 15, Component.literal(label), c.equals(gunCat), false, () -> {
                if (!c.equals(gunCat)) { gunCat = c; listScroll = 0; rebuildWidgets(); }
            }));
        }
        int rows = (cats.size() + perRow - 1) / perRow;
        listTop = bodyY + 4 + rows * 17;
        listH = Math.max(10, bodyY + bodyH - listTop);
    }

    private static String shortCat(String name) {
        return switch (name) {
            case "射手／狙擊槍" -> "狙擊槍";
            case "短管散彈槍" -> "短散彈";
            default -> name;
        };
    }

    private void select(int s) {
        if (s != slot) { listScroll = 0; attScroll = 0; }
        slot = s;
        rebuildWidgets();
    }

    private void rebuildRows() {
        list.clear();
        attachments.clear();
        String cur = current(slot);
        if (!gunSlot()) {
            for (String id : GunLoadout.THROWABLES) list.add(new Row(id, null, icon(id).getHoverName().getString(), icon(id)));
            preview = icon(cur);
        } else {
            arsenal.guns(slot == LARGE).forEach((name, ids) -> {
                if (!gunCat.isEmpty() && !gunCat.equals(name)) return;
                list.add(new Row(null, null, name + "（" + ids.size() + "）", ItemStack.EMPTY));
                for (String id : ids) list.add(new Row(id, null, icon(id).getHoverName().getString(), icon(id)));
            });
            if (!attType.isEmpty()) {
                attachments.add(new Row("", attType, "不裝", ItemStack.EMPTY));
                for (String id : arsenal.attachments(cur, attType)) {
                    ItemStack st = ICONS.computeIfAbsent("att:" + id, k -> GunCompat.createAttachment(id));
                    attachments.add(new Row(id, attType, st.getHoverName().getString(), st));
                }
            }
            installed = loadout.attachments(cur, arsenal);
            preview = arsenal.build(loadout, cur, false);
        }
        listScroll = clampScroll(list, listScroll, listH);
        attScroll = clampScroll(attachments, attScroll, attH);
    }

    /** 算這把槍有哪些配件分類可選，並讓目前分類落在其中（不在就改第一個）。 */
    private void computeAttTypes() {
        List<String> out = new ArrayList<>();
        String cur = current(slot);
        for (String type : GunLoadout.ATTACH_TYPES) if (!arsenal.attachments(cur, type).isEmpty()) out.add(type);
        attTypes = out;
        if (!out.contains(attType)) attType = out.isEmpty() ? "" : out.get(0);
    }

    private int clampScroll(List<Row> rows, int v, int h) {
        int total = 0;
        for (Row r : rows) total += r.height();
        return Math.max(0, Math.min(Math.max(0, total - h), v));
    }

    private void changed() {
        dirty = true;
        if (mode == Mode.FORCED) save(); // 倒數中改的配法馬上送出，開局時伺服器才用最新的
        rebuildWidgets();
    }

    private void save() {
        if (!dirty) return;
        dirty = false;
        ClientGunLoadout.save(loadout);
    }

    @Override
    public void tick() {
        if (++age % 20 == 0) save();
        LobbyStatePacket lobby = ClientLobbyData.get();
        switch (mode) {
            case FORCED -> { if (lobby == null || !lobby.inLobby() || lobby.draftPhase() != LobbyManager.DRAFT_CLASS) onClose(); }
            case TRAINING -> {
                if (!ClientTrainingState.in() || ClientArenaState.active()
                    || ClientBRState.get().phase() == ClientBRState.PHASE_PLANE || ClientBRState.get().phase() == ClientBRState.PHASE_ACTIVE) onClose();
            }
            case PICK -> { if (lobby != null && !lobby.inLobby()) minecraft.setScreen(null); }
            case MATCH -> { if (!ClientArenaState.active()) onClose(); }
        }
    }

    @Override public void removed() { save(); }
    @Override public boolean shouldCloseOnEsc() { return true; }
    @Override public boolean isPauseScreen() { return false; }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    // ── 畫面 ────────────────────────────────────────────────────────────────

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g);
        g.fill(left - 1, top - 1, left + panelW + 1, top + panelH + 1, BORDER);
        g.fill(left, top, left + panelW, top + panelH, BG);
        g.drawString(font, switch (mode) {
            case PICK -> "更改配槍";
            case FORCED -> {
                LobbyStatePacket l = ClientLobbyData.get();
                int sec = l == null ? -1 : l.countdownSeconds();
                yield sec >= 0 ? "全員已準備：" + sec + " 秒後開始，可繼續選槍" : "全員已準備：請選擇配槍";
            }
            case TRAINING -> "訓練場配槍（按「領取配槍」發到身上）";
            case MATCH -> domMode() ? "更改配槍（準備階段套用）" : "更改配槍（下次重生套用）";
        }, left + 8, top + 8, ACCENT, false);

        box(g, listX, listW);
        box(g, midX, midW);
        box(g, attX, attW);
        rows(g, list, listX, listW, listScroll, listTop, listH, mouseX, mouseY);
        if (gunSlot()) {
            if (attachments.isEmpty()) wrapped(g, "這把槍不能裝配件", attX + 6, bodyY + 6, attW - 12, DIM);
            rows(g, attachments, attX, attW, attScroll, attTop, attH, mouseX, mouseY);
        } else {
            wrapped(g, "兩格投擲物各帶 1 顆，可以選一樣的。擊殺後補回用掉的。", attX + 6, bodyY + 6, attW - 12, DIM);
        }
        renderPreview(g);
        for (int i = 0; i < slotCount(); i++) renderCard(g, i, mouseX, mouseY);
        super.render(g, mouseX, mouseY, partialTick);
        if (gunSlot() && inside(mouseX, mouseY, attX, attW, attTop, attH)) tip(g, attachments, attScroll, attW, attTop, mouseX, mouseY);
        if (inside(mouseX, mouseY, listX, listW, listTop, listH)) tip(g, list, listScroll, listW, listTop, mouseX, mouseY);
    }

    private void box(GuiGraphics g, int x, int w) {
        g.fill(x - 1, bodyY - 1, x + w + 1, bodyY + bodyH + 1, BORDER);
        g.fill(x, bodyY, x + w, bodyY + bodyH, CARD);
    }

    private boolean selected(Row r) {
        if (r.type() == null) return current(slot).equals(r.id());
        return installed.getOrDefault(r.type(), "").equals(r.id());
    }

    private void rows(GuiGraphics g, List<Row> rows, int x, int w, int scroll, int top, int h0, int mx, int my) {
        g.enableScissor(x, top, x + w, top + h0);
        int y = top - scroll;
        for (Row r : rows) {
            int h = r.height();
            if (y + h > top && y < top + h0) {
                if (r.id() == null) {
                    g.drawString(font, r.label(), x + 4, y + 2, ACCENT, false);
                } else {
                    boolean on = selected(r), over = inside(mx, my, x, w, top, h0) && my >= y && my < y + h;
                    g.fill(x + 1, y, x + w - 1, y + h - 1, on ? SEL : over ? HOVER : 0x10FFFFFF);
                    if (on) g.fill(x + 1, y, x + 3, y + h - 1, ACCENT);
                    if (!r.icon().isEmpty()) g.renderItem(r.icon(), x + 5, y);
                    int tx = x + (r.icon().isEmpty() ? 6 : 24);
                    g.drawString(font, trim(r.label(), x + w - 4 - tx), tx, y + 5, on ? ACCENT : TEXT, false);
                }
            }
            y += h;
        }
        g.disableScissor();
    }

    private void tip(GuiGraphics g, List<Row> rows, int scroll, int w, int top, int mx, int my) {
        Row r = rowAt(rows, scroll, top, my);
        if (r != null && r.id() != null && font.width(r.label()) > w - 28) g.renderTooltip(font, Component.literal(r.label()), mx, my);
    }

    private void renderPreview(GuiGraphics g) {
        if (preview.isEmpty()) {
            g.drawCenteredString(font, "沒有槍械資料", midX + midW / 2, bodyY + bodyH / 2, DIM);
            return;
        }
        g.drawCenteredString(font, trim(preview.getHoverName().getString(), midW - 8), midX + midW / 2, bodyY + 6, TEXT);
        if (gunSlot()) {
            int mag = GunCompat.magazineWithAttachments(preview);
            if (mag > 0) g.drawCenteredString(font, "彈匣 " + mag + " 發", midX + midW / 2, bodyY + 18, DIM);
        }
        float spin = dragging || System.currentTimeMillis() - touchedAt < 3000 ? 0f : 0.6f;
        yaw = (yaw + spin * minecraft.getDeltaFrameTime() * 2f) % 360f;

        g.flush();
        GunCompat.markGuiRender();
        g.enableScissor(midX, bodyY + 30, midX + midW, bodyY + bodyH - 20);
        PoseStack view = RenderSystem.getModelViewStack();
        view.pushPose();
        view.translate(midX + midW / 2f, bodyY + 30 + (bodyH - 50) / 2f, 200f);
        view.scale(1f, -1f, 1f);
        float s = Math.min(midW, (bodyH - 50) * 1.3f) * (gunSlot() ? 0.55f : 0.5f) * zoom;
        view.scale(s, s, s);
        view.mulPose(Axis.XP.rotationDegrees(pitch));
        view.mulPose(Axis.YP.rotationDegrees(yaw));
        RenderSystem.applyModelViewMatrix();
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        Lighting.setupForFlatItems();
        MultiBufferSource.BufferSource buf = minecraft.renderBuffers().bufferSource();
        try {
            minecraft.getItemRenderer().renderStatic(preview, ItemDisplayContext.FIXED, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY,
                new PoseStack(), buf, minecraft.level, 0);
            buf.endBatch();
        } finally {
            RenderSystem.enableDepthTest();
            Lighting.setupFor3DItems();
            view.popPose();
            RenderSystem.applyModelViewMatrix();
            g.disableScissor();
        }
    }

    private int cardW() { return (panelW - 16 - 3 * 5) / 4; }
    private int cardX(int i) { return left + 8 + i * (cardW() + 5); }

    private void renderCard(GuiGraphics g, int i, int mx, int my) {
        int x = cardX(i), w = cardW();
        boolean over = mx >= x && mx < x + w && my >= cardY && my < cardY + CARD_H;
        g.fill(x - 1, cardY - 1, x + w + 1, cardY + CARD_H + 1, i == slot ? ACCENT : BORDER);
        g.fill(x, cardY, x + w, cardY + CARD_H, 0xFF141A26);
        if (over) g.fill(x, cardY, x + w, cardY + CARD_H, HOVER);
        ItemStack st = icon(current(i));
        if (!st.isEmpty()) g.renderItem(st, x + 4, cardY + 4);
        g.drawString(font, SLOT_NAMES[i], x + 24, cardY + 3, DIM, false);
        g.drawString(font, trim(st.isEmpty() ? "—" : st.getHoverName().getString(), w - 28), x + 24, cardY + 13, TEXT, false);
    }

    private void wrapped(GuiGraphics g, String text, int x, int y, int w, int color) {
        for (var line : font.split(Component.literal(text), w)) { g.drawString(font, line, x, y, color, false); y += 10; }
    }

    private String trim(String s, int w) {
        if (font.width(s) <= w) return s;
        while (s.length() > 1 && font.width(s + "…") > w) s = s.substring(0, s.length() - 1);
        return s + "…";
    }

    // ── 操作 ────────────────────────────────────────────────────────────────

    private boolean inside(double mx, double my, int x, int w) {
        return inside(mx, my, x, w, bodyY, bodyH);
    }

    private boolean inside(double mx, double my, int x, int w, int top, int h) {
        return mx >= x && mx < x + w && my >= top && my < top + h;
    }

    @Nullable
    private Row rowAt(List<Row> rows, int scroll, int top, double my) {
        int y = top - scroll;
        for (Row r : rows) {
            if (my >= y && my < y + r.height()) return r;
            y += r.height();
        }
        return null;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) return true;
        if (button != 0) return false;
        for (int i = 0; i < slotCount(); i++) {
            if (mx >= cardX(i) && mx < cardX(i) + cardW() && my >= cardY && my < cardY + CARD_H) {
                PGButton.playClick(1.0f);
                select(i);
                return true;
            }
        }
        if (inside(mx, my, midX, midW)) {
            dragging = true;
            return true;
        }
        Row r = null;
        if (inside(mx, my, listX, listW, listTop, listH)) r = rowAt(list, listScroll, listTop, my);
        else if (gunSlot() && inside(mx, my, attX, attW, attTop, attH)) r = rowAt(attachments, attScroll, attTop, my);
        if (r == null || r.id() == null || selected(r)) return false;
        PGButton.playClick(1.0f);
        if (r.type() != null) loadout.setAttachment(current(slot), r.type(), r.id(), arsenal);
        else if (slot == LARGE) { loadout.large = r.id(); attScroll = 0; }
        else if (slot == SMALL) { loadout.small = r.id(); attScroll = 0; }
        else loadout.setThrowable(slot == THROW_A, r.id());
        changed();
        return true;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (!dragging) return super.mouseDragged(mx, my, button, dx, dy);
        yaw = (yaw + (float) dx) % 360f;
        pitch = Math.max(-80f, Math.min(80f, pitch + (float) dy));
        touchedAt = System.currentTimeMillis();
        return true;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        dragging = false;
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        int step = (int) Math.round(-delta * ROW_H * 2);
        if (inside(mx, my, listX, listW)) listScroll = clampScroll(list, listScroll + step, listH);
        else if (inside(mx, my, attX, attW)) attScroll = clampScroll(attachments, attScroll + step, attH);
        else if (inside(mx, my, midX, midW)) zoom = Math.max(0.5f, Math.min(3f, zoom + (float) delta * 0.1f));
        else return super.mouseScrolled(mx, my, delta);
        return true;
    }
}
