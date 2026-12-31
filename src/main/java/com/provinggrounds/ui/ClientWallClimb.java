package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.ClientBRState;
import com.provinggrounds.client.ClientProneData;
import com.provinggrounds.compat.ClientGunAim;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.core.DiveLock;
import com.provinggrounds.core.WallClimb;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.WallClimbPacket;
import com.provinggrounds.special.client.ClientPlan9Specials;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.lang.reflect.Field;

/**
 * 檔案: ClientWallClimb.java
 * 目的: 客戶端「窺探（AT-01）／攀爬（AT-02）／貼牆滑行（AT-03）」輸入偵測、第一人稱雙手動畫與切槍／切刀控制（只在客戶端）：
 *   1. 三段式：第 1 下跳躍只起跳；滯空中「放開再按」第 2 下才抓牆（高牆→牆緣窺探，低矮障礙→直接跨翻）；
 *      窺探中第 3 下（或 W+Space）翻越上牆。大廳與大逃殺規則相同；地面按住空白鍵只會連跳。
 *   2. 貼牆滑行：第 2 下跳躍時構不到牆緣、貼近 >= 3.5 格實心牆面或斜角牆體時觸發，遇牆頂開口自動轉窺探／攀爬（AY-02）。
 *   3. 三者期間均限制水平視角在面朝牆面中心 ±90.0°（180° 廣角），窺探與滑行最多 100 ticks (5.0 秒) 後進入自由落體鎖。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientWallClimb {

    static {
        WallClimb.setLocalFinishHandler(p -> {
            if (p instanceof LocalPlayer lp) {
                triggerEquipRaise(Minecraft.getInstance(), lp);
            }
        });
        WallClimb.setLocalSlideStopHandler(p -> PGNetwork.sendToServer(WallClimbPacket.slideStop()));
        WallClimb.setLocalSlideConvertHandler((p, target) -> {
            if (p instanceof LocalPlayer lp) ClientGunAim.cancelForClimb(lp);
            PGNetwork.sendToServer(WallClimbPacket.slideConvert(target.wallPos(), p.getYRot()));
        });
        // [AX-05] 大逃殺存活時或大廳內皆允許完整攀爬；非大逃殺其它模式（訓練場／TDM／DOM／GK）觸發窺探
        WallClimb.setClientBrMatchAllowed(p ->
            com.provinggrounds.client.ClientBRState.get().selfState() == com.provinggrounds.client.ClientBRState.SELF_ALIVE);
        // 與伺服器 climbModeAllowed 同規則：存活參賽者、沒參賽者、已淘汰（含等結算）都可以；團隊場地、跳傘、倒地不行
        WallClimb.setClientModeAllowed(p -> {
            byte st = com.provinggrounds.client.ClientBRState.get().selfState();
            if (p.isSpectator() || com.provinggrounds.client.ClientArenaState.active()) return false;
            return st == com.provinggrounds.client.ClientBRState.SELF_ALIVE
                || st == com.provinggrounds.client.ClientBRState.SELF_NONE
                || st == com.provinggrounds.client.ClientBRState.SELF_DEAD;
        });
        // v0.52.14：全非創造模式皆允許「邊緣探頭」（大廳／大逃殺高牆先探頭，再按一次跳躍翻越）
        WallClimb.setClientPeekAllowed(p -> true);
    }

    private static boolean jumpWas;
    /** 蹬牆次數用完後放手，按住的方向鍵還沒放開。 */
    private static boolean verticalDrop;
    private static final com.provinggrounds.core.WallMovementMath.AirJumpPress AIR_JUMP =
        new com.provinggrounds.core.WallMovementMath.AirJumpPress();
    private static final com.provinggrounds.core.WallMovementMath.WallInputGate WALL_INPUT_GATE =
        new com.provinggrounds.core.WallMovementMath.WallInputGate();
    private static boolean heightFieldsReady, heightFieldsFailed;
    private static java.lang.reflect.Field fMainHeight, fOMainHeight, fOffHeight, fOOffHeight;

    private ClientWallClimb() {}

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onMovementInput(MovementInputUpdateEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (!(event.getEntity() instanceof LocalPlayer p) || p != mc.player) return;

        boolean noScreen = mc.screen == null;
        // 鍵盤進水：這裡直接讀按鍵，要自己反過來（輸入本身由 ClientPrank 反轉）
        var o = mc.options;
        boolean inv = com.provinggrounds.special.client.ClientPrank.keysInverted(p);
        boolean jumpDown = noScreen && (inv ? o.keyShift : o.keyJump).isDown();
        boolean jumpPressed = jumpDown && !jumpWas;
        jumpWas = jumpDown;
        if (com.provinggrounds.special.ActionLock.piloting(p) || com.provinggrounds.special.ActionLock.lagged(p)) return; // 遙控無人機：空白鍵是上升，本體不抓牆

        boolean forwardDown = noScreen && (inv ? o.keyDown : o.keyUp).isDown();
        boolean backDown = noScreen && (inv ? o.keyUp : o.keyDown).isDown();
        boolean leftDown = noScreen && (inv ? o.keyRight : o.keyLeft).isDown();
        boolean rightDown = noScreen && (inv ? o.keyLeft : o.keyRight).isDown();
        int nowMask = (forwardDown ? com.provinggrounds.core.WallMovementMath.WallInputGate.KEY_W : 0)
            | (backDown ? com.provinggrounds.core.WallMovementMath.WallInputGate.KEY_S : 0)
            | (leftDown ? com.provinggrounds.core.WallMovementMath.WallInputGate.KEY_A : 0)
            | (rightDown ? com.provinggrounds.core.WallMovementMath.WallInputGate.KEY_D : 0)
            | (jumpDown ? com.provinggrounds.core.WallMovementMath.WallInputGate.KEY_SPACE : 0);

        var in = event.getInput();
        WallClimb.clearFreeFallIfLanded(p);
        boolean grabArmed = AIR_JUMP.step(p.onGround(), jumpDown);
        if (jumpPressed) {
            WallClimb.clearPostClimbCrouch(p);
        }

        // [AY-04] / [AY-05] / [AY-06] / v0.52.14 明確輸入分離：
        // - 貼牆滑行：WASD + 新 Space = 蹬牆跳（每次少一成、最多 5 次，用完後不論方向都改為垂直自由落體）；靠牆緣按 Space = 邊緣探頭；無牆緣單按 Space = 鬆手墜落
        // - 邊緣探頭：W + 新 Space = 翻越攀爬（Mantle）；A/D/S + 新 Space = 蹬牆跳；單按 Space = 鬆手下落
        //   單按方向鍵（含 S）不會鬆手
        int activeKind = WallClimb.clientActiveKind(p.getId());
        if (activeKind >= 0) {
            AIR_JUMP.consume(); // 身法中的按鍵交給 WALL_INPUT_GATE，離牆後要重新按一次才能再抓
            WallClimb.clampLocalPlayerToCone(p, WallClimb.climbBaseYaw(p));
            int risingMask = WALL_INPUT_GATE.step(true, activeKind, nowMask);
            float fwd = (forwardDown ? 1.0f : 0.0f) - (backDown ? 1.0f : 0.0f);
            float strafe = (leftDown ? 1.0f : 0.0f) - (rightDown ? 1.0f : 0.0f);
            boolean hasMoveInput = forwardDown || backDown || leftDown || rightDown;

            if (activeKind == WallClimb.KIND_PEEK) {
                var action = com.provinggrounds.core.WallMovementMath.resolvePeekInput(
                    (risingMask & com.provinggrounds.core.WallMovementMath.WallInputGate.KEY_SPACE) != 0,
                    forwardDown, backDown, leftDown, rightDown,
                    com.provinggrounds.core.WallMovementMath.isPeekSideLook(p.getYRot(), WallClimb.climbBaseYaw(p)));
                switch (action) {
                    case WALL_JUMP -> { // S＋跳＝往身後蹬；A/D＋跳往兩側；側看＋W＋跳往視線前方
                        if (triggerWallJump(p, strafe, fwd)) {
                            WALL_INPUT_GATE.reset(nowMask);
                            haltInput(in);
                            return;
                        }
                    }
                    case MANTLE -> {
                        if (!WallClimb.canMantleHere(p)) { // 這個模式不能翻上去：W＋跳直接放手落下（與單按跳同）
                            if (WallClimb.dropClientLocal(p)) {
                                PGNetwork.sendToServer(WallClimbPacket.drop());
                                WALL_INPUT_GATE.reset(nowMask);
                            }
                            break;
                        }
                        WallClimb.ClimbTarget mantle = WallClimb.findBrMantleTarget(p);
                        if (mantle != null && mantle.kind() != WallClimb.KIND_PEEK) {
                            WallClimb.startClientLocal(p, mantle);
                            WALL_INPUT_GATE.step(true, mantle.kind(), nowMask);
                            ClientGunAim.cancelForClimb(p);
                            PGNetwork.sendToServer(new WallClimbPacket(mantle.wallPos(), p.getYRot(), WallClimbPacket.ACTION_START));
                            haltInput(in);
                            return;
                        }
                    }
                    case DROP -> {
                        if (WallClimb.dropClientLocal(p)) {
                            PGNetwork.sendToServer(WallClimbPacket.drop());
                            WALL_INPUT_GATE.reset(nowMask);
                        }
                    }
                    case HOLD -> { }
                }
            } else if ((risingMask & com.provinggrounds.core.WallMovementMath.WallInputGate.KEY_SPACE) != 0) {
                if (hasMoveInput) {
                    if (triggerWallJump(p, strafe, fwd)) {
                        WALL_INPUT_GATE.reset(nowMask);
                        haltInput(in);
                        return;
                    }
                    // 蹬牆次數用完：不論按哪個方向都放手，垂直自由落體到落地
                    if (activeKind == WallClimb.KIND_SLIDE && WallClimb.dropClientLocal(p)) {
                        PGNetwork.sendToServer(WallClimbPacket.drop());
                        WALL_INPUT_GATE.reset(nowMask);
                        verticalDrop = true;
                    }
                } else if (activeKind == WallClimb.KIND_SLIDE) {
                    if (tryPeekFromSlide(p, nowMask)) {
                        haltInput(in);
                        return;
                    } else if (WallClimb.dropClientLocal(p)) {
                        PGNetwork.sendToServer(WallClimbPacket.drop());
                        WALL_INPUT_GATE.reset(nowMask);
                    }
                } else if (WallClimb.dropClientLocal(p)) {
                    PGNetwork.sendToServer(WallClimbPacket.drop());
                    WALL_INPUT_GATE.reset(nowMask);
                }
            }
            haltInput(in);
            if (p.isUsingItem()) p.stopUsingItem();
            return;
        }
        WALL_INPUT_GATE.step(false, -1, nowMask);

        // 蹬牆次數用完的放手：當下按住的方向鍵不推動身體，全部放開後才恢復空中操控
        if (verticalDrop && (!WallClimb.isFreeFallLocked(p) || !(forwardDown || backDown || leftDown || rightDown))) {
            verticalDrop = false;
        }
        boolean lockFlightSteer = verticalDrop || WallClimb.isWallJumping(p) || com.provinggrounds.client.ClientDiveData.diving();
        if (lockFlightSteer) {
            in.leftImpulse = 0.0f;
            in.forwardImpulse = 0.0f;
        }

        // 頭頂太低跳不起來、前方一格高的方塊上面鑽得進去：W＋空白直接攀爬
        if (jumpPressed && forwardDown && p.onGround() && !p.onClimbable() && !lockFlightSteer && !isSkydiveActive(p)) {
            WallClimb.ClimbTarget low = WallClimb.findGroundLowGap(p);
            if (low != null) {
                begin(p, in, low, nowMask);
                return;
            }
        }

        if (mc.screen != null || p.onGround() || p.onClimbable()) return;
        if (isSkydiveActive(p) || WallClimb.isFreeFallLocked(p)) return;
        if (com.provinggrounds.client.ClientDiveData.diving()) return;
        if (ClientProneData.isProne(p.getUUID()) || ClientBRState.get().crawling().contains(p.getUUID())) return;

        // 抓牆只在「滯空中放開後再按」的第 2 下跳躍之後（地面起跳的那一下永遠不算）
        if (!grabArmed) return;
        WallClimb.ClimbTarget target = WallClimb.findClimbTarget(p);     // 低矮障礙直接跨翻
        if (target == null) target = WallClimb.findPeekTarget(p);        // 高牆先牆緣窺探
        if (target == null) target = WallClimb.findWallSlideTarget(p);   // 構不到牆緣才貼牆滑行
        if (target == null) target = WallClimb.findObliqueSlideTarget(p);
        if (target != null) begin(p, in, target, nowMask);
    }

    private static void begin(LocalPlayer p, net.minecraft.client.player.Input in, WallClimb.ClimbTarget target, int nowMask) {
        AIR_JUMP.consume();
        in.jumping = false;
        WallClimb.startClientLocal(p, target);
        WALL_INPUT_GATE.step(true, target.kind(), nowMask);
        ClientGunAim.cancelForClimb(p);
        if (target.kind() == WallClimb.KIND_SLIDE) {
            PGNetwork.sendToServer(WallClimbPacket.slide(target.wallPos(), p.getYRot()));
        } else if (target.kind() == WallClimb.KIND_PEEK) {
            PGNetwork.sendToServer(WallClimbPacket.peek(target.wallPos(), p.getYRot()));
        } else {
            PGNetwork.sendToServer(new WallClimbPacket(target.wallPos(), p.getYRot(), WallClimbPacket.ACTION_START));
        }
    }

    /** 掛在牆上時被電梯帶去撞到方塊（或被平台頂到）：自動鬆手。 */
    static void releaseByLift(LocalPlayer p) {
        if (!WallClimb.dropClientLocal(p)) return;
        PGNetwork.sendToServer(WallClimbPacket.drop());
        WALL_INPUT_GATE.reset(0);
    }

    /** 滑行中構得到牆緣就轉成窺探。 */
    private static boolean tryPeekFromSlide(LocalPlayer p, int nowMask) {
        WallClimb.ClimbTarget peek = WallClimb.findPeekTargetFromSlide(p);
        if (peek == null) return false;
        WallClimb.startClientLocal(p, peek);
        WALL_INPUT_GATE.step(true, peek.kind(), nowMask);
        PGNetwork.sendToServer(WallClimbPacket.slideConvert(peek.wallPos(), p.getYRot()));
        return true;
    }

    /** AT-04：依當前 LookYaw 與方向鍵輸入觸發蹬牆跳（雙端同步、不設自由落體鎖）。 */
    private static boolean triggerWallJump(LocalPlayer p, float strafe, float fwd) {
        if (!WallClimb.triggerWallJumpClientLocal(p, p.getYRot(), strafe, fwd)) return false;
        PGNetwork.sendToServer(WallClimbPacket.wallJump(p.getYRot(), strafe, fwd));
        return true;
    }

    private static boolean isSkydiveActive(LocalPlayer p) {
        byte s = ClientBRState.get().selfState();
        if (s == ClientBRState.SELF_PLANE || s == ClientBRState.SELF_GLIDE
                || s == ClientBRState.SELF_FREEFALL || s == ClientBRState.SELF_CHUTE) {
            return true;
        }
        return ClientPlan9Specials.freeSkydiveState(p.getUUID()) != 0;
    }

    private static void haltInput(net.minecraft.client.player.Input in) {
        in.forwardImpulse = 0.0f;
        in.leftImpulse = 0.0f;
        in.jumping = false;
        in.shiftKeyDown = false;
    }

    // ── 持槍身法的收槍／收手／舉槍（槍的模型由 TACZ 畫，這裡只管時機） ─────────

    /** 持槍進入身法：這段時間槍往下收，之後改畫雙手。 */
    private static final float HOLSTER_SEC = 0.15f;
    private static final HandRetract HAND_RETRACT = new HandRetract();
    private static long maneuverStartMs;
    private static boolean maneuverWithGun;
    private static boolean wasManeuver;

    /** 每 tick 與每次畫手時推進：身法結束且拿著槍，先把雙手收出畫面，再叫 TACZ 重新舉槍。 */
    private static void tickHands(LocalPlayer p) {
        long now = System.currentTimeMillis();
        boolean holdsGun = GunCompat.holdsGun(p);
        boolean maneuver = DiveLock.maneuvering(p);
        if (maneuver && maneuverStartMs == 0L) maneuverStartMs = now;
        else if (!maneuver) maneuverStartMs = 0L;
        maneuverWithGun = maneuver && holdsGun;
        if (maneuver || !holdsGun) {
            HAND_RETRACT.cancelIfActive();
        } else if (wasManeuver) {
            if (!HAND_RETRACT.begin(now)) ClientGunAim.triggerItemDraw(p);
        } else if (HAND_RETRACT.takeFinished(now)) {
            ClientGunAim.triggerItemDraw(p);
        }
        wasManeuver = maneuver;
        DiveLock.setClientRetracting(HAND_RETRACT.active());
    }

    private static void resetHands() {
        HAND_RETRACT.cancel();
        maneuverStartMs = 0L;
        maneuverWithGun = false;
        wasManeuver = false;
        DiveLock.setClientRetracting(false);
    }

    /** 身法開始至今的秒數；沒在身法中回傳 -1。 */
    private static float maneuverElapsedSec() {
        return maneuverStartMs == 0L ? -1.0f : (System.currentTimeMillis() - maneuverStartMs) / 1000.0f;
    }

    private static boolean isHolstering() {
        return maneuverWithGun && maneuverStartMs != 0L && maneuverElapsedSec() < HOLSTER_SEC;
    }

    private static boolean isGunStowedForManeuver() {
        return maneuverWithGun && maneuverStartMs != 0L && maneuverElapsedSec() >= HOLSTER_SEC;
    }

    /** 貼牆時眼睛可能在方塊裡導致手臂全黑：給一個最低亮度。 */
    private static int armLight(LocalPlayer p, int packed) {
        int eye = net.minecraft.client.renderer.LevelRenderer.getLightColor(p.level(), net.minecraft.core.BlockPos.containing(p.getEyePosition()));
        int block = Math.max(LightTexture.block(packed), LightTexture.block(eye));
        int sky = Math.max(LightTexture.sky(packed), LightTexture.sky(eye));
        return LightTexture.pack(Math.max(5, block), Math.max(6, sky));
    }

    /** 攀爬中第一人稱：先收起手上物品／刀／槍（STOW_TICKS），之後隱藏物品並繪製雙手前伸＋下壓撐起的動畫。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderHand(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null) return;
        int armLight = armLight(p, event.getPackedLight());
        tickHands(p);
        if (isHolstering()) { // 前 0.15 秒：TACZ 照常畫槍，整把往下收
            event.getPoseStack().translate(0.0, -smooth(maneuverElapsedSec() / HOLSTER_SEC) * 0.85, 0.0);
            return;
        }
        if (HAND_RETRACT.active()) { // 飛撲收尾：雙手沉出畫面後才抬槍
            event.setCanceled(true);
            if (event.getHand() == InteractionHand.MAIN_HAND && !p.isInvisible()) {
                renderRetractArms(p, event.getPoseStack(), event.getMultiBufferSource(), armLight);
            }
            return;
        }
        if (!WallClimb.isClientClimbing(p.getId())) {
            if (WallClimb.isJumpPushing(p)) {
                event.setCanceled(true);
                if (event.getHand() == InteractionHand.MAIN_HAND && !p.isInvisible()) {
                    renderWallJumpArms(p, event.getPoseStack(), event.getMultiBufferSource(), armLight, event.getPartialTick());
                }
            } else if (isGunStowedForManeuver()) { // 戰術飛撲與落地收尾
                event.setCanceled(true);
                if (event.getHand() == InteractionHand.MAIN_HAND && !p.isInvisible()) {
                    renderDiveArms(p, event.getPoseStack(), event.getMultiBufferSource(), armLight, event.getPartialTick());
                }
            }
            return;
        }
        if (WallClimb.isPeeking(p)) { // AT-01 窺探：雙手往前伸撐住牆頂
            event.setCanceled(true);
            if (event.getHand() == InteractionHand.MAIN_HAND && !p.isInvisible()) {
                renderPeekArms(p, event.getPoseStack(), event.getMultiBufferSource(), armLight, event.getPartialTick());
            }
            return;
        }
        if (WallClimb.isSliding(p)) { // AT-03 貼牆滑行：雙手貼於前方牆面緩降（採眼睛空氣位置光照＋保底，不變純黑）
            event.setCanceled(true);
            if (event.getHand() == InteractionHand.MAIN_HAND && !p.isInvisible()) {
                renderSlideArms(p, event.getPoseStack(), event.getMultiBufferSource(), armLight, event.getPartialTick());
            }
            return;
        }

        float pt = event.getPartialTick();
        if (!WallClimb.isHandsStowed(p, pt) && !isGunStowedForManeuver()) {
            float stow = WallClimb.stowProgress(p, pt);
            if (stow > 0.0f) {
                event.getPoseStack().translate(0.0, -stow * 0.85, 0.0);
            }
            return;
        }

        event.setCanceled(true);
        if (event.getHand() != InteractionHand.MAIN_HAND || p.isInvisible()) return;
        renderClimbArms(p, event.getPoseStack(), event.getMultiBufferSource(), armLight,
            WallClimb.progress(p, pt), WallClimb.kind(p));
    }

    /** AT-01 窺探：雙手從下方往前伸出去撐住牆頂，之後只留很小的呼吸起伏。 */
    private static void renderPeekArms(LocalPlayer p, PoseStack ps, MultiBufferSource buf, int light, float pt) {
        float rise = (WallClimb.clientClimbTick(p.getId()) + pt - holsterDelayTicks(p, pt)) / WallClimb.PEEK_RISE_TICKS;
        float in = smooth(rise);
        float[] k = ClimbArmPose.peek(rise);
        float breath = Mth.sin((p.tickCount + pt) * 0.12f) * 0.008f * in;
        drawArm(p, ps, buf, light, k, HumanoidArm.LEFT, 0.0f, breath);
        drawArm(p, ps, buf, light, k, HumanoidArm.RIGHT, 0.0f, breath);
    }

    /** 這段身法起手時還在收槍的 tick 數：手臂等槍收完才舉起。 */
    private static float holsterDelayTicks(LocalPlayer p, float pt) {
        float elapsed = maneuverElapsedSec();
        if (elapsed < 0.0f || !isGunStowedForManeuver()) return 0.0f;
        float startedAt = elapsed - (WallClimb.clientClimbTick(p.getId()) + pt) / 20.0f;
        return Math.max(0.0f, HOLSTER_SEC - startedAt) * 20.0f;
    }

    /** 戰術飛撲：滯空雙手前撲，落地後下壓撐地。 */
    private static void renderDiveArms(LocalPlayer p, PoseStack ps, MultiBufferSource buf, int light, float pt) {
        float rise = (maneuverElapsedSec() - HOLSTER_SEC) / 0.12f;
        if (rise <= 0.1f) diveGround = 0.0f;
        // 依實際幀間隔收斂（60 FPS 時每幀 12%），不同刷新率速度一致
        float frames60 = Minecraft.getInstance().getDeltaFrameTime() * 3.0f;
        diveGround += ((p.onGround() ? 1.0f : 0.0f) - diveGround) * (1.0f - (float) Math.pow(0.88, frames60));
        float[] k = ClimbArmPose.dive(rise, diveGround);
        float sway = Mth.sin((p.tickCount + pt) * 0.5f) * 0.012f * (1.0f - diveGround);
        HAND_RETRACT.shown(k, sway, System.currentTimeMillis());
        drawArm(p, ps, buf, light, k, HumanoidArm.LEFT, -0.02f, sway);
        drawArm(p, ps, buf, light, k, HumanoidArm.RIGHT, 0.02f, -sway);
    }

    private static void renderRetractArms(LocalPlayer p, PoseStack ps, MultiBufferSource buf, int light) {
        long now = System.currentTimeMillis();
        float[] k = HAND_RETRACT.pose(now);
        float sway = HAND_RETRACT.sway(now);
        drawArm(p, ps, buf, light, k, HumanoidArm.LEFT, -0.02f, sway);
        drawArm(p, ps, buf, light, k, HumanoidArm.RIGHT, 0.02f, -sway);
    }

    private static float diveGround;

    /** AT-03 貼牆滑行：雙手舉於前方按住牆面穩定緩降。 */
    private static final float[] SLIDE_HOLD = { 0.34f, -0.05f, -0.82f, 0.54f, -0.58f, -0.22f };

    private static void renderSlideArms(LocalPlayer p, PoseStack ps, MultiBufferSource buf, int light, float pt) {
        float in = smooth((WallClimb.clientClimbTick(p.getId()) + pt - holsterDelayTicks(p, pt)) / 3.0f);
        float[] k = mix(ClimbArmPose.PEEK_LOW, SLIDE_HOLD, in);
        float tremble = Mth.sin((p.tickCount + pt) * 0.45f) * 0.012f * in;
        drawArm(p, ps, buf, light, k, HumanoidArm.LEFT, 0.0f, tremble);
        drawArm(p, ps, buf, light, k, HumanoidArm.RIGHT, 0.0f, -tremble);
    }

    /** AT-04 蹬牆跳：固定 3 格標準雙手用力推牆動作（先伸推牆面，隨即收回）。 */
    private static final float[] WJ_SHOVE_END = { 0.36f, -0.76f, -0.52f, 0.56f, -1.10f, -0.08f };

    private static void renderWallJumpArms(LocalPlayer p, PoseStack ps, MultiBufferSource buf, int light, float pt) {
        float t = WallClimb.progress(p, pt);
        float u = smooth(t);
        float[] k = mix(ClimbArmPose.PEEK_HOLD, WJ_SHOVE_END, u);
        drawArm(p, ps, buf, light, k, HumanoidArm.LEFT, -0.02f, 0.0f);
        drawArm(p, ps, buf, light, k, HumanoidArm.RIGHT, 0.02f, 0.0f);
    }

    private static void renderClimbArms(LocalPlayer p, PoseStack ps, MultiBufferSource buf, int light, float t, int kind) {
        float peekRise = WallClimb.peekRiseAtMantle(p);
        if (peekRise >= 0.0f) { // 從窺探接續：手臂直接由目前高度往下撐，不重播起手
            float[] k = ClimbArmPose.climbFromPeek(t, peekRise);
            drawArm(p, ps, buf, light, k, HumanoidArm.LEFT, 0.0f, 0.0f);
            drawArm(p, ps, buf, light, k, HumanoidArm.RIGHT, 0.0f, 0.0f);
            return;
        }
        if (kind == WallClimb.KIND_LOW) {
            // 低牆跨翻：只用左手，靠畫面中間一點伸出去壓一下牆頂就帶過去
            drawArm(p, ps, buf, light, ClimbArmPose.climb(t), HumanoidArm.LEFT, -0.10f, 0.0f);
            return;
        }
        float lift = 0.0f;
        if (kind == WallClimb.KIND_HIGH) {
            // 高牆全力攀拉：雙手伸得更高，前 55% 多拉扯一下，之後照標準下壓收尾
            float tug = t < 0.55f ? Mth.sin(t / 0.55f * (float) Math.PI * 2.0f) : 0.0f;
            lift = 0.15f * smooth(t / 0.25f) * (1.0f - smooth((t - 0.55f) / 0.30f)) + tug * 0.08f;
            t = t < 0.55f ? Mth.lerp(t / 0.55f, 0.0f, 0.45f) : Mth.lerp((t - 0.55f) / 0.45f, 0.45f, 1.0f);
        }
        float[] k = ClimbArmPose.climb(t);
        float stagger = Mth.sin(t * ((float) Math.PI * 2.0f)) * 0.03f; // 左右手微幅交替，有出力節奏
        drawArm(p, ps, buf, light, k, HumanoidArm.LEFT, 0.0f, lift - stagger);
        drawArm(p, ps, buf, light, k, HumanoidArm.RIGHT, 0.0f, lift + stagger);
    }

    private static float[] mix(float[] a, float[] b, float u) {
        float[] out = new float[a.length];
        for (int i = 0; i < a.length; i++) out[i] = Mth.lerp(u, a[i], b[i]);
        return out;
    }

    /**
     * 直接畫玩家模型的手臂（含袖子）：把手掌端放在指定位置、手臂軸指向前方、手背朝上。
     * 不走原版 renderPlayerArm，因為它會呼叫 setupAnim，套到我們的第三人稱翻爬姿勢後手臂會歪掉。
     */
    private static void drawArm(LocalPlayer p, PoseStack ps, MultiBufferSource buf, int light, float[] k,
                                HumanoidArm arm, float xShift, float yShift) {
        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(p) instanceof PlayerRenderer renderer)) return;
        PlayerModel<AbstractClientPlayer> model = renderer.getModel();
        boolean right = arm == HumanoidArm.RIGHT;
        float side = right ? 1.0f : -1.0f;

        Vector3f hand = new Vector3f(side * (k[0] + xShift), k[1] + yShift, k[2]);
        Vector3f tail = new Vector3f(side * (k[3] + xShift), k[4] + yShift, k[5]);
        Vector3f axis = new Vector3f(hand).sub(tail).normalize(); // 模型手臂的 +Y（肩→手）
        Vector3f up = new Vector3f(side * 0.35f, 1.0f, 0.2f);
        up.sub(new Vector3f(axis).mul(up.dot(axis))).normalize(); // 手背方向
        Vector3f x = new Vector3f(up).mul(-side);                  // 手臂外側面（右手模型 -X、左手 +X）朝上
        Vector3f z = new Vector3f(x).cross(axis);
        Matrix3f basis = new Matrix3f().setColumn(0, x).setColumn(1, axis).setColumn(2, z);

        boolean slim = "slim".equals(p.getModelName());
        float centerX = -side * (slim ? 0.5f : 1.0f) / 16.0f;

        ps.pushPose();
        ps.translate(hand.x, hand.y, hand.z);
        ps.mulPose(new Quaternionf().setFromNormalized(basis));
        ps.scale(0.9f, 1.25f, 0.9f); // 拉長一點，肩膀那端才不會露在畫面裡
        ps.translate(-centerX, -10.0f / 16.0f, 0.0f);
        ResourceLocation skin = p.getSkinTextureLocation();
        drawPart(right ? model.rightArm : model.leftArm, ps, buf.getBuffer(RenderType.entitySolid(skin)), light);
        if (p.isModelPartShown(right ? PlayerModelPart.RIGHT_SLEEVE : PlayerModelPart.LEFT_SLEEVE)) {
            drawPart(right ? model.rightSleeve : model.leftSleeve, ps, buf.getBuffer(RenderType.entityTranslucent(skin)), light);
        }
        ps.popPose();
    }

    /** 暫時把部件歸零來畫，畫完還原（模型是共用的）。 */
    private static void drawPart(ModelPart part, PoseStack ps, VertexConsumer consumer, int light) {
        PartPose saved = part.storePose();
        boolean visible = part.visible;
        part.loadPose(PartPose.ZERO);
        part.visible = true;
        part.render(ps, consumer, light, OverlayTexture.NO_OVERLAY);
        part.loadPose(saved);
        part.visible = visible;
    }

    private static float smooth(float v) {
        float c = Mth.clamp(v, 0.0f, 1.0f);
        return c * c * (3.0f - 2.0f * c);
    }

    /** 身法開始／結束時若視角被拉回牆面扇形，鏡頭水平角平滑過去。 */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onCameraAngles(net.minecraftforge.client.event.ViewportEvent.ComputeCameraAngles event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || event.getCamera().isDetached()) return;
        event.setYaw(StairCamera.CONTINUITY.yaw(WallClimb.clientActiveKind(p.getId()), event.getYaw(), System.nanoTime()));
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase == TickEvent.Phase.START) {
            if (mc.level != null && !mc.isPaused()) {
                WallClimb.stepClientWallJump(mc.player);
            }
            return;
        }
        if (event.phase != TickEvent.Phase.END) return;
        if (mc.level == null) {
            jumpWas = false;
            WALL_INPUT_GATE.reset(0);
            resetHands();
            return;
        }
        if (mc.player != null) tickHands(mc.player);
        WallClimb.tickRemoteClients(mc.player != null ? mc.player.getId() : -1, mc.player);
    }

    private static void triggerEquipRaise(Minecraft mc, LocalPlayer p) {
        resetVanillaHandHeight(mc, p);
        if (!GunCompat.holdsGun(p)) ClientGunAim.triggerItemDraw(p); // 槍由 tickHands 在身法結束時重新舉起
    }

    private static void resetVanillaHandHeight(Minecraft mc, LocalPlayer p) {
        if (!ensureHeightFields()) return;
        ItemInHandRenderer renderer = mc.gameRenderer.itemInHandRenderer;
        try {
            if (!p.getMainHandItem().isEmpty()) {
                fMainHeight.setFloat(renderer, 0.0f);
                fOMainHeight.setFloat(renderer, 0.0f);
                renderer.itemUsed(InteractionHand.MAIN_HAND);
            }
            if (!p.getOffhandItem().isEmpty()) {
                fOffHeight.setFloat(renderer, 0.0f);
                fOOffHeight.setFloat(renderer, 0.0f);
                renderer.itemUsed(InteractionHand.OFF_HAND);
            }
        } catch (IllegalAccessException | RuntimeException ignored) {}
    }

    private static boolean ensureHeightFields() {
        if (heightFieldsReady) return true;
        if (heightFieldsFailed) return false;
        try {
            fMainHeight = ObfuscationReflectionHelper.findField(ItemInHandRenderer.class, "f_109302_");
            fOMainHeight = ObfuscationReflectionHelper.findField(ItemInHandRenderer.class, "f_109303_");
            fOffHeight = ObfuscationReflectionHelper.findField(ItemInHandRenderer.class, "f_109304_");
            fOOffHeight = ObfuscationReflectionHelper.findField(ItemInHandRenderer.class, "f_109305_");
            heightFieldsReady = true;
            return true;
        } catch (RuntimeException e) {
            heightFieldsFailed = true;
            ProvingGroundsMod.LOGGER.warn("ItemInHandRenderer height fields unavailable: {}", e.toString());
            return false;
        }
    }
}
