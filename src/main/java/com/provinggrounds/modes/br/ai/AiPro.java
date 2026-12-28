package com.provinggrounds.modes.br.ai;

import com.provinggrounds.compat.TaczBot;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.Circle;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: AiPro.java
 * 目的: 高分段戰術。
 *   聽聲預瞄架角：室內或牆後聽到 12 格內的動靜但看不到人，先把準心架在對方會出現的轉角邊緣。
 *   倒地處理：周圍安全就補殺；附近有他的隊友就退到掩體架著倒地的人，等救援者。
 *   決賽圈忍耐開火：還沒被發現、隊伍很多時，不朝遠處背對或正在打別人的敵人開槍，等收割時機。
 */
final class AiPro {

    private final AiBrain brain;
    private final AiPlayer self;
    // 轉角預瞄
    @Nullable private Vec3 edge, sound;
    private long cornerUntil, cornerCooldown, cornerSeen;
    // 倒地目標
    @Nullable private UUID downed;
    private Vec3 downedAt = Vec3.ZERO;
    private long downedUntil, reloadUntil;
    /** 每把槍看過的最大裝彈量（估彈匣容量用）。 */
    private final Map<String, Integer> capacity = new HashMap<>();

    AiPro(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    /** 剛在架角：露頭時反應更快。 */
    boolean preAiming() { return brain.now - cornerSeen <= 10; }

    // ── 聽聲轉角預瞄 ─────────────────────────────────────────────────────────

    boolean tickCorner(@Nullable AiSenses.Contact target) {
        long now = brain.now;
        if (!AiConfig.cornerAim() || (target != null && target.visible)) {
            edge = null;
            return false;
        }
        int gun = brain.combat.bestGunSlot(8);
        if (gun < 0) return false;
        if (edge == null) {
            if (now < cornerCooldown || !brain.covered()) return false;
            double range = AiConfig.cornerRange();
            for (AiHearing.Heard h : brain.hearing.recent()) {
                AISoundEventBus.Kind k = h.kind();
                if (now - h.tick() > 10 || (k != AISoundEventBus.Kind.WALK && k != AISoundEventBus.Kind.SPRINT && k != AISoundEventBus.Kind.BREAK
                    && k != AISoundEventBus.Kind.HEAL && k != AISoundEventBus.Kind.RELOAD)
                    || h.pos().distanceToSqr(self.position()) > range * range
                    || brain.senses.canSee(self.getEyePosition(), h.pos().add(0, 1.2, 0))) continue;
                sound = h.pos();
            }
            if (sound == null) return false;
            edge = exposurePoint(sound);
            if (edge == null) {
                sound = null;
                cornerCooldown = now + 20;
                return false;
            }
            cornerUntil = now + 50 + self.getRandom().nextInt(31); // 2.5～4 秒
        }
        if (now >= cornerUntil) { // 沒露頭：投擲物逼位，丟不了就慢慢清角
            Vec3 at = sound;
            boolean thrown = at != null && (brain.combat.startThrow(AiItems.EXPLOSIVES, at) || brain.combat.startThrow(AiItems.FLASH, at));
            edge = null;
            sound = null;
            cornerCooldown = now + 100;
            if (!thrown && at != null) {
                brain.walkTo(at, 2);
                brain.sprint = false;
            }
            return !thrown;
        }
        cornerSeen = now;
        brain.select(gun, AiBrain.Prio.COMBAT);
        TaczBot.aim(self, true);
        brain.snapLook(edge);
        brain.move = Vec3.ZERO;
        brain.holdStill();
        brain.state = "[戰術: 聽聲預瞄架角]";
        return true;
    }

    /** 沿著走向聲源的路線，找最後一個看得到的節點（門框、牆角），回傳那裡的上胸高度。 */
    @Nullable
    private Vec3 exposurePoint(Vec3 to) {
        List<Vec3> route = brain.nav.route(to, brain.now);
        Vec3 last = null;
        for (Vec3 node : route) {
            Vec3 chest = node.add(0, 1.45, 0);
            if (!brain.senses.canSee(self.getEyePosition(), chest)) {
                return last != null && last.distanceToSqr(self.getEyePosition()) > 2 ? last : null;
            }
            last = chest;
        }
        return null;
    }

    // ── 倒地補殺／架屍釣魚 ───────────────────────────────────────────────────

    /** 沒有交戰狀態時的補殺入口（0.88.20，AiBrain 的目標清單用）：只做「安全補殺」，不做架屍釣魚（那是交戰中的掩體戰術）。 */
    boolean tickFinish() {
        return tickDowned(null, true);
    }

    boolean tickDowned(@Nullable AiSenses.Contact target) {
        return tickDowned(target, false);
    }

    private boolean tickDowned(@Nullable AiSenses.Contact target, boolean finishOnly) {
        long now = brain.now;
        BattleRoyaleMode br = BattleRoyaleMode.get();
        if (now < reloadUntil) { // 補殺完：縮回掩體換彈
            if (target != null && target.visible && !AiMatch.isDowned(target.id)) return false;
            ItemStack held = self.getMainHandItem();
            if (AiItems.isGun(held) && AiItems.reserve(self, held) > 0 && !TaczBot.isReloading(self)) TaczBot.reload(self);
            brain.support.moveToCover(downedAt);
            brain.acceptRefusal();
            brain.state = "[戰術: 安全補殺]";
            return true;
        }
        if (!AiConfig.thirsting()) return false;
        AiSenses.Contact victim = downed == null ? null : brain.senses.contacts.get(downed);
        if (downed != null && (!AiMatch.isAliveParticipant(downed) || !AiMatch.isDowned(downed) || now > downedUntil)) {
            if (!AiMatch.isAliveParticipant(downed)) reloadUntil = now + 40;
            downed = null;
            victim = null;
        }
        if (downed == null) {
            for (AiSenses.Contact c : brain.senses.contacts.values()) {
                if (!c.visible || !AiMatch.isDowned(c.id) || c.pos.distanceToSqr(self.position()) > 30 * 30) continue;
                downed = c.id;
                victim = c;
                downedUntil = now + 300;
                break;
            }
            if (downed == null) return false;
        }
        if (victim != null && victim.visible) downedAt = victim.pos;
        int gun = brain.combat.bestGunSlot(self.position().distanceTo(downedAt));
        if (gun < 0) return false;

        double threatRange = AiConfig.thirstThreatRange(), baitRange = AiConfig.baitRange();
        AiSenses.Contact rescuer = null;
        boolean direct = false, nearbyEnemy = false;
        for (AiSenses.Contact c : brain.senses.contacts.values()) {
            if (AiMatch.isDowned(c.id) || now - c.seenTick > 100) continue;
            double d = c.pos.distanceToSqr(self.position());
            if (c.visible && !c.facingAway && d < threatRange * threatRange) direct = true;
            if (d < baitRange * baitRange) nearbyEnemy = true;
            if (c.visible && c.pos.distanceToSqr(downedAt) < 4 * 4) rescuer = c;
        }
        if (rescuer != null) { // 救援者到了：集火他
            brain.board.target = rescuer.id;
            brain.board.lock(AIBlackboard.Lock.TARGET, now);
            return false;
        }
        if (direct || (target != null && target.visible && !AiMatch.isDowned(target.id))) return false; // 先打站著的
        for (AiHearing.Heard h : brain.hearing.recent()) {
            AISoundEventBus.Kind k = h.kind();
            if (now - h.tick() < 100 && (k == AISoundEventBus.Kind.WALK || k == AISoundEventBus.Kind.SPRINT
                || k == AISoundEventBus.Kind.GUNFIRE || k == AISoundEventBus.Kind.THROW)
                && h.pos().distanceToSqr(self.position()) < baitRange * baitRange
                && h.pos().distanceToSqr(downedAt) > 2 * 2) nearbyEnemy = true;
        }
        brain.select(gun, AiBrain.Prio.COMBAT);
        ItemStack held = self.getMainHandItem();
        if (!nearbyEnemy && enoughAmmo(held)) {
            if (victim == null || !victim.visible) {
                downed = null;
                return false;
            }
            // 反應時間：各強度照反應檔位等一下才開槍（弱的比較慢）；等的時候先瞄準
            if (!AiReactionHelper.check(self, AiReactionHelper.Channel.FINISH_DOWNED, true, now)) {
                TaczBot.aim(self, true);
                brain.snapLook(victim.pos.add(0, 0.5, 0));
                brain.holdStill();
                brain.state = "[戰術: 安全補殺（反應中）]";
                return true;
            }
            brain.combat.suppress(victim);
            brain.holdStill();
            brain.state = "[戰術: 安全補殺]";
            return true;
        }
        AiReactionHelper.release(self, AiReactionHelper.Channel.FINISH_DOWNED);
        if (finishOnly) return false; // 附近不安全或彈藥不足：不為了補人耗彈，也不在非交戰時架屍

        // 架屍釣魚：躲到掩體，準心守著倒地者身邊，不開槍
        if (AiMatch.isBeingRevived(downed)
            && (brain.combat.startThrow(AiItems.EXPLOSIVES, downedAt) || brain.combat.startThrow(AiItems.FIRE, downedAt))) return true;
        if (AiItems.isGun(held) && AiItems.needsReload(held) && AiItems.reserve(self, held) > 0 && !TaczBot.isReloading(self)) TaczBot.reload(self);
        if (!brain.support.moveToCover(downedAt)) brain.holdStill();
        brain.acceptRefusal();
        TaczBot.aim(self, true);
        brain.snapLookPrecise(downedAt.add(0, 0.7, 0));
        brain.state = "[戰術: 架屍釣魚]";
        return true;
    }

    /** 彈匣剩三成以上（容量用看過的最大值估）。 */
    private boolean enoughAmmo(ItemStack gun) {
        if (!AiItems.isGun(gun)) return false;
        int loaded = TaczBot.loaded(gun);
        int max = capacity.merge(gun.getHoverName().getString(), loaded, Math::max);
        return loaded > 0 && loaded >= Math.ceil(max * 0.3);
    }

    // ── 決賽圈忍耐開火 ───────────────────────────────────────────────────────

    boolean tickDiscipline(@Nullable AiSenses.Contact target) {
        long now = brain.now;
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        BattleRoyaleMode br = BattleRoyaleMode.get();
        Circle circle = AiMatch.circle();
        if (!AiConfig.discipline() || circle == null || now < squad.releaseUntil
            || (circle.completedStages() < AiConfig.disciplineStage() && !(circle.started() && circle.radius() <= AiConfig.disciplineRadius()))
            || br.aliveTeamCount() < 3) {
            squad.thirdPartyTarget = null;
            return false;
        }
        for (AiPlayer mate : TeamBlackboard.mates(self)) {
            if (mate.hitWithin(200)) { // 已經被發現
                release(squad, target);
                return false;
            }
        }
        if (now - brain.lastWhizTick < 40) { // 自己被子彈掠過（不只命中）也算被發現（計畫書 43 B）
            release(squad, target);
            return false;
        }
        double range = AiConfig.disciplineRange();
        if (target != null && target.visible) {
            double dist = target.pos.distanceTo(self.position());
            boolean fighting = brain.hearing.recent().stream().anyMatch(h -> h.kind() == AISoundEventBus.Kind.GUNFIRE
                && now - h.tick() < 60 && h.pos().distanceToSqr(target.pos) < 14 * 14);
            if (dist <= 25 && !target.facingAway) {
                release(squad, target);
                return false;
            }
            if (dist > range && (target.facingAway || fighting)) {
                squad.thirdPartyTarget = target.pos;
                squad.thirdPartyUntil = now + 200;
            }
        }
        Vec3 hot = squad.thirdPartyTarget;
        if (hot == null || now > squad.thirdPartyUntil) {
            squad.thirdPartyTarget = null;
            return false;
        }
        for (AiHearing.Heard h : brain.hearing.recent()) { // 收割時機：擊倒、打藥、換彈、拉煙
            AISoundEventBus.Kind k = h.kind();
            if (now - h.tick() < 20 && (k == AISoundEventBus.Kind.DOWNED || k == AISoundEventBus.Kind.HEAL
                || k == AISoundEventBus.Kind.RELOAD || k == AISoundEventBus.Kind.THROW) && h.pos().distanceToSqr(hot) < 16 * 16) {
                release(squad, target);
                return false;
            }
        }
        // 靠近的敵人不在忍耐範圍
        if (target != null && target.visible && target.pos.distanceTo(self.position()) <= range) return false;
        if (!brain.covered() && brain.support.moveToCover(hot)) { // 忍耐前要先躲好：不在掩體裡就先走進去（計畫書 43 B）
            brain.state = "[決賽圈: 忍耐前先找掩體]";
            return true;
        }
        TaczBot.aim(self, true);
        brain.lookAt(hot.add(0, 1.3, 0));
        brain.move = Vec3.ZERO;
        brain.holdStill();
        brain.state = "[決賽圈: 忍耐不開火 (待勸架)]";
        return true;
    }

    /** 收割開始：10 秒內全隊集火、可以包抄。 */
    private void release(TeamBlackboard squad, @Nullable AiSenses.Contact target) {
        if (squad.thirdPartyTarget == null) {
            squad.releaseUntil = brain.now + 100;
            return;
        }
        squad.releaseUntil = brain.now + 200;
        squad.alert(self, squad.thirdPartyTarget, brain.now);
        squad.releaseFocus = target == null ? null : target.id;
        squad.thirdPartyTarget = null;
    }

    /** 忍耐中（其他行為不要朝遠處開槍）。 */
    boolean holding() {
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        return squad.thirdPartyTarget != null && brain.now >= squad.releaseUntil;
    }
}
