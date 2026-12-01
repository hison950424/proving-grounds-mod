package com.provinggrounds.modes.br.ai;

import com.provinggrounds.compat.TaczBot;
import com.provinggrounds.special.ActionLock;
import com.provinggrounds.special.Plan9Specials;
import com.provinggrounds.special.SpecialRegistry;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: AiSpecialEffects.java
 * 目的: 特殊道具裡「真人是靠客戶端產生效果」的那些，AI 沒有客戶端，在這裡由伺服器照做：
 *   走火詛咒（持槍一直開火）、溜冰鞋（滑行加速、撞牆受傷）、定身（不能移動、跳、翻爬）、
 *   欸你看（短暫看天、看不到人）、洗腦（不能切快捷欄與互動、準心漂移）、被害妄想症（假受擊方向與假腳步）、
 *   顯示干擾器（沒有偵測器與隊友情報、準心不準）、敵我不分（可能把中招的隊友當敵人）。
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

    AiSpecialEffects(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    private boolean has(MobEffect effect) { return self.hasEffect(effect); }

    boolean rooted() { return ActionLock.rooted(self); }

    boolean brainwashed() { return ActionLock.brainwashed(self); }

    boolean jammed() { return has(SpecialRegistry.HUD_JAM.get()); }

    boolean confusedSides() { return has(SpecialRegistry.FRIEND_OR_FOE.get()); }

    boolean lookingUp() { return self.server.getTickCount() < lookUpUntil; }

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

    /** 開槍時準心要偏幾度（水平）。 */
    float yawError(long now) {
        double error = 0;
        if (brainwashed()) error += Math.sin(now * 0.11 + self.getId()) * 7;
        if (jammed()) error += (self.getRandom().nextDouble() - 0.5) * 5;
        if (shaky()) error += (self.getRandom().nextDouble() - 0.5) * 6;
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
        return (float) error;
    }

    /** 這 tick 的移動輸入與視角都算好之後，套上強制效果（物理運算之前）。 */
    void afterInput() {
        skate();
        if (rooted()) {
            self.zza = 0;
            self.xxa = 0;
            self.setJumping(false);
            self.setSprinting(false);
            if (self.onGround()) self.setDeltaMovement(0, self.getDeltaMovement().y, 0);
        }
        if (lookingUp()) self.setXRot(-90);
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
        switch (TaczBot.shoot(self, self.getXRot(), self.getYRot())) {
            case NEED_DRAW -> TaczBot.draw(self);
            case NEED_BOLT -> TaczBot.bolt(self);
            default -> {}
        }
    }
}
