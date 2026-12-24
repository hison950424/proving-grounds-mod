package com.provinggrounds.modes.br.ai;

import com.provinggrounds.special.ActionLock;
import com.provinggrounds.special.PrankSpecials;
import com.provinggrounds.special.SpecialRegistry;
import com.provinggrounds.special.Plan9Specials;
import com.provinggrounds.compat.TaczBot;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: AiPranks.java
 * 目的: 干擾類道具對 AI 的影響。真人靠客戶端產生效果，AI 沒有客戶端，在這裡照做：
 *   斷線（停止思考、照最後方向滑行）、看地板、按鍵反轉、昏睡、高敏（轉頭過衝、準心抖）、視角互換（看不遠、打不準）、
 *   欸你看（抬頭一下、看不到人）、洗腦（不能換手持格與互動、準心漂移）、定身、顯示干擾（沒有偵測器與隊友情報、準心不準）、
 *   敵我不分（可能把同樣中招的隊友當敵人）、被害妄想（假受擊方向與假腳步）、溜冰鞋（一直加速、撞牆受傷）、走火（拿著槍一直開火）。
 */
final class AiPranks {

    private final AiPlayer self;

    AiPranks(AiPlayer self) { this.self = self; }

    private boolean has(MobEffect e) { return self.hasEffect(e); }

    boolean lagged() { return ActionLock.lagged(self); }

    boolean floorLocked() { return has(SpecialRegistry.FLOOR_LOCK.get()); }

    boolean keysInverted() { return has(SpecialRegistry.KEY_INVERT.get()); }

    boolean oversensitive() { return has(SpecialRegistry.HYPERSENSE.get()); }

    private boolean swapped() { return has(SpecialRegistry.VIEW_SWAP.get()); }

    // ── 洗腦、定身、顯示干擾、敵我不分、抬頭 ─────────────────────────────────

    boolean brainwashed() { return ActionLock.brainwashed(self); }

    boolean rooted() { return ActionLock.rooted(self); }

    boolean jammed() { return has(SpecialRegistry.HUD_JAM.get()); }

    boolean confusedSides() { return has(SpecialRegistry.FRIEND_OR_FOE.get()); }

    /** 敵我不分時把同樣中招的隊友認錯成敵人的機率（每位隊友每次中招只抽一次）。 */
    private static final double MISTAKE_CHANCE = 0.35;
    private final Map<UUID, Boolean> mistaken = new HashMap<>();
    private long lookUpUntil;

    boolean mistakes(ServerPlayer mate) {
        if (!confusedSides() || !mate.hasEffect(SpecialRegistry.FRIEND_OR_FOE.get())) return false;
        return mistaken.computeIfAbsent(mate.getUUID(), k -> self.getRandom().nextDouble() < MISTAKE_CHANCE);
    }

    /** 被「欸你看」叫到：抬頭 1～1.5 秒。 */
    void lookUp() { lookUpUntil = self.server.getTickCount() + 20 + self.getRandom().nextInt(11); }

    private boolean skyLocked() { return self.server.getTickCount() < lookUpUntil; }

    /** 看不到人也不能瞄準：正抬頭看天，或被迫看地板。 */
    boolean lookingUp() { return skyLocked() || floorLocked(); }

    /** 洗腦：準心緩慢漂移；顯示干擾：沒有準心，隨機偏一點。 */
    float aimDrift(long now) {
        double drift = brainwashed() ? Math.sin(now * 0.11 + self.getId()) * 7 : 0;
        if (jammed()) drift += (self.getRandom().nextDouble() - 0.5) * 5;
        return (float) drift;
    }

    // ── 被害妄想 ─────────────────────────────────────────────────────────────

    private long nextFakeHit, nextFakeStep;

    /** 每 tick、決定行為之前。 */
    void tick(AiBrain brain) {
        if (!confusedSides()) mistaken.clear();
        if (!has(SpecialRegistry.PARANOIA.get())) return;
        long now = brain.now;
        if (now >= nextFakeHit) { // 以為有人從某個方向打自己
            nextFakeHit = now + 15 + self.getRandom().nextInt(30);
            brain.senses.alertFrom(around(1), 0, now);
        }
        if (now >= nextFakeStep) { // 以為附近有人在跑
            nextFakeStep = now + 30 + self.getRandom().nextInt(30);
            brain.hearing.add(AISoundEventBus.Kind.SPRINT, self.position().add(around(8 + self.getRandom().nextDouble() * 12)));
        }
    }

    private Vec3 around(double distance) {
        double a = self.getRandom().nextDouble() * Math.PI * 2;
        return new Vec3(Math.cos(a) * distance, 0, Math.sin(a) * distance);
    }

    // ── 移動輸入算好之後的強制效果 ───────────────────────────────────────────

    /** heading = 這 tick 想走的世界方向（已套用按鍵反轉）。 */
    void afterInput(Vec3 heading, boolean canShoot) {
        if (skyLocked()) self.setXRot(-90f);
        skate(heading);
        if (rooted()) {
            self.zza = 0;
            self.xxa = 0;
            self.setJumping(false);
            self.setSprinting(false);
            if (self.onGround()) self.setDeltaMovement(0, self.getDeltaMovement().y, 0);
        }
        if (canShoot) misfire();
    }

    // 溜冰鞋：跟客戶端 ClientPlan9Specials 同一套數值
    static final double SKATE_START = 0.24, SKATE_GAIN = 0.014, SKATE_MAX = 1.45, SKATE_CRASH = 0.45;
    private Vec3 slide = Vec3.ZERO;
    private double slideSpeed;

    static double skateSpeed(double speed) { return Math.min(SKATE_MAX, speed + SKATE_GAIN); }

    /** 滑行方向緩緩轉向想走的方向。 */
    static Vec3 skateTurn(Vec3 slide, Vec3 input) {
        Vec3 mixed = slide.scale(0.82).add(input.scale(0.18));
        return mixed.lengthSqr() < 1.0e-8 ? slide : mixed.normalize();
    }

    private void skate(Vec3 heading) {
        boolean on = has(SpecialRegistry.ICE_SKATES.get()) && !rooted();
        if (!on || self.horizontalCollision) {
            if (on && slideSpeed >= SKATE_CRASH) Plan9Specials.onIceSkateCrash(self, (float) slideSpeed);
            slideSpeed = 0;
            return;
        }
        Vec3 input = heading.multiply(1, 0, 1);
        Vec3 v = self.getDeltaMovement();
        if (slideSpeed > 0) {
            if (input.lengthSqr() > 0.01) slide = skateTurn(slide, input.normalize());
            slideSpeed = skateSpeed(slideSpeed);
        } else if (input.lengthSqr() > 0.01) {
            slide = input.normalize();
            slideSpeed = Math.max(SKATE_START, v.horizontalDistance());
        } else {
            return;
        }
        self.setDeltaMovement(slide.x * slideSpeed, v.y, slide.z * slideSpeed);
    }

    /** 走火：手上拿著槍就朝目前看的方向開火（射速由槍械模組把關）。 */
    private void misfire() {
        if (!has(SpecialRegistry.MISFIRE.get()) || !AiItems.isGun(self.getMainHandItem()) || self.isUsingItem()) return;
        self.setSprinting(false);
        switch (TaczBot.shoot(self, self.getXRot(), self.getYRot())) {
            case NEED_DRAW -> TaczBot.draw(self);
            case NEED_BOLT -> TaczBot.bolt(self);
            default -> {}
        }
    }

    /** 看得到多遠：看地板時看不到人，昏睡只剩四成，視角被換走只認得出貼身的人。 */
    double viewRange(double range) {
        if (floorLocked()) return 0;
        if (ActionLock.sleepy(self)) range *= 0.4;
        return swapped() ? Math.min(range, 8) : range;
    }

    /** 斷線的這一 tick：什麼都不做。 */
    void coast() {
        self.zza = 0;
        self.xxa = 0;
        self.setJumping(false);
        self.setSprinting(false);
        self.setShiftKeyDown(false);
        PrankSpecials.coast(self);
    }

    /** 高敏：轉頭過衝幾度。 */
    float overshoot(long now) { return oversensitive() ? (float) (Math.sin(now * 0.7 + self.getId()) * 35) : 0; }

    /** 開槍時準心隨機偏幾度（水平；上下約一半）。 */
    float aimError() {
        double spread = (oversensitive() ? 16 : 0) + (swapped() ? 20 : 0);
        return spread == 0 ? 0 : (float) ((self.getRandom().nextDouble() - 0.5) * spread);
    }
}
