package com.provinggrounds.modes.br.ai;

import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.arena.ArenaManager;
import com.provinggrounds.modes.arena.ArenaMode;
import com.provinggrounds.modes.br.Circle;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * 檔案: AiMatch.java
 * 目的: AI 問「現在這場比賽的狀況」的唯一入口。AI 的腦袋最早只服務大逃殺，所以以前一律直接問 BattleRoyaleMode；
 *       現在團隊死鬥、佔點（以後還有槍王之王、競技）也有 AI，所以改問這裡，由這裡轉給正在進行的那個模式。
 *       以後新模式要讓 AI 參戰：在這裡多加一個分支（參賽者、活著、倒地、扶人），再寫該模式的目標（AiArena 那一型）。
 *       大逃殺獨有的東西（圈、飛機、祭壇、復活牌）在別的模式一律回傳「沒有」。
 * 執行者：伺服器。
 */
final class AiMatch {

    enum Kind { NONE, BR, ARENA }

    private AiMatch() {}

    static Kind kind() {
        if (BattleRoyaleMode.get().isRunning()) return Kind.BR;
        return ArenaManager.isRunning() ? Kind.ARENA : Kind.NONE;
    }

    /** 目前是團隊模式（死鬥、佔點…）的比賽。 */
    static boolean arena() { return kind() == Kind.ARENA; }

    @Nullable
    static ArenaMode arenaMode() { return ArenaManager.current(); }

    /** 比賽進行中（大逃殺：飛機或落地後；團隊模式：還沒結算）。 */
    static boolean isInPlay() {
        return switch (kind()) {
            case BR -> BattleRoyaleMode.get().isInPlay();
            case ARENA -> !ArenaManager.current().isEnding();
            case NONE -> false;
        };
    }

    static boolean isParticipant(UUID id) {
        return switch (kind()) {
            case BR -> BattleRoyaleMode.get().isParticipant(id);
            case ARENA -> ArenaManager.current().isParticipant(id);
            case NONE -> false;
        };
    }

    /** 參賽者而且現在能打（大逃殺：活著；團隊模式：活著、沒旁觀，佔點還要本回合沒陣亡）。 */
    static boolean isAliveParticipant(UUID id) {
        return switch (kind()) {
            case BR -> BattleRoyaleMode.get().isAliveParticipant(id);
            case ARENA -> ArenaManager.current().isFighting(id);
            case NONE -> false;
        };
    }

    static boolean isDowned(UUID id) {
        return switch (kind()) {
            case BR -> BattleRoyaleMode.get().isDowned(id);
            case ARENA -> ArenaManager.isDowned(id);
            case NONE -> false;
        };
    }

    /** 重生保護、跳傘保護中（打不到、也不該被當目標）。 */
    static boolean isProtected(UUID id) {
        return switch (kind()) {
            case BR -> BattleRoyaleMode.get().isProtected(id);
            case ARENA -> ArenaManager.current().isProtected(id);
            case NONE -> false;
        };
    }

    /** 毒圈；只有大逃殺有。 */
    @Nullable
    static Circle circle() { return kind() == Kind.BR ? BattleRoyaleMode.get().circle() : null; }

    static double zoneDamagePerSecond() { return kind() == Kind.BR ? BattleRoyaleMode.get().zoneDamagePerSecond() : 0; }

    /** 本場識別碼：換場時小隊黑板、箱子佔用等一律清空。 */
    static long currentGameId() {
        return switch (kind()) {
            case BR -> BattleRoyaleMode.get().currentGameId();
            case ARENA -> ArenaManager.current().matchId();
            case NONE -> 0;
        };
    }

    // ── 倒地與扶人 ─────────────────────────────────────────────────────────

    @Nullable
    static UUID reviveTargetOf(UUID helper) {
        return switch (kind()) {
            case BR -> BattleRoyaleMode.get().reviveTargetOf(helper);
            case ARENA -> ArenaManager.current().downedEnabled ? ArenaManager.current().downed.reviveTargetOf(helper) : null;
            case NONE -> null;
        };
    }

    static boolean isBeingRevived(UUID id) {
        return switch (kind()) {
            case BR -> BattleRoyaleMode.get().isBeingRevived(id);
            case ARENA -> ArenaManager.current().downedEnabled && ArenaManager.current().downed.isBeingRevived(id);
            case NONE -> false;
        };
    }

    static int reviveTicksLeft(UUID downed) {
        return switch (kind()) {
            case BR -> BattleRoyaleMode.get().reviveTicksLeft(downed);
            case ARENA -> ArenaManager.current().downed.reviveTicksLeft(downed);
            case NONE -> 0;
        };
    }

    /** 急救針自救；只有大逃殺有。 */
    static boolean isSelfReviving(UUID id) { return kind() == Kind.BR && BattleRoyaleMode.get().isSelfReviving(id); }

    /** 按 F 扶人（準心要對著倒地隊友）。成功開始回傳 true。 */
    static boolean startReviveByKey(ServerPlayer helper, @Nullable Entity looked) {
        return switch (kind()) {
            case BR -> BattleRoyaleMode.get().startReviveByKey(helper, looked, false);
            case ARENA -> ArenaManager.startReviveByKey(helper, looked);
            case NONE -> false;
        };
    }

    /** 使用物品、受傷、遇險：中斷扶人（大逃殺連祭壇讀條一起）。 */
    static void interruptProgress(ServerPlayer p) {
        switch (kind()) {
            case BR -> BattleRoyaleMode.get().interruptProgress(p);
            case ARENA -> {
                if (ArenaManager.current().downedEnabled) ArenaManager.current().downed.cancelIntent(p.getUUID());
            }
            case NONE -> { }
        }
    }

    // ── 大逃殺獨有（別的模式一律沒有）──────────────────────────────────────

    static boolean isReadingAltar(UUID id) { return kind() == Kind.BR && BattleRoyaleMode.get().isReadingAltar(id); }

    static boolean isOnPlane(UUID id) { return kind() == Kind.BR && BattleRoyaleMode.get().isOnPlane(id); }

    static boolean isAirborne(UUID id) { return kind() == Kind.BR && BattleRoyaleMode.get().isAirborne(id); }
}
