package com.provinggrounds.modes.br.ai;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.HotbarRules;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.List;

/**
 * 檔案: AiPlaybook.java
 * 目的: 「進攻」主狀態的小隊打法。敵人躲起來超過 3 秒、距離 14～60 格、至少兩人站著、全隊血量達標時，
 *   指揮官依地形與投擲物挑一種：立體夾擊（一人上高處俯射、其他人同步突入）、閃震破點（丟完切刀衝房）、
 *   煙牆隔離（煙擋槍線後貼近）、雙線夾擊（沒有高點時一半牽制一半繞側翼）。
 *   屋內目標、正門被架住時，一部分人改從一樓玻璃窗破窗突入。
 */
final class AiPlaybook implements IAiTacticalModule {

    enum Play {
        VERTICAL("立體夾擊"), BREACH("閃震破點"), SMOKE("煙牆隔離"), PINCER("雙線夾擊");
        final String label;
        Play(String label) { this.label = label; }
    }

    private static final int DURATION = 400, COOLDOWN = 600;

    private final AiBrain brain;
    private final AiPlayer self;
    @Nullable private Vec3 window;
    @Nullable private BlockPos glass;
    private long windowFor = -1, windowUntil;
    // 高點掃描分幀進度
    private Vec3 highAround = Vec3.ZERO;
    private int highNext;
    private boolean highRunning;
    private long highStep = -1000;

    @Override
    public boolean canExecute(Context ctx) {
        if (!AiConfig.playbook()) return false;
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        AiSenses.Contact target = ctx.target();
        if (squad.play == null) return canStart(squad, target);
        if (target == null || !target.visible) return true;
        double d = target.pos.distanceToSqr(self.position());
        return d < 12 * 12 || (squad.play == Play.BREACH && rushing(squad) && d <= 5 * 5); // 貼身：tick 內收掉打法或衝上去
    }

    @Override
    public boolean tickExecute(Context ctx) { return tick(ctx.target()); }

    /** 小隊打法是共享的，保留；清掉自己找到的破窗點與進行中的高點掃描。 */
    @Override
    public void onAbort(Context ctx) {
        window = null;
        glass = null;
        windowFor = -1;
        windowUntil = 0;
        highRunning = false;
    }

    AiPlaybook(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    private List<AiPlayer> standing() {
        List<AiPlayer> out = TeamBlackboard.mates(self);
        out.removeIf(m -> BattleRoyaleMode.get().isDowned(m.getUUID()));
        return out;
    }

    /** 監控器：目前的打法。 */
    String label() {
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        return squad.play == null ? "" : squad.play.label;
    }

    /** 有進行中的打法要執行，或自己是指揮官而且現在可以發起。 */
    boolean wants(@Nullable AiSenses.Contact target) {
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        if (!AiConfig.playbook()) return false;
        if (squad.play != null) {
            // 看得到敵人時回到掩體對槍；破點突入中例外
            return target == null || !target.visible || (squad.play == Play.BREACH && rushing(squad));
        }
        return canStart(squad, target);
    }

    private boolean canStart(TeamBlackboard squad, @Nullable AiSenses.Contact target) {
        long now = brain.now;
        boolean rush = TeamTactics.advantage(brain); // 優勢窗口：不用等敵人躲滿 3 秒
        if (now < squad.nextPlay || !self.getUUID().equals(squad.leader) || target == null || target.visible || target.rough
            || now - target.seenTick < (rush ? 10 : 60) || now - target.seenTick > 200
            || (!rush && squad.intent == SquadIntent.REGROUP)) return false;
        double dist = target.pos.distanceTo(self.position());
        if (dist < 14 || dist > 60) return false;
        List<AiPlayer> mates = standing();
        if (mates.size() < 2) return false;
        double need = rush ? AiConfig.advantageHealth() : AiConfig.pushRatio();
        for (AiPlayer m : mates) { // 全隊血量達標、都有槍才進攻
            if (m.getHealth() < m.getMaxHealth() * need || !m.hasGun()) return false;
        }
        return true;
    }

    private boolean rushing(TeamBlackboard squad) { return squad.playGo > 0 && brain.now >= squad.playGo; }

    boolean tick(@Nullable AiSenses.Contact target) {
        long now = brain.now;
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        if (!AiConfig.playbook()) return false;
        List<AiPlayer> mates = standing();
        if (squad.play != null && (now > squad.playUntil || mates.size() < 2)) end(squad);
        if (squad.play == null) {
            if (!canStart(squad, target) || target == null) return false;
            if (!choose(squad, mates, target.pos)) { // 高點還在分幀掃描：原地架著
                hold(target.pos.add(0, 1.4, 0));
                return true;
            }
        }
        Vec3 goal = squad.playTarget;
        if (goal == null || squad.play == null) return false;
        boolean breaching = squad.play == Play.BREACH && rushing(squad);
        if (breaching && target != null && target.visible) {
            // 衝房中：貼身用刀，遠一點交給一般交戰
            double d = target.pos.distanceTo(self.position());
            if (d <= 5 && self.getInventory().getItem(HotbarRules.PISTOL).is(GunCompat.MELEE)) {
                brain.state = "[進攻戰術: 閃震破點]";
                return brain.ambush.fist(target, d);
            }
        }
        // 貼身交火交給一般戰鬥
        if (target != null && target.visible && target.pos.distanceToSqr(self.position()) < 12 * 12) {
            end(squad);
            return false;
        }
        if (target != null && target.visible) return false; // 看得到就先打
        int index = Math.max(0, mates.indexOf(self));
        long age = now - squad.playStart;
        double dist = goal.distanceTo(self.position());
        int gun = brain.combat.bestGunSlot(dist);
        if (gun < 0) return false;
        boolean windowing = now < windowUntil; // 破窗中：讓近戰武器留在手上
        if (!brain.combat.throwing() && !breaching && !windowing) brain.select(gun, AiBrain.Prio.COMBAT);
        brain.state = "[進攻戰術: " + squad.play.label + "]";
        Vec3 aim = goal.add(0, 1.4, 0);
        switch (squad.play) {
            case VERTICAL -> {
                Vec3 high = squad.playHigh;
                if (index == 0 && high != null) { // 高處手：上去俯射
                    if (high.distanceToSqr(self.position()) > 2 * 2) {
                        if (brain.nav.failed() || age > 240) squad.playHigh = null;
                        else brain.walkTo(high, 1.5);
                    } else {
                        if (squad.playGo == 0) squad.playGo = now;
                        if (age % 40 < 8) brain.combat.fireAtPoint(aim);
                        else hold(aim);
                    }
                } else { // 一樓組：到門外待命，高處手就位（或等太久）一起進
                    if (squad.playGo == 0 && (age > 160 || high == null)) squad.playGo = now;
                    if (rushing(squad)) push(goal, index);
                    else if (dist > 18) brain.walkTo(goal, 16);
                    else hold(aim);
                }
            }
            case PINCER -> {
                int per = AiConfig.groupSize();
                boolean big = mates.size() > AiConfig.bigSquad();
                if (big && index >= per * 3) { // 大編制：多的人留二線架槍，不擠同一條路
                    if (dist > 40) brain.walkTo(goal, 36);
                    else hold(aim);
                } else if (!big && TeamTactics.role(self) != null ? TeamTactics.role(self) != TeamTactics.Role.FLANKER
                    : index < (big ? per : Math.max(1, mates.size() / 2))) { // 牽制組：壓到 28 格內架著打
                    if (dist > 28) brain.walkTo(goal, 26);
                    else if (age % 30 < 10) brain.combat.fireAtPoint(aim);
                    else hold(aim);
                } else { // 包抄組：先到側翼，再切進去
                    Vec3 dir = goal.subtract(squad.playFrom).multiply(1, 0, 1).normalize();
                    double side = big ? (index / per == 1 ? 30 : -30) : index % 2 == 0 ? 30 : -30;
                    if (big) side += (index % per - 1.5) * 3; // 同一路也左右錯開
                    Vec3 flank = brain.zoneClamp(goal.add(-dir.z * side, 0, dir.x * side));
                    if (age < 160 && flank.distanceToSqr(self.position()) > 8 * 8) brain.travelFlat(flank, 5);
                    else push(goal, index);
                }
            }
            case BREACH -> {
                if (squad.playGo > 0) {
                    if (now >= squad.playGo) {
                        if (windowing) {
                            // 破窗中不換手
                        } else if (dist <= 10 && self.getInventory().getItem(HotbarRules.PISTOL).is(GunCompat.MELEE)) {
                            brain.select(HotbarRules.PISTOL, AiBrain.Prio.COMBAT);
                        } else {
                            brain.select(gun, AiBrain.Prio.COMBAT);
                        }
                        push(goal, index);
                    } else {
                        waitSide(squad, goal, index, aim);
                    }
                } else if (index == thrower(mates) && (brain.combat.startThrow(AiItems.FLASH, goal)
                    || brain.combat.startThrow(AiItems.EXPLOSIVES, goal) || brain.combat.startThrow(AiItems.FIRE, goal))) {
                    squad.playGo = now + 50; // 出手到生效，之後一起衝
                } else if (dist < 3.5) { // 等投擲的人，保持安全距離
                    Vec3 away = self.position().subtract(goal).multiply(1, 0, 1).normalize();
                    brain.walkTo(brain.zoneClamp(self.position().add(away.scale(6))), 2);
                } else if (index == thrower(mates) && dist > 22) {
                    brain.walkTo(goal, 18);
                } else {
                    waitSide(squad, goal, index, aim);
                    if (age > 140) squad.playGo = now; // 丟不出來就直接上
                }
            }
            case SMOKE -> {
                if (squad.playGo > 0) {
                    if (now >= squad.playGo) push(goal, index);
                    else hold(aim);
                } else if (brain.combat.startThrow(AiItems.SMOKE, self.position().lerp(goal, 0.55))) {
                    squad.playGo = now + 50;
                } else {
                    hold(aim);
                    if (age > 100) squad.playGo = now;
                }
            }
        }
        return true;
    }

    /** 隊裡第一位身上有投擲物的人負責丟。 */
    private int thrower(List<AiPlayer> mates) {
        for (int i = 0; i < mates.size(); i++) {
            AiPlayer m = mates.get(i);
            if (AiItems.findThrowable(m, AiItems.FLASH) >= 0 || AiItems.findThrowable(m, AiItems.EXPLOSIVES) >= 0
                || AiItems.findThrowable(m, AiItems.FIRE) >= 0) return i;
        }
        return 0;
    }

    /** 等待突入：在目標外幾格、左右錯開側身等。 */
    private void waitSide(TeamBlackboard squad, Vec3 goal, int index, Vec3 aim) {
        Vec3 back = squad.playFrom.subtract(goal).multiply(1, 0, 1).normalize();
        Vec3 side = new Vec3(-back.z, 0, back.x).scale((index % 2 == 0 ? 1 : -1) * (1.5 + index / 2));
        Vec3 at = brain.zoneClamp(goal.add(back.scale(5)).add(side));
        if (at.distanceToSqr(self.position()) > 2.5 * 2.5 && !brain.nav.failed()) brain.travelFlat(at, 1.5);
        else hold(aim);
    }

    private void hold(Vec3 aim) {
        brain.move = Vec3.ZERO;
        brain.holdStill();
        brain.lookAt(aim);
    }

    private void push(Vec3 goal, int index) {
        if (index % 2 == 1 && enterByWindow(goal)) return;
        if (brain.walkTo(goal, 3) || brain.nav.failed()) end(TeamBlackboard.of(self.getUUID()));
    }

    /** 屋內目標、正門被架住（隊友剛挨打）：找側面一樓玻璃窗，貼到 2 格邊揮刀破窗邊跳進去。 */
    private boolean enterByWindow(Vec3 goal) {
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        if (self.serverLevel().canSeeSky(BlockPos.containing(goal).above()) || !self.getInventory().getItem(HotbarRules.PISTOL).is(GunCompat.MELEE)
            || self.position().distanceToSqr(goal) > 30 * 30) return false;
        // 正門被架住（隊友挨打）或已經有隊友佔著正門：走側面的窗
        double mine = self.position().distanceTo(goal);
        if (TeamBlackboard.mates(self).stream().noneMatch(m -> m.hitWithin(80)
            || (m != self && m.position().distanceTo(goal) < Math.min(7, mine)))) return false;
        if (windowFor != squad.playStart) {
            windowFor = squad.playStart;
            findWindow(goal);
        }
        Vec3 at = window;
        BlockPos pane = glass;
        if (at == null || pane == null || brain.nav.failed()) return false;
        if (self.serverLevel().getBlockState(pane).isAir()) { // 破了：跳進去
            if (self.position().distanceToSqr(Vec3.atCenterOf(pane)) < 0.8) {
                window = null;
                return false;
            }
            brain.move = Vec3.atBottomCenterOf(pane).subtract(self.position()).multiply(1, 0, 1).normalize();
            brain.jump = true;
        } else if (self.getEyePosition().distanceToSqr(Vec3.atCenterOf(pane)) <= 2.5 * 2.5) {
            brain.breakGlass(pane);
            brain.jump = true;
        } else {
            brain.walkTo(at, 0.8);
        }
        windowUntil = brain.now + 10;
        brain.micro.note("破窗突入");
        return true;
    }

    /** 目標周圍 6 格、一樓高度、外側站得住的玻璃（挑離正面進攻路線最偏的）。 */
    private void findWindow(Vec3 goal) {
        window = null;
        glass = null;
        var level = self.serverLevel();
        Vec3 front = self.position().subtract(goal).multiply(1, 0, 1).normalize();
        double best = Double.MAX_VALUE;
        BlockPos center = BlockPos.containing(goal);
        for (BlockPos p : BlockPos.betweenClosed(center.offset(-6, 0, -6), center.offset(6, 2, 6))) {
            if (!level.isLoaded(p) || level.getBlockState(p).getSoundType() != SoundType.GLASS) continue;
            Vec3 out = Vec3.atCenterOf(p).subtract(goal).multiply(1, 0, 1).normalize();
            BlockPos stand = AiNavigator.standPos(level, p.getX() + 0.5 + out.x * 1.3, p.getY() - 1, p.getZ() + 0.5 + out.z * 1.3);
            if (stand == null || Math.abs(stand.getY() - p.getY()) > 2 || !level.canSeeSky(stand.above())) continue; // 只找站在屋外的窗
            Vec3 at = Vec3.atBottomCenterOf(stand);
            double score = Math.abs(out.dot(front)) * 10 + at.distanceTo(self.position());
            if (score < best && brain.zoneSafe(at)) {
                best = score;
                window = at;
                glass = p.immutable();
            }
        }
    }

    /** 回傳 false = 高點還沒掃完，下一 tick 再決定。 */
    private boolean choose(TeamBlackboard squad, List<AiPlayer> mates, Vec3 enemy) {
        Vec3 high = highSpot(enemy);
        if (high == null && highRunning) return false;
        boolean smoke = false, ordnance = false;
        for (AiPlayer m : mates) {
            if (AiItems.findThrowable(m, AiItems.SMOKE) >= 0) smoke = true;
            if (AiItems.findThrowable(m, AiItems.EXPLOSIVES) >= 0 || AiItems.findThrowable(m, AiItems.FLASH) >= 0
                || AiItems.findThrowable(m, AiItems.FIRE) >= 0) ordnance = true;
        }
        boolean indoor = !self.serverLevel().canSeeSky(BlockPos.containing(enemy).above());
        boolean open = self.serverLevel().canSeeSky(BlockPos.containing(self.position().lerp(enemy, 0.5)).above(2));
        // 依地形篩出能用的打法，再按設定權重抽一個
        int breach = indoor && ordnance ? AiConfig.breachWeight() : 0;
        int wall = smoke && open ? AiConfig.smokeWallWeight() : 0;
        int vertical = high != null ? AiConfig.verticalWeight() : 0;
        int total = breach + wall + vertical;
        Play pick = Play.PINCER;
        if (total > 0) {
            int roll = self.getRandom().nextInt(total);
            pick = roll < breach ? Play.BREACH : roll < breach + wall ? Play.SMOKE : Play.VERTICAL;
        }
        squad.play = pick;
        squad.playTarget = enemy;
        squad.playFrom = self.position();
        squad.playHigh = high;
        squad.playStart = brain.now;
        squad.playUntil = brain.now + DURATION;
        squad.playGo = 0;
        return true;
    }

    /** 目標附近比他高 3 格以上、看得到他的站位（2 樓、屋頂、鄰近高點）。 */
    @Nullable
    private Vec3 highSpot(Vec3 enemy) {
        long now = brain.now;
        if (!highRunning || highAround.distanceToSqr(enemy) > 4 * 4 || now - highStep > 10) {
            highRunning = true;
            highAround = enemy;
            highNext = 0;
        }
        highStep = now;
        int[] ups = { 4, 7 }, radii = { 6, 11, 16 };
        while (highNext < ups.length * radii.length * 8) {
            if (!brain.rays.available(now)) return null; // 射線用完：下一 tick 繼續
            int n = highNext++;
            int up = ups[n / 24], radius = radii[n / 8 % 3];
            double a = (n % 8) * Math.PI / 4;
            BlockPos p = AiNavigator.standPos(self.serverLevel(), highAround.x + Math.cos(a) * radius, highAround.y + up,
                highAround.z + Math.sin(a) * radius);
            if (p == null || p.getY() < highAround.y + 3) continue;
            Vec3 at = Vec3.atBottomCenterOf(p);
            if (!brain.zoneSafe(at) || brain.board.banned(p, now)) continue;
            brain.rays.spend(now, 1);
            if (brain.senses.canSee(at.add(0, 1.6, 0), highAround.add(0, 1.4, 0))) {
                highRunning = false;
                return at;
            }
        }
        highRunning = false;
        return null;
    }

    private void end(TeamBlackboard squad) {
        squad.play = null;
        squad.playTarget = null;
        squad.playHigh = null;
        squad.nextPlay = brain.now + COOLDOWN;
    }
}
