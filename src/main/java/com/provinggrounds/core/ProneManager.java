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
 *   計畫書 AH-01（空中飛撲）：站立／蹲下起跳後在空中趴下 → 水平速度 ×2（沿當下水平移動方向，沒有速度就沿視角），維持到落地當 tick 結束；
 *   已趴地直接起跳不觸發；與其他加速取較大值（Math.max）不相乘。玩家與 AI 都走這裡（AI 也是呼叫 toggle）。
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
    /** 空中飛撲中：水平速度向量（已含 ×2）。 */
    private static final Map<UUID, net.minecraft.world.phys.Vec3> DIVING = new HashMap<>();
    /** AI 穿孔洞跳趴（AE-04）不當飛撲：到這個遊戲刻前不觸發。 */
    private static final Map<UUID, Long> NO_DIVE_UNTIL = new HashMap<>();
    private static boolean dirty;

    private ProneManager() {}

    public static boolean isProne(UUID id) { return PRONE.contains(id); }

    public static int cooldownTicks() {
        return (int) Math.round(PGConfig.SERVER.proneCooldownSeconds.get() * 20);
    }

    /** 玩家按下趴下鍵。 */
    public static void toggle(ServerPlayer p) { toggle(p, false); }

    /**
     * toCrouch＝趴著按蹲下鍵（AJ-02）：沒趴著就忽略（蹲下鍵絕不會讓人趴下）；
     * 照 AH-02 起身冷卻校驗，頭頂要有蹲下姿態（1.5 格）的淨空，通過後解除趴下，之後蹲下鍵還按著就是蹲下姿態。
     */
    public static void toggle(ServerPlayer p, boolean toCrouch) {
        if (!PGConfig.SERVER.proneEnabled.get()) return;
        if (toCrouch && !PRONE.contains(p.getUUID())) return;
        long now = p.level().getGameTime();
        UUID id = p.getUUID();
        if (PRONE.contains(id)) {
            // AH-02 第一段：沒完全接觸地面（空中）不能站起；落地後要等起身冷卻
            if (!(p.onGround() || p.isInWater() || p.onClimbable()) || AIR_PRONE.contains(id)) {
                actionBar(p, "落地後才能站起來");
                return;
            }
            Long standAt = STAND_AT.get(id);
            if (standAt != null && now < standAt) {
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
            p.setForcedPose(null);
            STANDING_UP.put(id, now); // AH-02 第二段：站穩前凍結再趴下冷卻
            REPRONE_AT.remove(id);
        } else {
            // AH-02 第二段：還沒完全站起來、或再趴下冷卻沒過 → 不能趴下（地面或空中都一樣）
            Long rp = REPRONE_AT.get(id);
            if (STANDING_UP.containsKey(id) || (rp != null && now < rp)) {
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
                AIR_PRONE.add(id);          // 落地當 tick 才開始倒數起身冷卻
                STAND_AT.put(id, Long.MAX_VALUE);
                tryStartDive(p, now);
            } else {
                STAND_AT.put(id, now + cooldownTicks());
            }
        }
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

    /** AH-01：站立／蹲下起跳、空中切換趴下 → 啟動飛撲（水平速度 ×2，沿當下水平移動方向）。 */
    private static void tryStartDive(ServerPlayer p, long now) {
        UUID id = p.getUUID();
        if (GROUND_PRONE.contains(id)) return;                        // 趴著直接起跳
        Long no = NO_DIVE_UNTIL.get(id);
        if (no != null && now <= no) return;
        if (p.isFallFlying() || p.getAbilities().flying || p.onClimbable() || p.isInWater() || p.isPassenger()) return;
        net.minecraft.world.phys.Vec3 v = p.getDeltaMovement();
        net.minecraft.world.phys.Vec3 h = new net.minecraft.world.phys.Vec3(v.x, 0, v.z);
        double speed = h.length();
        net.minecraft.world.phys.Vec3 dir;
        if (speed > 0.02) {
            dir = h.scale(1.0 / speed);
        } else {
            dir = net.minecraft.world.phys.Vec3.directionFromRotation(0, p.getYRot()); // 零向量 → 水平視角朝向
            speed = 0.1;
        }
        DIVING.put(id, dir.scale(speed * 2.0)); // +100%
        if (p instanceof com.provinggrounds.modes.br.ai.AiPlayer) com.provinggrounds.modes.br.ai.AiMatchStatsTracker.midairDive(); // AL-04
    }

    /** 對局結束、死亡、重生、切模式、換附身：同一 tick 清空飛撲旗標與全部冷卻。 */
    private static void forget(UUID id) {
        STAND_AT.remove(id); AIR_PRONE.remove(id); STANDING_UP.remove(id); REPRONE_AT.remove(id);
        GROUND_PRONE.remove(id); DIVING.remove(id); NO_DIVE_UNTIL.remove(id);
    }

    /** 立刻解除趴下（遊戲開始／結束還原時用）；不動姿勢以外的東西。 */
    public static void clear(ServerPlayer p) {
        forget(p.getUUID());
        if (PRONE.remove(p.getUUID())) {
            if (!BRDowned.isDowned(p)) p.setForcedPose(null);
            dirty = true;
        }
    }

    public static void onLogout(ServerPlayer p) {
        if (PRONE.remove(p.getUUID())) dirty = true;
        forget(p.getUUID());
    }

    /** 新登入的玩家要知道誰正在趴著。 */
    public static void onLogin(ServerPlayer p) {
        PGNetwork.sendTo(p, new ProneSyncPacket(syncList()));
    }

    /** 團隊模式倒地有變（計畫書 7 E）：下一 tick 重新同步趴下名單。 */
    public static void markDirty() { dirty = true; }

    /** 同步給客戶端的趴下名單：自己趴下的人＋團隊模式倒地的人。 */
    private static List<UUID> syncList() {
        List<UUID> out = new ArrayList<>(PRONE);
        for (UUID id : com.provinggrounds.modes.arena.ArenaManager.downedIds()) if (!out.contains(id)) out.add(id);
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
                if (AIR_PRONE.remove(sid)) STAND_AT.put(sid, now + cooldownTicks()); // 第一段：落地當 tick 才開始倒數
            }
            net.minecraft.world.phys.Vec3 dv = DIVING.get(sid);
            if (dv != null) {
                if (grounded || !PRONE.contains(sid) || sp.isFallFlying()) {
                    DIVING.remove(sid); // 落地當 tick 立刻結束，不加滑行
                } else {
                    net.minecraft.world.phys.Vec3 cur = sp.getDeltaMovement();
                    // 與其他水平加速取較大值，不相乘
                    if (Math.hypot(cur.x, cur.z) < dv.horizontalDistance() - 1.0E-4 || cur.x * dv.x + cur.z * dv.z <= 0) {
                        sp.setDeltaMovement(dv.x, cur.y, dv.z);
                        if (!(sp instanceof com.provinggrounds.modes.br.ai.AiPlayer) && sp.connection != null) {
                            sp.connection.send(new net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket(sp));
                        }
                    }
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
        if (dirty) {
            dirty = false;
            PGNetwork.sendToAll(new ProneSyncPacket(syncList()));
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
