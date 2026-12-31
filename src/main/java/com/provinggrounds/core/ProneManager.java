package com.provinggrounds.core;

import com.provinggrounds.config.PGConfig;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.BRDowned;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.ProneSyncPacket;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.AABB;

import java.util.*;

/**
 * 檔案: ProneManager.java
 * 目的: 玩家自己按鍵趴下／站起來（伺服器端，所有模式通用，大廳也可以）。
 *   趴下 = 強制「游泳姿勢」（1 格高、移動變慢、可以照常開槍）。
 *   冷卻：趴下後要過 cooldown 秒才能站起來，站起來後也要過 cooldown 秒才能再趴下（預設 1 秒）。
 *   不能趴下：觀察者、死亡、騎乘中、倒地中、BR 飛機上／自由落體／開傘中、不在地面上。
 *   站起來：頭上要有空間，否則提示「上方空間不足」。
 *   計畫書 AH-02（兩段式起臥冷卻）：站起來要「完全接觸地面」（空中趴下後凍結、落地當 tick 才開始倒數起身冷卻）；
 *   站起來後要「姿勢真的恢復站立」才開始倒數再趴下冷卻（站穩前凍結、不能中途再趴下）。冷卻秒數沿用 prone.cooldown_seconds_v2（預設 0.5 秒＝10 tick）。
 *   計畫書 AH-01／AM（空中趴下）：站立／蹲下起跳後在空中趴下。有水平移動 → 移動方向飛撲（鎖定方向、水平 3.0x、可自由轉頭）；
 *   原地垂直起跳 → 不飛撲、空中操控 2.0x。兩者重力 2.0x，落地當 tick 結束。已趴地直接起跳不套用。
 *   玩家的移動由客戶端套用（DiveStatePacket → ClientDive），AI 由伺服器套用；玩家與 AI 都走 toggle。
 *   計畫書 AN：移動方向飛撲滯空期間由 DiveLock 鎖住開槍、開鏡與非投擲道具（查 isMidairDiving）。
 *   上述狀態出現時（例如被擊倒、搭上飛機）自動解除趴下。
 *   趴下名單有變動就廣播給所有玩家（ProneSyncPacket），各客戶端自己套用姿勢與放慢動畫。
 * 執行者：伺服器（WorldEvents 每 tick 呼叫 tick()；客戶端按鍵經 ProneTogglePacket 呼叫 toggle()）。
 */
public final class ProneManager {

    private static final Set<UUID> PRONE = new HashSet<>();
    /** 趴下後最早可站起來的時間（遊戲刻）；趴下時從空中進入則在 AIR_PRONE 內凍結，落地當 tick 才設定。 */
    private static final Map<UUID, Long> STAND_AT = new HashMap<>();
    /** 在空中進入趴下、還沒落地的人（起身冷卻凍結中）。 */
    private static final Set<UUID> AIR_PRONE = new HashSet<>();
    /** 已觸發站起、姿勢還沒恢復站立的人 → 站穩前不能再趴下（值＝開始等待的遊戲刻，逾時保險）。 */
    private static final Map<UUID, Long> STANDING_UP = new HashMap<>();
    /** 完全站起後最早可再趴下的時間（遊戲刻）。 */
    private static final Map<UUID, Long> REPRONE_AT = new HashMap<>();
    /** 上一次在地面時是不是趴著（已趴地直接起跳不算飛撲）。 */
    private static final Set<UUID> GROUND_PRONE = new HashSet<>();
    /** 空中趴下中（計畫書 AM）：dive＝移動方向飛撲，否則原地跳趴；兩者都有 2.0x 重力。 */
    private record Air(boolean dive, net.minecraft.world.phys.Vec3 dir, double base) {}
    private static final Map<UUID, Air> DIVING = new java.util.concurrent.ConcurrentHashMap<>(); // AN：近戰封包會在網路執行緒查詢
    /** AI 指定的移動方向（轉角橫向拉出、撤退飛撲），到指定遊戲刻前有效。 */
    private static final Map<UUID, Map.Entry<net.minecraft.world.phys.Vec3, Long>> INTENT = new HashMap<>();
    /** 基準水平速度的上下限（格／tick：步行～衝刺跳）。 */
    private static final double BASE_MIN = 0.2158, BASE_MAX = 0.40;

    /** 客戶端回報的移動資訊（玩家移動以客戶端為準，伺服器端的玩家速度不可靠）。 */
    public record MoveHint(boolean moving, double dx, double dz, double speed) {}
    /** AI 穿孔洞跳趴（AE-04）不當飛撲：到這個遊戲刻前不觸發。 */
    private static final Map<UUID, Long> NO_DIVE_UNTIL = new HashMap<>();
    private static boolean dirty;
    /** 最後一次廣播出去的飛撲滯空名單（第三人稱姿勢用）。 */
    private static final java.util.Set<UUID> syncedDiving = new java.util.HashSet<>();

    private ProneManager() {}

    public static boolean isProne(UUID id) { return PRONE.contains(id); }

    /** 計畫書 AM-01 的移動方向飛撲滯空中（原地跳趴不算）。落地當下就回傳 false。伺服器端查詢；客戶端請問 DiveLock。 */
    public static boolean isMidairDiving(net.minecraft.world.entity.player.Player p) {
        Air air = DIVING.get(p.getUUID());
        return air != null && air.dive() && DiveLock.airborne(p);
    }

    /** 計畫書 AP-09：飛撲中的人已經碰地、這一 tick 還沒結算（伺服器端）。 */
    static boolean divePendingLanding(net.minecraft.world.entity.player.Player p) {
        Air air = DIVING.get(p.getUUID());
        return air != null && air.dive() && p.onGround();
    }

    public static int cooldownTicks() {
        return (int) Math.round(PGConfig.SERVER.proneCooldownSeconds.get() * 20);
    }

    /** 玩家按下趴下鍵。 */
    public static void toggle(ServerPlayer p) { toggle(p, false); }

    /**
     * toCrouch＝趴著按蹲下鍵（AJ-02）：沒趴著就忽略（蹲下鍵絕不會讓人趴下）；
     * 照 AH-02 起身冷卻校驗，頭頂要有蹲下姿態（1.5 格）的淨空，通過後解除趴下，之後蹲下鍵還按著就是蹲下姿態。
     */
    public static void toggle(ServerPlayer p, boolean toCrouch) { toggle(p, toCrouch, null); }

    public static void toggle(ServerPlayer p, boolean toCrouch, @javax.annotation.Nullable MoveHint hint) {
        if (!PGConfig.SERVER.proneEnabled.get()) return;
        if (toCrouch && !PRONE.contains(p.getUUID())) return;
        if (com.provinggrounds.special.ActionLock.lagged(p)) return;
        if (com.provinggrounds.special.ActionLock.sleepy(p)) {
            actionBar(p, "眼皮太重，爬不起來");
            return;
        }
        long now = p.level().getGameTime();
        UUID id = p.getUUID();
        boolean creative = p.isCreative(); // 創造模式：不受「落地才能站起」與起身／再趴下冷卻限制（方便測試身法）
        if (PRONE.contains(id)) {
            // AH-02 第一段：沒完全接觸地面（空中）不能站起；落地後要等起身冷卻
            if (!creative && (!(p.onGround() || p.isInWater() || p.onClimbable()) || AIR_PRONE.contains(id))) {
                actionBar(p, "落地後才能站起來");
                return;
            }
            Long standAt = STAND_AT.get(id);
            if (!creative && standAt != null && now < standAt) {
                actionBar(p, "動作冷卻中…");
                return;
            }
            if (!(toCrouch ? hasRoomFor(p, Pose.CROUCHING) : hasRoomToStand(p))) {
                actionBar(p, toCrouch ? "上方空間不足，無法切換為蹲下" : "上方空間不足，無法站起來");
                return;
            }
            PRONE.remove(id);
            DIVING.remove(id);
            STAND_AT.remove(id);
            AIR_PRONE.remove(id);
            p.setForcedPose(null);
            if (creative) {
                STANDING_UP.remove(id);
            } else {
                STANDING_UP.put(id, now); // AH-02 第二段：站穩前凍結再趴下冷卻
            }
            REPRONE_AT.remove(id);
        } else {
            // AH-02 第二段：還沒完全站起來、或再趴下冷卻沒過 → 不能趴下（地面或空中都一樣）
            Long rp = REPRONE_AT.get(id);
            if (!creative && (STANDING_UP.containsKey(id) || (rp != null && now < rp))) {
                actionBar(p, "動作冷卻中…");
                return;
            }
            String why = cannotProne(p);
            if (why != null) {
                actionBar(p, why);
                return;
            }
            boolean inAir = !p.onGround() && !p.isInWater() && !p.onClimbable();
            PRONE.add(id);
            p.setForcedPose(Pose.SWIMMING);
            p.setSprinting(false);
            if (inAir) {
                if (!creative) {
                    AIR_PRONE.add(id);          // 落地當 tick 才開始倒數起身冷卻
                    STAND_AT.put(id, now + cooldownTicks()); // 0.89.5：起身冷卻從趴下（飛撲）那刻起算，空中時間也計入；站起還要等落地
                }
                tryStartDive(p, now, hint);
            } else if (!creative) {
                STAND_AT.put(id, now + cooldownTicks());
            }
        }
        dirty = true;
    }

    /** AT-02：攀爬完成時依牆頂淨空（1.0 ～ <1.5 格）直接切換為趴下姿態，且不附加額外起身冷卻懲罰。 */
    public static void enterProneNoPenalty(ServerPlayer p) {
        if (cannotProne(p) != null) return;
        enterProneForClimb(p);
    }

    /** 翻越進 1 格高空間：身法進行中就要先趴下，所以不套「身法中不可趴下」的限制。 */
    public static void enterProneForClimb(ServerPlayer p) {
        if (!PGConfig.SERVER.proneEnabled.get()) return;
        if (p.isSpectator() || !p.isAlive() || p.isPassenger() || BRDowned.isDowned(p)) return;
        UUID id = p.getUUID();
        AIR_PRONE.remove(id);
        DIVING.remove(id);
        STANDING_UP.remove(id);
        REPRONE_AT.remove(id);
        STAND_AT.remove(id);
        GROUND_PRONE.add(id);
        PRONE.add(id);
        p.setForcedPose(Pose.SWIMMING);
        p.setPose(Pose.SWIMMING);
        p.setSprinting(false);
        dirty = true;
    }

    /** AH-02：現在能不能按趴下（不在趴下、站穩了、再趴下冷卻歸零）。AI 轉角拉出降級判斷用。 */
    public static boolean canProneNow(ServerPlayer p) {
        UUID id = p.getUUID();
        if (!PGConfig.SERVER.proneEnabled.get() || PRONE.contains(id) || STANDING_UP.containsKey(id)) return false;
        Long rp = REPRONE_AT.get(id);
        return (rp == null || p.level().getGameTime() >= rp) && cannotProne(p) == null;
    }

    /** AE-04：AI 穿孔洞時的跳趴不要當成空中飛撲。 */
    public static void suppressDive(UUID id, long untilTick) { NO_DIVE_UNTIL.put(id, untilTick); }

    /** AI 下一次空中趴下要用的移動方向（水平單位向量），20 tick 內有效。 */
    public static void setMoveIntent(ServerPlayer p, net.minecraft.world.phys.Vec3 dir) {
        INTENT.put(p.getUUID(), Map.entry(dir, p.level().getGameTime() + 20));
    }

    /**
     * 計畫書 AM：站立／蹲下起跳、空中切換趴下。有水平移動 → 移動方向飛撲（鎖定方向、水平 3.0x）；
     * 原地垂直起跳 → 非飛撲空中趴下（空中操控 2.0x）。兩者都套 2.0x 重力直到落地。
     */
    private static void tryStartDive(ServerPlayer p, long now, @javax.annotation.Nullable MoveHint hint) {
        UUID id = p.getUUID();
        if (GROUND_PRONE.contains(id)) return;                        // 趴著直接起跳
        if (com.provinggrounds.special.SpecialHooks.scaleOf(p) != 1f) return; // 巨大化／縮小化不能飛撲
        Long no = NO_DIVE_UNTIL.get(id);
        if (no != null && now <= no) return;                          // AE-04 穿孔洞：完全不套
        if (p.isFallFlying() || p.getAbilities().flying || p.onClimbable() || p.isInWater() || p.isPassenger()) return;
        boolean ai = p instanceof com.provinggrounds.modes.br.ai.AiPlayer;
        boolean moving = false;
        net.minecraft.world.phys.Vec3 dir = net.minecraft.world.phys.Vec3.ZERO;
        double speed = 0;
        if (ai) {
            net.minecraft.world.phys.Vec3 v = p.getDeltaMovement();
            double h = Math.hypot(v.x, v.z);
            var want = INTENT.remove(id);
            if (want != null && now <= want.getValue()) {
                moving = true;
                dir = want.getKey();
                speed = h;
            } else if (h > 0.05) {
                moving = true;
                dir = new net.minecraft.world.phys.Vec3(v.x / h, 0, v.z / h);
                speed = h;
            }
        } else if (hint != null && hint.moving()) {
            double len = Math.hypot(hint.dx(), hint.dz());
            if (len > 0.01 && Double.isFinite(len) && Double.isFinite(hint.speed())) {
                moving = true;
                dir = new net.minecraft.world.phys.Vec3(hint.dx() / len, 0, hint.dz() / len);
                speed = hint.speed();
            }
        }
        Air air = new Air(moving, dir, Math.max(BASE_MIN, Math.min(BASE_MAX, speed)));
        DIVING.put(id, air);
        if (moving) { // AT-04/05：進入飛撲時結束蹬牆跳殘留、收鏡、取消換彈、中斷非投擲道具讀條
            WallClimb.onEnterDiveServer(p);
            com.provinggrounds.compat.GunCompat.cancelGunAction(p);
            if (p.isUsingItem() && !DiveLock.throwable(p.getUseItem())) p.stopUsingItem();
        }
        if (!ai) {
            PGNetwork.sendTo(p, new com.provinggrounds.network.DiveStatePacket(true, air.dive(), dir.x, dir.z, air.base()));
        }
    }

    /** AI（伺服器端移動）逐 tick 套用；玩家由客戶端 ClientDive 套用同一套公式。 */
    private static void applyAirPhysics(ServerPlayer p, Air air) {
        net.minecraft.world.phys.Vec3 v = p.getDeltaMovement();
        double y = v.y - WallMovementMath.TACTICAL_EXTRA_GRAVITY; // AT-05：1.5x 重力（-0.12 blocks/tick²）
        if (air.dive()) {
            double s = WallMovementMath.DIVE_HORIZ_SPEED;
            p.setDeltaMovement(DiveLock.capHorizontal(new net.minecraft.world.phys.Vec3(air.dir().x * s, y, air.dir().z * s)));
        } else {
            double sin = Math.sin(Math.toRadians(p.getYRot())), cos = Math.cos(Math.toRadians(p.getYRot()));
            double x = p.xxa * cos - p.zza * sin, z = p.zza * cos + p.xxa * sin;
            p.setDeltaMovement(v.x + x * 0.02, y, v.z + z * 0.02); // 空中操控 2.0x
        }
    }

    /** 對局結束、死亡、重生、切模式、換附身：同一 tick 清空飛撲旗標與全部冷卻。 */
    private static void forget(UUID id) {
        STAND_AT.remove(id); AIR_PRONE.remove(id); STANDING_UP.remove(id); REPRONE_AT.remove(id);
        GROUND_PRONE.remove(id); DIVING.remove(id); NO_DIVE_UNTIL.remove(id); INTENT.remove(id);
    }

    /** 重生、跳傘落地：清掉飛撲紀錄與冷卻，並一律通知客戶端重設飛撲旗標（不動趴下姿勢）。 */
    public static void resetDive(ServerPlayer p) {
        if (!(p instanceof com.provinggrounds.modes.br.ai.AiPlayer)) {
            PGNetwork.sendTo(p, new com.provinggrounds.network.DiveStatePacket(false, false, 0, 0, 0));
        }
        forget(p.getUUID());
    }

    /** 偵錯用：這個玩家目前是否還有飛撲紀錄、是否是飛撲、是否趴著。 */
    public static String debugState(UUID id) {
        Air air = DIVING.get(id);
        return "DIVING=" + (air != null) + (air != null ? "(dive=" + air.dive() + ")" : "") + " prone=" + PRONE.contains(id);
    }

    /** 立刻解除趴下（遊戲開始／結束還原時用）；不動姿勢以外的東西。 */
    public static void clear(ServerPlayer p) {
        if (DIVING.containsKey(p.getUUID()) && !(p instanceof com.provinggrounds.modes.br.ai.AiPlayer)) {
            PGNetwork.sendTo(p, new com.provinggrounds.network.DiveStatePacket(false, false, 0, 0, 0));
        }
        forget(p.getUUID());
        if (PRONE.remove(p.getUUID())) {
            if (!BRDowned.isDowned(p)) p.setForcedPose(null);
            dirty = true;
        }
    }

    public static void onLogout(ServerPlayer p) {
        if (PRONE.remove(p.getUUID())) dirty = true;
        forget(p.getUUID());
        Footsteps.clearServerPlayer(p.getUUID());
    }

    /** 新登入的玩家要知道誰正在趴著。 */
    public static void onLogin(ServerPlayer p) {
        PGNetwork.sendTo(p, new ProneSyncPacket(syncList(), List.copyOf(syncedDiving)));
    }

    /** 團隊模式倒地有變（計畫書 7 E）：下一 tick 重新同步趴下名單。 */
    public static void markDirty() { dirty = true; }

    /** 同步給客戶端的趴下名單：自己趴下的人＋團隊模式倒地的人＋GO TO SLEEP 的人。 */
    private static List<UUID> syncList() {
        List<UUID> out = new ArrayList<>(PRONE);
        for (UUID id : com.provinggrounds.modes.arena.ArenaManager.downedIds()) if (!out.contains(id)) out.add(id);
        for (UUID id : com.provinggrounds.special.PrankSpecials.sleepers()) if (!out.contains(id)) out.add(id);
        return out;
    }

    public static void tick(MinecraftServer server) {
        long now = server.overworld().getGameTime();
        // 站起來之後：姿勢真的恢復站立（不是游泳／爬行）才開始倒數再趴下冷卻；逾時 3 秒保險放行
        for (Map.Entry<UUID, Long> en : new ArrayList<>(STANDING_UP.entrySet())) {
            ServerPlayer sp = server.getPlayerList().getPlayer(en.getKey());
            if (sp == null || !sp.isAlive() || sp.isSpectator()) { forget(en.getKey()); continue; }
            Pose po = sp.getPose();
            if (po == Pose.STANDING || po == Pose.CROUCHING || now - en.getValue() > 60) {
                STANDING_UP.remove(en.getKey());
                REPRONE_AT.put(en.getKey(), now + cooldownTicks());
            }
        }
        // 每 tick 追蹤：在地面時是不是趴著（起跳判斷）、空中趴下後落地的瞬間開始起身冷卻、飛撲維持與終止
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            UUID sid = sp.getUUID();
            if (!sp.isAlive() || sp.isSpectator()) { if (hasState(sid)) forget(sid); continue; }
            boolean grounded = sp.onGround() || sp.isInWater() || sp.onClimbable() || sp.isPassenger();
            if (grounded) {
                if (PRONE.contains(sid)) GROUND_PRONE.add(sid); else GROUND_PRONE.remove(sid);
                AIR_PRONE.remove(sid); // 0.89.5：落地不重算冷卻（已從飛撲時開始算）；落地且冷卻到才能站起
            }
            Air air = DIVING.get(sid);
            if (air != null) {
                if (grounded || !PRONE.contains(sid) || sp.isFallFlying()) {
                    if (air.dive() && sp.onGround()) {
                        Footsteps.playLanding(sp, true);
                        DiveLock.startLandCooldown(sp); // AP-09：碰地後 2 tick 不能用武器
                    }
                    DIVING.remove(sid); // 落地當 tick 立刻結束（客戶端自己也在落地當 tick 停）
                } else if (sp instanceof com.provinggrounds.modes.br.ai.AiPlayer) {
                    applyAirPhysics(sp, air);
                }
            }
        }
        for (UUID id : new ArrayList<>(PRONE)) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null) { PRONE.remove(id); dirty = true; continue; }
            if (BRDowned.isDowned(p)) { PRONE.remove(id); dirty = true; continue; } // 倒地姿勢由 BR 接手
            if (p.isSpectator() || !p.isAlive() || p.isPassenger() || BattleRoyaleMode.get().isAirborne(id)) {
                PRONE.remove(id);
                p.setForcedPose(null);
                dirty = true;
                continue;
            }
            if (p.getForcedPose() != Pose.SWIMMING) p.setForcedPose(Pose.SWIMMING); // 被其他程式還原時補回來
            if (!p.isInWater()) {
                p.yBodyRot = p.getYRot();
                p.yBodyRotO = p.yRotO;
                if (p.isShiftKeyDown()) p.setShiftKeyDown(false);
                Footsteps.setQuiet(id, false);
            }
        }
        java.util.Set<UUID> diving = new java.util.HashSet<>();
        for (Map.Entry<UUID, Air> en : DIVING.entrySet()) {
            if (en.getValue().dive() && PRONE.contains(en.getKey())) diving.add(en.getKey());
        }
        if (!diving.equals(syncedDiving)) {
            syncedDiving.clear();
            syncedDiving.addAll(diving);
            dirty = true;
        }
        if (dirty) {
            dirty = false;
            PGNetwork.sendToAll(new ProneSyncPacket(syncList(), List.copyOf(syncedDiving)));
        }
    }

    private static boolean hasState(UUID id) {
        return STAND_AT.containsKey(id) || AIR_PRONE.contains(id) || STANDING_UP.containsKey(id) || REPRONE_AT.containsKey(id)
            || GROUND_PRONE.contains(id) || DIVING.containsKey(id) || NO_DIVE_UNTIL.containsKey(id);
    }

    private static String cannotProne(ServerPlayer p) {
        if (p.isSpectator() || !p.isAlive()) return "現在不能趴下";
        if (BRDowned.isDowned(p)) return "倒地中不能趴下";
        if (p.isPassenger()) return "騎乘中不能趴下";
        if (WallClimb.isClimbing(p)) return "現在不能趴下"; // 計畫書 AT：窺探／攀爬／貼牆滑行中不可趴下
        if (BattleRoyaleMode.get().isAirborne(p.getUUID())) return "跳傘中不能趴下";
        return null; // 計畫書 10：空中也可以直接趴下
    }

    /** 站起來的話會不會卡進方塊。 */
    private static boolean hasRoomToStand(ServerPlayer p) { return hasRoomFor(p, Pose.STANDING); }

    private static boolean hasRoomFor(ServerPlayer p, Pose pose) {
        AABB box = p.getDimensions(pose).makeBoundingBox(p.position()).deflate(1.0E-7);
        return p.level().noCollision(p, box);
    }

    private static void actionBar(ServerPlayer p, String msg) {
        p.displayClientMessage(Component.literal(msg).withStyle(ChatFormatting.GRAY), true);
    }
}
