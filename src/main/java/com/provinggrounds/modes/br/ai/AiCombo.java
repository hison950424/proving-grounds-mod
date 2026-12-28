package com.provinggrounds.modes.br.ai;

import com.provinggrounds.core.TeamManager;
import com.provinggrounds.item.FlashGrenadeItem;
import com.provinggrounds.item.GrenadeEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * 檔案: AiCombo.java
 * 目的: 團隊死鬥、佔點的「閃後拉出」雙人配合（第 12 批）。沒有裝備壓力，所以閃光彈要用在配合上：
 *   一位 AI（投擲者）在對槍時朝看得到的敵人丟閃光，同隊另一位站著的 AI（突入者）等閃光爆炸後直接壓上、拉出去打；
 *   投擲者與看得到爆點的同隊 AI 在爆炸前轉開視線並蹲下（不被自己人閃到）。
 *   同隊真人看得到爆點、而且爆點在他螢幕上時一律不丟（AI 沒辦法叫真人轉頭）。
 *   只在 {@link AiMatch#arenaMode()} 有值的模式（團隊死鬥、佔點）生效；大逃殺與迷你死鬥不受影響。
 *   爆炸時間不用猜：讀場上投擲者那顆閃光彈實體的剩餘引信。
 */
final class AiCombo {

    /** 兩次配合之間的最短間隔、整個配合的最長壽命、突入持續時間（tick）。 */
    private static final int COOLDOWN = 500, LIFE = 220, PUSH_TICKS = 90, WAIT_THROW = 70;
    /** 爆點在自己視線錐內的門檻（與視線方向夾角餘弦；0.35≈70 度，比實際螢幕寬鬆）。 */
    private static final double VIEW_DOT = 0.35;

    private final AiBrain brain;
    private final AiPlayer self;
    /** 這一輪（配合編號）已決定過要不要轉開、結論；已通知仲裁器突入的編號。 */
    private long avertCue = -1, pushNotified = -1;
    private boolean avertYes;

    AiCombo(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    private static boolean eligible() { return AiMatch.arenaMode() != null; }

    private TeamBlackboard squad() { return TeamBlackboard.of(self.getUUID()); }

    // ── 投擲者 ───────────────────────────────────────────────────────────────

    /**
     * 對槍中看得到敵人：有閃光彈、有一位能突入的隊友、同隊真人不會被閃到，就丟閃光並登記配合。
     * 開始投擲回傳 true。
     */
    boolean tryFlash(AiSenses.Contact c, double dist) {
        if (!eligible() || !c.visible || c.rough || c.shared) return false;
        long now = brain.now;
        TeamBlackboard sq = squad();
        if (now < sq.nextCombo || sq.comboLive(now) || dist < 10 || dist > 30) return false;
        if (brain.combat.throwing() || brain.status.blind || brain.status.stunned || AiItems.findThrowable(self, AiItems.FLASH) < 0) return false;
        if (self.getHealth() < self.getMaxHealth() * 0.4f) return false;
        AiPlayer pusher = pickPusher(c.pos);
        if (pusher == null) return false;
        Vec3 at = c.pos;
        if (!flashSafe(at, true) || !brain.combat.throwFlashCombo(at)) return false;
        sq.comboThrower = self.getUUID();
        sq.comboPusher = pusher.getUUID();
        sq.comboAt = at;
        sq.comboStart = now;
        sq.comboBurst = 0;
        sq.comboUntil = now + LIFE;
        sq.nextCombo = now + COOLDOWN;
        return true;
    }

    /** 挑突入者：站著、有槍、血量夠、沒在打藥或救人，離敵人 6～40 格、離自己 35 格內，取離敵人最近的。 */
    @Nullable
    private AiPlayer pickPusher(Vec3 enemy) {
        AiPlayer best = null;
        double bestDist = Double.MAX_VALUE;
        for (AiPlayer m : TeamBlackboard.mates(self)) {
            if (m == self || AiMatch.isDowned(m.getUUID()) || !m.hasGun() || m.isUsingItem()
                || AiMatch.reviveTargetOf(m.getUUID()) != null || m.getHealth() < m.getMaxHealth() * AiConfig.pushRatio()) continue;
            double d = m.position().distanceTo(enemy);
            if (d < 6 || d > 40 || m.position().distanceTo(self.position()) > 35) continue;
            if (d < bestDist) {
                bestDist = d;
                best = m;
            }
        }
        return best;
    }

    /**
     * 閃光爆點對同隊安全：同隊活著的人（含真人）離爆點 8 格內不行；看得到爆點、而且爆點在視線錐內的不行。
     * aiExempt＝同隊 AI 不算（他們會在爆炸前轉開）；其他丟閃光的流程一律連 AI 隊友一起算。
     */
    boolean flashSafe(Vec3 at, boolean aiExempt) {
        TeamManager teams = TeamManager.get();
        Vec3 burst = at.add(0, 0.15, 0);
        for (ServerPlayer p : self.serverLevel().players()) {
            if (p == self || p.isSpectator() || !p.isAlive() || !teams.isSameTeam(p.getUUID(), self.getUUID())) continue;
            if (aiExempt && p instanceof AiPlayer) continue;
            Vec3 eye = p.getEyePosition();
            double d = eye.distanceTo(burst);
            if (d > 48) continue;
            if (d < 8) return false;
            if (!brain.senses.canSee(eye, burst)) continue;
            if (p.getLookAngle().dot(burst.subtract(eye).normalize()) > VIEW_DOT) return false;
        }
        return true;
    }

    // ── 每 tick ─────────────────────────────────────────────────────────────

    /** 每 tick 由 AiBrain.think 呼叫：維護配合（找閃光彈實體定爆炸時間、逾時清除、決定要不要轉開、通知突入者）。 */
    void tick() {
        if (!eligible()) return;
        TeamBlackboard sq = squad();
        if (sq.comboAt == null) return;
        long now = brain.now;
        if (now > sq.comboUntil || (sq.comboBurst == 0 && now - sq.comboStart > WAIT_THROW)) { // 逾時或閃光彈沒丟出去
            sq.clearCombo();
            return;
        }
        if (sq.comboBurst == 0) {
            if ((now + self.getId()) % 2 != 0) return;
            findFlash(sq, now);
            if (sq.comboBurst == 0) return;
        }
        if (avertCue != sq.comboStart) { // 第一次得知爆炸時間：決定自己要不要轉開
            avertCue = sq.comboStart;
            avertYes = self.getUUID().equals(sq.comboThrower) || onMyScreen(sq.comboAt);
        }
        if (self.getUUID().equals(sq.comboPusher) && pushNotified != sq.comboStart && now >= sq.comboBurst + 2) {
            pushNotified = sq.comboStart;
            brain.arbitrator.interrupt(); // 立刻改走進攻狀態，不等遲滯鎖
        }
    }

    /** 場上找投擲者丟出的閃光彈，記下它的爆炸時間。 */
    private void findFlash(TeamBlackboard sq, long now) {
        AiPlayer thrower = sq.comboThrower == null ? null : AiManager.get(sq.comboThrower);
        Vec3 at = sq.comboAt;
        if (thrower == null || at == null) return;
        AABB box = new AABB(at, thrower.position()).inflate(10);
        for (GrenadeEntity g : self.serverLevel().getEntitiesOfClass(GrenadeEntity.class, box)) {
            if (g.getOwner() == thrower && g.getItem().getItem() instanceof FlashGrenadeItem) {
                sq.comboBurst = now + Math.max(1, g.getLife() - g.tickCount);
                return;
            }
        }
    }

    private boolean onMyScreen(Vec3 at) {
        Vec3 eye = self.getEyePosition();
        Vec3 burst = at.add(0, 0.15, 0);
        return eye.distanceTo(burst) <= 48 && brain.senses.canSee(eye, burst)
            && self.getLookAngle().dot(burst.subtract(eye).normalize()) > VIEW_DOT;
    }

    // ── 轉開視線 ─────────────────────────────────────────────────────────────

    /** 這個配合要我在爆炸前轉開（投擲者，或爆點在我螢幕上的 AI 隊友）。 */
    boolean averting() {
        TeamBlackboard sq = squad();
        long now = brain.now;
        return eligible() && sq.comboAt != null && sq.comboBurst > 0 && avertCue == sq.comboStart && avertYes
            && now <= sq.comboBurst + 3 && now <= sq.comboUntil && !brain.status.blind;
    }

    /** 閃光爆炸前：蹲下、背對爆點（挨打或血量太低就取消，保命優先）。這 tick 被接手回傳 true。 */
    boolean tickAvert() {
        if (!averting() || brain.status.stunned) return false;
        long now = brain.now;
        if (self.getHealth() < self.getMaxHealth() * AiConfig.retreatRatio() || brain.senses.hits.stream().anyMatch(h -> now - h.tick() < 30)) return false;
        Vec3 at = squad().comboAt;
        if (at == null) return false;
        Vec3 to = at.subtract(self.getEyePosition());
        float yawTo = (float) (Mth.atan2(to.z, to.x) * Mth.RAD_TO_DEG) - 90f;
        brain.wantCrouch = true;
        brain.holdStill();
        brain.sprint = false;
        brain.look(yawTo + ((self.getId() & 1) == 0 ? 120f : -120f), 12f);
        brain.state = "閃光前轉開";
        return true;
    }

    // ── 突入者 ───────────────────────────────────────────────────────────────

    /** 我是這個配合的突入者，而且現在是爆炸後的突入時間。 */
    boolean pushing() {
        if (!eligible()) return false;
        TeamBlackboard sq = squad();
        long now = brain.now;
        return sq.comboAt != null && sq.comboBurst > 0 && self.getUUID().equals(sq.comboPusher)
            && now >= sq.comboBurst + 2 && now <= sq.comboBurst + PUSH_TICKS && now <= sq.comboUntil;
    }

    /** 看不到敵人時朝爆點壓進去；到了或走不到就結束。這 tick 被接手回傳 true。 */
    boolean walkIn() {
        TeamBlackboard sq = squad();
        Vec3 at = sq.comboAt;
        if (at == null || !pushing()) return false;
        double flat = Math.hypot(at.x - self.getX(), at.z - self.getZ());
        int gun = brain.combat.bestGunSlot(flat);
        if (gun < 0) return false;
        if (flat < 3.5 || brain.nav.failed()) { // 到了沒看到人，或路走不通：這次配合結束
            sq.comboPusher = null;
            return false;
        }
        brain.select(gun, AiBrain.Prio.COMBAT);
        brain.walkTo(at, 3);
        brain.lookAt(at.add(0, 1.4, 0));
        brain.state = "閃後拉出";
        return true;
    }
}
