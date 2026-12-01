package com.provinggrounds.modes.br.ai;

import com.provinggrounds.compat.TaczBot;
import com.provinggrounds.data.MapRegistry;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.Backpack;
import com.provinggrounds.modes.br.Circle;
import com.provinggrounds.modes.br.HotbarRules;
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
    private final List<Vec3> used = new ArrayList<>();

    AiHighGround(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    /** 裝備齊全了沒。 */
    boolean geared() {
        boolean gun = false;
        for (int slot = HotbarRules.LARGE_A; slot <= HotbarRules.LARGE_B; slot++) {
            ItemStack s = self.getInventory().getItem(slot);
            if (!AiItems.isGun(s)) continue;
            String type = AiItems.gunType(s);
            int need = switch (type) { case "shotgun" -> 12; case "sniper" -> 15; case "pistol", "rpg" -> Integer.MAX_VALUE; default -> 60; };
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
        if (spot != null && (outside(circle, spot.x, spot.z) || (arrivedAt >= 0 && now - arrivedAt > HOLD_TICKS)
            || (arrivedAt < 0 && (now > giveUpAt || brain.nav.failed())))) {
            used.add(spot);
            if (used.size() > 6) used.remove(0);
            spot = null;
        }
        if (spot == null) {
            if (now < nextSearch) return false;
            nextSearch = now + 100;
            spot = find(circle);
            if (spot == null) return false;
            arrivedAt = -1;
            giveUpAt = now + 600;
            brain.nav.stop();
        }
        double dx = spot.x - self.getX(), dz = spot.z - self.getZ();
        if (dx * dx + dz * dz > 1.5 * 1.5 || Math.abs(spot.y - self.getY()) > 1.2) {
            arrivedAt = -1;
            brain.travel(spot, 1.0);
            return true;
        }
        if (arrivedAt < 0) arrivedAt = now;
        int gun = brain.combat.bestGunSlot(40);
        if (gun >= 0) brain.select(gun, AiBrain.Prio.TRAVEL);
        brain.wantCrouch = true;
        // 面向下一圈中心（已經在中心附近就面向外面），固定不轉頭
        double cx = circle != null ? circle.nextX() : self.getX(), cz = circle != null ? circle.nextZ() : self.getZ() + 10;
        Vec3 to = new Vec3(cx - self.getX(), 0, cz - self.getZ());
        if (to.lengthSqr() < 64) to = new Vec3(self.getX() - cx, 0, self.getZ() - cz + 0.01);
        brain.lookAt(self.getEyePosition().add(to.normalize().scale(20)).add(0, -3, 0));
        return true;
    }

    private static boolean outside(@Nullable Circle circle, double x, double z) {
        return circle != null && circle.started() && circle.isOutside(x, z);
    }

    @Nullable
    private Vec3 find(@Nullable Circle circle) {
        ServerLevel level = self.serverLevel();
        MapRegistry.BRMap map = BattleRoyaleMode.get().getMap();
        List<BlockPos> candidates = new ArrayList<>();
        List<Integer> ground = new ArrayList<>();
        for (int dx = -RADIUS; dx <= RADIUS; dx += 6) {
            for (int dz = -RADIUS; dz <= RADIUS; dz += 6) {
                int x = self.getBlockX() + dx, z = self.getBlockZ() + dz;
                if (!level.hasChunk(x >> 4, z >> 4)) continue;
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                ground.add(y);
                candidates.add(new BlockPos(x, y, z));
            }
        }
        if (ground.isEmpty()) return null;
        Collections.sort(ground);
        int base = ground.get(ground.size() / 4); // 偏低的高度當作地面
        if (map != null) { // 樓上的物資點＝可以站的樓層
            for (BlockPos p : map.lootPoints) {
                if (p.distSqr(self.blockPosition()) < RADIUS * RADIUS) candidates.add(p);
            }
        }
        Map<BlockPos, Double> scores = new HashMap<>();
        for (BlockPos c : candidates) {
            if (outside(circle, c.getX(), c.getZ())) continue;
            BlockPos p = AiNavigator.standPos(level, c.getX() + 0.5, c.getY(), c.getZ() + 0.5);
            if (p == null || Math.abs(p.getY() - c.getY()) > 2 || p.getY() - base < MIN_RISE) continue;
            Vec3 at = Vec3.atBottomCenterOf(p);
            if (used.stream().anyMatch(u -> u.distanceToSqr(at) < 36)) continue;
            double score = Math.min(20, p.getY() - base) * 4 - Math.sqrt(p.distSqr(self.blockPosition()));
            if (circle != null) score -= Math.max(0, Math.hypot(p.getX() - circle.nextX(), p.getZ() - circle.nextZ()) - circle.nextRadius());
            scores.put(p, score);
        }
        List<BlockPos> best = new ArrayList<>(scores.keySet());
        best.sort(Comparator.comparingDouble((BlockPos p) -> scores.get(p)).reversed());
        // 只驗證分數最高的幾個走不走得到（尋路很花時間）
        for (int i = 0; i < Math.min(2, best.size()); i++) {
            Vec3 at = Vec3.atBottomCenterOf(best.get(i));
            if (brain.nav.reachable(at, brain.now)) return at;
            used.add(at);
        }
        return null;
    }
}
