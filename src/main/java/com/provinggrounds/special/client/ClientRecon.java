package com.provinggrounds.special.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.compat.ClientGunAim;
import com.provinggrounds.core.WallClimb;
import com.provinggrounds.network.DroneInputPacket;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.special.ActionLock;
import com.provinggrounds.special.ReconSpecials;
import com.provinggrounds.special.SpecialRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Set;

/**
 * 檔案: ClientRecon.java
 * 目的: 批 15 道具的客戶端部分（只在客戶端載入）：
 *   無人偵察機（鏡頭換到無人機、按鍵回報、隱藏手與血條）、全反擊護盾（第一與第三人稱的盾牌）、「這不是外掛?」（開鏡時鎖頭）。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientRecon {

    /** 無人機的實體編號（-1 = 沒有）；鏡頭是不是已經換過去。 */
    private static int droneId = -1;
    private static boolean cameraMoved;
    /** 鏡頭目前掛在哪個實體上（標籤不會同步到客戶端，只能記住它）。 */
    private static Entity cameraOn;
    /** 開始遙控時本體的視角，結束後還原。 */
    private static float bodyYaw, bodyPitch;
    private static int aimTarget = -1;

    private ClientRecon() {}

    static void clear() {
        droneId = -1;
        cameraMoved = false;
        cameraOn = null;
        aimTarget = -1;
    }

    static void setCamera(int idPlusOne) { droneId = idPlusOne - 1; }

    static void setAimTarget(int idPlusOne) { aimTarget = idPlusOne - 1; }

    // ── 無人偵察機 ───────────────────────────────────────────────────────────

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return; // ClientSpecial 會呼叫 clear
        lockAim(p, 1f);
        if (!ActionLock.piloting(p) || droneId < 0) {
            if (cameraMoved) returnCamera(mc, p);
            return;
        }
        Entity drone = mc.level.getEntity(droneId);
        if (drone != null && mc.getCameraEntity() != drone) {
            if (!cameraMoved) {
                bodyYaw = p.getYRot();
                bodyPitch = p.getXRot();
            }
            mc.setCameraEntity(drone);
            cameraOn = drone;
            cameraMoved = true;
        }
        var o = mc.options;
        int bits = mc.screen != null ? 0 : (o.keyUp.isDown() ? ReconSpecials.FORWARD : 0) | (o.keyDown.isDown() ? ReconSpecials.BACK : 0)
            | (o.keyLeft.isDown() ? ReconSpecials.LEFT : 0) | (o.keyRight.isDown() ? ReconSpecials.RIGHT : 0)
            | (o.keyJump.isDown() ? ReconSpecials.UP : 0) | (o.keyShift.isDown() ? ReconSpecials.DOWN : 0);
        PGNetwork.sendToServer(new DroneInputPacket(p.getYRot(), p.getXRot(), bits));
        // 鏡頭不在自己身上時原版不回報位置：本體往下掉或被炸飛時伺服器會不知道，自己送
        if (cameraMoved) p.connection.send(new ServerboundMovePlayerPacket.Pos(p.getX(), p.getY(), p.getZ(), p.onGround()));
    }

    /** 鏡頭還給自己；已經被別的東西接管（例如觀戰）就不動。 */
    private static void returnCamera(Minecraft mc, LocalPlayer p) {
        Entity cam = mc.getCameraEntity();
        if (cam == null || cam == cameraOn || cam.isRemoved()) mc.setCameraEntity(p);
        p.setYRot(bodyYaw);
        p.setXRot(bodyPitch);
        p.yRotO = bodyYaw;
        p.xRotO = bodyPitch;
        cameraMoved = false;
        cameraOn = null;
        droneId = -1;
    }

    /** 鏡頭方向直接用自己的滑鼠視角，不等伺服器把無人機轉過去。 */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || !viewingDrone(p) || event.getCamera().isDetached()) return;
        event.setYaw(p.getViewYRot((float) event.getPartialTick()));
        event.setPitch(p.getViewXRot((float) event.getPartialTick()));
    }

    private static boolean viewingDrone(LocalPlayer p) { return cameraMoved && ActionLock.piloting(p); }

    /** 本體蹲著不動（移動由 ROOTED 清掉）。 */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onMovementInput(MovementInputUpdateEvent event) {
        if (!(event.getEntity() instanceof LocalPlayer p) || !ActionLock.piloting(p)) return;
        event.getInput().shiftKeyDown = true;
        event.getInput().jumping = false;
    }

    private static final Set<ResourceLocation> HIDDEN = Set.of(VanillaGuiOverlay.HOTBAR.id(), VanillaGuiOverlay.PLAYER_HEALTH.id(),
        VanillaGuiOverlay.FOOD_LEVEL.id(), VanillaGuiOverlay.ARMOR_LEVEL.id(), VanillaGuiOverlay.AIR_LEVEL.id(),
        VanillaGuiOverlay.EXPERIENCE_BAR.id(), VanillaGuiOverlay.ITEM_NAME.id());

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onOverlay(RenderGuiOverlayEvent.Pre event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p != null && viewingDrone(p) && HIDDEN.contains(event.getOverlay().id())) event.setCanceled(true);
    }

    /** 鏡頭卡進方塊時整個畫面塗黑，不能拿來透視。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onGui(RenderGuiEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || !viewingDrone(mc.player)) return;
        BlockPos at = BlockPos.containing(mc.gameRenderer.getMainCamera().getPosition());
        if (mc.level.getBlockState(at).isViewBlocking(mc.level, at)) {
            event.getGuiGraphics().fill(0, 0, event.getWindow().getGuiScaledWidth(), event.getWindow().getGuiScaledHeight(), 0xFF000000);
        }
    }

    // ── 全反擊護盾 ───────────────────────────────────────────────────────────

    private static ItemStack shield;

    /** 原版盾牌換成淺藍色底。 */
    private static ItemStack shieldStack() {
        if (shield == null) {
            shield = new ItemStack(Items.SHIELD);
            shield.getOrCreateTagElement("BlockEntityTag").putInt("Base", 3);
        }
        return shield;
    }

    /** 別人的效果由伺服器轉送，客戶端不會自己移除，所以也看剩餘時間。 */
    private static boolean shielded(Player p) {
        MobEffectInstance e = p.getEffect(SpecialRegistry.REFLECT_SHIELD.get());
        return e != null && e.getDuration() > 0;
    }

    private static void drawShield(PoseStack ps, MultiBufferSource buffers, int light, Player p) {
        Minecraft.getInstance().getItemRenderer().renderStatic(shieldStack(), ItemDisplayContext.FIXED, light, OverlayTexture.NO_OVERLAY,
            ps, buffers, p.level(), p.getId());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderHand(RenderHandEvent event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return;
        if (ActionLock.piloting(p)) { event.setCanceled(true); return; }
        if (!shielded(p) || WallClimb.isClimbing(p) || SpecialPreviewClient.localType() != null) return;
        event.setCanceled(true);
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        PoseStack ps = event.getPoseStack();
        ps.pushPose();
        ps.translate(0.0, -0.15, -0.75);
        ps.scale(1.3f, 1.3f, 1.3f);
        drawShield(ps, event.getMultiBufferSource(), event.getPackedLight(), p);
        ps.popPose();
    }

    @SubscribeEvent
    public static void onRenderPlayer(RenderPlayerEvent.Post event) {
        Player p = event.getEntity();
        if (!shielded(p) || p.isInvisible()) return;
        float yaw = Mth.rotLerp(event.getPartialTick(), p.yHeadRotO, p.yHeadRot); // 擋的方向看頭，不看身體
        double rad = Math.toRadians(yaw);
        PoseStack ps = event.getPoseStack();
        ps.pushPose();
        ps.translate(-Math.sin(rad) * 0.55, p.getBbHeight() * 0.55, Math.cos(rad) * 0.55);
        ps.mulPose(Axis.YP.rotationDegrees(180f - yaw));
        ps.scale(1.4f, 1.4f, 1.4f);
        drawShield(ps, event.getMultiBufferSource(), event.getPackedLight(), p);
        ps.popPose();
    }

    // ── 這不是外掛? ─────────────────────────────────────────────────────────

    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase == TickEvent.Phase.START && mc.player != null && !mc.isPaused()) lockAim(mc.player, event.renderTickTime);
    }

    private static void lockAim(LocalPlayer p, float partial) {
        if (aimTarget < 0 || !p.hasEffect(SpecialRegistry.AIMBOT.get()) || ActionLock.piloting(p) || !aiming(p)) return;
        if (!(p.level().getEntity(aimTarget) instanceof LivingEntity t) || !t.isAlive()) return;
        Vec3 d = t.getEyePosition(partial).subtract(p.getEyePosition(partial));
        float yaw = p.getYRot() + Mth.wrapDegrees((float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90f - p.getYRot());
        float pitch = (float) -(Mth.atan2(d.y, d.horizontalDistance()) * Mth.RAD_TO_DEG);
        p.setYRot(yaw);
        p.setXRot(pitch);
        p.yRotO = yaw;
        p.xRotO = pitch;
        p.setYHeadRot(yaw);
    }

    /** 開鏡中：槍的開鏡，或拿弓、弩、望遠鏡。 */
    private static boolean aiming(LocalPlayer p) {
        if (ClientGunAim.aiming()) return true;
        if (!p.isUsingItem()) return false;
        UseAnim a = p.getUseItem().getUseAnimation();
        return a == UseAnim.BOW || a == UseAnim.CROSSBOW || a == UseAnim.SPYGLASS;
    }
}
