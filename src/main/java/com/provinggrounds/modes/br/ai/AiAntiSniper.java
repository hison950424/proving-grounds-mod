package com.provinggrounds.modes.br.ai;

import com.provinggrounds.modes.br.HotbarRules;
import com.provinggrounds.special.SpecialType;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.Set;

/**
 * 檔案: AiAntiSniper.java
 * 目的: 遠距狙擊應變。被「超過 45 格、或超出自己主武器有效射程」的敵人打到或子彈擦過時，不站著對點，改做 5 秒防爆頭身法：
 *   往最近的掩體不規則 Z 字跑（沒掩體就背離並橫移），途中偶爾跳、偶爾趴 1.5 秒避開頭線；
 *   附近沒有掩體時在自己與開火方向之間封煙或放掩體道具；進掩體後蹲守到結束。
 *   自己有狙擊槍而且血量七成以上時照常對狙。由仲裁器在「掩體對槍」與「警戒架角」狀態呼叫，不另外搶移動控制權。
 *   只使用開火瞬間的大概位置（帶誤差），不讀攻擊者座標；看不到來源的消音冷槍交給 AiSuppression。
 */
final class AiAntiSniper {

    static final double SHORT_RANGE = 30, RIFLE_RANGE = 55;
    static final int ACTIVE_TICKS = 100;
    /** 趴下避頭線多久後站起、站起後多久才能再趴。 */
    private static final int DROP_TICKS = 30, DROP_GAP = 20;

    private final AiBrain brain;
    private final AiPlayer self;
    private long activeUntil, engagedAt;
    @Nullable private Vec3 threat, pending;
    private long pendingAt;
    private boolean allowSmoke;
    private long dropUntil = -1, nextDrop, nextJump, nextSwing, nextSmoke;
    private int swing = 1;
    private String label = "";

    AiAntiSniper(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    /** 這種槍的有效射程（格）；狙擊槍與精準射手步槍不限。 */
    static double effectiveRange(String gunType) {
        return switch (gunType) {
            case "sniper", "dmr" -> Double.MAX_VALUE;
            case "smg", "shotgun", "pistol", "" -> SHORT_RANGE;
            default -> RIFLE_RANGE;
        };
    }

    /**
     * 要不要躲（進掩體）而不是照常對槍。不再看固定距離門檻：
     * 射手拿狙擊槍：除非自己能對狙且血量 ≥ 70%，否則進掩體，不看距離；
     * 射手拿其他槍：距離在自己的有效射程內就留在掩體還擊（仍要找掩體），超出射程才脫離。
     */
    static boolean shouldDodge(double distance, double ownRange, boolean canDuel, float health, boolean shooterSniper) {
        if (shooterSniper) return mustHide(canDuel, health);
        if (distance <= ownRange) return false;
        return mustHide(canDuel, health);
    }

    /** 純規則（躲狙與仲裁器共用）：不能對狙或血量低於 70% 就必須躲。 */
    static boolean mustHide(boolean canDuel, float health) {
        return !(canDuel && health >= 0.7f);
    }

    private static String heldType(ItemStack held) { return AiItems.isGun(held) ? AiItems.gunType(held) : ""; }

    boolean canDuel() {
        for (int slot = HotbarRules.LARGE_A; slot <= HotbarRules.LARGE_B; slot++) {
            ItemStack gun = self.getInventory().getItem(slot);
            if (AiItems.hasAmmo(self, gun) && effectiveRange(AiItems.gunType(gun)) == Double.MAX_VALUE) return true;
        }
        return false;
    }

    boolean active() { return threat != null && brain.now < activeUntil; }

    String label() { return label; }

    /** 目前應變中的射手大概位置（帶誤差）；沒在應變回傳 null。 */
    @Nullable
    Vec3 threatAt() { return active() ? threat : null; }

    void clear() {
        threat = null;
        pending = null;
        activeUntil = 0;
        dropUntil = -1;
    }

    /** 被敵人打到或子彈擦過。about = 帶誤差的開火位置。 */
    void onFire(ServerPlayer shooter, Vec3 about, long now) {
        ItemStack theirs = shooter.getMainHandItem();
        int tier = AiDifficultyResolver.getEffectiveTier(self).ordinal();
        boolean sniper = ThreatLanes.classify(tier, false, false, AiItems.isGun(theirs) ? AiItems.gunType(theirs) : null,
            shooter.distanceTo(self)) == ThreatLanes.Kind.SNIPER;
        if (!shouldDodge(shooter.distanceTo(self), effectiveRange(heldType(self.getMainHandItem())), canDuel(),
            self.getHealth() / self.getMaxHealth(), sniper)) return;
        pending = about;
        pendingAt = now;
    }

    /** 每 tick：等強度反應時間。回傳 true = 這 tick 剛開始應變。 */
    boolean poll() {
        if (pending == null) return false;
        long now = brain.now;
        boolean stale = now - pendingAt > AiReactionHelper.MAX_DELAY + 20;
        if (!stale && !active() && !AiReactionHelper.check(self, AiReactionHelper.Channel.ANTI_SNIPER, true, now)) return false;
        AiReactionHelper.release(self, AiReactionHelper.Channel.ANTI_SNIPER);
        boolean fresh = !stale && !active();
        if (!stale) engage(pending, now, true);
        pending = null;
        return fresh;
    }

    /** 開始（或延長）應變。smoke = false：不自己封煙（隊友倒地時煙留給救援）。 */
    void engage(Vec3 from, long now, boolean smoke) {
        if (!active()) {
            engagedAt = now;
            nextJump = now + 12;
            dropUntil = -1;
            brain.arbitrator.interrupt();
        }
        threat = from;
        allowSmoke = smoke;
        activeUntil = now + ACTIVE_TICKS;
    }

    /** 由仲裁器呼叫。回傳 false = 沒在應變，或敵人已經近到該正常對槍。 */
    boolean tick(@Nullable AiSenses.Contact target) {
        if (!active()) return false;
        long now = brain.now;
        boolean seen = target != null && target.visible;
        double range = seen ? target.pos.distanceTo(self.position()) : 0;
        if (seen && range <= SHORT_RANGE) {
            clear();
            return false;
        }
        Vec3 to = threat.subtract(self.position()).multiply(1, 0, 1);
        if (to.lengthSqr() < 1) return false;
        to = to.normalize();
        brain.nav.priority = 2;

        if (dropUntil >= 0) { // 趴著避頭線：時間到立刻站起來跑
            if (now < dropUntil) {
                brain.wantProne = true;
                brain.holdStill();
                return done("趴下避頭線");
            }
            dropUntil = -1;
            nextDrop = now + DROP_GAP;
        }

        boolean moving = brain.support.moveToCover(threat);
        brain.acceptRefusal();
        Vec3 cover = brain.support.coverPos();
        if (cover != null && !moving) {
            brain.holdStill();
            brain.wantCrouch = true;
            brain.lookAt(threat.add(0, 1.4, 0));
            return done("掩體後蹲守");
        }
        boolean searching = brain.support.coverPending();
        if (allowSmoke && cover == null && !searching && now >= nextSmoke) { // 10 格內沒有掩體
            Vec3 at = self.position().add(to.scale(4));
            boolean placed = brain.combat.throwSmoke(at)
                || brain.support.useSpecialDecided(Set.of(SpecialType.SMOKE_BURST, SpecialType.SNOW_WALL, SpecialType.QUICK_CEMENT,
                    SpecialType.REFLECT_SHIELD), at);
            nextSmoke = now + (placed ? 160 : 40);
            if (placed) return done("視線中軸封煙");
        }
        if (cover != null && brain.movement.trySniperDive(cover, engagedAt)) return done("飛撲進掩體");

        // 看得到人而且打得到：邊橫移邊還擊；打不到就全力跑
        boolean shoot = seen && AiItems.isGun(self.getMainHandItem()) && range <= effectiveRange(heldType(self.getMainHandItem()));
        if (shoot) brain.combat.suppress(target);
        // 踩進掩體的最後一段、樓梯、翻牆、打玻璃：方向交給尋路
        boolean guided = brain.precisionStep || brain.nav.stairFooting() || brain.nav.forceYaw != null || brain.nav.breaking != null;
        if (!guided) {
            weave(to, cover != null);
            if (now >= nextJump && self.onGround()) {
                nextJump = now + 12 + self.getRandom().nextInt(14);
                brain.jump = true;
            }
        }
        if (!shoot && !brain.precisionStep) brain.forceRun();
        brain.moving();
        return done(cover != null ? "Z字蛇行進掩體" : "Z字蛇行");
    }

    /** 不規則 Z 字：每 6～10 tick 換邊；會踏出安全區或踩空就換另一邊。 */
    private void weave(Vec3 to, boolean toCover) {
        if (brain.now >= nextSwing) {
            swing = -swing;
            nextSwing = brain.now + 6 + self.getRandom().nextInt(5);
        }
        Vec3 base = toCover && brain.move.lengthSqr() > 0.01 ? brain.move.normalize() : to.scale(-0.5);
        Vec3 side = new Vec3(-to.z, 0, to.x).scale(toCover ? 0.45 : 0.9);
        for (int turn = 0; turn < 2; turn++) {
            Vec3 want = base.add(side.scale(swing));
            if (want.lengthSqr() > 0.01 && brain.zoneSafe(self.position().add(want.normalize().scale(1.5)))
                && brain.movement.safeStep(want.normalize())) {
                brain.move = want.normalize();
                return;
            }
            swing = -swing;
        }
    }

    private boolean done(String what) {
        label = "狙擊應變：" + what;
        brain.state = "[" + label + "]";
        return true;
    }
}
