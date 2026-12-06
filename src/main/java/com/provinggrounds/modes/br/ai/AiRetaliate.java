package com.provinggrounds.modes.br.ai;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.gun.PgGunOps;
import com.provinggrounds.modes.BattleRoyaleMode;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * 檔案: AiRetaliate.java
 * 目的: 受創應急。短時間挨打太多時，不直接拿攻擊者座標，而是推出一個「懷疑威脅區域」（圓形熱區）：
 *   沒消音：開火點 ±6 格、半徑 12 格；有消音：開火點 ±14 格、半徑 22 格。區域寫進小隊黑板，並立刻三選一：
 *   A 背向區域封煙撤退打藥、B 進掩體架那一區（可丟雷逼人）、C 正面搜索壓制＋隊友側翼包抄。
 *   只有親眼看到人，或對方在 15 格內開火，才升級成精準鎖定。
 */
final class AiRetaliate implements IAiTacticalModule {

    private static final double PRECISE_RANGE = 15;

    private enum Plan {
        RETREAT("[區域應變: 策略A-背向區域封煙撤退]"), COVER("[區域應變: 策略B-入掩體架設該區域]"), PRESS("[區域應變: 策略C-正面搜索壓制＋側翼包抄]");
        final String label;
        Plan(String label) { this.label = label; }
    }

    private record Hit(long tick, float amount) {}

    private final AiBrain brain;
    private final AiPlayer self;
    private final Deque<Hit> recent = new ArrayDeque<>();
    @Nullable private Plan plan;
    private long until, nextDecision;
    private boolean smoked, thrown;

    AiRetaliate(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    private TeamBlackboard squad() { return TeamBlackboard.of(self.getUUID()); }

    private boolean zoneActive() {
        TeamBlackboard s = squad();
        return s.threatCenter != null && brain.now < s.threatUntil;
    }

    boolean active() { return plan != null && brain.now < until && zoneActive(); }

    /** 被分派繞到懷疑區域側翼（主動搜剿，歸進攻狀態執行）。 */
    boolean flanking() { return zoneActive() && !active() && squad().zoneFlankers.containsKey(self.getUUID()); }

    /** 目前選的是背向撤退。 */
    boolean retreating() { return active() && plan == Plan.RETREAT; }


    /**
     * 被敵人打中（damage = 實際扣掉的血量）。回傳 true = 達到門檻，已建立懷疑區域（呼叫者不要再寫入攻擊方向）。
     */
    boolean onHit(ServerPlayer attacker, float damage, float healthAfter, long now) {
        recent.add(new Hit(now, damage));
        while (!recent.isEmpty() && now - recent.peek().tick() > 60) recent.poll();
        double sum = recent.stream().mapToDouble(Hit::amount).sum();
        if (damage < AiConfig.zoneSingle() && sum < AiConfig.zoneWindow() && healthAfter > AiConfig.zoneHealth()) return false;
        if (attacker.distanceTo(self) <= PRECISE_RANGE) { // 近距離開火：直接知道人在哪，交給一般交戰
            AiSenses.Contact c = brain.senses.lock(attacker, now);
            squad().report(self, c);
            brain.board.target = c.id;
            brain.board.lock(AIBlackboard.Lock.TARGET, now);
            plan = null;
            return true;
        }

        boolean silenced = GunCompat.isSilenced(attacker.getMainHandItem());
        double error = silenced ? AiConfig.silencedError() : AiConfig.loudError();
        TeamBlackboard s = squad();
        // 已經有同一種區域而且攻擊者還在裡面：沿用，避免區域跳來跳去
        if (!zoneActive() || s.threatSilenced != silenced
            || s.threatCenter.distanceToSqr(attacker.position()) > s.threatRadius * s.threatRadius) {
            var random = self.getRandom();
            s.threatCenter = attacker.position().add((random.nextDouble() * 2 - 1) * error, 0, (random.nextDouble() * 2 - 1) * error);
            s.threatRadius = silenced ? AiConfig.silencedRadius() : AiConfig.loudRadius();
            s.threatSilenced = silenced;
            s.zoneFlankers.clear();
        }
        s.threatUntil = now + AiConfig.zoneTicks();
        Vec3 center = s.threatCenter;
        brain.senses.alertFrom(center.subtract(self.position()), 0, now);
        s.alert(self, center, now);

        if (now < nextDecision && active()) return true;
        nextDecision = now + AiConfig.lockCooldownTicks();
        until = now + AiConfig.zoneTicks();
        smoked = false;
        thrown = false;
        boolean armorGone = true;
        for (ItemStack piece : self.getArmorSlots()) if (!piece.isEmpty()) armorGone = false;
        Vec3 cover = brain.support.findCoverNow(center);
        boolean coverNear = cover != null && cover.distanceToSqr(self.position()) <= 12 * 12;
        ItemStack gun = self.getMainHandItem();
        boolean ammo = AiItems.isGun(gun) ? PgGunOps.loaded(gun) >= 8 : brain.combat.bestGunSlot(center.distanceTo(self.position())) >= 0;
        if (healthAfter < AiConfig.retreatHealth() || (armorGone && !coverNear)) plan = Plan.RETREAT;
        else if (healthAfter >= AiConfig.pressHealth() && ammo && !coverNear) plan = Plan.PRESS;
        else if (coverNear) plan = Plan.COVER;
        else plan = ammo ? Plan.PRESS : Plan.RETREAT;
        if (plan == Plan.PRESS) assignFlankers(s);
        return true;
    }

    /** 指派 1～2 名站著的隊友繞到區域側翼 30 格。 */
    private void assignFlankers(TeamBlackboard s) {
        if (!s.zoneFlankers.isEmpty()) return;
        List<AiPlayer> mates = new ArrayList<>(TeamBlackboard.mates(self));
        mates.removeIf(m -> m == self || BattleRoyaleMode.get().isDowned(m.getUUID()));
        for (int i = 0; i < Math.min(2, mates.size()); i++) s.zoneFlankers.put(mates.get(i).getUUID(), i == 0 ? 1 : -1);
    }

    @Override
    public boolean canExecute(Context ctx) {
        if (!zoneActive()) {
            plan = null;
            return false;
        }
        boolean seen = ctx.target() != null && ctx.target().visible;
        if (!active()) return !seen && squad().zoneFlankers.containsKey(self.getUUID());
        return plan == Plan.RETREAT || !seen;
    }

    @Override
    public boolean tickExecute(Context ctx) { return tick(ctx.target()); }

    /** 受擊區域與應變方案是小隊判斷，保留；這裡沒有私有的執行暫存。 */
    @Override
    public void onAbort(Context ctx) { }

    /** 戰術行為：需要接管回傳 true。 */
    boolean tick(@Nullable AiSenses.Contact target) {
        if (!zoneActive()) {
            plan = null;
            return false;
        }
        long now = brain.now;
        TeamBlackboard s = squad();
        Vec3 center = s.threatCenter;
        if (center == null) return false;
        boolean seen = target != null && target.visible;
        Integer side = s.zoneFlankers.get(self.getUUID());
        if (!active()) {
            if (side == null || seen) return false;
            Vec3 to = center.subtract(self.position()).multiply(1, 0, 1).normalize();
            Vec3 flank = brain.zoneClamp(center.add(-to.z * 30 * side, 0, to.x * 30 * side));
            if (flank.distanceToSqr(self.position()) < 6 * 6) { // 到側翼了：往區域裡搜
                s.zoneFlankers.remove(self.getUUID());
                return false;
            }
            brain.travelFlat(flank, 4);
            brain.state = "[區域應變: 策略C-正面搜索壓制＋側翼包抄]";
            return true;
        }
        if (plan == Plan.RETREAT) {
            if (!smoked) {
                smoked = true;
                if (brain.combat.throwSmoke(brain.combat.selfScreen(center))) return true;
            }
            if (brain.combat.throwing()) return false; // 讓投擲行為處理
            boolean hidden = !brain.senses.canSee(center.add(0, 1.6, 0), self.position().add(0, 1.2, 0));
            if (hidden && brain.support.startHealing(target)) { // 切斷視線了：交給打藥行為
                plan = null;
                return false;
            }
            if (!brain.support.moveToCover(center) && !brain.support.hasCover()) {
                Vec3 away = self.position().subtract(center).multiply(1, 0, 1).normalize();
                brain.travelFlat(brain.zoneClamp(self.position().add(away.scale(14))), 2);
            }
            brain.acceptRefusal();
            brain.forceRun();
            brain.state = plan.label;
            return true;
        }
        if (seen) return false; // 看到人了：交給正常交戰
        double dist = center.distanceTo(self.position());
        int gun = brain.combat.bestGunSlot(dist);
        if (gun < 0) return false;
        if (plan == Plan.COVER) {
            if (brain.support.moveToCover(center)) {
                brain.forceRun();
                brain.acceptRefusal();
                brain.state = plan.label;
                return true;
            }
            if (brain.support.coverPending()) return true; // 掩體還在找：先別丟東西
            if (!thrown && dist <= 35) {
                thrown = true;
                if (brain.combat.startThrow(AiItems.EXPLOSIVES, center) || brain.combat.startThrow(AiItems.FLASH, center)) return true;
            }
        }
        // 架槍掃描懷疑區域：左右扇形＋高低交替
        Vec3 point = scanPoint(center, s.threatRadius, now);
        brain.select(gun, AiBrain.Prio.COMBAT);
        PgGunOps.aim(self, true);
        if (plan == Plan.PRESS) {
            if (dist <= 30) {
                Vec3 to = center.subtract(self.position()).multiply(1, 0, 1).normalize();
                brain.move = new Vec3(-to.z, 0, to.x).scale((now / 8) % 2 == 0 ? 1 : -1);
                brain.wantCombatDodgeCrouch = (now / 5) % 2 == 0;
            } else {
                brain.holdStill();
            }
            if (now % 30 < 8) { // 點射壓制
                brain.combat.fireAtPoint(point);
                brain.state = plan.label;
                return true;
            }
        } else {
            brain.holdStill();
            brain.wantCrouch = false;
        }
        brain.snapLook(point);
        brain.state = plan.label;
        return true;
    }

    private Vec3 scanPoint(Vec3 center, double radius, long now) {
        Vec3 to = center.subtract(self.position()).multiply(1, 0, 1).normalize();
        double swing = Math.sin(now * 0.12) * radius * 0.8;
        double x = center.x - to.z * swing, z = center.z + to.x * swing;
        BlockPos at = BlockPos.containing(x, center.y, z);
        double ground = self.serverLevel().isLoaded(at)
            ? self.serverLevel().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX(), at.getZ()) : center.y;
        double y = (now / 30) % 2 == 0 ? center.y + 1.4 : Math.min(ground + 1.4, center.y + 8);
        return new Vec3(x, y, z);
    }
}
