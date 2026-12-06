package com.provinggrounds.modes.br.ai;

import com.provinggrounds.gun.PgGunOps;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.special.SpecialRegistry;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.registries.BuiltInRegistries;

import javax.annotation.Nullable;

/**
 * 檔案: AiStatus.java
 * 目的: AI 身上的負面狀態與應急反應。
 *   致盲（閃光彈、失明）：看不見任何人；縮回 5 格內的掩體蹲下，六成機率朝記得的方向丟煙或手榴彈，並盲射壓制。
 *   耳鳴：聽不到聲音。震盪暈眩／反胃：打斷讀條與開箱、轉身變慢、移動變慢、準心晃。
 *   毒氣、燃燒、著火：把腳下當危險點橫向脫離，邊撤邊還擊。
 */
final class AiStatus {

    private final AiBrain brain;
    private final AiPlayer self;
    boolean blind, deaf, stunned, hazard;
    // 致盲應急
    private boolean panicking;
    @Nullable private Vec3 memory, cover;
    private long nextBlindShot;
    // 脫離危險區
    @Nullable private Vec3 danger, exit;
    private long escapeUntil;

    AiStatus(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    private boolean has(String namespace, String path) {
        var holder = BuiltInRegistries.MOB_EFFECT.get(Identifier.fromNamespaceAndPath(namespace, path)).orElse(null);
        return holder != null && self.hasEffect(holder);
    }

    /** 閃光彈：自己判定的致盲到期時間、背對閃光而免疫的到期時間。 */
    private long flashUntil, flashImmuneUntil;
    /** 電磁干擾類效果中：收不到也送不出小隊情報。 */
    boolean jammed;
    private static final double FLASH_RADIUS = 14, FLASH_FRONT = 75, FLASH_SIDE = 135;
    private static final int FLASH_FRONT_TICKS = 80, FLASH_SIDE_TICKS = 45;

    /** 閃光彈在 at 引爆：沒被擋住時依夾角決定致盲多久（背對不受影響）。 */
    void flash(Vec3 at) {
        Vec3 eye = self.getEyePosition();
        if (eye.distanceToSqr(at) > FLASH_RADIUS * FLASH_RADIUS || !brain.senses.canSee(eye, at.add(0, 0.2, 0))) return;
        Vec3 to = at.subtract(eye).normalize();
        double dot = Math.max(-1, Math.min(1, to.dot(Vec3.directionFromRotation(self.getXRot(), self.getYHeadRot()))));
        double angle = Math.toDegrees(Math.acos(dot));
        long now = self.level().getServer().getTickCount();
        if (angle <= FLASH_FRONT) flashUntil = Math.max(flashUntil, now + FLASH_FRONT_TICKS);
        else if (angle <= FLASH_SIDE) flashUntil = Math.max(flashUntil, now + FLASH_SIDE_TICKS);
        else flashImmuneUntil = now + 100; // 背對：槍械模組給的致盲也不理
    }

    /** 身上有沒有名稱含這些字（以底線分隔的詞，flash／blind 之類）的負面效果。 */
    private boolean harmfulNamed(String... words) {
        for (var instance : self.getActiveEffects()) {
            MobEffect effect = instance.getEffect().value();
            if (effect.getCategory() != net.minecraft.world.effect.MobEffectCategory.HARMFUL) continue;
            Identifier key = BuiltInRegistries.MOB_EFFECT.getKey(effect);
            if (key == null) continue;
            for (String part : key.getPath().split("_")) {
                for (String word : words) if (part.startsWith(word)) return true;
            }
        }
        return false;
    }

    /** 分析儀：目前的異常狀態與剩餘秒數。 */
    String describeEffects() {
        StringBuilder out = new StringBuilder();
        long left = flashUntil - self.level().getServer().getTickCount();
        if (left > 0) out.append("閃光致盲 ").append(String.format("%.1f", left / 20.0)).append("秒　");
        for (var instance : self.getActiveEffects()) {
            MobEffect eff = instance.getEffect().value();
            if (eff.getCategory() != net.minecraft.world.effect.MobEffectCategory.HARMFUL) continue;
            out.append(eff.getDisplayName().getString()).append(' ')
                .append(String.format("%.1f", instance.getDuration() / 20.0)).append("秒　");
        }
        return out.length() == 0 ? "無" : out.toString();
    }

    void update() {
        long now = self.level().getServer().getTickCount();
        blind = self.hasEffect(MobEffects.BLINDNESS) || self.hasEffect(MobEffects.DARKNESS) || now < flashUntil
            || (now >= flashImmuneUntil && harmfulNamed("blind", "flash"));
        deaf = self.hasEffect(SpecialRegistry.CONCUSSION);
        stunned = self.hasEffect(MobEffects.NAUSEA) || self.hasEffect(SpecialRegistry.CONCUSSION)
            || harmfulNamed("stun", "concuss", "shock", "emp");
        jammed = self.hasEffect(SpecialRegistry.HUD_JAM) || harmfulNamed("jam", "emp");
        hazard = self.isOnFire() || self.hasEffect(SpecialRegistry.GASSED) || self.hasEffect(MobEffects.POISON)
            || self.hasEffect(MobEffects.WITHER)
            || com.provinggrounds.special.Plan15Specials.inDragonFire(self, 0.5);
    }

    String labels() {
        return (blind ? " [致盲中]" : "") + (deaf ? " [耳鳴]" : "") + (stunned ? " [震盪受控]" : "") + (hazard ? " [毒火中]" : "");
    }

    /** 手上正在做的事全部中斷。 */
    private void interrupt() {
        BattleRoyaleMode.get().interruptProgress(self);
        brain.support.abortHealing();
        brain.loot.interrupt();
        brain.board.altar = null;
        brain.nav.stop();
    }

    private boolean wasStunned;

    /** 剛被震暈：打斷讀條與開箱。 */
    void checkStun() {
        if (stunned && !wasStunned) interrupt();
        wasStunned = stunned;
    }

    /** 致盲中的驚慌反應。回傳 false = 沒被致盲（或正在丟東西，交給投擲流程）。 */
    boolean tickBlind() {
        if (!blind) {
            panicking = false;
            return false;
        }
        if (!panicking) { // 剛中閃：記住最後的威脅方向
            panicking = true;
            AiSenses.Contact latest = null;
            for (AiSenses.Contact c : brain.senses.contacts.values()) {
                if (brain.now - c.seenTick < 120 && (latest == null || c.seenTick > latest.seenTick)) latest = c;
            }
            memory = latest != null ? latest.pos.add(0, 1.0, 0)
                : brain.senses.alert != null ? self.position().add(brain.senses.alert.dir().scale(14)).add(0, 1.0, 0) : null;
            interrupt();
            cover = null;
            if (memory != null) {
                Vec3 spot = brain.support.findCoverNow(memory);
                if (spot != null && spot.distanceToSqr(self.position()) < 5 * 5) cover = spot;
                if (self.getRandom().nextFloat() < 0.6f && !brain.combat.throwSmoke(self.position())) brain.combat.throwBreach(memory);
            } else if (self.getRandom().nextFloat() < 0.6f) {
                brain.combat.throwSmoke(self.position()); // 方向不明：丟腳下
            }
            for (AiSenses.Contact c : brain.senses.contacts.values()) c.visible = false;
        }
        if (brain.combat.throwing()) return false;
        brain.state = "致盲應急";
        brain.wantCrouch = true;
        if (cover != null && cover.distanceToSqr(self.position()) > 0.8) brain.walkTo(cover, 0.5);
        else brain.holdStill();
        brain.sprint = false;
        // 盲射：只對記憶中 8 格內的敵人，方向大幅偏掉（±25～35 度）；中遠距停火
        if (memory != null && memory.distanceToSqr(self.position()) <= 8 * 8 + 1 && brain.now >= nextBlindShot) {
            double off = Math.toRadians((self.getRandom().nextBoolean() ? 1 : -1) * (25 + self.getRandom().nextDouble() * 10));
            Vec3 eye = self.getEyePosition();
            Vec3 point = eye.add(memory.subtract(eye).yRot((float) off));
            brain.combat.fireAtPoint(point);
            if (self.getRandom().nextInt(6) == 0) nextBlindShot = brain.now + 12;
        }
        if (PgGunOps.loaded(self.getMainHandItem()) == 0 && AiItems.isGun(self.getMainHandItem())) PgGunOps.reload(self);
        return true;
    }

    /** 站在毒氣或火裡：往旁邊撤出去，看得到敵人就邊撤邊打。 */
    boolean tickHazard(@Nullable AiSenses.Contact target) {
        long now = brain.now;
        if (hazard && danger == null) {
            danger = self.position();
            exit = null;
            escapeUntil = now + 80;
            brain.nav.avoid(danger, now + 200);
        }
        if (danger == null) return false;
        if (now > escapeUntil || (!hazard && self.position().distanceToSqr(danger) > 5 * 5)) {
            danger = null;
            return false;
        }
        if (exit == null || self.position().distanceToSqr(exit) < 1.5 || brain.nav.failed()) {
            Vec3 away = self.position().subtract(danger).multiply(1, 0, 1);
            double base = away.lengthSqr() < 0.04 ? self.getRandom().nextDouble() * Math.PI * 2 : Math.atan2(away.z, away.x);
            for (double turn : new double[] { 0, 0.8, -0.8, 1.6, -1.6, 2.4, -2.4, Math.PI }) {
                Vec3 at = danger.add(Math.cos(base + turn) * 8, 0, Math.sin(base + turn) * 8);
                var p = AiNavigator.standPos(self.level(), at.x, self.getY(), at.z);
                if (p != null && brain.zoneSafe(Vec3.atBottomCenterOf(p))) {
                    exit = Vec3.atBottomCenterOf(p);
                    break;
                }
            }
            brain.nav.stop();
        }
        if (exit != null) brain.walkTo(exit, 1.0);
        if (target != null && target.visible) {
            brain.combat.suppress(target);
            brain.sprint = false;
        }
        brain.state = "脫離毒火區";
        return true;
    }
}
