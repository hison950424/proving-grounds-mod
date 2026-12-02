package com.provinggrounds.special.client;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.special.PlanGSpecials;
import com.provinggrounds.special.SpecialHooks;
import com.provinggrounds.special.SpecialRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: ClientPlanG.java
 * 目的: 計畫書 G 道具的客戶端部分（只在客戶端載入）：
 *   大頭模式（頭放大 3 倍）、你的鍵盤進水了（移動與姿態按鍵反轉）、GO TO SLEEP（眼皮漸黑、強制潛行慢走）。
 *   開鏡鎖定（盲狙大師）與開鏡變慢（這把槍太重了）在 compat/ClientGunAim。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientPlanG {

    private ClientPlanG() {}

    // ── 攝影機（視角互換、無人機） ──────────────────────────────────────────
    private static int camId = -1;
    private static boolean camSet;

    public static void setCamera(int idPlusOne) { camId = idPlusOne - 1; }

    /** 視角互換中：本體照樣被操控。 */
    public static boolean swapActive() {
        LocalPlayer p = Minecraft.getInstance().player;
        return p != null && camSet && p.hasEffect(SpecialRegistry.VIEW_SWAP.get());
    }

    /** 視角互換中攻擊／使用：原版會用「攝影機視角」找目標，可能鎖到自己而被伺服器以「試圖攻擊無效實體」踢出，所以直接擋掉（槍械模組的開火不受影響）。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onInteract(net.minecraftforge.client.event.InputEvent.InteractionKeyMappingTriggered event) {
        if ((event.isAttack() || event.isUseItem()) && (swapActive() || Minecraft.getInstance().player != null
                && Minecraft.getInstance().player.hasEffect(SpecialRegistry.VIEW_SWAP.get()))) {
            event.setCanceled(true);
            event.setSwingHand(false);
        }
    }

    /** 無人機遙控中（計畫書 H 二-13）：隱藏第一人稱手與手持物。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderHand(net.minecraftforge.client.event.RenderHandEvent event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p != null && p.hasEffect(SpecialRegistry.DRONE_CTRL.get())) event.setCanceled(true);
    }

    /** 無人機遙控中：隱藏 Hotbar、血量、飢餓、護甲、經驗條，只保留準心與其他提示。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onHideHud(net.minecraftforge.client.event.RenderGuiOverlayEvent.Pre event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || !p.hasEffect(SpecialRegistry.DRONE_CTRL.get())) return;
        var id = event.getOverlay();
        if (id == net.minecraftforge.client.gui.overlay.VanillaGuiOverlay.HOTBAR.type()
            || id == net.minecraftforge.client.gui.overlay.VanillaGuiOverlay.PLAYER_HEALTH.type()
            || id == net.minecraftforge.client.gui.overlay.VanillaGuiOverlay.FOOD_LEVEL.type()
            || id == net.minecraftforge.client.gui.overlay.VanillaGuiOverlay.ARMOR_LEVEL.type()
            || id == net.minecraftforge.client.gui.overlay.VanillaGuiOverlay.AIR_LEVEL.type()
            || id == net.minecraftforge.client.gui.overlay.VanillaGuiOverlay.EXPERIENCE_BAR.type()
            || id == net.minecraftforge.client.gui.overlay.VanillaGuiOverlay.ITEM_NAME.type()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onClientTick(net.minecraftforge.event.TickEvent.ClientTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) { camSet = false; camId = -1; return; }
        boolean drone = p.hasEffect(SpecialRegistry.DRONE_CTRL.get());
        if ((drone || p.hasEffect(SpecialRegistry.VIEW_SWAP.get())) && camId >= 0) {
            var c = mc.level.getEntity(camId);
            if (c != null && mc.getCameraEntity() != c) { mc.setCameraEntity(c); camSet = true; }
        } else if (camSet) { // 效果結束或被清掉：鏡頭還給自己
            mc.setCameraEntity(p);
            camSet = false;
            camId = -1;
        }
        if (drone && mc.screen == null) { // 遙控：把視角與按鍵送給伺服器
            var o = mc.options;
            int bits = (o.keyUp.isDown() ? 1 : 0) | (o.keyDown.isDown() ? 2 : 0) | (o.keyLeft.isDown() ? 4 : 0)
                | (o.keyRight.isDown() ? 8 : 0) | (o.keyJump.isDown() ? 16 : 0) | (o.keyShift.isDown() ? 32 : 0);
            com.provinggrounds.network.PGNetwork.sendToServer(new com.provinggrounds.network.DroneInputPacket(p.getYRot(), p.getXRot(), bits));
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onMovementInput(MovementInputUpdateEvent event) {
        if (!(event.getEntity() instanceof LocalPlayer p)) return;
        var in = event.getInput();
        if (p.hasEffect(SpecialRegistry.KEY_INVERT.get())) { // 前↔後、左↔右、跳↔蹲
            in.forwardImpulse = -in.forwardImpulse;
            in.leftImpulse = -in.leftImpulse;
            boolean up = in.up, left = in.left;
            in.up = in.down;
            in.down = up;
            in.left = in.right;
            in.right = left;
            boolean jump = in.jumping;
            in.jumping = in.shiftKeyDown;
            in.shiftKeyDown = jump;
        }
        if (p.hasEffect(SpecialRegistry.SLEEPY.get())) { // 潛行慢走：不能跑、不能跳
            in.shiftKeyDown = true;
            in.jumping = false;
            if (p.isSprinting()) p.setSprinting(false);
        }
    }

    /** GO TO SLEEP：黑色眼皮從第 2 秒開始漸黑，第 5～7 秒近乎全黑。 */
    @SubscribeEvent
    public static void onGui(RenderGuiEvent.Post event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return;
        MobEffectInstance e = p.getEffect(SpecialRegistry.SLEEPY.get());
        if (e == null) return;
        int elapsed = 140 - e.getDuration();
        float a = Math.max(0f, Math.min(1f, (elapsed - 40) / 60f));
        int alpha = (int) (250 * a);
        if (alpha <= 0) return;
        event.getGuiGraphics().fill(0, 0, event.getWindow().getGuiScaledWidth(), event.getWindow().getGuiScaledHeight(), alpha << 24);
    }

    // ── 大頭模式 ─────────────────────────────────────────────────────────────

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderPre(RenderPlayerEvent.Pre event) {
        if (SpecialHooks.hasFlag(event.getEntity(), PlanGSpecials.FLAG_BIG_HEAD)) headScale(event.getRenderer().getModel(), 3f);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderPost(RenderPlayerEvent.Post event) {
        headScale(event.getRenderer().getModel(), 1f);
    }

    private static void headScale(PlayerModel<AbstractClientPlayer> m, float s) {
        m.head.xScale = m.head.yScale = m.head.zScale = s;
        m.hat.xScale = m.hat.yScale = m.hat.zScale = s;
    }
}
