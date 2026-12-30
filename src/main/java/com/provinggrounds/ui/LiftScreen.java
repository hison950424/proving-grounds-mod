package com.provinggrounds.ui;

import com.provinggrounds.lift.Lift;
import com.provinggrounds.lift.LiftMath;
import com.provinggrounds.lift.Lifts;
import com.provinggrounds.network.LiftSelectPacket;
import com.provinggrounds.network.PGNetwork;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** 電梯平台的樓層面板畫面（第 28 批）：由上到下列出樓層，點一下或按數字鍵選擇，選完就關閉。 */
public final class LiftScreen extends Screen {

    private static final int W = 64, H = 20, GAP = 4, PER_COLUMN = 8;

    private final BlockPos master;
    private int[] stops = new int[0];
    private final List<Button> buttons = new ArrayList<>();

    public LiftScreen(BlockPos master) {
        super(Component.literal("選擇樓層"));
        this.master = master;
    }

    @Override
    protected void init() {
        buttons.clear();
        Lift l = lift();
        if (l == null) return;
        stops = l.stops();
        int cols = Math.max(1, (stops.length + PER_COLUMN - 1) / PER_COLUMN), rows = Math.min(PER_COLUMN, stops.length);
        int x0 = width / 2 - (cols * (W + GAP) - GAP) / 2, y0 = height / 2 - ((rows + 1) * (H + GAP) - GAP) / 2;
        for (int i = 0; i < stops.length; i++) {
            int fromTop = stops.length - 1 - i, stop = stops[i];
            buttons.add(addRenderableWidget(Button.builder(Component.literal(LiftMath.label(i)), b -> choose(stop))
                .bounds(x0 + fromTop / PER_COLUMN * (W + GAP), y0 + fromTop % PER_COLUMN * (H + GAP), W, H).build()));
        }
        int by = y0 + rows * (H + GAP) + 2, bw = cols * (W + GAP) - GAP;
        int half = Math.max(30, (bw - GAP) / 2), bx = width / 2 - (half * 2 + GAP) / 2;
        addRenderableWidget(Button.builder(Component.literal("<|> 開門"), b -> door(Lifts.DOOR_OPEN)).bounds(bx, by, half, H).build());
        addRenderableWidget(Button.builder(Component.literal("|><| 關門"), b -> door(Lifts.DOOR_CLOSE)).bounds(bx + half + GAP, by, half, H).build());
        refresh();
    }

    /** 開關門不關閉畫面（現實裡按完還可以選樓層）。 */
    private void door(int code) {
        PGNetwork.sendToServer(new LiftSelectPacket(master, code));
    }

    private Lift lift() { return minecraft == null || minecraft.level == null ? null : Lifts.byMaster(minecraft.level, master); }

    private void choose(int stop) {
        PGNetwork.sendToServer(new LiftSelectPacket(master, stop));
        onClose();
    }

    @Override
    public void tick() {
        Lift l = lift();
        if (l == null || minecraft.player == null || !minecraft.player.isAlive() || !l.overlaps(minecraft.player.getBoundingBox().inflate(0.3, 0, 0.3))
            || Math.abs(minecraft.player.getY() - l.surface()) > 3) {
            onClose();
            return;
        }
        if (!java.util.Arrays.equals(stops, l.stops())) rebuildWidgets();
        else refresh();
    }

    /** 已經有人按的樓層標黃，電梯所在的樓層標綠。 */
    private void refresh() {
        Lift l = lift();
        if (l == null) return;
        int here = l.moving() ? -1 : LiftMath.nearest(stops, l.surface());
        for (int i = 0; i < buttons.size(); i++) {
            String color = l.lit(stops[i]) ? "§e" : i == here ? "§a" : "";
            buttons.get(i).setMessage(Component.literal(color + LiftMath.label(i)));
        }
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        int n = key - org.lwjgl.glfw.GLFW.GLFW_KEY_1;
        if (n >= 0 && n < Math.min(9, stops.length)) {
            choose(stops[n]);
            return true;
        }
        if (ClientInteract.INTERACT.matches(key, scan)) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        int rows = Math.min(PER_COLUMN, stops.length), cols = Math.max(1, (stops.length + PER_COLUMN - 1) / PER_COLUMN);
        int hw = Math.max(60, (cols * (W + GAP)) / 2 + 10), hh = ((rows + 1) * (H + GAP)) / 2 + 8;
        g.fill(width / 2 - hw, height / 2 - hh - 18, width / 2 + hw, height / 2 + hh, 0xC0101418);
        Lift l = lift();
        g.drawCenteredString(font, "選擇樓層（目前 " + (l == null ? "--" : ClientLift.floorText(l)) + "）", width / 2, height / 2 - hh - 12, 0xFFFFFFFF);
        super.render(g, mx, my, partial);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
