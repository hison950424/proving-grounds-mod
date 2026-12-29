package com.provinggrounds.modes.br.ai;

import com.provinggrounds.modes.br.Circle;
import com.provinggrounds.modes.br.MapBells;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * 檔案: AiBell.java
 * 目的: 緋櫻古城鐘樓的 AI 行為（第 30 批）：知道附近有敵人但看不到，或已到中後期時，趁平靜去敲還沒敲過的鐘，讓敵人對全隊現形。
 *   鐘的位置與有沒有敲過本來就標在所有人的大地圖上。敲鐘會暴露自己的位置，所以交戰中、殘血、沒槍沒甲、有隊友倒地都不去；
 *   同隊一次只派一人，敲響後 30 秒內不再敲下一座（發光還在，不浪費）。
 */
final class AiBell {

    /** 放下武器到伸手敲鐘的停頓（真人要先把槍換掉才敲得到）。 */
    private static final int HANDS_FREE = 12;
    private static final int SQUAD_COOLDOWN = 600;

    private final AiBrain brain;
    private final AiPlayer self;
    @Nullable private BlockPos bell;
    private long nextSearch, giveUpAt, nextUse, arrivedAt = -1;

    AiBell(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    /** 純規則：這個強度願意為了敲鐘走多遠（弱的只有順路才敲）。 */
    static double reach(int tier) {
        return switch (tier) { case 0 -> 16; case 1 -> 32; case 2 -> 48; default -> 60; };
    }

    /** 純規則：現在敲鐘有沒有用。signs＝近期知道附近有敵人；stages＝已完成的縮圈數。 */
    static boolean worth(double hpRatio, boolean armed, boolean armored, boolean mateDowned, boolean signs, int stages) {
        return hpRatio >= 0.6 && armed && armored && !mateDowned && (signs || stages >= 2);
    }

    private boolean quiet() {
        return brain.senses.alert == null && !brain.closeThreat()
            && brain.senses.contacts.values().stream().noneMatch(c -> brain.now - c.seenTick < 100);
    }

    /** 近 15 秒看過，或近 10 秒聽到過 90 格內的敵人。 */
    private boolean signs() {
        for (AiSenses.Contact c : brain.senses.contacts.values()) {
            if (brain.now - c.seenTick < 300 && c.pos.distanceToSqr(self.position()) < 90 * 90) return true;
        }
        for (AiHearing.Heard h : brain.hearing.recent()) {
            if (h.pos().distanceToSqr(self.position()) < 90 * 90) return true;
        }
        return false;
    }

    /** 回傳 true = 這 tick 在做這件事。 */
    boolean tick() {
        long now = brain.now;
        if (!MapBells.active() || now < nextUse) return false;
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        boolean taken = squad.bellRinger != null && !squad.bellRinger.equals(self.getUUID()) && now < squad.bellClaimUntil;
        if (taken || now < squad.nextBell || !quiet()) return release(squad);
        if (bell == null) {
            if (now < nextSearch) return false;
            nextSearch = now + 60 + self.getRandom().nextInt(40);
            Circle circle = AiMatch.circle();
            if (!worth(self.getHealth() / self.getMaxHealth(), !brain.unarmed(), !self.getItemBySlot(EquipmentSlot.CHEST).isEmpty(),
                !squad.downed.isEmpty(), signs(), circle == null ? 0 : circle.completedStages())) return false;
            bell = MapBells.nearestReady(self.position(), reach(AiDifficultyResolver.getEffectiveTier(self).ordinal()),
                p -> brain.zoneAllows(Vec3.atCenterOf(p)) && !brain.board.banned(p, now) && !squad.dangers.inside(p.getX(), p.getZ(), now));
            if (bell == null) return false;
            giveUpAt = now + 600;
            arrivedAt = -1;
        }
        BlockPos at = bell;
        Vec3 c = Vec3.atBottomCenterOf(at.below(2)); // 鐘掛在平台上方第 3 格，人站在鐘的正下方或旁邊
        if (now > giveUpAt || !MapBells.ready(at) || !brain.zoneAllows(c) || !squad.downed.isEmpty()) {
            if (now > giveUpAt) brain.board.ban(at, now, 1200);
            nextUse = now + 200;
            return release(squad);
        }
        squad.bellRinger = self.getUUID();
        squad.bellClaimUntil = now + 40;
        if (self.getEyePosition().distanceToSqr(Vec3.atCenterOf(at)) > 2.8 * 2.8) {
            arrivedAt = -1;
            brain.travel(c, 1.2);
            return true;
        }
        if (arrivedAt < 0) arrivedAt = now;
        brain.nav.stop();
        brain.holdStill();
        brain.lookAt(Vec3.atCenterOf(at));
        if (now - arrivedAt < HANDS_FREE || (brain.angleTo(Vec3.atCenterOf(at)) > 20 && now - arrivedAt < 40)) return true;
        self.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        if (MapBells.ringBy(self, at)) squad.nextBell = now + SQUAD_COOLDOWN;
        nextUse = now + 200;
        release(squad);
        return true;
    }

    private boolean release(TeamBlackboard squad) {
        bell = null;
        if (self.getUUID().equals(squad.bellRinger)) squad.bellRinger = null;
        return false;
    }
}
