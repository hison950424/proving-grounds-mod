package com.provinggrounds.modes.br;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.ClientBRState;
import com.provinggrounds.config.PGConfig;
import com.provinggrounds.core.AirStrafePhysics;
import com.provinggrounds.network.BRStatePacket;
import com.provinggrounds.special.SpecialHooks;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.event.entity.living.LivingEvent;
import net.neoforged.bus.api.SubscribeEvent;

/**
 * 檔案: BRMovement.java
 * 目的: BR 移動規則。
 *       速度：移動速度屬性的暫時性修改（transient，不寫進玩家存檔，崩潰重啟後自動消失）。
 *             MULTIPLY_TOTAL 與速度藥水、疾跑加成相乘 → 走路與疾跑都是原版的 speed_multiplier（預設 80%）；
 *             手上拿近戰武器、而且拔刀動畫播完後改用 melee_speed_multiplier（預設 100%；見 MeleeDrawSpeed）。
 *       跳躍：玩家移動由客戶端決定，所以在客戶端的跳躍事件修正起跳垂直速度，
 *             讓高度 = 原高度 × (jump_height ÷ 原版無藥水高度)，跳躍藥水依同比例縮小；
 *             並抵銷疾跑跳多出來的水平前衝。
 */
public final class BRMovement {

    private static final Identifier SPEED_ID = Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "br_speed");
    /** 原版玩家預設基礎移速（Attributes.MOVEMENT_SPEED 預設值 0.10000000149011612）。 */
    public static final double VANILLA_BASE_SPEED = 0.10000000149011612;
    /** v0.52.15：大逃殺預設基礎移速倍率（原版 85%，基礎值約 0.085）。 */
    public static final double BR_SPEED_MULTIPLIER = 0.85;

    /** 計算大逃殺基礎移動速度（原版基礎值的 85%，約 0.085）。 */
    public static double computeBrEffectiveSpeed(double vanillaBase) {
        return vanillaBase * BR_SPEED_MULTIPLIER;
    }

    /** 計算對應原版基值所需的 MULTIPLY_BASE 修飾量（0.85 -> -0.15）。 */
    public static double computeBrMultiplyBaseAmount(double multiplier) {
        return multiplier - 1.0;
    }

    /** 原版重力與空氣阻力（每 tick）。 */
    private static final double GRAVITY = 0.08, DRAG = 0.98;
    /** 原版無藥水起跳速度。 */
    private static final double VANILLA_JUMP_VELOCITY = 0.42;
    private static final double VANILLA_JUMP_HEIGHT = jumpHeightFor(VANILLA_JUMP_VELOCITY);

    private static volatile @javax.annotation.Nullable java.util.function.Consumer<Player> clientJumpTakeoffHook;

    /** 由客戶端初始化註冊跳躍起跳方向勾子，確保 BRMovement 不直接匯入客戶端類別。 */
    public static void setClientJumpTakeoffHook(java.util.function.Consumer<Player> hook) {
        clientJumpTakeoffHook = hook;
    }

    /** 由主類別建立一個實例註冊到事件匯流排（接收跳躍事件）。 */
    public BRMovement() {}

    // ── 速度（伺服器端） ──────────────────────────────────────────────────────

    public static void apply(ServerPlayer player) {
        AttributeInstance attr = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (attr == null) return;
        // 清除任何殘留的舊版移速基值偏移與舊修飾器，確保以原版 0.10000000149011612 為唯一起點套用 85%
        if (Math.abs(attr.getBaseValue() - VANILLA_BASE_SPEED) > 1.0e-7) {
            attr.setBaseValue(VANILLA_BASE_SPEED);
        }
        attr.removeModifier(SPEED_ID);
        attr.addTransientModifier(new AttributeModifier(SPEED_ID, computeBrMultiplyBaseAmount(targetMultiplier(player)),
            AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
    }

    /**
     * 每 tick 呼叫：手上拿近戰武器時速度是原版的 100%（設定 melee_speed_multiplier），
     * 其他時候是 speed_multiplier_v3（預設 0.85）。只有數值變了才重新套用。
     */
    public static void refresh(ServerPlayer player) {
        AttributeInstance attr = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (attr == null) return;
        AttributeModifier cur = attr.getModifier(SPEED_ID);
        if (cur == null) return; // 還沒套用 BR 速度（例如飛機上之前）
        double want = computeBrMultiplyBaseAmount(targetMultiplier(player));
        if (Math.abs(cur.amount() - want) > 1e-6 || Math.abs(attr.getBaseValue() - VANILLA_BASE_SPEED) > 1.0e-7) {
            apply(player);
        }
    }

    private static double targetMultiplier(ServerPlayer player) {
        PGConfig c = PGConfig.SERVER;
        boolean melee = com.provinggrounds.events.MeleeDrawSpeed.drawn(player); // 拔刀動畫播完才算拿著近戰武器
        double base = c.brSpeedMultiplier.get();
        return com.provinggrounds.special.SpecialSpeed.multiplier(player, base, melee ? c.brMeleeSpeedMultiplier.get() : base);
    }

    /** 目前有沒有套用 BR 速度（沒有 = 大逃殺以外，特殊物品加速由 SpecialSpeed 自己處理）。 */
    public static boolean hasBrSpeed(ServerPlayer player) {
        AttributeInstance attr = player.getAttribute(Attributes.MOVEMENT_SPEED);
        return attr != null && attr.getModifier(SPEED_ID) != null;
    }

    /** 移除所有 BR 速度修改（包含倒地緩速）並恢復原版 100% 預設基值 0.10000000149011612。 */
    public static void remove(ServerPlayer player) {
        AttributeInstance attr = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (attr == null) return;
        attr.removeModifier(SPEED_ID);
        attr.removeModifier(DOWNED_ID);
        attr.removeModifier(DASH_ID);
        if (Math.abs(attr.getBaseValue() - VANILLA_BASE_SPEED) > 1.0e-7) {
            attr.setBaseValue(VANILLA_BASE_SPEED);
        }
    }

    // ── 倒地緩速（伺服器端） ─────────────────────────────────────────────────

    private static final Identifier DASH_ID = Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "br_mantle_dash");

    /** Z-03：攀爬取消衝刺，移速 +100%（與其他加成相乘，約 2.0 倍）。 */
    public static void applyDash(ServerPlayer player) {
        AttributeInstance attr = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (attr == null) return;
        attr.removeModifier(DASH_ID);
        attr.addTransientModifier(new AttributeModifier(DASH_ID, 1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
    }

    public static void removeDash(ServerPlayer player) {
        AttributeInstance attr = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (attr != null) attr.removeModifier(DASH_ID);
    }

    private static final Identifier DOWNED_ID = Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "br_downed");

    public static void applyDowned(ServerPlayer player) {
        AttributeInstance attr = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (attr == null) return;
        attr.removeModifier(DOWNED_ID);
        attr.addTransientModifier(new AttributeModifier(DOWNED_ID,
            -PGConfig.SERVER.brDownedSpeedPenalty.get(), AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
    }

    public static void removeDowned(ServerPlayer player) {
        AttributeInstance attr = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (attr != null) attr.removeModifier(DOWNED_ID);
    }

    // ── 跳躍（客戶端） ───────────────────────────────────────────────────────

    /** [AX-04] 大逃殺單次跳躍最高上限（<= 1.10 格，使 > 1.05 格阻礙改走攀爬）；非大逃殺模式提高至 1.48 格以直接跨過 < 1.5 格障礙。 */
    public static final double GLOBAL_MAX_JUMP_HEIGHT = 1.10;
    public static final double LOBBY_JUMP_HEIGHT = com.provinggrounds.core.WallMovementMath.NON_BR_JUMP_MAX_HEIGHT;

    /** 跳躍事件在客戶端與伺服器都會觸發；玩家由客戶端決定、AI 由伺服器處理。 */
    @SubscribeEvent
    public void onJump(LivingEvent.LivingJumpEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (!player.level().isClientSide()) {
            if (player instanceof com.provinggrounds.modes.br.ai.AiPlayer ai) {
                if (!hasShrinkJump(ai)) {
                    double jh = GLOBAL_MAX_JUMP_HEIGHT;
                    try { jh = Math.min(PGConfig.SERVER.brJumpHeight.get(), GLOBAL_MAX_JUMP_HEIGHT); } catch (IllegalStateException ignored) {}
                    if (jh > 0) adjustJump(ai, jh);
                }
                AirStrafePhysics.onServerAiJumpTakeoff(ai);
            }
            return;
        }
        if (!player.isLocalPlayer()) return;
        BRStatePacket state = ClientBRState.get();
        if (state.selfState() == ClientBRState.SELF_DOWNED || com.provinggrounds.client.ClientProneData.isProne(player.getUUID())) {
            // 倒地、趴下都不能跳：把起跳的垂直速度歸零
            Vec3 v = player.getDeltaMovement();
            player.setDeltaMovement(v.x, Math.min(v.y, 0), v.z);
            return;
        }
        // [AX-04] 大逃殺模式保留 <= 1.10 格跳高；非大逃殺模式（大廳／訓練場／TDM／DOM／GK）提升至 1.48 格以直接跨過 < 1.5 格高度
        if (!hasShrinkJump(player)) {
            double jh;
            if (state.selfState() == ClientBRState.SELF_ALIVE) {
                double cfg = state.jumpHeight() > 0 ? state.jumpHeight() : GLOBAL_MAX_JUMP_HEIGHT;
                jh = Math.min(cfg, GLOBAL_MAX_JUMP_HEIGHT);
            } else {
                jh = LOBBY_JUMP_HEIGHT;
            }
            adjustJump(player, jh);
        }
        if (player.level().isClientSide() && clientJumpTakeoffHook != null) {
            clientJumpTakeoffHook.accept(player);
        }
    }

    private static boolean hasShrinkJump(Player p) {
        return SpecialHooks.scaleOf(p) < 0.8f;
    }

    private static void adjustJump(Player player, double targetHeight) {
        Vec3 v = player.getDeltaMovement();
        if (v.y <= 0) return;
        double scale = targetHeight / VANILLA_JUMP_HEIGHT;
        double newVy = velocityForHeight(jumpHeightFor(v.y) * scale);

        double dx = v.x, dz = v.z;
        if (player.isSprinting()) {
            // 原版疾跑跳會加上 (-sin(yaw)×0.2, cos(yaw)×0.2)，這裡抵銷掉
            float f = player.getYRot() * ((float) Math.PI / 180F);
            dx += Mth.sin(f) * 0.2F;
            dz -= Mth.cos(f) * 0.2F;
        }
        player.setDeltaMovement(dx, newVy, dz);
    }

    /** 以原版物理逐 tick 模擬，求起跳速度 v 能達到的最大高度。 */
    static double jumpHeightFor(double v) {
        // 每 tick 先移動 v，再套用重力與阻力；v 轉為非正時即達最高點（0.42 → 約 1.252 格）
        double y = 0;
        for (int i = 0; i < 200 && v > 0; i++) {
            y += v;
            v = (v - GRAVITY) * DRAG;
        }
        return y;
    }

    /** 二分搜尋：求達到指定高度所需的起跳速度。 */
    static double velocityForHeight(double height) {
        double lo = 0, hi = 3;
        for (int i = 0; i < 40; i++) {
            double mid = (lo + hi) / 2;
            if (jumpHeightFor(mid) < height) lo = mid; else hi = mid;
        }
        return (lo + hi) / 2;
    }
}
