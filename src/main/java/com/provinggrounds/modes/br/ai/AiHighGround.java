package com.provinggrounds.modes.br.ai;

import com.provinggrounds.compat.TaczBot;
import com.provinggrounds.data.MapRegistry;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.Backpack;
import com.provinggrounds.modes.br.Circle;
import com.provinggrounds.modes.br.HotbarRules;
import com.provinggrounds.special.SpecialType;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 檔案: AiHighGround.java
 * 目的: 裝備齊全（主武器＋備彈、二級以上防具與背包、至少 2 個醫療品）後的戰術階段：
 *       在安全區裡找屋頂、樓上窗邊、山坡等比周圍高的位置，走上去架槍監看安全區；守一陣子沒有動靜就換下一個高點。
 */
final class AiHighGround {

    private static final int HOLD_TICKS = 600;
    private static final int RADIUS = 36;
    /** 比周圍地面高幾格才算制高點。 */
    private static final double MIN_RISE = 4;

    private final AiBrain brain;
    private final AiPlayer self;
    @Nullable private Vec3 spot;
    private long arrivedAt = -1;
    private long giveUpAt;
    private long nextSearch;
    // 爬屋頂超時
    private long nearSince = -1;
    private double bestY;
    private final List<Vec3> used = new ArrayList<>();

    AiHighGround(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    /** 最後 3 個圈。 */
    static boolean finale(Circle circle) {
        return circle.started() && circle.totalStages() - circle.completedStages() <= 3;
    }

    /** 已經站上制高點守著。 */
    boolean holding() {
        return spot != null && arrivedAt >= 0 && spot.distanceToSqr(self.position()) < 6;
    }

    /** 決賽圈守高點時，毒圈一收縮就往低處敵人的進圈路線丟投擲物封路。 */
    private void lockRoute(Circle circle) {
        if (!circle.isShrinking() || !finale(circle)) return;
        double r = Math.max(0, circle.nextRadius());
        Vec3 enemy = null;
        for (AiSenses.Contact c : brain.senses.contacts.values()) {
            if (!c.rough && brain.now - c.seenTick < 200 && c.pos.y < self.getY() - 2) enemy = c.pos;
        }
        if (enemy == null) {
            for (AiHearing.Heard h : brain.hearing.recent()) {
                if (brain.now - h.tick() < 100 && h.pos().y < self.getY() - 2) enemy = h.pos();
            }
        }
        if (enemy == null) return;
        Vec3 from = new Vec3(enemy.x - circle.nextX(), 0, enemy.z - circle.nextZ());
        if (from.length() <= r) return; // 已經在下一圈裡
        Vec3 entry = new Vec3(circle.nextX(), enemy.y, circle.nextZ()).add(from.normalize().scale(r + 2));
        double dist = entry.distanceTo(self.position());
        if (dist < 8 || dist > 34) return;
        if (!brain.combat.startThrow(AiItems.FIRE, entry) && !brain.combat.startThrow(AiItems.EXPLOSIVES, entry)) {
            brain.support.useSpecial(Set.of(SpecialType.GAS_GRENADE, SpecialType.ROOT_ORB, SpecialType.FIRE_DRILL,
                SpecialType.WIND_BOMB), entry);
        }
    }

    /** 看門狗：放棄目前的制高點。 */
    void abandon() {
        if (spot != null) used.add(spot);
        spot = null;
        scan = null;
    }

    /** 裝備齊全了沒。 */
    boolean geared() {
        boolean gun = false;
        for (int slot = HotbarRules.LARGE_A; slot <= HotbarRules.LARGE_B; slot++) {
            ItemStack s = self.getInventory().getItem(slot);
            if (!AiItems.isGun(s)) continue;
            String type = AiItems.gunType(s);
            int need = switch (type) { case "shotgun" -> 12; case "sniper" -> 15; case "dmr" -> 30; case "pistol", "rpg" -> Integer.MAX_VALUE; default -> 60; };
            if (TaczBot.loaded(s) + AiItems.reserve(self, s) >= need) gun = true;
        }
        return gun && armored(EquipmentSlot.CHEST, 5) && armored(EquipmentSlot.HEAD, 2)
            && Backpack.level(self) >= 2 && AiItems.countMedical(self) >= 2;
    }

    /** 這個部位穿的是不是二級（鐵）以上。 */
    private boolean armored(EquipmentSlot slot, int defense) {
        return self.getItemBySlot(slot).getItem() instanceof ArmorItem a && a.getDefense() >= defense;
    }

    /** 正在前往或守著制高點回傳 true。 */
    boolean tick(@Nullable Circle circle) {
        long now = brain.now;
        if (spot != null && (!brain.zoneAllows(spot) || outside(circle, spot.x, spot.z) || (arrivedAt >= 0 && now - arrivedAt > HOLD_TICKS)
            || (arrivedAt < 0 && (now > giveUpAt || brain.nav.failed())))) {
            used.add(spot);
            if (used.size() > 6) used.remove(0);
            spot = null;
        }
        if (spot == null) {
            if (scan == null) { // 分幀掃描：開始新一輪（100 tick 一次），之後每 tick 只處理一小批
                if (now < nextSearch) return false;
                nextSearch = now + 100;
                scan = beginScan(circle);
                return false;
            }
            if (now - scan.startedAt > 200) { // 中途被別的行為打斷太久：資料過期，重來
                scan = null;
                return false;
            }
            Vec3 found = stepScan(circle);
            if (scan != null) return false; // 還沒掃完
            spot = found;
            if (spot == null) return false;
            arrivedAt = -1;
            giveUpAt = now + 600;
            brain.nav.stop();
        }
        double dx = spot.x - self.getX(), dz = spot.z - self.getZ();
        // 已經到屋頂外圍卻 3 秒爬不上去：這個點 30 秒內不再試
        if (dx * dx + dz * dz < 4 * 4 && spot.y - self.getY() > 1.2) {
            if (nearSince < 0 || self.getY() > bestY + 0.8) {
                nearSince = now;
                bestY = self.getY();
            } else if (now - nearSince >= 60) {
                brain.board.ban(net.minecraft.core.BlockPos.containing(spot), now);
                spot = null;
                nearSince = -1;
                nextSearch = now;
                brain.nav.hardReset();
                return false;
            }
        } else {
            nearSince = -1;
        }
        if (dx * dx + dz * dz > 1.5 * 1.5 || Math.abs(spot.y - self.getY()) > 1.2) {
            arrivedAt = -1;
            brain.travel(spot, 1.0);
            if (brain.nav.failed()) { // 走不到或被黑名單擋下：換一個
                abandon();
                return false;
            }
            return true;
        }
        if (arrivedAt < 0) arrivedAt = now;
        brain.holdStill();
        if (circle != null) lockRoute(circle);
        int gun = brain.combat.bestGunSlot(40);
        if (gun >= 0) brain.select(gun, AiBrain.Prio.TRAVEL);
        brain.wantCrouch = true;
        // 面向下一圈中心（已經在中心附近就面向外面），固定不轉頭
        double cx = circle != null ? circle.nextX() : self.getX(), cz = circle != null ? circle.nextZ() : self.getZ() + 10;
        Vec3 to = new Vec3(cx - self.getX(), 0, cz - self.getZ());
        if (to.lengthSqr() < 64) to = new Vec3(self.getX() - cx, 0, self.getZ() - cz + 0.01);
        // 扇形掃視（±40 度、每 40～80 tick 換一個角度）；受擊或聽到動靜時轉向那邊
        Vec3 face = to.normalize();
        if (brain.senses.alert != null && now - brain.senses.alert.tick() < 60) {
            face = brain.senses.alert.dir();
        } else {
            if (now >= nextSweep) {
                nextSweep = now + 40 + self.getRandom().nextInt(41);
                sweepYaw = (self.getRandom().nextFloat() * 2f - 1f) * 40f;
            }
            face = face.yRot((float) Math.toRadians(sweepYaw));
        }
        brain.lookAt(self.getEyePosition().add(face.scale(20)).add(0, -3, 0));
        return true;
    }

    private long nextSweep;
    private float sweepYaw;

    private static boolean outside(@Nullable Circle circle, double x, double z) {
        return circle != null && circle.started() && circle.isOutside(x, z);
    }

    /** 分幀掃描的進度：第 1 階段挑候選點、第 2 階段每 tick 評分一小批、第 3 階段每 tick 驗證一個可達性。 */
    private static final class Scan {
        List<BlockPos> candidates = new ArrayList<>();
        int index, base, verify;
        long startedAt;
        final Map<BlockPos, Double> scores = new HashMap<>();
        List<BlockPos> best;
    }

    @Nullable private Scan scan;
    /** 每 tick 評分幾個候選點。 */
    private static final int SCORE_PER_TICK = 24;

    @Nullable
    private Scan beginScan(@Nullable Circle circle) {
        ServerLevel level = self.serverLevel();
        MapRegistry.BRMap map = BattleRoyaleMode.get().getMap();
        Scan sc = new Scan();
        sc.startedAt = brain.now;
        List<Integer> ground = new ArrayList<>();
        for (int dx = -RADIUS; dx <= RADIUS; dx += 6) {
            for (int dz = -RADIUS; dz <= RADIUS; dz += 6) {
                int x = self.getBlockX() + dx, z = self.getBlockZ() + dz;
                if (!level.hasChunk(x >> 4, z >> 4)) continue;
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                ground.add(y);
                sc.candidates.add(new BlockPos(x, y, z));
            }
        }
        if (ground.isEmpty()) return null;
        Collections.sort(ground);
        sc.base = ground.get(ground.size() / 4); // 偏低的高度當作地面
        if (map != null) { // 樓上的物資點＝可以站的樓層
            for (BlockPos p : map.lootPoints) {
                if (p.distSqr(self.blockPosition()) < RADIUS * RADIUS) sc.candidates.add(p);
            }
        }
        return sc;
    }

    /** 做這個 tick 的一小批；掃完（或沒有結果）時把 scan 設成 null，回傳找到的點。 */
    @Nullable
    private Vec3 stepScan(@Nullable Circle circle) {
        Scan sc = scan;
        if (sc == null) return null;
        ServerLevel level = self.serverLevel();
        if (sc.best == null) { // 評分階段
            int end = Math.min(sc.candidates.size(), sc.index + SCORE_PER_TICK);
            for (; sc.index < end; sc.index++) {
                BlockPos c = sc.candidates.get(sc.index);
                if (outside(circle, c.getX(), c.getZ())) continue;
                BlockPos p = AiNavigator.standPos(level, c.getX() + 0.5, c.getY(), c.getZ() + 0.5);
                if (p == null || Math.abs(p.getY() - c.getY()) > 2 || p.getY() - sc.base < MIN_RISE) continue;
                Vec3 at = Vec3.atBottomCenterOf(p);
                if (brain.board.banned(p, brain.now) || !brain.zoneAllows(at) || TeamBlackboard.of(self.getUUID()).dangers.inside(p.getX(), p.getZ(), brain.now)
                    || used.stream().anyMatch(u -> u.distanceToSqr(at) < 36)) continue;
                double score = Math.min(20, p.getY() - sc.base) * 4 - Math.sqrt(p.distSqr(self.blockPosition()));
                if (circle != null) {
                    double fromCenter = Math.hypot(p.getX() - circle.nextX(), p.getZ() - circle.nextZ());
                    score -= Math.max(0, fromCenter - circle.nextRadius());
                    // 中後期偏好圈邊（背後是毒圈）
                    if (circle.completedStages() >= 2) score += Math.min(1, fromCenter / Math.max(1, circle.nextRadius())) * 12;
                }
                sc.scores.put(p, score);
            }
            if (sc.index >= sc.candidates.size()) {
                sc.best = new ArrayList<>(sc.scores.keySet());
                sc.best.sort(Comparator.comparingDouble((BlockPos p) -> sc.scores.get(p)).reversed());
            }
            return null;
        }
        // 驗證階段：只驗證分數最高的幾個走不走得到（尋路很花時間），每 tick 一個
        if (sc.verify >= Math.min(2, sc.best.size())) {
            scan = null;
            return null;
        }
        BlockPos pick = sc.best.get(sc.verify++);
        Vec3 at = Vec3.atBottomCenterOf(pick);
        // 先確認走得到（樓梯、梯子、3 格內可翻的外牆）；到不了的屋頂暫時列入黑名單
        int checked = brain.nav.checkReach(at, brain.now);
        if (checked > 0) {
            scan = null;
            return at;
        }
        if (checked < 0) brain.board.ban(pick, brain.now);
        return null;
    }
}
