package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.core.WallClimb;
import com.provinggrounds.lift.Lift;
import com.provinggrounds.lift.LiftMath;
import com.provinggrounds.lift.LiftPanel;
import com.provinggrounds.network.LiftSelectPacket;
import com.provinggrounds.network.PGNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import com.provinggrounds.lift.Lifts;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 檔案: ClientLift.java（第 28 批，只在客戶端）
 * 目的: 推進電梯平台，並帶著自己（移動由自己的客戶端決定）跟平台走；掛在平台邊時遇到方塊卡住就自動鬆手；
 *   別人的位置封包比平台慢，站在平台上的人與生物直接貼齊平台表面。也負責判斷準心有沒有指著樓層面板。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientLift {

    /** 平台停下來後，別人的位置再貼齊幾 tick（等封包追上）。 */
    private static final int SETTLE_TICKS = 15;
    private static final double PANEL_REACH = 2.5;

    @Nullable private static Lift riding;
    private static int tick, carriedAt = -100;
    private static final Map<Lift, Integer> MOVED_AT = new WeakHashMap<>();

    private ClientLift() {}

    /** 這一兩個 tick 正被電梯帶著上下（鏡頭高度平滑要讓開）。 */
    static boolean carried() { return tick - carriedAt <= 1; }

    static void clear() {
        riding = null;
        pressedLift = null;
        carriedAt = -100;
        MOVED_AT.clear();
        Lifts.clearClient();
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.isPaused()) return;
        tick++;
        LocalPlayer p = mc.player;
        if (riding != null && (riding.removed() || !riding.overlaps(p) || Math.abs(p.getY() - riding.surface()) > 3.5 || !Lifts.carriable(p) || ClientZipline.riding())) riding = null;
        Lifts.tickClient(mc.level, (l, old) -> step(mc, p, l, old));
    }

    private static void step(Minecraft mc, LocalPlayer p, Lift l, double old) {
        double y = l.surface(), dy = y - old;
        WallClimb.onLiftMoved(l, mc.level, dy);
        if (dy != 0) MOVED_AT.put(l, tick);
        boolean mine = Lifts.carriable(p) && !ClientZipline.riding();
        if (mine && WallClimb.isClimbing(p)) {
            mine = false;
            if (WallClimb.onLift(p, l)) {
                if (dy != 0) {
                    carriedAt = tick;
                    if (!Lifts.blocksFree(p, p.getBoundingBox().deflate(0.05))) ClientWallClimb.releaseByLift(p); // 旁邊有方塊卡住：鬆手
                }
            } else if (Lifts.pushedOff(l, p, old)) { // 掛在別的牆上，被升上來的平台頂到
                ClientWallClimb.releaseByLift(p);
                mine = true;
            }
        }
        if (mine && l.overlaps(p)) {
            if (dy == 0) {
                if (p.onGround() && Math.abs(p.getY() - y) < 0.06) riding = l;
            } else if (Lifts.carry(l, p, old, riding == l)) {
                riding = l;
                carriedAt = tick;
            }
        }
        if (tick - MOVED_AT.getOrDefault(l, -100) > SETTLE_TICKS) return;
        for (Entity e : mc.level.getEntities(p, l.bounds(Math.min(old, y) - 1.7, Math.max(old, y) + 1.7), Lifts::carriable)) {
            if (!l.overlaps(e)) continue;
            if (e instanceof ItemEntity) {
                if (dy != 0) Lifts.carry(l, e, old, false);
            } else if (e instanceof LivingEntity && e.onGround() && l.overColumn(e.getBlockX(), e.getBlockZ())
                && Math.abs(e.getY() - y) < 1.6 && !WallClimb.isClimbing(e)) {
                e.setPos(e.getX(), y, e.getZ());
            }
        }
    }

    // ── 樓層面板（車廂內的大面板，每顆按鈕直接在世界中互動，不開介面）──────────────────

    /** 準心指著面板上的哪一顆按鈕（LiftPanel 編號）。 */
    record PanelHit(Lift lift, int button) {}

    /** 按下後的閃光：哪部電梯的哪顆按鈕、什麼時候（客戶端 tick）。 */
    @Nullable private static Lift pressedLift;
    private static int pressedButton = -1, pressedTick = -100;
    private static final int PRESS_FLASH_TICKS = 5;

    /** 準心指著面板上的按鈕（要站在那個平台上；縫與邊框不算）；沒有回傳 null。 */
    @Nullable
    static PanelHit panelHit(Minecraft mc, LocalPlayer p) {
        if (mc.level == null || p.isSpectator() || !p.isAlive()) return null;
        Lift l = Lifts.standingOn(p);
        if (l == null || l.stops().length == 0 || l.panelCell() == null) return null;
        BlockPos cell = l.panelCell();
        Direction side = l.panelSide();
        Vec3 eye = p.getEyePosition(), dir = p.getViewVector(1f);
        double[] at = LiftPanel.project(cell.getX() + 0.5, cell.getZ() + 0.5, side.getStepX(), side.getStepZ(), l.surface(),
            eye.x, eye.y, eye.z, dir.x, dir.y, dir.z);
        if (at == null) return null;
        int button = LiftPanel.hit(at[0], at[1]);
        if (button < 0) return null;
        HitResult other = com.provinggrounds.special.client.ClientPrank.ownHit(mc);
        if (other != null && other.getType() != HitResult.Type.MISS && other.getLocation().distanceToSqr(eye) < at[2] * at[2] - 0.02) return null;
        return new PanelHit(l, button);
    }

    /** 這顆按鈕按下去要送給伺服器的代碼（停靠高度或開關門代碼）；沒有這一層的空按鈕回傳 null。 */
    @Nullable
    private static Integer code(PanelHit h) {
        if (h.button == LiftPanel.OPEN) return Lifts.DOOR_OPEN;
        if (h.button == LiftPanel.CLOSE) return Lifts.DOOR_CLOSE;
        int i = LiftPanel.floorIndex(h.button, h.lift.stops().length);
        return i < 0 ? null : h.lift.stops()[i];
    }

    /** 準心指著的按鈕的提示文字；空按鈕沒有提示。 */
    @Nullable
    static String panelHint(PanelHit h) {
        if (h.button == LiftPanel.OPEN) return "開門";
        if (h.button == LiftPanel.CLOSE) return "關門";
        int i = LiftPanel.floorIndex(h.button, h.lift.stops().length);
        return i < 0 ? null : "前往 " + LiftMath.label(i);
    }

    /** 按下準心指著的按鈕：直接送給伺服器（空按鈕沒有反應）。 */
    static void press(PanelHit h) {
        Integer code = code(h);
        if (code == null) return;
        PGNetwork.sendToServer(new LiftSelectPacket(h.lift.master(), code));
        pressedLift = h.lift;
        pressedButton = h.button;
        pressedTick = tick;
    }

    /** 這顆按鈕剛被按過（畫閃光用）。 */
    static boolean justPressed(Lift l, int button) {
        return pressedLift == l && pressedButton == button && tick - pressedTick < PRESS_FLASH_TICKS;
    }

    /** 電梯目前在哪一層的文字（移動中加箭頭）。 */
    static String floorText(Lift l) {
        int i = LiftMath.nearest(l.stops(), l.surface());
        String s = i < 0 ? "--" : LiftMath.label(i);
        return l.status() == Lift.Status.BLOCKED ? s + "✕" : !l.moving() ? s : l.heading() < 0 || l.speed() < 0 ? s + "↓" : s + "↑";
    }
}
