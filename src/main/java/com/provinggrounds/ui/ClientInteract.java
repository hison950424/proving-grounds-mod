package com.provinggrounds.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.block.AltarBlock;
import com.provinggrounds.block.CrateBlock;
import com.provinggrounds.block.TombstoneBlock;
import com.provinggrounds.client.ClientBRState;
import com.provinggrounds.client.PgClientCompat;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.config.PGClientConfig;
import com.provinggrounds.events.InteractEvents;
import com.provinggrounds.network.InteractKeyPacket;
import com.provinggrounds.network.PGNetwork;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.GuiLayer;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import javax.annotation.Nullable;

/**
 * 檔案: ClientInteract.java
 * 目的: 互動鍵與準星（只在客戶端；計畫書 5 的 B 章）。
 *   - 互動鍵（預設 F，可在按鍵設定改）：按一下就和準星指著的門、箱子、墓碑、祭壇…互動，或開始扶倒地隊友。
 *   - 拿槍時右鍵不和方塊、實體互動（只開鏡）；空手時右鍵照原版。
 *   - 準星下方小字提示「F 開啟」「F 扶起」…；開鏡時不顯示。
 *   - 點狀準心：空手、拿槍都由這裡畫（原生槍械 準星設成 EMPTY，見 ClientGunAim；開鏡時不畫）。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientInteract {

    public static final KeyMapping INTERACT = new KeyMapping("key.provinggrounds.interact", KeyConflictContext.IN_GAME,
        InputConstants.Type.KEYBOARD, InputConstants.KEY_F, PgClientCompat.KEY_CATEGORY);

    public static final GuiLayer HINT_OVERLAY = (g, delta) -> renderHint(g, g.guiWidth(), g.guiHeight());

    private static final int GIVE_UP_TICKS = 60; // 團隊模式倒地長按 F 3 秒放棄
    private static int giveUpTicks;

    private ClientInteract() {}

    // ── 互動鍵 ──────────────────────────────────────────────────────────────

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p != null && mc.gui.screen() == null && !p.isSpectator()
                && com.provinggrounds.client.ClientArenaState.active()
                && p.hasEffect(com.provinggrounds.special.SpecialRegistry.DOWNED_MARK)) {
            while (INTERACT.consumeClick()) {} // 倒地中不觸發開箱／扶人
            if (INTERACT.isDown()) {
                giveUpTicks++;
                if (giveUpTicks >= GIVE_UP_TICKS) {
                    giveUpTicks = 0;
                    PGNetwork.sendToServer(new InteractKeyPacket(true, false, -999));
                } else if (giveUpTicks % 2 == 0) {
                    int bars = giveUpTicks * 10 / GIVE_UP_TICKS;
                    double secLeft = Math.max(0.1, (GIVE_UP_TICKS - giveUpTicks) / 20.0);
                    String bar = "█".repeat(bars) + "░".repeat(10 - bars);
                    p.sendOverlayMessage(net.minecraft.network.chat.Component.literal(String.format("長按 F 放棄中（%.1f 秒）%s", secLeft, bar))
                        .withStyle(net.minecraft.ChatFormatting.GOLD));
                }
            } else {
                giveUpTicks = 0;
            }
            return;
        }
        giveUpTicks = 0;
        while (INTERACT.consumeClick()) {
            if (p != null && mc.gui.screen() == null && mc.gameMode != null
                && !com.provinggrounds.special.ActionLock.brainwashed(p)) interact(mc, p); // 洗腦中不能互動（計畫書 6 E1）
        }
    }

    private static void interact(Minecraft mc, LocalPlayer p) {
        if (p.isSpectator()) return;
        HitResult hit = mc.hitResult;
        PGNetwork.sendToServer(InteractKeyPacket.mark());
        InteractionResult res = InteractionResult.PASS;
        int entityId = -1;
        InteractEvents.CLIENT_BYPASS = true;
        try {
            if (hit instanceof EntityHitResult eh) {
                Entity e = eh.getEntity();
                entityId = e.getId();
                if (!(e instanceof Player)) {
                    res = mc.gameMode.interact(p, e, eh, InteractionHand.MAIN_HAND);
                }
            } else if (hit instanceof BlockHitResult bh && hit.getType() == HitResult.Type.BLOCK
                && label(mc.level.getBlockState(bh.getBlockPos()), mc, bh.getBlockPos()) != null) {
                // 只對「會互動的方塊」做原版互動，避免 F 把手上的方塊放出去
                res = mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, bh);
            }
        } finally {
            InteractEvents.CLIENT_BYPASS = false;
        }
        if (res instanceof InteractionResult.Success success && success.shouldSwing()) {
            p.swing(InteractionHand.MAIN_HAND, p.getMainHandItem().getInteractAnimation(), false);
        }
        PGNetwork.sendToServer(new InteractKeyPacket(true, res.consumesAction(), entityId));
    }

    /** 拿槍時右鍵（使用鍵）不和方塊、實體互動，只開鏡；副手一律不用。 */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onUseKey(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isUseItem()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        boolean blocked = event.getHand() == InteractionHand.OFF_HAND
            || (GunCompat.holdsGun(mc.player) && mc.hitResult != null && mc.hitResult.getType() != HitResult.Type.MISS);
        if (!blocked) return;
        event.setCanceled(true);
        event.setSwingHand(false);
    }

    // ── 互動提示 ────────────────────────────────────────────────────────────

    /** 方塊的互動提示；不能互動回傳 null。 */
    @Nullable
    static String label(BlockState s, Minecraft mc, BlockPos pos) {
        Block b = s.getBlock();
        if (b instanceof AltarBlock) return "F 復活";
        if (b instanceof DoorBlock || b instanceof TrapDoorBlock || b instanceof FenceGateBlock) return "F 開關";
        if (b instanceof ButtonBlock || b instanceof LeverBlock) return "F 使用";
        if (b instanceof TombstoneBlock || b instanceof CrateBlock || b instanceof ChestBlock || b instanceof BarrelBlock
            || b instanceof ShulkerBoxBlock || s.getMenuProvider(mc.level, pos) != null) return "F 開啟";
        return null;
    }

    /** 倒地的隊友（倒地是爬行或坐姿）。 */
    private static boolean downedAlly(LocalPlayer self, Entity e) {
        return e instanceof Player other && ClientBRState.active() && self.isAlliedTo(other)
            && (other.getPose() == Pose.SWIMMING || other.isPassenger());
    }

    @Nullable
    private static String currentHint(Minecraft mc, LocalPlayer p) {
        HitResult hit = mc.hitResult;
        if (hit instanceof EntityHitResult eh) return downedAlly(p, eh.getEntity()) ? "F 扶起" : null;
        if (hit instanceof BlockHitResult bh && hit.getType() == HitResult.Type.BLOCK) return label(mc.level.getBlockState(bh.getBlockPos()), mc, bh.getBlockPos());
        return null;
    }

    private static void renderHint(GuiGraphicsExtractor g, int w, int h) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.gui.hud.isHidden() || mc.gui.screen() != null || p.isSpectator() || mc.level == null) return;
        boolean gun = GunCompat.holdsGun(p);
        if (!gun && !PGClientConfig.CLIENT.interactHint.get()) return;
        if (gun && PgClientGunOps.aiming()) return; // 開鏡時不顯示（按 F 仍然有效）
        String hint = currentHint(mc, p);
        if (hint == null) return;
        String key = INTERACT.getTranslatedKeyMessage().getString();
        if (!"F".equalsIgnoreCase(key)) hint = key + hint.substring(1); // 改過按鍵就顯示新的鍵
        float scale = (float) (0.8 * PGClientConfig.CLIENT.hudScale.get());
        int tw = mc.font.width(hint);
        HudLayout.apply(g, HudLayout.El.INTERACT, w, h); // 自訂位置、大小（開關 = interact_hint，只影響空手）
        g.pose().pushMatrix();
        g.pose().translate(w / 2f, h / 2f + 12);
        g.pose().scale(scale, scale);
        g.fill(-tw / 2 - 3, -1, tw / 2 + 3, 9, 0x60000000);
        g.text(mc.font, hint, -tw / 2, 0, 0xE0FFFFFF, false);
        g.pose().popMatrix();
        HudLayout.pop(g);
    }

    // ── 點狀準心（空手時；拿槍時 原生槍械 會自己畫並取消原版準星）──────────────────

    /**
     * 點狀準心：未持原生槍時取消原版準星改畫點；持原生槍時交由 ClientGunHudAndAds 動態準心繪製。
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onCrosshair(RenderGuiLayerEvent.Pre event) {
        if (!event.getName().equals(VanillaGuiLayers.CROSSHAIR)) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (!ClientGunHudAndAds.shouldShowScreenCrosshair(mc.player)) {
            event.setCanceled(true);
            return;
        }
        if (!PGClientConfig.CLIENT.crosshairDot.get()) return;
        if (GunCompat.holdsGun(mc.player)) return;
        if (event.isCanceled()) return;
        event.setCanceled(true);
        if (!mc.options.getCameraType().isFirstPerson() || mc.player.isSpectator() || mc.getDebugOverlay().showDebugScreen()) return;
        drawDot(event.getGuiGraphics(), mc.getWindow());
    }

    /**
     * 畫點狀準心（用真正的螢幕像素畫，才能做出比 1 個介面像素更細的大小）：
     * 白點約 1.3 個介面像素（介面大小 3 時 4×4 像素，原本的 65%），外面一圈 2 像素、幾乎不透明的黑框（原本 44% 透明的淡黑）。
     */
    static void drawDot(GuiGraphicsExtractor g, com.mojang.blaze3d.platform.Window win) {
        double s = win.getGuiScale();
        int core = Math.max(2, (int) Math.round(1.3 * s)), edge = Math.max(2, (int) Math.round(0.65 * s));
        int cx = win.getWidth() / 2, cy = win.getHeight() / 2;
        int c0 = cx - core / 2, c1 = c0 + core, r0 = cy - core / 2, r1 = r0 + core;
        g.pose().pushMatrix();
        g.pose().scale((float) (1 / s), (float) (1 / s));
        g.fill(c0 - edge, r0 - edge, c1 + edge, r1 + edge, 0xD8000000);
        g.fill(c0, r0, c1, r1, 0xFFFFFFFF);
        g.pose().popMatrix();
    }
}
