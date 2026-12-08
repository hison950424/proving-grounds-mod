package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.ClientBRState;
import com.provinggrounds.client.ClientProneData;
import com.provinggrounds.client.PgClientCompat;
import com.provinggrounds.core.WallClimb;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.WallClimbPacket;
import com.provinggrounds.special.client.ClientPlan9Specials;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.entity.player.PlayerModelType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * 檔案: ClientWallClimb.java
 * 目的: 客戶端「窺探（AT-01）／攀爬（AT-02）／貼牆滑行（AT-03）」輸入偵測、第一人稱雙手動畫與切槍／切刀控制（只在客戶端）：
 *   1. 窺探／攀爬：跳躍離地且未處於飛撲／自由落體鎖定時，按空白鍵偵測前方 θ <= 45° 內牆緣；若 θ 落於 45°～75° 則自動降級轉為貼牆滑行。
 *   2. 貼牆滑行：滯空下降貼近 >= 3.5 格實心牆面（θ <= 75°）或斜角可攀爬牆體時自動觸發，過程遇牆頂開口自動轉窺探／攀爬（AY-02）。
 *   3. 三者期間均限制水平視角在面朝牆面中心 ±90.0°（180° 廣角），窺探與滑行最多 100 ticks (5.0 秒) 後進入自由落體鎖。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientWallClimb {

    static {
        WallClimb.setLocalFinishHandler(p -> {
            if (p instanceof LocalPlayer lp) {
                triggerEquipRaise(Minecraft.getInstance(), lp);
            }
        });
        WallClimb.setLocalSlideStopHandler(p -> PGNetwork.sendToServer(WallClimbPacket.slideStop()));
        WallClimb.setLocalSlideConvertHandler((p, target) -> {
            if (p instanceof LocalPlayer lp) PgClientGunOps.cancelForClimb(lp);
            PGNetwork.sendToServer(WallClimbPacket.slideConvert(target.wallPos(), p.getYRot()));
        });
        // [AX-05] 大逃殺存活時或大廳內皆允許完整攀爬；非大逃殺其它模式（訓練場／TDM／DOM／GK）觸發窺探
        WallClimb.setClientBrMatchAllowed(p ->
            com.provinggrounds.client.ClientBRState.get().selfState() == com.provinggrounds.client.ClientBRState.SELF_ALIVE);
        WallClimb.setClientModeAllowed(p -> {
            if (com.provinggrounds.client.ClientBRState.get().selfState() == com.provinggrounds.client.ClientBRState.SELF_ALIVE) return true;
            if (com.provinggrounds.client.ClientBRState.get().selfState() != com.provinggrounds.client.ClientBRState.SELF_NONE) return false;
            var lobby = com.provinggrounds.client.ClientLobbyData.get();
            return lobby != null && lobby.inLobby();
        });
        // v0.52.14：全非創造模式皆允許「邊緣探頭」（包含大逃殺 2+ 格高牆先探頭再主動 W+Space 翻越）
        WallClimb.setClientPeekAllowed(p -> !p.isCreative());
    }

    private static boolean jumpWas;
    private static boolean wasOnGround = true;
    private static boolean jumpHeldFromGroundTakeoff;
    private static final com.provinggrounds.core.WallMovementMath.WallInputGate WALL_INPUT_GATE =
        new com.provinggrounds.core.WallMovementMath.WallInputGate();
    private ClientWallClimb() {}

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onMovementInput(MovementInputUpdateEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (!(event.getEntity() instanceof LocalPlayer p) || p != mc.player) return;

        boolean noScreen = mc.gui.screen() == null;
        boolean jumpDown = noScreen && mc.options.keyJump.isDown();
        boolean jumpPressed = jumpDown && !jumpWas;
        jumpWas = jumpDown;

        boolean forwardDown = noScreen && mc.options.keyUp.isDown();
        boolean backDown = noScreen && mc.options.keyDown.isDown();
        boolean leftDown = noScreen && mc.options.keyLeft.isDown();
        boolean rightDown = noScreen && mc.options.keyRight.isDown();
        int nowMask = (forwardDown ? com.provinggrounds.core.WallMovementMath.WallInputGate.KEY_W : 0)
            | (backDown ? com.provinggrounds.core.WallMovementMath.WallInputGate.KEY_S : 0)
            | (leftDown ? com.provinggrounds.core.WallMovementMath.WallInputGate.KEY_A : 0)
            | (rightDown ? com.provinggrounds.core.WallMovementMath.WallInputGate.KEY_D : 0)
            | (jumpDown ? com.provinggrounds.core.WallMovementMath.WallInputGate.KEY_SPACE : 0);

        var in = event.getInput();
        WallClimb.clearFreeFallIfLanded(p);
        if (p.onGround()) {
            jumpHeldFromGroundTakeoff = jumpDown || jumpPressed;
            wasOnGround = true;
        } else {
            if (wasOnGround && jumpDown) {
                jumpHeldFromGroundTakeoff = true;
            }
            wasOnGround = false;
            if (!jumpDown) {
                jumpHeldFromGroundTakeoff = false;
            }
        }
        if (jumpPressed) {
            WallClimb.clearPostClimbCrouch(p);
        }

        // [AY-04] / [AY-05] / [AY-06] / v0.52.14 明確輸入分離：
        // - 貼牆滑行：WASD + 新 Space = 蹬牆跳（含衰減 1.0/0.75/0.55）；靠牆緣按 Space = 邊緣探頭；無牆緣單按 Space = 鬆手墜落
        // - 邊緣探頭：W + 新 Space = 完整翻越攀爬（Mantle）；A/S/D + 新 Space = 蹬牆跳；單按 Space 或 S = 退離鬆手
        int activeKind = WallClimb.clientActiveKind(p.getId());
        if (activeKind >= 0) {
            WallClimb.clampLocalPlayerToCone(p, WallClimb.climbBaseYaw(p));
            int risingMask = WALL_INPUT_GATE.step(true, activeKind, nowMask);
            float fwd = (forwardDown ? 1.0f : 0.0f) - (backDown ? 1.0f : 0.0f);
            float strafe = (leftDown ? 1.0f : 0.0f) - (rightDown ? 1.0f : 0.0f);
            boolean hasMoveInput = forwardDown || backDown || leftDown || rightDown;

            if (activeKind == WallClimb.KIND_PEEK) {
                if ((risingMask & com.provinggrounds.core.WallMovementMath.WallInputGate.KEY_SPACE) != 0) {
                    if (forwardDown) {
                        WallClimb.ClimbTarget mantle = WallClimb.findBrMantleTarget(p);
                        if (mantle != null && mantle.kind() != WallClimb.KIND_PEEK) {
                            WallClimb.startClientLocal(p, mantle);
                            WALL_INPUT_GATE.step(true, mantle.kind(), nowMask);
                            PgClientGunOps.cancelForClimb(p);
                            PGNetwork.sendToServer(new WallClimbPacket(mantle.wallPos(), p.getYRot(), WallClimbPacket.ACTION_START));
                            PgClientCompat.clearMovement(in, true, false, true);
                            return;
                        }
                    } else if (hasMoveInput) {
                        if (triggerWallJump(p, strafe, fwd)) {
                            WALL_INPUT_GATE.reset(nowMask);
                            PgClientCompat.clearMovement(in, true, false, true);
                            return;
                        }
                    } else if (WallClimb.dropClientLocal(p)) {
                        PGNetwork.sendToServer(WallClimbPacket.drop());
                        WALL_INPUT_GATE.reset(nowMask);
                    }
                } else if ((risingMask & com.provinggrounds.core.WallMovementMath.WallInputGate.KEY_S) != 0) {
                    if (WallClimb.dropClientLocal(p)) {
                        PGNetwork.sendToServer(WallClimbPacket.drop());
                        WALL_INPUT_GATE.reset(nowMask);
                    }
                }
            } else if ((risingMask & com.provinggrounds.core.WallMovementMath.WallInputGate.KEY_SPACE) != 0) {
                if (hasMoveInput) {
                    if (triggerWallJump(p, strafe, fwd)) {
                        WALL_INPUT_GATE.reset(nowMask);
                        PgClientCompat.clearMovement(in, true, false, true);
                        return;
                    }
                } else if (activeKind == WallClimb.KIND_SLIDE) {
                    WallClimb.ClimbTarget peek = WallClimb.findPeekTargetFromSlide(p);
                    if (peek != null) {
                        WallClimb.startClientLocal(p, peek);
                        WALL_INPUT_GATE.step(true, peek.kind(), nowMask);
                        PGNetwork.sendToServer(WallClimbPacket.slideConvert(peek.wallPos(), p.getYRot()));
                        PgClientCompat.clearMovement(in, true, false, true);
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
            PgClientCompat.clearMovement(in, true, false, true);
            if (p.isUsingItem()) p.stopUsingItem();
            return;
        }
        WALL_INPUT_GATE.step(false, -1, nowMask);

        boolean lockFlightSteer = WallClimb.isWallJumping(p) || com.provinggrounds.client.ClientDiveData.diving();
        if (lockFlightSteer) {
            PgClientCompat.setMoveVector(in, 0.0f, 0.0f);
        }

        if (mc.gui.screen() != null || p.onGround() || p.onClimbable()) return;
        if (isSkydiveActive(p) || WallClimb.isFreeFallLocked(p)) return;
        if (com.provinggrounds.client.ClientDiveData.diving()) return;
        if (ClientProneData.isProne(p.getUUID()) || ClientBRState.get().crawling().contains(p.getUUID())) return;

        // <= 1.55m 低矮障礙（窗台／矮箱）：起跳後搭配前後移動或按跳躍維持流暢直接跨翻
        if (jumpPressed || (forwardDown && jumpDown)) {
            WallClimb.ClimbTarget lowClimb = WallClimb.findClimbTarget(p);
            if (lowClimb != null) {
                PgClientCompat.withActions(in, false, in.keyPresses.shift(), in.keyPresses.sprint());
                WallClimb.startClientLocal(p, lowClimb);
                WALL_INPUT_GATE.step(true, lowClimb.kind(), nowMask);
                PgClientGunOps.cancelForClimb(p);
                PGNetwork.sendToServer(new WallClimbPacket(lowClimb.wallPos(), p.getYRot(), WallClimbPacket.ACTION_START));
                return;
            }
        }

        // v0.52.14：「第 1 下起跳（從地面起跳）」嚴禁觸發貼牆滑行；必須在滯空後重新按下／按住跳躍才啟動貼牆或窺探
        if (shouldTriggerWallSlide(p.onGround(), jumpDown, jumpHeldFromGroundTakeoff)) {
            if (jumpPressed) {
                WallClimb.ClimbTarget target = WallClimb.findWallSlideTarget(p);
                if (target == null) target = WallClimb.findObliqueSlideTarget(p);
                if (target == null) target = WallClimb.findPeekTarget(p);
                if (target != null) {
                    PgClientCompat.withActions(in, false, in.keyPresses.shift(), in.keyPresses.sprint());
                    WallClimb.startClientLocal(p, target);
                    WALL_INPUT_GATE.step(true, target.kind(), nowMask);
                    PgClientGunOps.cancelForClimb(p);
                    if (target.kind() == WallClimb.KIND_SLIDE) {
                        PGNetwork.sendToServer(WallClimbPacket.slide(target.wallPos(), p.getYRot()));
                    } else {
                        PGNetwork.sendToServer(new WallClimbPacket(target.wallPos(), p.getYRot(), WallClimbPacket.ACTION_START));
                    }
                }
                return;
            }
            WallClimb.ClimbTarget slideTarget = WallClimb.findWallSlideTarget(p);
            if (slideTarget != null) {
                PgClientCompat.clearMovement(in, true, false, true);
                WallClimb.startClientLocal(p, slideTarget);
                WALL_INPUT_GATE.step(true, slideTarget.kind(), nowMask);
                PgClientGunOps.cancelForClimb(p);
                PGNetwork.sendToServer(WallClimbPacket.slide(slideTarget.wallPos(), p.getYRot()));
                return;
            }
        }
    }

    /** 貼牆滑行僅於滯空（!onGround）、按住跳躍鍵且非地面第一跳按鍵延續時觸發。 */
    public static boolean shouldTriggerWallSlide(boolean onGround, boolean jumpDown, boolean jumpHeldFromGroundTakeoff) {
        return com.provinggrounds.core.WallMovementMath.canAttemptAirborneWallSlide(onGround, jumpDown, jumpHeldFromGroundTakeoff);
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

    /** 攀爬中第一人稱：先收起手上物品／刀／槍（STOW_TICKS），之後隱藏物品並繪製雙手前伸＋下壓撐起的動畫。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderHand(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null) return;
        int armLight = ClientGunAnim.resolveEyeAirPackedLight(p, event.getPackedLight());
        if (!WallClimb.isClientClimbing(p.getId())) {
            if (WallClimb.isJumpPushing(p)) {
                event.setCanceled(true);
                if (event.getHand() == InteractionHand.MAIN_HAND && !p.isInvisible()) {
                    renderWallJumpArms(p, event.getPoseStack(), event.getSubmitNodeCollector(), armLight, event.getPartialTick());
                }
            }
            return;
        }
        if (WallClimb.isPeeking(p)) { // AT-01 窺探：雙手往前伸撐住牆頂
            event.setCanceled(true);
            if (event.getHand() == InteractionHand.MAIN_HAND && !p.isInvisible()) {
                renderPeekArms(p, event.getPoseStack(), event.getSubmitNodeCollector(), armLight, event.getPartialTick());
            }
            return;
        }
        if (WallClimb.isSliding(p)) { // AT-03 貼牆滑行：雙手貼於前方牆面緩降（採眼睛空氣位置光照＋保底，不變純黑）
            event.setCanceled(true);
            if (event.getHand() == InteractionHand.MAIN_HAND && !p.isInvisible()) {
                renderSlideArms(p, event.getPoseStack(), event.getSubmitNodeCollector(), armLight, event.getPartialTick());
            }
            return;
        }

        float pt = event.getPartialTick();
        if (!WallClimb.isHandsStowed(p, pt)) {
            float stow = WallClimb.stowProgress(p, pt);
            if (stow > 0.0f) {
                event.getPoseStack().translate(0.0, -stow * 0.85, 0.0);
            }
            return;
        }

        event.setCanceled(true);
        if (event.getHand() != InteractionHand.MAIN_HAND || p.isInvisible()) return;
        renderClimbArms(p, event.getPoseStack(), event.getSubmitNodeCollector(), armLight,
            WallClimb.progress(p, pt), WallClimb.kind(p));
    }

    // 第一人稱手臂關鍵格（鏡頭座標：+X 右、+Y 上、-Z 前；以右手寫，左手鏡射）：{手掌 x,y,z, 手臂後段指向點 x,y,z}
    private static final float[] KEY_T = { 0.00f, 0.30f, 0.45f, 0.80f, 1.00f };
    private static final float[][] KEY_ARM = {
        { 0.38f, -0.75f, -0.55f, 0.55f, -1.25f, -0.10f }, // 畫面下方
        { 0.30f, -0.08f, -0.95f, 0.48f, -0.60f, -0.35f }, // 往前伸出去
        { 0.30f, -0.18f, -0.90f, 0.48f, -0.60f, -0.33f }, // 手掌按上牆頂
        { 0.30f, -0.42f, -0.68f, 0.52f, -0.22f, -0.12f }, // 往下施力：手肘抬到手掌上方後側
        { 0.36f, -0.80f, -0.55f, 0.55f, -0.75f, -0.05f }, // 收手
    };
    private static final float[] PEEK_LOW  = { 0.40f, -0.80f, -0.55f, 0.55f, -1.20f, -0.10f };
    private static final float[] PEEK_HOLD = { 0.32f, -0.30f, -0.85f, 0.52f, -0.68f, -0.28f };

    /** AT-01 窺探：雙手從下方往前伸出去撐住牆頂，之後只留很小的呼吸起伏。 */
    private static void renderPeekArms(LocalPlayer p, PoseStack ps, SubmitNodeCollector collector, int light, float pt) {
        float in = smooth((WallClimb.clientClimbTick(p.getId()) + pt) / WallClimb.PEEK_RISE_TICKS);
        float[] k = mix(PEEK_LOW, PEEK_HOLD, in);
        float breath = Mth.sin((p.tickCount + pt) * 0.12f) * 0.008f * in;
        drawArm(p, ps, collector, light, k, HumanoidArm.LEFT, 0.0f, breath);
        drawArm(p, ps, collector, light, k, HumanoidArm.RIGHT, 0.0f, breath);
    }

    /** AT-03 貼牆滑行：雙手舉於前方按住牆面穩定緩降。 */
    private static final float[] SLIDE_HOLD = { 0.34f, -0.05f, -0.82f, 0.54f, -0.58f, -0.22f };

    private static void renderSlideArms(LocalPlayer p, PoseStack ps, SubmitNodeCollector collector, int light, float pt) {
        float in = smooth((WallClimb.clientClimbTick(p.getId()) + pt) / 3.0f);
        float[] k = mix(PEEK_LOW, SLIDE_HOLD, in);
        float tremble = Mth.sin((p.tickCount + pt) * 0.45f) * 0.012f * in;
        drawArm(p, ps, collector, light, k, HumanoidArm.LEFT, 0.0f, tremble);
        drawArm(p, ps, collector, light, k, HumanoidArm.RIGHT, 0.0f, -tremble);
    }

    /** AT-04 蹬牆跳：固定 3 格標準雙手用力推牆動作（先伸推牆面，隨即收回）。 */
    private static final float[] WJ_SHOVE_END = { 0.36f, -0.76f, -0.52f, 0.56f, -1.10f, -0.08f };

    private static void renderWallJumpArms(LocalPlayer p, PoseStack ps, SubmitNodeCollector collector, int light, float pt) {
        float t = WallClimb.progress(p, pt);
        float u = smooth(t);
        float[] k = mix(PEEK_HOLD, WJ_SHOVE_END, u);
        drawArm(p, ps, collector, light, k, HumanoidArm.LEFT, -0.02f, 0.0f);
        drawArm(p, ps, collector, light, k, HumanoidArm.RIGHT, 0.02f, 0.0f);
    }

    private static void renderClimbArms(LocalPlayer p, PoseStack ps, SubmitNodeCollector collector, int light, float t, int kind) {
        if (kind == WallClimb.KIND_LOW) {
            // 低牆跨翻：只用左手，靠畫面中間一點伸出去壓一下牆頂就帶過去
            drawArm(p, ps, collector, light, sample(t), HumanoidArm.LEFT, -0.10f, 0.0f);
            return;
        }
        float lift = 0.0f;
        if (kind == WallClimb.KIND_HIGH) {
            // 高牆全力攀拉：雙手伸得更高，前 55% 多拉扯一下，之後照標準下壓收尾
            float tug = t < 0.55f ? Mth.sin(t / 0.55f * (float) Math.PI * 2.0f) : 0.0f;
            lift = 0.15f * smooth(t / 0.25f) * (1.0f - smooth((t - 0.55f) / 0.30f)) + tug * 0.08f;
            t = t < 0.55f ? Mth.lerp(t / 0.55f, 0.0f, 0.45f) : Mth.lerp((t - 0.55f) / 0.45f, 0.45f, 1.0f);
        }
        float[] k = sample(t);
        float stagger = Mth.sin(t * ((float) Math.PI * 2.0f)) * 0.03f; // 左右手微幅交替，有出力節奏
        drawArm(p, ps, collector, light, k, HumanoidArm.LEFT, 0.0f, lift - stagger);
        drawArm(p, ps, collector, light, k, HumanoidArm.RIGHT, 0.0f, lift + stagger);
    }

    private static float[] sample(float t) {
        for (int i = 1; i < KEY_T.length; i++) {
            if (t <= KEY_T[i]) return mix(KEY_ARM[i - 1], KEY_ARM[i], smooth((t - KEY_T[i - 1]) / (KEY_T[i] - KEY_T[i - 1])));
        }
        return KEY_ARM[KEY_ARM.length - 1];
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
    private static void drawArm(LocalPlayer p, PoseStack ps, SubmitNodeCollector collector, int light, float[] k,
                                HumanoidArm arm, float xShift, float yShift) {
        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(p) instanceof AvatarRenderer<?> renderer)) return;
        PlayerModel model = renderer.getModel();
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

        boolean slim = p.getSkin().model() == PlayerModelType.SLIM;
        float centerX = -side * (slim ? 0.5f : 1.0f) / 16.0f;

        ps.pushPose();
        ps.translate(hand.x, hand.y, hand.z);
        ps.rotate(new Quaternionf().setFromNormalized(basis));
        ps.scale(0.9f, 1.25f, 0.9f); // 拉長一點，肩膀那端才不會露在畫面裡
        ps.translate(-centerX, -10.0f / 16.0f, 0.0f);
        Identifier skin = p.getSkin().body().texturePath();
        drawPart(right ? model.rightArm : model.leftArm, ps, collector, RenderTypes.entitySolid(skin), light);
        if (p.isModelPartShown(right ? PlayerModelPart.RIGHT_SLEEVE : PlayerModelPart.LEFT_SLEEVE)) {
            drawPart(right ? model.rightSleeve : model.leftSleeve, ps, collector, RenderTypes.entityTranslucent(skin), light);
        }
        ps.popPose();
    }

    /** 暫時把部件歸零來畫，畫完還原（模型是共用的）。 */
    private static void drawPart(ModelPart part, PoseStack ps, SubmitNodeCollector collector, RenderType renderType, int light) {
        PartPose saved = part.storePose();
        boolean visible = part.visible;
        part.loadPose(PartPose.ZERO);
        part.visible = true;
        collector.submitModelPart(part, ps, renderType, light, OverlayTexture.NO_OVERLAY, null);
        part.loadPose(saved);
        part.visible = visible;
    }

    private static float smooth(float v) {
        float c = Mth.clamp(v, 0.0f, 1.0f);
        return c * c * (3.0f - 2.0f * c);
    }

    @SubscribeEvent
    public static void onClientTickPre(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null && !mc.isPaused()) {
            WallClimb.stepClientWallJump(mc.player);
        }
    }

    @SubscribeEvent
    public static void onClientTickPost(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            jumpWas = false;
            WALL_INPUT_GATE.reset(0);
            return;
        }
        WallClimb.tickRemoteClients(mc.player != null ? mc.player.getId() : -1, mc.player);
    }

    private static void triggerEquipRaise(Minecraft mc, LocalPlayer p) {
        if (!p.getMainHandItem().isEmpty()) p.itemUsed(InteractionHand.MAIN_HAND);
        if (!p.getOffhandItem().isEmpty()) p.itemUsed(InteractionHand.OFF_HAND);
    }
}
