package com.provinggrounds.modes.br.ai;

import com.provinggrounds.gun.PgGunOps;
import com.provinggrounds.special.ActionLock;
import com.provinggrounds.special.Plan15Specials;
import com.provinggrounds.special.Plan9Specials;
import com.provinggrounds.special.SpecialItem;
import com.provinggrounds.special.SpecialRegistry;
import com.provinggrounds.special.SpecialSlot;
import com.provinggrounds.special.SpecialType;
import com.provinggrounds.special.SpecialUse;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 檔案: AiSpecialEffects.java
 * 目的: 特殊道具裡「真人是靠客戶端產生效果」的那些，AI 沒有客戶端，在這裡由伺服器照做：
 *   走火詛咒（持槍一直開火）、溜冰鞋（滑行加速、撞牆受傷）、定身（不能移動、跳、翻爬）、
 *   欸你看（短暫看天、看不到人）、洗腦（不能切快捷欄與互動、準心漂移）、被害妄想症（假受擊方向與假腳步）、
 *   顯示干擾器（沒有偵測器與隊友情報、準心不準）、敵我不分（可能把中招的隊友當敵人）、
 *   高敏手感好（轉頭過衝、準心抖）、看地板、欸伺服器卡了（停止思考照最後方向滑行）、自瞄（鎖頭）、
 *   炸彈包遙控引爆、避開龍息火場、硫酸雨躲屋頂。
 *   毒氣、擬態、殘影分身的視覺影響在 {@link AiSenses}。
 */
final class AiSpecialEffects {

    /** 欸你看：看著天多久才回神（tick），再加 0～10 的隨機。 */
    private static final int LOOK_UP_TICKS = 20;
    /** 敵我不分：看到同樣中招的隊友時，認錯成敵人的機率（每一對判一次）。 */
    private static final double MISTAKE_CHANCE = 0.35;

    private final AiBrain brain;
    private final AiPlayer self;
    private long lookUpUntil, nextFakeHit, nextFakeStep;
    private boolean sliding;
    private double slideX, slideZ, slideSpeed;
    private final Map<UUID, Boolean> mistaken = new HashMap<>();
    /** 已經告訴尋路要繞開的龍息火場。 */
    private final Set<Vec3> avoided = new HashSet<>();
    // 躲酸雨
    @Nullable private Vec3 shelter;
    private long nextShelterSearch;

    AiSpecialEffects(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    private boolean has(MobEffect effect) { return self.hasEffect(effect); }

    boolean rooted() { return ActionLock.rooted(self); }

    boolean brainwashed() { return ActionLock.brainwashed(self); }

    boolean jammed() { return has(SpecialRegistry.HUD_JAM.get()); }

    boolean confusedSides() { return has(SpecialRegistry.FRIEND_OR_FOE.get()); }

    /** 暫時看不到人也不能開槍：被叫到抬頭，或被迫看地板。 */
    boolean lookingUp() { return self.server.getTickCount() < lookUpUntil || floorLocked(); }

    boolean floorLocked() { return has(SpecialRegistry.FLOOR_LOCK.get()); }

    boolean lagged() { return ActionLock.lagged(self); }

    boolean keysInverted() { return has(SpecialRegistry.KEY_INVERT.get()); }

    boolean sleepy() { return has(SpecialRegistry.SLEEPY.get()); }

    /** 高敏手感好：轉頭速度倍率與過衝角度。 */
    boolean oversensitive() { return has(SpecialRegistry.HYPERSENSE.get()); }

    float overshoot(long now) { return (float) (Math.sin(now * 0.7 + self.getId()) * 35); }

    /** 自瞄中且拿著槍：回傳 {yaw, pitch} 鎖定最近敵人的頭；否則 null。 */
    @Nullable
    float[] aimLock() {
        if (!has(SpecialRegistry.AIMBOT.get()) || !AiItems.isGun(self.getMainHandItem())) return null;
        var t = Plan15Specials.aimTarget(self);
        if (t == null) return null;
        Vec3 d = t.getEyePosition().subtract(self.getEyePosition());
        float yaw = (float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90f;
        float pitch = (float) -(Mth.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)) * Mth.RAD_TO_DEG);
        return new float[] { yaw, pitch };
    }

    /** 被「欸你看」叫到：抬頭一下，眼前的人全部跟丟。 */
    void lookUp() {
        lookUpUntil = self.server.getTickCount() + LOOK_UP_TICKS + self.getRandom().nextInt(11);
        for (AiSenses.Contact c : brain.senses.contacts.values()) c.visible = false;
    }

    /** 敵我不分：自己和這位隊友都中招時，有一定機率把他當敵人。 */
    boolean mistakes(ServerPlayer mate) {
        if (!confusedSides() || !mate.hasEffect(SpecialRegistry.FRIEND_OR_FOE.get())) return false;
        return mistaken.computeIfAbsent(mate.getUUID(), k -> self.getRandom().nextDouble() < MISTAKE_CHANCE);
    }

    /** 每 tick（感知之後、決定行為之前）。 */
    void tick(long now) {
        if (!confusedSides()) mistaken.clear();
        avoidFires(now);
        detonateBomb();
        if (!has(SpecialRegistry.PARANOIA.get())) return;
        if (now >= nextFakeHit) { // 假受擊方向
            nextFakeHit = now + 15 + self.getRandom().nextInt(30);
            double a = self.getRandom().nextDouble() * Math.PI * 2;
            brain.senses.alertFrom(new Vec3(Math.cos(a), 0, Math.sin(a)), 0, now);
        }
        if (now >= nextFakeStep) { // 假敵人訊號
            nextFakeStep = now + 30 + self.getRandom().nextInt(30);
            double a = self.getRandom().nextDouble() * Math.PI * 2, d = 8 + self.getRandom().nextDouble() * 12;
            brain.hearing.add(AISoundEventBus.Kind.SPRINT, self.position().add(Math.cos(a) * d, 0, Math.sin(a) * d));
        }
    }

    /** 龍息火場：讓尋路繞開。 */
    private void avoidFires(long now) {
        var fires = Plan15Specials.dragonFires(self.serverLevel());
        if (fires.isEmpty()) {
            avoided.clear();
            return;
        }
        for (Vec3 f : fires) {
            if (f.distanceToSqr(self.position()) < 24 * 24 && avoided.add(f)) brain.nav.avoid(f, now + 160);
        }
    }

    /** 丟出去的炸彈包：看得到的敵人靠近炸彈，或丟出 2 秒後引爆。 */
    private void detonateBomb() {
        var bomb = Plan15Specials.bombOf(self);
        if (bomb == null || SpecialItem.typeOf(SpecialSlot.get(self)) != SpecialType.BOMB_PACK) return;
        boolean near = false;
        for (AiSenses.Contact c : brain.senses.contacts.values()) {
            if (c.visible && c.pos.distanceToSqr(bomb.position()) < 9) near = true;
        }
        if (near || bomb.tickCount > 40) SpecialUse.onKey(self);
    }

    /** 硫酸雨：淋得到雨就找最近的屋頂躲；已經躲好又沒看到敵人就待著。回傳 true = 這 tick 在處理。 */
    boolean tickShelter(@Nullable AiSenses.Contact target) {
        if (!Plan15Specials.inAcidZone(self)) {
            shelter = null;
            return false;
        }
        var level = self.serverLevel();
        long now = brain.now;
        boolean seen = target != null && target.visible;
        if (!level.canSeeSky(self.blockPosition().above())) {
            if (shelter == null || seen) return false; // 本來就在屋裡，或要應戰：照常行動
            brain.holdStill();
            brain.state = "躲酸雨";
            return true;
        }
        if (now >= nextShelterSearch && (shelter == null || brain.nav.failed() || self.position().distanceToSqr(shelter) < 1.5)) {
            nextShelterSearch = now + 20;
            shelter = findRoof();
            brain.nav.stop();
        }
        if (shelter == null) return false;
        brain.walkTo(shelter, 0.5);
        if (seen) brain.combat.suppress(target);
        brain.state = "躲酸雨";
        return true;
    }

    @Nullable
    private Vec3 findRoof() {
        var level = self.serverLevel();
        for (int r = 2; r <= 20; r += 2) {
            for (int i = 0; i < 16; i++) {
                double a = i * Math.PI / 8;
                var p = AiNavigator.standPos(level, self.getX() + Math.cos(a) * r, self.getY(), self.getZ() + Math.sin(a) * r);
                if (p != null && !level.canSeeSky(p.above()) && brain.zoneSafe(Vec3.atBottomCenterOf(p))) return Vec3.atBottomCenterOf(p);
            }
        }
        return null;
    }

    /** 開槍時準心要偏幾度（水平）。 */
    float yawError(long now) {
        double error = 0;
        if (brainwashed()) error += Math.sin(now * 0.11 + self.getId()) * 7;
        if (jammed()) error += (self.getRandom().nextDouble() - 0.5) * 5;
        if (shaky()) error += (self.getRandom().nextDouble() - 0.5) * (has(net.minecraft.world.effect.MobEffects.CONFUSION) ? 14 : 6);
        if (oversensitive()) error += (self.getRandom().nextDouble() - 0.5) * 16;
        return (float) error;
    }

    /** 反胃、緩速、虛弱：手不穩。 */
    private boolean shaky() {
        return has(net.minecraft.world.effect.MobEffects.CONFUSION) || has(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN)
            || has(net.minecraft.world.effect.MobEffects.WEAKNESS);
    }

    /** 開槍時準心要偏幾度（上下）。 */
    float pitchError(long now) {
        double error = 0;
        if (brainwashed()) error += Math.sin(now * 0.17 + self.getId()) * 3;
        if (jammed()) error += (self.getRandom().nextDouble() - 0.5) * 3;
        if (has(net.minecraft.world.effect.MobEffects.CONFUSION)) error += (self.getRandom().nextDouble() - 0.5) * 8;
        if (oversensitive()) error += (self.getRandom().nextDouble() - 0.5) * 9;
        return (float) error;
    }

    /** 這 tick 的移動輸入與視角都算好之後，套上強制效果（物理運算之前）。 */
    void afterInput() {
        if (lagged()) { // 斷線：什麼都不能做，照最後的方向一直走
            self.zza = 0;
            self.xxa = 0;
            self.setJumping(false);
            self.setSprinting(false);
            self.stopUsingItem();
            Vec3 drift = Plan15Specials.lagDrift(self);
            self.setDeltaMovement(drift.x, self.getDeltaMovement().y, drift.z);
            float[] look = Plan15Specials.lagLook(self); // 視角也卡住
            if (look != null) {
                self.setYRot(look[0]);
                self.setXRot(look[1]);
                self.setYHeadRot(look[0]);
                self.setYBodyRot(look[0]);
            }
            return;
        }
        skate();
        if (rooted()) {
            self.zza = 0;
            self.xxa = 0;
            self.setJumping(false);
            self.setSprinting(false);
            if (self.onGround()) self.setDeltaMovement(0, self.getDeltaMovement().y, 0);
        }
        if (floorLocked()) self.setXRot(90);
        else if (lookingUp()) self.setXRot(-90);
        misfire();
    }

    /** 溜冰鞋：跟客戶端同一套算法（沒撞牆就一直加速，高速撞牆受傷）。 */
    private void skate() {
        if (!has(SpecialRegistry.ICE_SKATES.get()) || rooted()) {
            sliding = false;
            slideSpeed = 0;
            return;
        }
        if (self.horizontalCollision) {
            if (sliding && slideSpeed >= 0.45) Plan9Specials.onIceSkateCrash(self, (float) slideSpeed);
            sliding = false;
            slideSpeed = 0;
            return;
        }
        Vec3 input = brain.move.multiply(1, 0, 1);
        Vec3 velocity = self.getDeltaMovement();
        if (input.lengthSqr() > 0.01) {
            input = input.normalize();
            if (!sliding) {
                slideX = input.x;
                slideZ = input.z;
                slideSpeed = Math.max(0.24, Math.hypot(velocity.x, velocity.z));
                sliding = true;
            } else { // 緩緩轉向＋速度線性上升
                slideX = slideX * 0.82 + input.x * 0.18;
                slideZ = slideZ * 0.82 + input.z * 0.18;
                double length = Math.hypot(slideX, slideZ);
                if (length > 1.0e-4) {
                    slideX /= length;
                    slideZ /= length;
                }
                slideSpeed = Math.min(1.45, slideSpeed + 0.014);
            }
        } else if (sliding) {
            slideSpeed = Math.min(1.45, slideSpeed + 0.014);
        }
        if (sliding) self.setDeltaMovement(slideX * slideSpeed, velocity.y, slideZ * slideSpeed);
    }

    /** 走火詛咒：手上拿著槍就朝目前看的方向開火（射速、飛機上與倒地限制由槍械模組照舊把關）。 */
    private void misfire() {
        if (!has(SpecialRegistry.MISFIRE.get()) || !AiItems.isGun(self.getMainHandItem()) || self.isUsingItem()) return;
        switch (PgGunOps.shoot(self, self.getXRot(), self.getYRot())) {
            case NEED_DRAW -> PgGunOps.draw(self);
            case NEED_BOLT -> PgGunOps.bolt(self);
            default -> {}
        }
    }
}
