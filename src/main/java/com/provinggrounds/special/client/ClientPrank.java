package com.provinggrounds.special.client;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.compat.ClientGunAim;
import com.provinggrounds.special.ActionLock;
import com.provinggrounds.special.EntityScaleManager;
import com.provinggrounds.special.PrankSpecials;
import com.provinggrounds.special.SpecialHooks;
import com.provinggrounds.special.SpecialRegistry;
import com.provinggrounds.special.entity.BoomMelonEntity;
import com.provinggrounds.special.entity.DecoyEntity;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.model.HeadedModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;

/**
 * 檔案: ClientPrank.java
 * 目的: 批 16 干擾類道具的客戶端部分（只在客戶端載入）：高敏（靈敏度倍率，不改玩家的設定值）、看地板、伺服器卡了（輸入封鎖與滑行）、
 *   鍵盤進水（按鍵反轉）、GO TO SLEEP（眼皮、不能跑跳）、視角互換（換鏡頭）、大頭。全部看自己身上的效果，沒了就自動還原。
 *   不能開鏡與開鏡變慢在 compat/ClientGunAim；趴下姿勢走 ProneSyncPacket。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientPrank {

    private static boolean wasLagged;
    private static Vec3 lastStep = Vec3.ZERO, drift = Vec3.ZERO;
    private static float lagYaw, lagPitch;
    /** 視角互換的對象（-1 = 沒有）；鏡頭目前掛在誰身上（null = 沒換）。 */
    private static int swapId = -1;
    @Nullable private static Entity cameraOn;

    private ClientPrank() {}

    static void clear() {
        wasLagged = false;
        lastStep = drift = Vec3.ZERO;
        swapId = -1;
        cameraOn = null;
    }

    static void setSwap(int idPlusOne) { swapId = idPlusOne - 1; }

    // ── 視角：高敏、看地板、斷線 ─────────────────────────────────────────────

    /** 靈敏度拉到 100% 時，轉動量是目前設定的幾倍（s = 選項值 0～1，公式同原版 MouseHandler）。 */
    public static float maxSensitivityScale(double s) {
        return (float) (Math.pow(0.8, 3) / Math.pow(s * 0.6 + 0.2, 3));
    }

    public static float turnScale(LocalPlayer p) {
        return p.hasEffect(SpecialRegistry.HYPERSENSE.get()) ? maxSensitivityScale(Minecraft.getInstance().options.sensitivity().get()) : 1f;
    }

    public static boolean floorLocked(LocalPlayer p) { return p.hasEffect(SpecialRegistry.FLOOR_LOCK.get()); }

    public static boolean keysInverted(LocalPlayer p) { return p.hasEffect(SpecialRegistry.KEY_INVERT.get()); }

    /** 蓋過洗腦偏移、震盪、鎖頭與後座力，所以最後才跑。 */
    private static void forceView(LocalPlayer p) {
        if (wasLagged && ActionLock.lagged(p)) {
            p.setYRot(lagYaw);
            p.setXRot(lagPitch);
            p.yRotO = lagYaw;
            p.xRotO = lagPitch;
        } else if (floorLocked(p)) {
            p.setXRot(90f);
            p.xRotO = 90f;
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase == TickEvent.Phase.START && mc.player != null && !mc.isPaused()) forceView(mc.player);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return; // ClientSpecial 會呼叫 clear
        if (event.phase == TickEvent.Phase.START) return;
        boolean lagged = ActionLock.lagged(p);
        if (lagged && !wasLagged) { // 剛斷線：記下最後的移動與視角
            drift = PrankSpecials.drift(lastStep);
            lagYaw = p.getYRot();
            lagPitch = p.getXRot();
            if (mc.screen instanceof AbstractContainerScreen) p.closeContainer();
            p.stopUsingItem();
            ClientGunAim.cancelForClimb(p); // 收鏡、取消換彈
        } else if (!lagged && wasLagged) {
            KeyMapping.setAll(); // 還按著的鍵恢復成按下
        }
        wasLagged = lagged;
        if (!lagged) lastStep = new Vec3(p.getX() - p.xo, 0, p.getZ() - p.zo);
        tickSwap(mc, p);
        forceView(p);
    }

    // ── 欸伺服器卡了 ─────────────────────────────────────────────────────────

    /** 要比所有讀按鍵的程式早跑。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onTickStart(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase == TickEvent.Phase.START && mc.player != null && ActionLock.lagged(mc.player)) eatKeys(mc);
    }

    private static void eatKeys(Minecraft mc) {
        for (KeyMapping k : mc.options.keyMappings) {
            while (k.consumeClick()) { /* 吃掉 */ }
            k.setDown(false);
        }
    }

    @SubscribeEvent
    public static void onScreenOpen(ScreenEvent.Opening event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p != null && event.getNewScreen() instanceof AbstractContainerScreen && ActionLock.lagged(p)) event.setCanceled(true);
    }

    /** 只擋按下；放開要讓原版收到，按鍵才不會卡住。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMouse(InputEvent.MouseButton.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.screen == null && event.getAction() == GLFW.GLFW_PRESS && ActionLock.lagged(mc.player)) event.setCanceled(true);
    }

    // ── 移動按鍵 ─────────────────────────────────────────────────────────────

    /** 鍵盤進水：前↔後、左↔右、跳↔蹲。要最先跑，後面的身法與空中操控才會看到反過來的輸入（ClientWallClimb 直接讀按鍵，自己反轉）。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onInvert(MovementInputUpdateEvent event) {
        if (event.getEntity() instanceof LocalPlayer p && keysInverted(p)) invert(event.getInput());
    }

    static void invert(Input in) {
        in.forwardImpulse = -in.forwardImpulse;
        in.leftImpulse = -in.leftImpulse;
        boolean up = in.up, left = in.left, jump = in.jumping;
        in.up = in.down;
        in.down = up;
        in.left = in.right;
        in.right = left;
        in.jumping = in.shiftKeyDown;
        in.shiftKeyDown = jump;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onMovementInput(MovementInputUpdateEvent event) {
        if (!(event.getEntity() instanceof LocalPlayer p)) return;
        Input in = event.getInput();
        if (ActionLock.lagged(p)) {
            in.forwardImpulse = in.leftImpulse = 0;
            in.up = in.down = in.left = in.right = in.jumping = in.shiftKeyDown = false;
            Vec3 d = ActionLock.rooted(p) ? Vec3.ZERO : drift;
            p.setDeltaMovement(d.x, p.getDeltaMovement().y, d.z);
        } else if (ActionLock.sleepy(p)) {
            in.jumping = in.shiftKeyDown = false;
            if (p.isSprinting()) p.setSprinting(false);
        }
    }

    // ── GO TO SLEEP 的眼皮 ───────────────────────────────────────────────────

    /** 前 2 秒看得清楚，接著 3 秒漸黑，最後 2 秒幾乎全黑。 */
    static int eyelidAlpha(int elapsed) { return (int) (250 * Mth.clamp((elapsed - 40) / 60f, 0f, 1f)); }

    @SubscribeEvent
    public static void onGui(RenderGuiEvent.Post event) {
        LocalPlayer p = Minecraft.getInstance().player;
        MobEffectInstance e = p == null ? null : p.getEffect(SpecialRegistry.SLEEPY.get());
        if (e == null) return;
        int alpha = eyelidAlpha(PrankSpecials.SLEEP_TICKS - e.getDuration());
        if (alpha > 0) event.getGuiGraphics().fill(0, 0, event.getWindow().getGuiScaledWidth(), event.getWindow().getGuiScaledHeight(), alpha << 24);
    }

    // ── 這不是我的視角 ───────────────────────────────────────────────────────

    /** 鏡頭正在別人身上（LocalPlayerCameraMixin 讓本體照樣可以操控、照樣回報位置）。 */
    public static boolean swapActive() { return cameraOn != null; }

    private static void tickSwap(Minecraft mc, LocalPlayer p) {
        if (ActionLock.piloting(p)) { // 遙控無人機優先，鏡頭交給 ClientRecon
            cameraOn = null;
            return;
        }
        Entity want = swapId >= 0 && p.isAlive() && !p.isSpectator() && p.hasEffect(SpecialRegistry.VIEW_SWAP.get()) ? mc.level.getEntity(swapId) : null;
        if (want != null && !want.isRemoved()) {
            if (mc.getCameraEntity() != want) mc.setCameraEntity(want);
            cameraOn = want;
        } else if (cameraOn != null) {
            if (mc.getCameraEntity() == cameraOn || mc.getCameraEntity() == null) mc.setCameraEntity(p); // 已經被觀戰等接管就不動
            cameraOn = null;
        }
    }

    /** 互動目標：原版用鏡頭的視角找，互換中改用本體的視角。 */
    @Nullable
    public static HitResult ownHit(Minecraft mc) {
        return swapActive() && mc.player != null ? mc.player.pick(4.5, 1f, false) : mc.hitResult;
    }

    /** 原版的左右鍵會用鏡頭找目標，可能打到自己而被伺服器踢出，所以擋掉；槍械模組的開火不走這裡。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onInteract(InputEvent.InteractionKeyMappingTriggered event) {
        if (!swapActive() || (net.minecraft.client.Minecraft.getInstance().player != null && net.minecraft.client.Minecraft.getInstance().player.isSpectator())) return; // 旁觀者要能點實體附身
        event.setCanceled(true);
        event.setSwingHand(false);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderHand(RenderHandEvent event) {
        if (swapActive()) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onOverlay(RenderGuiOverlayEvent.Pre event) {
        if (swapActive() && (event.getOverlay() == VanillaGuiOverlay.HOTBAR.type() || event.getOverlay() == VanillaGuiOverlay.ITEM_NAME.type())) event.setCanceled(true);
    }

    // ── 大頭模式 ─────────────────────────────────────────────────────────────

    private static float headScale(Entity e) { return SpecialHooks.bigHead(e) ? EntityScaleManager.BIG_HEAD : (e instanceof net.minecraft.world.entity.player.Player ? EntityScaleManager.HEAD_NORMAL : 1f); }

    private static void scale(ModelPart part, float s) { part.xScale = part.yScale = part.zScale = s; }

    /** 模型是大家共用的，每次畫之前都要設定（不能只在大頭時設）。帽子層不是頭的子部位，要一起放大。 */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderPlayer(RenderPlayerEvent.Pre event) {
        player(event.getRenderer().getModel(), headScale(event.getEntity()));
        com.provinggrounds.ui.ClientSlimBody.begin(event.getRenderer().getModel()); // 身體縮細（SlimBody）
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderPlayerPost(RenderPlayerEvent.Post event) {
        player(event.getRenderer().getModel(), 1f);
        com.provinggrounds.ui.ClientSlimBody.end(event.getRenderer().getModel());
    }

    private static void player(PlayerModel<?> m, float s) {
        scale(m.head, s);
        scale(m.hat, s);
    }

    private static boolean mob(LivingEntity e) { return e instanceof Villager || e instanceof BoomMelonEntity; }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderMob(RenderLivingEvent.Pre<?, ?> event) {
        if (mob(event.getEntity()) && event.getRenderer().getModel() instanceof HeadedModel m) scale(m.getHead(), headScale(event.getEntity()));
        if (event.getEntity() instanceof DecoyEntity && event.getRenderer().getModel() instanceof PlayerModel<?> m) { // 分身要跟真人一樣細，否則一眼就看得出來
            player(m, EntityScaleManager.HEAD_NORMAL);
            com.provinggrounds.ui.ClientSlimBody.begin(m);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderMobPost(RenderLivingEvent.Post<?, ?> event) {
        if (mob(event.getEntity()) && event.getRenderer().getModel() instanceof HeadedModel m) scale(m.getHead(), 1f);
        if (event.getEntity() instanceof DecoyEntity && event.getRenderer().getModel() instanceof PlayerModel<?> m) {
            player(m, 1f);
            com.provinggrounds.ui.ClientSlimBody.end(m);
        }
    }
}
