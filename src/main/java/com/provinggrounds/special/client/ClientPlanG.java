package com.provinggrounds.special.client;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.special.PlanGSpecials;
import com.provinggrounds.special.EntityScaleManager;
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

    /** 第一人稱：自己身上的火焰畫面不要擋視線（火牆灼燒的橘色覆蓋層）。 */
    @SubscribeEvent
    public static void onFireOverlay(net.minecraftforge.client.event.RenderBlockScreenEffectEvent event) {
        if (event.getOverlayType() == net.minecraftforge.client.event.RenderBlockScreenEffectEvent.OverlayType.FIRE) event.setCanceled(true);
    }

    /** 幽靈化、無人機：鏡頭卡進實心方塊時整個畫面塗黑，不要看到方塊內部被切開的樣子。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAntiClip(RenderGuiEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        if (!p.hasEffect(SpecialRegistry.ETHEREAL.get()) && !p.hasEffect(SpecialRegistry.DRONE_CTRL.get())) return;
        net.minecraft.world.phys.Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
        net.minecraft.core.BlockPos bp = net.minecraft.core.BlockPos.containing(cam);
        if (mc.level.getBlockState(bp).isViewBlocking(mc.level, bp)) {
            event.getGuiGraphics().fill(0, 0, event.getWindow().getGuiScaledWidth(), event.getWindow().getGuiScaledHeight(), 0xFF000000);
        }
    }

    private static int shakeTicks;

    public static void shake(int ticks) { shakeTicks = ticks; }

    /** 震盪聲波彈：鏡頭隨機抖動（只在剩餘 tick 內）。 */
    @SubscribeEvent
    public static void onCameraAngles(net.minecraftforge.client.event.ViewportEvent.ComputeCameraAngles event) {
        if (shakeTicks <= 0) return;
        float k = Math.min(1f, shakeTicks / 20f) * 3f;
        var r = Minecraft.getInstance().level == null ? null : Minecraft.getInstance().level.random;
        if (r == null) return;
        event.setYaw(event.getYaw() + (r.nextFloat() - 0.5f) * k);
        event.setPitch(event.getPitch() + (r.nextFloat() - 0.5f) * k);
        event.setRoll(event.getRoll() + (r.nextFloat() - 0.5f) * k * 2f);
    }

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
        if (p != null && (p.hasEffect(SpecialRegistry.DRONE_CTRL.get()) || p.hasEffect(SpecialRegistry.VIEW_SWAP.get()))) { event.setCanceled(true); return; } // 無人機遙控、視角互換：看不到自己的手
        if (p != null && p.hasEffect(SpecialRegistry.REFLECT_SHIELD.get())) { // 全反擊護盾：第一人稱畫一面舉起的變色盾牌
            event.setCanceled(true);
            var ps = event.getPoseStack();
            ps.pushPose();
            ps.translate(0.0, -0.15, -0.75);
            ps.scale(1.3f, 1.3f, 1.3f);
            Minecraft.getInstance().getItemRenderer().renderStatic(shieldStack(), net.minecraft.world.item.ItemDisplayContext.FIXED,
                event.getPackedLight(), net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, ps, event.getMultiBufferSource(), p.level(), p.getId());
            ps.popPose();
        }
    }

    private static net.minecraft.world.item.ItemStack shieldStack;

    /** 原版盾牌換成淺藍色底（全反擊護盾的外觀）。 */
    private static net.minecraft.world.item.ItemStack shieldStack() {
        if (shieldStack == null) {
            shieldStack = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.SHIELD);
            com.provinggrounds.data.helper.PgItemDataHelper.setBlockEntityBaseColor(shieldStack, 3);
        }
        return shieldStack;
    }

    /** 第三人稱：別人（或自己拉遠鏡頭時）身前舉著同一面變色盾牌。 */
    @SubscribeEvent
    public static void onShieldThirdPerson(RenderPlayerEvent.Post event) {
        var e = event.getEntity();
        if (!e.hasEffect(SpecialRegistry.REFLECT_SHIELD.get())) return;
        float yaw = net.minecraft.util.Mth.rotLerp(event.getPartialTick(), e.yBodyRotO, e.yBodyRot);
        double rad = Math.toRadians(yaw);
        var ps = event.getPoseStack();
        ps.pushPose();
        ps.translate(-Math.sin(rad) * 0.55, e.getBbHeight() * 0.55, Math.cos(rad) * 0.55);
        ps.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180f - yaw));
        ps.scale(1.4f, 1.4f, 1.4f);
        Minecraft.getInstance().getItemRenderer().renderStatic(shieldStack(), net.minecraft.world.item.ItemDisplayContext.FIXED,
            event.getPackedLight(), net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, ps, event.getMultiBufferSource(), e.level(), e.getId());
        ps.popPose();
    }

    /** 無人機遙控中：隱藏 Hotbar、血量、飢餓、護甲、經驗條，只保留準心與其他提示。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onHideHud(net.minecraftforge.client.event.RenderGuiOverlayEvent.Pre event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return;
        boolean drone = p.hasEffect(SpecialRegistry.DRONE_CTRL.get());
        boolean swap = p.hasEffect(SpecialRegistry.VIEW_SWAP.get()); // 視角互換：只隱藏快捷欄與物品名稱
        if (!drone && !swap) return;
        var id = event.getOverlay();
        if (!drone && id != net.minecraftforge.client.gui.overlay.VanillaGuiOverlay.HOTBAR.type()
            && id != net.minecraftforge.client.gui.overlay.VanillaGuiOverlay.ITEM_NAME.type()) return;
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
        if (shakeTicks > 0) shakeTicks--;
        if (mc.player != null) { // 姿勢鎖定：GO TO SLEEP 趴下、遙控無人機蹲下
            if (mc.player.hasEffect(SpecialRegistry.SLEEPY.get())) mc.player.setPose(net.minecraft.world.entity.Pose.SWIMMING);
            else if (mc.player.hasEffect(SpecialRegistry.DRONE_CTRL.get())) mc.player.setPose(net.minecraft.world.entity.Pose.CROUCHING);
        }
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
        if (p.hasEffect(SpecialRegistry.DRONE_CTRL.get())) { // 遙控中：本體蹲著不動
            in.shiftKeyDown = true;
            in.jumping = false;
            in.forwardImpulse = 0;
            in.leftImpulse = 0;
        }
        if (p.hasEffect(SpecialRegistry.SLEEPY.get())) { // 趴下慢爬：不能跑、不能跳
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
        if (SpecialHooks.hasFlag(event.getEntity(), PlanGSpecials.FLAG_BIG_HEAD)) headScale(event.getRenderer().getModel(), EntityScaleManager.BIG_HEAD);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderPost(RenderPlayerEvent.Post event) {
        headScale(event.getRenderer().getModel(), 1f);
    }

    /** 大頭模式也套在村民、小村民與阿拉花瓜身上（頭放大 3 倍；爆頭判定的放大在伺服器那邊另外處理）。 */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLivingPre(net.minecraftforge.client.event.RenderLivingEvent.Pre<?, ?> event) {
        var e = event.getEntity();
        if (!(e instanceof net.minecraft.world.entity.npc.Villager) && !(e instanceof com.provinggrounds.special.entity.BoomMelonEntity)) return;
        if (e.hasEffect(SpecialRegistry.BIG_HEAD.get()) && event.getRenderer().getModel() instanceof net.minecraft.client.model.HeadedModel hm) {
            var h = hm.getHead();
            h.xScale = h.yScale = h.zScale = EntityScaleManager.BIG_HEAD;
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLivingPost(net.minecraftforge.client.event.RenderLivingEvent.Post<?, ?> event) {
        var e = event.getEntity();
        if (!(e instanceof net.minecraft.world.entity.npc.Villager) && !(e instanceof com.provinggrounds.special.entity.BoomMelonEntity)) return;
        if (event.getRenderer().getModel() instanceof net.minecraft.client.model.HeadedModel hm) {
            var h = hm.getHead();
            h.xScale = h.yScale = h.zScale = 1f;
        }
    }

    private static void headScale(PlayerModel<AbstractClientPlayer> m, float s) {
        m.head.xScale = m.head.yScale = m.head.zScale = s;
        m.hat.xScale = m.hat.yScale = m.hat.zScale = s;
    }
}
