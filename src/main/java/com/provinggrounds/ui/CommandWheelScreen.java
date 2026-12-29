package com.provinggrounds.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.provinggrounds.client.ClientCommandState;
import com.provinggrounds.modes.arena.CommandControl;
import com.provinggrounds.network.CommandPacket;
import com.provinggrounds.network.CommandStatePacket;
import com.provinggrounds.network.CommandTransferPacket;
import com.provinggrounds.network.PGNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.util.List;

/**
 * 檔案: CommandWheelScreen.java
 * 目的: AI 指令輪盤（團隊死鬥、佔點；只在客戶端）。長按 X（標點鍵）打開：滑鼠移到想要的指令上，放開 X 就下令；
 *   滑鼠留在中間或移到輪盤外放開＝取消。指令的目標位置是打開輪盤那一刻準心指的位置。
 *   右側列出可以把自己 AI 交給的隊友：滑鼠移到名字上放開 X ＝交出全部 AI 的指揮權。
 *   能不能下令、對哪些 AI，一律由伺服器判斷（CommandControl.issue），這裡只負責選。
 */
public class CommandWheelScreen extends Screen {

    /** 由上方開始順時針排列。 */
    private static final CommandControl.Type[] SLOTS = {
        CommandControl.Type.ATTACK, CommandControl.Type.HOLD, CommandControl.Type.THROW,
        CommandControl.Type.RETREAT, CommandControl.Type.FOLLOW, CommandControl.Type.FREE };
    private static final int RADIUS = 78, BOX_W = 92, BOX_H = 22, DEAD_ZONE = 22, OUTER = RADIUS + 52;
    private static final int BG = 0xC80F141E, HOVER = 0xE02A5A78, TEXT = 0xFFFFFFFF, DIM = 0xFFA0A8B8, ACCENT = 0xFF40E0FF, BAD = 0xFFE04848;
    private static final int MATE_W = 120, MATE_H = 18;

    @Nullable private final Vec3 point;

    public CommandWheelScreen(@Nullable Vec3 point) {
        super(Component.literal("AI 指令"));
        this.point = point;
    }

    @Override
    public boolean isPauseScreen() { return false; }

    private int slotAt(double mx, double my) {
        double dx = mx - width / 2.0, dy = my - height / 2.0;
        double dist = Math.hypot(dx, dy);
        if (dist < DEAD_ZONE || dist > OUTER) return -1;
        double deg = Math.toDegrees(Math.atan2(dy, dx)) + 90; // 0 = 正上方，順時針增加
        int idx = (int) Math.round(((deg % 360) + 360) % 360 / 60.0) % SLOTS.length;
        return idx;
    }

    private int mateX() { return width / 2 + OUTER + 14; }

    private int mateY(int i) { return height / 2 - 20 + i * (MATE_H + 3); }

    private int mateAt(double mx, double my) {
        List<CommandStatePacket.Mate> mates = ClientCommandState.mates();
        if (ClientCommandState.ais().isEmpty()) return -1;
        for (int i = 0; i < mates.size(); i++) {
            if (mx >= mateX() && mx < mateX() + MATE_W && my >= mateY(i) && my < mateY(i) + MATE_H) return i;
        }
        return -1;
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        g.fill(0, 0, width, height, 0x50000000);
        int cx = width / 2, cy = height / 2;
        int hover = slotAt(mx, my), mateHover = mateAt(mx, my);
        List<CommandStatePacket.Ai> ais = ClientCommandState.ais();

        // 標題：指揮誰、目標在哪
        String who = ais.isEmpty() ? "沒有可指揮的 AI" : "指揮 " + ais.size() + " 位 AI";
        g.drawCenteredString(font, who, cx, cy - OUTER - 30, ACCENT);
        String where;
        int whereColor = DIM;
        Minecraft mc = Minecraft.getInstance();
        if (point == null) {
            where = "沒有瞄準到位置（需要位置的指令無法使用）";
            whereColor = BAD;
        } else {
            where = "目標位置：" + (int) point.x + ", " + (int) point.y + ", " + (int) point.z
                + "（" + Math.round(mc.player == null ? 0 : mc.player.position().distanceTo(point)) + "m）";
        }
        g.drawCenteredString(font, where, cx, cy - OUTER - 18, whereColor);
        g.drawCenteredString(font, "放開按鍵選擇；留在中間或輪盤外＝取消", cx, cy + OUTER + 18, DIM);

        g.fill(cx - 2, cy - 2, cx + 3, cy + 3, 0xFFFFFFFF);
        for (int i = 0; i < SLOTS.length; i++) {
            double a = Math.toRadians(-90 + 60 * i);
            int bx = cx + (int) Math.round(Math.cos(a) * RADIUS) - BOX_W / 2, by = cy + (int) Math.round(Math.sin(a) * RADIUS) - BOX_H / 2;
            CommandControl.Type t = SLOTS[i];
            boolean unavailable = t.needsPoint && point == null;
            g.fill(bx - 1, by - 1, bx + BOX_W + 1, by + BOX_H + 1, 0xFF000000);
            g.fill(bx, by, bx + BOX_W, by + BOX_H, i == hover && !unavailable ? HOVER : BG);
            g.drawCenteredString(font, t.label, bx + BOX_W / 2, by + 7, unavailable ? 0xFF707880 : i == hover ? TEXT : 0xFFD8E0F0);
        }
        // 交出指揮權
        List<CommandStatePacket.Mate> mates = ClientCommandState.mates();
        if (!ais.isEmpty() && !mates.isEmpty()) {
            g.drawString(font, "把 AI 交給：", mateX(), mateY(0) - 12, DIM, false);
            for (int i = 0; i < mates.size(); i++) {
                int x = mateX(), y = mateY(i);
                g.fill(x - 1, y - 1, x + MATE_W + 1, y + MATE_H + 1, 0xFF000000);
                g.fill(x, y, x + MATE_W, y + MATE_H, i == mateHover ? HOVER : BG);
                g.drawString(font, font.plainSubstrByWidth(mates.get(i).name(), MATE_W - 8), x + 4, y + 5, i == mateHover ? TEXT : 0xFFD8E0F0, false);
            }
        }
        // 目前各 AI 的指令
        int lx = 12, listY = 12;
        for (CommandStatePacket.Ai a : ais) {
            CommandControl.Type t = a.order() < 0 ? null : CommandControl.Type.byId(a.order());
            g.drawString(font, a.number() + " 號 " + a.name() + "：" + (t == null ? "自由行動" : t.label), lx, listY, t == null ? DIM : ACCENT, false);
            listY += 11;
        }
    }

    /** 標點鍵（可能被改綁定）現在還按著嗎。 */
    private boolean keyHeld() {
        InputConstants.Key key = ClientPing.KEY.getKey();
        long w = Minecraft.getInstance().getWindow().getWindow();
        return switch (key.getType()) {
            case KEYSYM -> InputConstants.isKeyDown(w, key.getValue());
            case MOUSE -> GLFW.glfwGetMouseButton(w, key.getValue()) == GLFW.GLFW_PRESS;
            default -> false;
        };
    }

    @Override
    public void tick() {
        if (keyHeld()) return;
        Minecraft mc = Minecraft.getInstance();
        double mx = mc.mouseHandler.xpos() * width / (double) mc.getWindow().getScreenWidth();
        double my = mc.mouseHandler.ypos() * height / (double) mc.getWindow().getScreenHeight();
        int slot = slotAt(mx, my), mate = mateAt(mx, my);
        onClose();
        if (mate >= 0) {
            List<CommandStatePacket.Mate> mates = ClientCommandState.mates();
            if (mate < mates.size()) PGNetwork.sendToServer(new CommandTransferPacket(mates.get(mate).id()));
        } else if (slot >= 0) {
            CommandControl.Type t = SLOTS[slot];
            if (t.needsPoint && point == null) {
                if (mc.player != null) mc.player.displayClientMessage(Component.literal("沒有瞄準到位置，請對準地面或牆面再下令"), true);
                return;
            }
            PGNetwork.sendToServer(new CommandPacket(t.id(), point != null, point == null ? 0 : point.x, point == null ? 0 : point.y, point == null ? 0 : point.z));
        }
    }
}
