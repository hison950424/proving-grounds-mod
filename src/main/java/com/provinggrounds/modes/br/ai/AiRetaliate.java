package com.provinggrounds.modes.br.ai;

import com.provinggrounds.compat.TaczBot;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.UUID;

/**
 * 檔案: AiRetaliate.java
 * 目的: 受創應急。短時間挨打太多就直接鎖定攻擊者（不管看不看得到、有沒有消音），並立刻三選一：
 *   A 封煙撤退打藥（血少，或沒防具又沒掩體）、B 進掩體反打、C 正面開火反壓制。
 *   傷害門檻以「20 血」為單位設定，實際值依最大血量等比放大（最大血量 100 時 6 → 30、8 → 40）。
 */
final class AiRetaliate {

    private enum Plan {
        RETREAT("策略A:封煙撤退打藥"), COVER("策略B:進掩體反打"), PRESS("策略C:正面開火反壓制");
        final String label;
        Plan(String label) { this.label = label; }
    }

    private record Hit(long tick, float amount) {}

    private final AiBrain brain;
    private final AiPlayer self;
    private final Deque<Hit> recent = new ArrayDeque<>();
    @Nullable private Plan plan;
    @Nullable private UUID enemy;
    private String reason = "";
    private long until, nextDecision;
    private boolean smoked;

    AiRetaliate(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    boolean active() { return plan != null && brain.now < until; }

    /**
     * 被敵人打中（amount = 護甲減免前的傷害，healthAfter = 扣完的血量）。回傳 true = 達到門檻，已鎖定攻擊者。
     */
    boolean onHit(ServerPlayer attacker, float amount, float healthAfter, long now) {
        recent.add(new Hit(now, amount));
        while (!recent.isEmpty() && now - recent.peek().tick() > 60) recent.poll();
        double scale = self.getMaxHealth() / 20.0;
        double sum = recent.stream().mapToDouble(Hit::amount).sum();
        boolean heavy = amount >= AiConfig.lockSingle() * scale;
        boolean piled = sum >= AiConfig.lockWindow() * scale;
        boolean low = healthAfter <= self.getMaxHealth() * AiConfig.lockHealthRatio();
        if (!heavy && !piled && !low) return false;

        // 鎖定真實座標、認知直接滿、廣播給隊友
        AiSenses.Contact c = brain.senses.lock(attacker, now);
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        squad.report(self, c);
        brain.board.target = c.id;
        brain.board.lock(AIBlackboard.Lock.TARGET, now);
        enemy = c.id;
        if (now < nextDecision && active()) return true;
        nextDecision = now + AiConfig.lockCooldownTicks();
        reason = heavy ? "單發重創" : piled ? "累計傷害達標" : "血量過半";
        until = now + AiConfig.lockCooldownTicks() + 20;
        smoked = false;

        double ratio = healthAfter / self.getMaxHealth();
        double dist = attacker.distanceTo(self);
        boolean armorGone = true;
        for (ItemStack piece : self.getArmorSlots()) if (!piece.isEmpty()) armorGone = false;
        Vec3 cover = brain.support.findCover(attacker.position());
        boolean coverNear = cover != null && cover.distanceToSqr(self.position()) <= 12 * 12;
        ItemStack gun = self.getMainHandItem();
        boolean ammo = AiItems.isGun(gun) ? TaczBot.loaded(gun) >= 8 : brain.combat.bestGunSlot(dist) >= 0;
        if (ratio < AiConfig.retreatRatio() || (armorGone && !coverNear)) plan = Plan.RETREAT;
        else if (ratio >= AiConfig.pressRatio() && ammo && (!coverNear || dist <= 25)) plan = Plan.PRESS;
        else plan = coverNear ? Plan.COVER : Plan.PRESS;
        if (plan == Plan.COVER) { // 引導隊友集火夾擊
            squad.releaseFocus = c.id;
            squad.releaseUntil = now + 100;
            squad.alert(self, attacker.position(), now);
        }
        return true;
    }

    /** 戰術行為：需要接管回傳 true。 */
    boolean tick() {
        if (!active() || enemy == null) return false;
        long now = brain.now;
        AiSenses.Contact c = brain.senses.contacts.get(enemy);
        if (c == null) {
            plan = null;
            return false;
        }
        Vec3 pos = c.predicted(now);
        String label = "[受擊鎖敵: " + reason + " -> " + plan.label + "]";
        if (plan == Plan.RETREAT) {
            if (!smoked) {
                smoked = true;
                if (brain.combat.throwSmoke(brain.combat.selfScreen(pos))) return true;
            }
            if (brain.combat.throwing()) return false; // 讓投擲行為處理
            boolean hidden = !brain.senses.canSee(pos.add(0, 1.6, 0), self.position().add(0, 1.2, 0));
            if (hidden) { // 切斷視線了：交給打藥行為
                brain.support.startHealing(c);
                plan = null;
                return false;
            }
            if (!brain.support.moveToCover(pos) && !brain.support.hasCover()) {
                Vec3 away = self.position().subtract(pos).multiply(1, 0, 1).normalize();
                brain.travelFlat(brain.zoneClamp(self.position().add(away.scale(14))), 2);
            }
            brain.acceptRefusal();
            brain.forceRun();
            if (brain.move.lengthSqr() > 0.01 && !brain.nav.stairFooting()) {
                Vec3 m = brain.move.normalize();
                brain.move = m.add(new Vec3(-m.z, 0, m.x).scale((now / 6) % 2 == 0 ? 0.45 : -0.45)).normalize();
            }
            brain.state = label;
            return true;
        }
        if (c.visible) { // 看得到人：交給正常交戰（掩體探頭、蹲射）
            brain.state = label;
            return false;
        }
        if (plan == Plan.COVER) {
            if (brain.combat.startThrow(AiItems.EXPLOSIVES, pos) || brain.combat.startThrow(AiItems.FLASH, pos)) return true;
            if (brain.support.moveToCover(pos)) {
                brain.forceRun();
                brain.state = label;
                brain.acceptRefusal();
                return true;
            }
            return false; // 到掩體了：交戰行為接手探頭射擊
        }
        // 反壓制：朝鎖定位置開火
        int gun = brain.combat.bestGunSlot(self.position().distanceTo(pos));
        if (gun < 0) return false;
        brain.combat.suppress(c);
        if (self.position().distanceToSqr(pos) <= 25 * 25) { // 近距離邊橫移蹲射
            Vec3 to = pos.subtract(self.position()).multiply(1, 0, 1).normalize();
            brain.move = new Vec3(-to.z, 0, to.x).scale((now / 8) % 2 == 0 ? 1 : -1);
            brain.wantCombatDodgeCrouch = (now / 5) % 2 == 0;
        } else {
            brain.holdStill();
        }
        brain.state = label;
        return true;
    }
}
