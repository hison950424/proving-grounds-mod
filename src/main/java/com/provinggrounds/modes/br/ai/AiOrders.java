package com.provinggrounds.modes.br.ai;

import com.provinggrounds.modes.arena.ArenaMode;
import com.provinggrounds.modes.arena.CommandControl;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * 檔案: AiOrders.java
 * 目的: 團隊死鬥、佔點裡 AI 執行真人指揮官的指令（第 14 批；指令內容與控制權在 modes/arena/CommandControl）。
 *   指令是「建議」：這裡只是一個目標（AiBrain.goals 的第一項，只在團隊模式），戰術層的保命、打藥、交戰、躲雷、扶人、投擲
 *   都排在目標前面，所以 AI 交戰中或緊急時自然自己決定，事情做完才回來繼續聽令。
 *   - 跟我：靠近指揮官，站著時面向指揮官看的方向。
 *   - 守這裡：走到指定點守住，視線在指揮官下令時看的方向左右掃視。
 *   - 進攻這裡：走到指定點，到了守 8 秒後恢復自由行動。
 *   - 撤退集合：走到指定點集合守住（同隊 AI 依編號散開站，不疊在一起）。
 *   - 投擲物丟這裡：丟一顆投擲物到指定點，丟完恢復自由行動；做不到（沒投擲物、太近、太遠、有隊友在落點）就回報原因。
 *   - 自由行動：清掉指令（由 CommandControl 處理，這裡看不到）。
 *   不讀敵人座標；指定點是真人準心指的位置，不是敵人情報。走不到、站不上去、敵方重生區（團隊死鬥會被處罰）都回報後放棄。
 * 執行者：伺服器（AiBrain 的目標清單呼叫）。
 */
final class AiOrders {

    private final AiBrain brain;
    private final AiPlayer self;

    /** 目前處理到的指令（下令時的 tick）；不同就是新指令。 */
    private long seenTick = -1;
    private long startedAt;
    /** 進攻、守、撤退：第一次走到指定點的時間（-1 還沒到）。 */
    private long arrivedAt = -1;
    @Nullable private Vec3 spot;
    @Nullable private Vec3 followGoal;

    /** 走到指定點最久等多久（60 秒）、進攻到了之後守多久（8 秒）。 */
    private static final int TIMEOUT_TICKS = 1200, ATTACK_HOLD_TICKS = 160;

    AiOrders(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    /** 有一道還沒處理過的新指令：戰略層的鎖定要放掉，這 tick 就照新指令做。 */
    boolean pending() {
        CommandControl.Order o = CommandControl.orderOf(self.getUUID());
        return o != null && o.tick() != seenTick;
    }

    /** 回傳 true＝這 tick 在做指令。 */
    boolean tick() {
        CommandControl.Order o = CommandControl.orderOf(self.getUUID());
        if (o == null) {
            seenTick = -1;
            return false;
        }
        if (!AiMatch.isAliveParticipant(self.getUUID()) || AiMatch.isDowned(self.getUUID())) return false;
        if (o.tick() != seenTick) { // 新指令：重新開始
            seenTick = o.tick();
            startedAt = brain.now;
            arrivedAt = -1;
            spot = null;
            followGoal = null;
        }
        return switch (o.type()) {
            case FOLLOW -> follow(o);
            case HOLD, ATTACK, RETREAT -> moveAndHold(o);
            case THROW -> throwAt(o);
            case FREE -> false;
        };
    }

    // ── 跟我 ─────────────────────────────────────────────────────────────────

    private boolean follow(CommandControl.Order o) {
        Player c = self.serverLevel().getPlayerByUUID(o.commander());
        if (c == null || !c.isAlive() || c.isSpectator()) return false; // 指揮官暫時不在：先自己行動
        double flat = Math.hypot(c.getX() - self.getX(), c.getZ() - self.getZ());
        brain.state = "跟隨指揮官";
        if (flat > 6 || Math.abs(c.getY() - self.getY()) > 4) {
            // 指揮官走遠了才重新定目標（每次都重定會一直重算路線）
            if (followGoal == null || followGoal.distanceToSqr(c.position()) > 9 || flat > 14) followGoal = c.position();
            brain.travelFlat(followGoal, 4);
        } else {
            followGoal = null;
            brain.holdStill();
            brain.look(c.getYRot(), 4f); // 朝指揮官看的方向警戒
        }
        return true;
    }

    // ── 守這裡／進攻這裡／撤退集合 ───────────────────────────────────────────

    private boolean moveAndHold(CommandControl.Order o) {
        Vec3 point = o.point();
        if (point == null) return giveUp(o, "指令沒有位置");
        if (spot == null) {
            spot = pickSpot(o, point);
            if (spot == null) return giveUp(o, "指定的位置站不上去");
        }
        ArenaMode mode = AiMatch.arenaMode();
        if (mode != null && mode.punishesCamp(mode.sideOf(self.getUUID()), spot)) return giveUp(o, "那裡是敵方重生區，過去會被處罰");
        if (brain.board.banned(BlockPos.containing(spot), brain.now)) return giveUp(o, "走不到指定的位置");
        if (arrivedAt < 0 && brain.now - startedAt > TIMEOUT_TICKS) return giveUp(o, "走了很久還是到不了指定的位置");

        double flat = Math.hypot(spot.x - self.getX(), spot.z - self.getZ());
        boolean near = flat <= 2.2 && Math.abs(spot.y - self.getY()) <= 3;
        if (arrivedAt < 0 && !near) {
            brain.state = switch (o.type()) {
                case ATTACK -> "奉命進攻";
                case RETREAT -> "奉命撤退集合";
                default -> "前往守點";
            };
            brain.travel(spot, 1.5);
            return true;
        }
        if (arrivedAt < 0) arrivedAt = brain.now;
        if (o.type() == CommandControl.Type.ATTACK && brain.now - arrivedAt > ATTACK_HOLD_TICKS) {
            CommandControl.finish(self.getUUID()); // 進攻完成，恢復自由行動
            return false;
        }
        if (flat > 4.5) { // 戰鬥或躲雷把人帶離了：走回去
            brain.state = "回到指定位置";
            brain.travel(spot, 1.5);
            return true;
        }
        brain.state = o.type() == CommandControl.Type.ATTACK ? "進攻點警戒" : o.type() == CommandControl.Type.RETREAT ? "集合警戒" : "守點";
        brain.holdStill();
        if (flat > 1.5) brain.travelFlat(spot, 1.2); // 站在點附近但站歪了：微調（走近就停）
        float sweep = (float) (35 * Math.sin(brain.now / 45.0 + self.getId()));
        brain.look(o.yaw() + sweep, 0f);
        return true;
    }

    /** 這隻 AI 站的位置：指定點附近，依自己的編號散開（撤退集合與守點多隻不疊在一起），站得住才算。 */
    @Nullable
    private Vec3 pickSpot(CommandControl.Order o, Vec3 point) {
        var level = self.serverLevel();
        boolean spread = o.type() != CommandControl.Type.ATTACK;
        if (spread) {
            double a = (self.getUUID().hashCode() & 0xFFFF) / 65536.0 * Math.PI * 2;
            double r = 1.6;
            BlockPos p = AiNavigator.standPos(level, point.x + Math.cos(a) * r, point.y, point.z + Math.sin(a) * r);
            if (p != null && Math.abs(p.getY() - point.y) <= 3) return Vec3.atBottomCenterOf(p);
        }
        BlockPos p = AiNavigator.standPos(level, point.x, point.y, point.z);
        return p == null || Math.abs(p.getY() - point.y) > 4 ? null : Vec3.atBottomCenterOf(p);
    }

    private boolean giveUp(CommandControl.Order o, String why) {
        CommandControl.report(self.getUUID(), o.type().label + "：" + why);
        CommandControl.finish(self.getUUID());
        return false;
    }

    // ── 投擲物丟這裡 ─────────────────────────────────────────────────────────

    private boolean throwAt(CommandControl.Order o) {
        Vec3 point = o.point();
        if (point == null) return giveUp(o, "指令沒有位置");
        String why = brain.combat.orderedThrow(point);
        if (why == null) {
            CommandControl.finish(self.getUUID()); // 丟出去了（接下來由投擲戰術完成動作）
            return true;
        }
        if (why.equals(AiCombat.THROW_BUSY)) return false; // 還在丟上一顆：下一輪再試，不當成失敗
        return giveUp(o, why);
    }
}
