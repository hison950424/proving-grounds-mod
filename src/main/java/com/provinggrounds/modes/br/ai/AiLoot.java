package com.provinggrounds.modes.br.ai;

import com.provinggrounds.block.CrateBlock;
import com.provinggrounds.block.CrateBlockEntity;
import com.provinggrounds.block.TombstoneBlockEntity;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.compat.TaczBot;
import com.provinggrounds.data.AirdropLedger;
import com.provinggrounds.data.MapRegistry;
import com.provinggrounds.item.BackpackItem;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.Backpack;
import com.provinggrounds.modes.br.Circle;
import com.provinggrounds.modes.br.HotbarRules;
import com.provinggrounds.modes.br.Tombstones;
import com.provinggrounds.registry.PGBlocks;
import com.provinggrounds.special.SpecialItem;
import com.provinggrounds.special.SpecialSlot;
import com.provinggrounds.special.SpecialUse;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 檔案: AiLoot.java
 * 目的: AI 的搜刮：物資箱、空投箱、墓碑與地上的掉落物。拿法遵守玩家的欄位與背包規則（HotbarRules／Backpack），
 *       不會超額也不會憑空生出東西。
 *   開箱規則跟真人一樣：眼睛到箱子中心 4.5 格內、中間沒有方塊擋住、準心實際對準箱子。
 *   小隊分工：自己用不到、隊友需要的東西，背得下就代拿、走到隊友附近丟給他；背不下就把箱子位置告訴那位隊友。
 *   防卡死：同一箱連開 2 次都沒拿到東西就 30 秒不碰；別的 AI 正開著的箱子先跳過；原地發呆 2 秒就換一棟。
 */
final class AiLoot {

    private static final double SEARCH = 64;
    private static final double AIRDROP_SEARCH = 160;
    private static final double REACH = 4.5;
    private static final double GROUND_SEARCH = 24;
    private static final int MAX_PARCELS = 3;

    /** 代拿中的一件物品：要交給誰。 */
    private record Parcel(UUID to, ItemStack item) {}

    private final AiBrain brain;
    private final AiPlayer self;
    private final Set<BlockPos> visited = new HashSet<>();
    private final Set<UUID> ignored = new HashSet<>();
    /** 暫時不碰的箱子 → 解除的 tick。 */
    private final Map<BlockPos, Long> ignoredCrates = new HashMap<>();
    /** 這個箱子連續開了幾次都沒拿到東西。 */
    private final Map<BlockPos, Integer> failedOpens = new HashMap<>();
    private static final int IGNORE_TICKS = 600, BUSY_TICKS = 100, MAX_FAILED_OPENS = 2;
    private static final CrateLocks LOCKS = new CrateLocks();
    private final List<Parcel> parcels = new ArrayList<>();
    /** 隊友丟給我、等我去撿的掉落物。 */
    private final List<ItemEntity> gifts = new ArrayList<>();
    @Nullable private BlockPos target;
    @Nullable private ItemEntity ground;
    @Nullable private Container open;
    private long nextTake;
    private long nextSearch;
    private long nextScan;
    private long giveUpAt;
    private long groundGiveUpAt;
    private boolean geared;

    AiLoot(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    /** 有事要忙：蓋上箱子。 */
    void interrupt() {
        if (open != null) {
            open.stopOpen(self);
            open = null;
        }
        if (target != null) LOCKS.release(target, self.getUUID());
    }

    /** 是否正在翻箱子。 */
    boolean opening() { return open != null; }

    /** 開箱佔用表：一個箱子同時只給一位 AI 開。持有者 5 秒沒續約就失效；換一局清空。 */
    static final class CrateLocks {
        private record Hold(UUID owner, long since) {}

        private final Map<BlockPos, Hold> holds = new HashMap<>();
        private long game = -1;

        void sync(long gameId) {
            if (gameId != game) holds.clear();
            game = gameId;
        }

        /** 取得或續約；別人正開著回傳 false。 */
        boolean acquire(BlockPos pos, UUID who, long now) {
            Hold h = holds.get(pos);
            if (h != null && !h.owner().equals(who) && now - h.since() < BUSY_TICKS) return false;
            holds.put(pos.immutable(), new Hold(who, now));
            return true;
        }

        void release(BlockPos pos, UUID who) {
            Hold h = holds.get(pos);
            if (h != null && h.owner().equals(who)) holds.remove(pos);
        }
    }

    private boolean isIgnored(BlockPos p) {
        Long until = ignoredCrates.get(p);
        if (until == null) return false;
        if (brain.now < until) return true;
        ignoredCrates.remove(p);
        return false;
    }

    /** 暫時放棄這個箱子，ticks 之後還能回來（不算搜過）。 */
    private void leave(BlockPos pos, int ticks) {
        ignoredCrates.put(pos.immutable(), brain.now + ticks);
        interrupt();
        TeamBlackboard.of(self.getUUID()).tips.remove(pos, self.getUUID());
        target = null;
        brain.nav.stop();
    }

    /** geared = 裝備齊全：只順手撿好東西、搜空投與隊友通報的箱子，不再逐箱翻找。 */
    boolean tick(boolean geared) {
        if (self.pranks.brainwashed()) { // 洗腦：不能開箱
            interrupt();
            return false;
        }
        this.geared = geared;
        if ((brain.now + self.getId()) % 40 == 0) equipSpareArmor();
        deliverNearby();
        if (open == null && brain.now >= nextScan) {
            nextScan = brain.now + 20;
            scanGround();
        }
        dropOutside();
        if (ground != null) return tickGround(ground);
        if (target == null) {
            if (brain.now >= nextSearch) {
                target = findCrate();
                if (target == null) {
                    nextSearch = brain.now + 8;
                } else {
                    giveUpAt = brain.now + (airdrop(target) ? 1200 : 600);
                    brain.nav.stop();
                }
            }
            if (target == null) {
                if (walkToDeliver()) return true;
                if (geared) return false;
                watchIdle();
                return explore();
            }
        }
        return tickBox(target);
    }

    private Vec3 idlePos = Vec3.ZERO;
    private long idleSince, idleSeen;

    /** 找房子時原地站超過 2 秒（不含轉頭看房、打玻璃）：這棟 20 秒內不再選，換一棟。 */
    private void watchIdle() {
        boolean gap = brain.now - idleSeen > 5;
        idleSeen = brain.now;
        if (gap || brain.now < lookUntil || brain.nav.breakingGlass(brain.now) || self.isUsingItem()
            || self.position().distanceToSqr(idlePos) > 1.0) {
            idlePos = self.position();
            idleSince = brain.now;
            return;
        }
        if (brain.now - idleSince <= 40) return;
        idleSince = brain.now;
        if (house != null) brain.board.ban(BlockPos.containing(house.center()), brain.now);
        house = null;
        roomsLeft.clear();
        brain.nav.stop();
    }

    /** 縮圈後落到圈外的舊目標：清掉並永久忽略。 */
    private void dropOutside() {
        if (target != null && !brain.zoneAllows(Vec3.atCenterOf(target))) {
            interrupt();
            visited.add(target);
            TeamBlackboard.of(self.getUUID()).tips.remove(target, self.getUUID());
            target = null;
            brain.nav.stop();
        }
        if (ground != null && !brain.zoneAllows(ground.position())) dropGround();
    }

    /** 走向 spot 的路走不成：手上鎖定的就是它的話，20 秒內不再選（不算搜過）。 */
    void blocked(Vec3 spot) {
        if (target != null && Vec3.atBottomCenterOf(target).distanceToSqr(spot) < 6) {
            interrupt();
            brain.board.ban(target, brain.now);
            target = null;
        }
        if (ground != null && ground.position().distanceToSqr(spot) < 6) {
            brain.board.ban(ground.getUUID(), brain.now);
            ground = null;
        }
    }

    // ── 箱子、空投、墓碑 ─────────────────────────────────────────────────────

    private boolean tickBox(BlockPos pos) {
        if (TeamBlackboard.of(self.getUUID()).dangers.inside(pos.getX(), pos.getZ(), brain.now)) { // 去的路上變成熱區：改搜別的
            interrupt();
            target = null;
            brain.nav.stop();
            return false;
        }
        BlockEntity be = self.serverLevel().getBlockEntity(pos);
        Container box = be instanceof CrateBlockEntity c ? c : be instanceof TombstoneBlockEntity t ? t.contents() : null;
        if (box == null || brain.now > giveUpAt) {
            finish();
            return false;
        }
        if (!canReach(pos)) { // 太遠或被方塊擋住：走過去（不能隔牆開箱）
            interrupt();
            Vec3 at = Vec3.atBottomCenterOf(pos);
            if (airdrop(pos)) { // 3×3×3 實心：走到朝向自己那一側、離中心 2.8 格的地面（底層 y＝中心 -1）
                Vec3 away = self.position().subtract(at).multiply(1, 0, 1);
                away = away.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : away.normalize();
                at = new Vec3(at.x + away.x * 2.8, at.y - 1, at.z + away.z * 2.8);
            }
            if (self.position().distanceTo(at) > 16) {
                brain.travel(at, 1.5);
            } else {
                int gun = brain.combat.bestGunSlot(20);
                if (gun >= 0) brain.select(gun, AiBrain.Prio.TRAVEL);
                // 用箱子真正的高度找路（不同樓層會先找樓梯）；走到了還是搆不到就放棄
                if (brain.walkTo(at, 1.0)) finish();
            }
            if (brain.nav.failed()) finish();
            return true;
        }
        java.util.UUID trap = be instanceof CrateBlockEntity c ? c.isFake() ? c.fakeOwner() : null : ((TombstoneBlockEntity) be).fakeOwner();
        if (trap != null && (trap.equals(self.getUUID()) || com.provinggrounds.core.TeamManager.get().isSameTeam(trap, self.getUUID()))) {
            finish(); // 自己隊伍放的假箱、假墓碑：知道是假的，不去碰
            return true;
        }
        brain.lookAt(center(pos));
        brain.holdStill();
        if (!aimingAt(pos)) return true; // 準心還沒轉到箱子上
        if (open == null) {
            if (be instanceof CrateBlockEntity crate && crate.isFake()) { // 假箱：跟玩家一樣觸發陷阱
                SpecialUse.triggerFakeCrate(self.serverLevel(), pos, self, crate.fakeOwner());
                finish();
                return true;
            }
            if (be instanceof TombstoneBlockEntity && trap != null) { // 敵人的假墓碑
                com.provinggrounds.special.ReconSpecials.fakeCorpseOpened(self, pos, trap);
                finish();
                return true;
            }
            LOCKS.sync(AiMatch.currentGameId());
            if (!LOCKS.acquire(pos, self.getUUID(), brain.now)) { // 別的 AI 正開著：先去別的
                leave(pos, BUSY_TICKS);
                return true;
            }
            if (failedOpens.merge(pos.immutable(), 1, Integer::sum) > MAX_FAILED_OPENS) { // 一直被打斷、什麼都沒拿到
                failedOpens.remove(pos);
                leave(pos, IGNORE_TICKS);
                return true;
            }
            box.startOpen(self);
            if (be instanceof CrateBlockEntity crate) crate.unpackLootTable(self);
            open = box;
            nextTake = brain.now + 15;
            return true;
        }
        if (brain.now >= nextTake) {
            nextTake = brain.now + 3;
            if (takeOne(box)) {
                failedOpens.remove(pos);
                LOCKS.acquire(pos, self.getUUID(), brain.now); // 續約
            } else {
                shareLeftovers(box, pos);
                finish();
            }
        }
        return true;
    }

    /** 看門狗：放棄目前要去的箱子或掉落物（箱子 30 秒內不再去）。 */
    void abandon() {
        if (target != null) {
            brain.board.ban(target, brain.now);
            finish();
        }
        if (ground != null) dropGround();
    }

    private AABB bounds(BlockPos pos) {
        if (airdrop(pos)) return new AABB(pos).inflate(1.0); // 空投箱是 3×3×3（第 24 批）
        VoxelShape shape = self.serverLevel().getBlockState(pos).getShape(self.serverLevel(), pos);
        return shape.isEmpty() ? new AABB(pos) : shape.bounds().move(pos);
    }

    private Vec3 center(BlockPos pos) {
        return bounds(pos).getCenter();
    }

    /** 跟玩家一樣搆得到：眼睛到箱子中心 4.5 格內，中間沒有別的方塊。 */
    private boolean canReach(BlockPos pos) {
        Vec3 eye = self.getEyePosition(), c = center(pos);
        if (airdrop(pos)) { // 3×3×3：量到最近的一面，射線打到任何一格填充方塊都算
            AABB box = bounds(pos);
            Vec3 near = new Vec3(Mth.clamp(eye.x, box.minX, box.maxX), Mth.clamp(eye.y, box.minY, box.maxY), Mth.clamp(eye.z, box.minZ, box.maxZ));
            if (eye.distanceToSqr(near) > REACH * REACH) return false;
            BlockHitResult hit = self.serverLevel().clip(new ClipContext(eye, c, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, self));
            return hit.getType() == HitResult.Type.MISS || sameCrate(hit.getBlockPos(), pos);
        }
        if (eye.distanceToSqr(c) > REACH * REACH) return false;
        BlockHitResult hit = self.serverLevel().clip(new ClipContext(eye, c, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, self));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(pos);
    }

    /** 射線打到的方塊是不是這個箱子（空投箱含 ±1 格內的填充方塊）。 */
    private boolean sameCrate(BlockPos hit, BlockPos pos) {
        if (hit.equals(pos)) return true;
        return airdrop(pos) && Math.abs(hit.getX() - pos.getX()) <= 1 && Math.abs(hit.getY() - pos.getY()) <= 1
            && Math.abs(hit.getZ() - pos.getZ()) <= 1 && self.serverLevel().getBlockState(hit).is(PGBlocks.AIRDROP_PART.get());
    }

    /** 準心的射線真的打在箱子上。 */
    private boolean aimingAt(BlockPos pos) {
        Vec3 eye = self.getEyePosition();
        Vec3 look = Vec3.directionFromRotation(self.getXRot(), self.getYRot());
        return bounds(pos).clip(eye, eye.add(look.scale(REACH + 0.6))).isPresent();
    }

    private void finish() {
        interrupt();
        if (target != null) {
            visited.add(target);
            TeamBlackboard.of(self.getUUID()).tips.remove(target, self.getUUID());
        }
        target = null;
        brain.nav.stop();
    }

    private boolean airdrop(BlockPos p) {
        return self.serverLevel().getBlockState(p).is(PGBlocks.CRATE_AIRDROP.get());
    }

    @Nullable
    private BlockPos findCrate() {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        MapRegistry.BRMap map = br.getMap();
        return map == null ? null : findAmong(br, map, AiMatch.circle());
    }

    // ── 找房子、進屋巡房 ─────────────────────────────────────────────────────

    private static final double INDOOR_SIGHT = 14;
    /** 物資熱點裡的建築：距離平方打折（約等於願意多走三成的路）。 */
    private static final double HOT_BIAS = 0.6;
    @Nullable private LootBuildings.Building house;
    private final List<Vec3> roomsLeft = new ArrayList<>();
    private boolean inside;
    private long houseUntil, lookUntil;
    private float lookYaw;

    private boolean glimpse(BlockPos p) {
        Vec3 c = center(p);
        if (!brain.senses.inView(c)) return false;
        BlockHitResult hit = self.serverLevel().clip(new ClipContext(self.getEyePosition(), c, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, self));
        return hit.getType() == HitResult.Type.MISS || sameCrate(hit.getBlockPos(), p);
    }

    /** 沒看到任何箱子時：挑一棟還沒搜過的建築，從入口進去一間一間看；看完記成搜過。 */
    /** 個人「我看過」的建築 id → 到期 tick；沒槍的人忽略全隊 searched，改靠這份避免繞圈。 */
    private final java.util.Map<Integer, Long> seen = new java.util.HashMap<>();
    private static final int SEEN_TICKS = 2400;
    private int lookSpan = 20, lookSign = 1;
    private float lookBase;

    /** 這棟建築對我來說是不是已搜過：自己看過；有槍的人另外相信全隊紀錄。 */
    boolean searchedFor(int id) {
        Long until = seen.get(id);
        if (until != null) {
            if (until > brain.now) return true;
            seen.remove(id);
        }
        return !brain.unarmed() && TeamBlackboard.of(self.getUUID()).searched.contains(id);
    }

    private boolean explore() {
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        if (house != null) {
            if (brain.now > houseUntil || !brain.zoneAllows(house.center())) {
                // 超時或落到圈外：只記個人（暫時不再去），不寫進全隊「已搜過」
                brain.board.ban(BlockPos.containing(house.center()), brain.now);
                seen.put(house.id, brain.now + SEEN_TICKS);
                house = null;
            } else if (squad.searched.contains(house.id) && !brain.unarmed()) {
                house = null; // 隊友已搜完；沒槍的人不信這個紀錄，自己看完
            }
        }
        if (house != null && (brain.board.banned(BlockPos.containing(house.center()), brain.now)
            || off(AiMatch.circle(), BlockPos.containing(house.center())))) {
            house = null; // 暫時去不了：換一棟
        }
        if (house == null) {
            Circle circle = AiMatch.circle();
            // 先避開隊友正在巡的建築；一棟都沒有才放寬，不原地發呆
            Set<Integer> taken = new HashSet<>();
            for (AiPlayer mate : TeamBlackboard.mates(self)) if (mate != self) taken.add(mate.brainHouse());
            MapRegistry.BRMap map = BattleRoyaleMode.get().getMap();
            boolean hotLiked = !brain.unarmed() && AiLanding.likesHot(self); // 沒槍的人只找最近的
            for (int pass = 0; pass < 2 && house == null; pass++) {
                double best = 150 * 150;
                for (LootBuildings.Building b : LootBuildings.all()) {
                    if (pass == 0 && taken.contains(b.id)) continue;
                    double d = b.center().distanceToSqr(self.position()) * bias(BlockPos.containing(b.center()))
                        * (hotLiked && AiLanding.hot(map, b.center().x, b.center().z) ? HOT_BIAS : 1);
                    if (d >= best || searchedFor(b.id) || off(circle, BlockPos.containing(b.center()))
                        || brain.board.banned(BlockPos.containing(b.entrance(self.serverLevel(), self.position())), brain.now)) continue;
                    best = d;
                    house = b;
                }
            }
            if (house == null) return false;
            houseUntil = brain.now + 1600;
            inside = false;
            roomsLeft.clear();
            brain.nav.stop();
        }
        if (!inside) {
            Vec3 door = house.entrance(self.serverLevel(), self.position());
            boolean indoors = house.contains(self.position()) && !self.serverLevel().canSeeSky(self.blockPosition().above());
            if (!indoors && self.position().distanceToSqr(door) > 2.2) {
                brain.travel(door, 1.0);
                if (brain.nav.failed()) { // 入口走不到：這棟 20 秒內不再選
                    brain.board.ban(BlockPos.containing(house.center()), brain.now);
                    brain.board.ban(BlockPos.containing(door), brain.now);
                    house = null;
                }
                return true;
            }
            inside = true;
            roomsLeft.clear();
            roomsLeft.addAll(house.rooms(self.serverLevel()));
            houseUntil = brain.now + 900;
        }
        if (brain.now < lookUntil) { // 只看門口方向與左右各一個角落，看完就走
            brain.holdStill();
            boolean firstHalf = lookUntil - brain.now > lookSpan / 2;
            lookYaw = lookBase + (firstHalf ? 70 : -60) * lookSign;
            brain.look(lookYaw, 12);
            return true;
        }
        roomsLeft.removeIf(r -> r.distanceToSqr(self.position()) < 6 || !brain.zoneAllows(r)
            || brain.board.banned(BlockPos.containing(r), brain.now));
        Vec3 next = null;
        double nextScore = Double.MAX_VALUE;
        for (Vec3 r : roomsLeft) {
            double d = r.distanceToSqr(self.position()) + Math.abs(r.y - self.getY()) * 60; // 同一層先看完
            for (AiPlayer mate : TeamBlackboard.mates(self)) { // 同一棟裡不要擠到隊友身邊的房間
                if (mate != self && mate.distanceToSqr(r) < 36) {
                    d += 900;
                    break;
                }
            }
            if (d < nextScore) {
                nextScore = d;
                next = r;
            }
        }
        if (next == null) {
            squad.searched.add(house.id); // 房間真的走完才算全隊搜過
            seen.put(house.id, brain.now + SEEN_TICKS);
            house = null;
            return true;
        }
        int gun = brain.combat.bestGunSlot(10);
        if (gun >= 0) brain.select(gun, AiBrain.Prio.TRAVEL);
        boolean arrived = brain.walkTo(next, 1.2);
        brain.sprint = false;
        if (arrived || brain.nav.failed()) {
            roomsLeft.remove(next);
            if (arrived) {
                lookSpan = 16 + self.getRandom().nextInt(9);
                lookUntil = brain.now + lookSpan;
                lookBase = self.getYRot();
                lookYaw = lookBase;
                lookSign = self.getRandom().nextBoolean() ? 1 : -1;
            }
            brain.nav.stop();
        }
        return true;
    }

    /** 不該去的地方：圈外、交戰熱區；雙人模式時離隊友太遠的。 */
    private boolean off(@Nullable Circle circle, BlockPos p) {
        if (isIgnored(p) || !brain.zoneAllows(Vec3.atCenterOf(p)) || brain.board.banned(p, brain.now) || TeamBlackboard.of(self.getUUID()).dangers.inside(p.getX(), p.getZ(), brain.now)) return true;
        return false;
    }

    /** 手邊正在忙（開著箱子、正要撿東西、快走到箱子）。 */
    boolean busy() {
        return open != null || ground != null || (target != null && target.distSqr(self.blockPosition()) < 10 * 10);
    }

    /** 靠近小隊大方向建議區域的箱子稍微優先。 */
    private double bias(BlockPos p) {
        Vec3 point = TeamBlackboard.of(self.getUUID()).intentPoint;
        return point != null && point.distanceToSqr(Vec3.atBottomCenterOf(p)) < 30 * 30 ? 0.6 : 1;
    }

    @Nullable
    private BlockPos findAmong(BattleRoyaleMode br, MapRegistry.BRMap map, @Nullable Circle circle) {
        BlockPos best = null;
        double bestDist = SEARCH * SEARCH;
        // 隊友通報「這箱裡有你要的東西」
        for (var tip : TeamBlackboard.of(self.getUUID()).tips.entrySet()) {
            BlockPos p = tip.getKey();
            if (!tip.getValue().equals(self.getUUID())) continue;
            double d = p.distSqr(self.blockPosition()) * 0.3;
            if (d >= bestDist || !self.serverLevel().isLoaded(p) || off(circle, p)) continue;
            bestDist = d;
            best = p;
        }
        // 落地的空投箱（全場廣播過座標）：高價值，搜得比較遠，但不往交戰中心衝
        for (BlockPos p : AirdropLedger.get(self.server).entries()) {
            double d = p.distSqr(self.blockPosition());
            if (d > AIRDROP_SEARCH * AIRDROP_SEARCH || d * 0.12 >= bestDist || visited.contains(p) || claimed(p)
                || !self.serverLevel().isLoaded(p) || !airdrop(p) || off(circle, p) || contested(p) || !brain.wantsAirdrop()) continue;
            bestDist = d * 0.12;
            best = p;
        }
        if (geared) return best;
        // 看得到的墓碑優先（裝備通常比箱子好）
        for (BlockPos p : Tombstones.positions(self.serverLevel())) {
            double d = p.distSqr(self.blockPosition()) * 0.5;
            if (d >= bestDist || p.distSqr(self.blockPosition()) > 48 * 48 || visited.contains(p) || claimed(p)
                || !self.serverLevel().isLoaded(p) || !sees(p)) continue;
            if (off(circle, p)) continue;
            bestDist = d;
            best = p;
        }
        for (BlockPos p : map.lootPoints) {
            double d = p.distSqr(self.blockPosition()) * bias(p);
            // 物資箱要親眼看到才知道在哪：14 格內、在視野裡、中間沒有方塊
            if (p.distSqr(self.blockPosition()) > INDOOR_SIGHT * INDOOR_SIGHT || d >= bestDist || visited.contains(p)
                || !self.serverLevel().isLoaded(p) || !glimpse(p)) continue;
            if (off(circle, p)) continue;
            if (!(self.serverLevel().getBlockState(p).getBlock() instanceof CrateBlock)) continue;
            if (claimed(p)) continue;
            bestDist = d;
            best = p;
        }
        return best;
    }

    /** 那附近正在交戰：知道有兩個以上敵人，或眼前就看得到敵人在旁邊。 */
    private boolean contested(BlockPos p) {
        Vec3 at = Vec3.atCenterOf(p);
        int near = 0;
        for (AiSenses.Contact c : brain.senses.contacts.values()) {
            if (brain.now - c.seenTick > 200 || c.pos.distanceToSqr(at) > 35 * 35) continue;
            if (c.visible) return true;
            near++;
        }
        return near >= 2;
    }

    @Nullable
    BlockPos target() { return target; }

    /** 正在巡的建築編號；沒有回傳 -1。 */
    int houseId() { return house == null ? -1 : house.id; }

    /** 小隊指派我去搜這一個。搜過了回傳 false。 */
    boolean assign(BlockPos p) {
        if (visited.contains(p) || isIgnored(p) || !brain.zoneAllows(Vec3.atCenterOf(p)) || brain.board.banned(p, brain.now)) return false;
        if (!p.equals(target)) {
            interrupt();
            ground = null;
            target = p;
            giveUpAt = brain.now + 600;
            brain.nav.stop();
        }
        return true;
    }

    /** 這個位置不用再搜了。 */
    void skip(BlockPos p) {
        visited.add(p.immutable());
        if (p.equals(target)) {
            interrupt();
            target = null;
            brain.nav.stop();
        }
    }

    /** 突襲中沒槍：直接去搶這一件。 */
    void rushGround(ItemEntity e) {
        if (ground == e) return;
        ground = e;
        groundGiveUpAt = brain.now + 200;
        brain.nav.stop();
    }

    @Nullable
    ItemEntity groundTarget() { return ground; }

    /** 隊友正在搜這一個，或已經指定給別的隊友。 */
    private boolean claimed(BlockPos p) {
        UUID told = TeamBlackboard.of(self.getUUID()).tips.get(p);
        if (told != null && !told.equals(self.getUUID())) return true;
        for (AiPlayer mate : TeamBlackboard.mates(self)) {
            if (mate != self && p.equals(mate.brainTarget())) return true;
        }
        return false;
    }

    private boolean sees(BlockPos p) {
        BlockHitResult hit = self.serverLevel().clip(new ClipContext(self.getEyePosition(), Vec3.atCenterOf(p),
            ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, self));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(p);
    }

    // ── 地上的掉落物 ─────────────────────────────────────────────────────────

    /** 看視野內的掉落物：自己要的就去撿；自己不要、隊友要的就通報（代拿或叫他來）。 */
    private void scanGround() {
        gifts.removeIf(e -> !e.isAlive() || !wants(self, e.getItem()));
        ignored.removeIf(id -> self.serverLevel().getEntity(id) == null);
        if (ground != null) return;
        ItemEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (ItemEntity e : gifts) {
            double d = e.distanceToSqr(self);
            if (d < bestDist && brain.zoneAllows(e.position()) && !brain.board.banned(e.getUUID(), brain.now)) {
                bestDist = d;
                best = e;
            }
        }
        if (best == null) {
            Circle circle = AiMatch.circle();
            for (ItemEntity e : self.serverLevel().getEntitiesOfClass(ItemEntity.class,
                    self.getBoundingBox().inflate(GROUND_SEARCH, 8, GROUND_SEARCH), ItemEntity::isAlive)) {
                double d = e.distanceToSqr(self);
                if (d >= bestDist || ignored.contains(e.getUUID()) || com.provinggrounds.events.ManualPickup.lockedToOther(e, self) || brain.bag.ignores(e) || off(circle, e.blockPosition())
                    || brain.board.banned(e.blockPosition(), brain.now) || brain.board.banned(e.getUUID(), brain.now)
                    || !brain.zoneAllows(e.position())) continue;
                if (d > 36 && !brain.senses.inView(e.position())) continue;
                if (!brain.senses.canSee(self.getEyePosition(), e.position().add(0, 0.25, 0)) || claimed(e)) continue;
                if (wants(self, e.getItem())) {
                    bestDist = d;
                    best = e;
                } else if (parcels.size() < MAX_PARCELS && d < 9 && !e.hasPickUpDelay()) {
                    carryFor(e);
                }
            }
        }
        // 正在趕去箱子時，只有很近的掉落物才順路撿
        if (best == null || (target != null && bestDist > 100 && !gifts.contains(best))) return;
        ground = best;
        groundGiveUpAt = brain.now + 200;
        brain.nav.stop();
    }

    private boolean claimed(ItemEntity e) {
        for (AiPlayer mate : TeamBlackboard.mates(self)) {
            if (mate != self && mate.brainItem() == e) return true;
        }
        return false;
    }

    private boolean tickGround(ItemEntity e) {
        if (!e.isAlive() || brain.now > groundGiveUpAt || !wants(self, e.getItem()) || brain.nav.failed()) {
            dropGround();
            return false;
        }
        interrupt();
        if (self.distanceToSqr(e) > 1.7 * 1.7) {
            int gun = brain.combat.bestGunSlot(20);
            if (gun >= 0) brain.select(gun, AiBrain.Prio.TRAVEL);
            brain.walkTo(e.position(), 0.7);
            return true;
        }
        brain.lookAt(e.position().add(0, 0.2, 0));
        if (e.hasPickUpDelay()) return true;
        SimpleContainer box = new SimpleContainer(com.provinggrounds.events.ManualPickup.strip(e.getItem().copy()));
        if (takeOne(box)) {
            ItemStack rest = box.getItem(0);
            self.take(e, 1);
            com.provinggrounds.modes.br.PickupSound.play(self);
            if (rest.isEmpty()) {
                e.discard();
            } else {
                e.setItem(rest.copy()); // 換下來的舊裝備留在地上
                e.setPickUpDelay(60);
            }
        }
        dropGround();
        return true;
    }

    private void dropGround() {
        if (ground != null) {
            ignored.add(ground.getUUID());
            gifts.remove(ground);
        }
        ground = null;
        brain.nav.stop();
    }

    // ── 小隊分工 ─────────────────────────────────────────────────────────────

    private List<AiPlayer> standingMates() {
        List<AiPlayer> out = new ArrayList<>();
        for (AiPlayer m : TeamBlackboard.mates(self)) {
            if (m != self && !AiMatch.isDowned(m.getUUID())) out.add(m);
        }
        return out;
    }

    /** 這位隊友是否已經有人在幫他帶同一種東西。 */
    private boolean carrying(UUID mate, ItemStack s) {
        return parcels.stream().anyMatch(p -> p.to().equals(mate) && p.item().is(s.getItem()));
    }

    /** 可以代拿的種類（槍放不進背包，只能叫隊友自己來）。 */
    private static boolean portable(ItemStack s) {
        return !AiItems.isGun(s) && HotbarRules.kind(s) != HotbarRules.Kind.SPECIAL && !GunCompat.isAttachment(s);
    }

    private void shareLeftovers(Container box, BlockPos pos) {
        List<AiPlayer> mates = standingMates();
        if (mates.isEmpty()) return;
        for (int i = 0; i < box.getContainerSize(); i++) {
            ItemStack s = box.getItem(i);
            if (s.isEmpty() || wants(self, s)) continue;
            for (AiPlayer mate : mates) {
                if (!wants(mate, s)) continue;
                if (portable(s) && parcels.size() < MAX_PARCELS && !carrying(mate.getUUID(), s) && insert(box, i, s.getCount())) {
                    parcels.add(new Parcel(mate.getUUID(), s.copy()));
                    box.setChanged();
                } else if (!carrying(mate.getUUID(), s)) {
                    TeamBlackboard.of(self.getUUID()).tips.putIfAbsent(pos.immutable(), mate.getUUID());
                }
                break;
            }
        }
    }

    /** 腳邊自己用不到的掉落物，隊友需要就先帶著。 */
    private void carryFor(ItemEntity e) {
        ItemStack s = e.getItem();
        if (!portable(s) || s.is(PGBlocks.REVIVE_CARD.get())) return;
        for (AiPlayer mate : standingMates()) {
            if (!wants(mate, s) || carrying(mate.getUUID(), s)) continue;
            ItemStack part = s.copy();
            int moved = HotbarRules.insert(self, part).moved();
            if (moved <= 0) return;
            parcels.add(new Parcel(mate.getUUID(), s.copyWithCount(moved)));
            self.take(e, moved);
            if (part.isEmpty()) e.discard();
            else e.setItem(part);
            return;
        }
    }

    /** 隊友在 4 格內：把代拿的東西丟給他。 */
    private void deliverNearby() {
        for (int i = parcels.size() - 1; i >= 0; i--) {
            Parcel p = parcels.get(i);
            AiPlayer mate = AiManager.get(p.to());
            if (mate == null || !AiMatch.isAliveParticipant(p.to()) || !wants(mate, p.item())) {
                parcels.remove(i);
                continue;
            }
            if (AiMatch.isDowned(p.to()) || mate.distanceTo(self) > 4 || !self.hasLineOfSight(mate)) continue;
            Inventory inv = self.getInventory();
            for (int slot = 0; slot < 36; slot++) {
                if (ItemStack.isSameItemSameTags(inv.getItem(slot), p.item())) {
                    give(mate, inv.getItem(slot), p.item().getCount());
                    break;
                }
            }
            parcels.remove(i);
        }
    }

    /** 面向隊友把東西丟出去，並通知他撿。 */
    void give(AiPlayer mate, ItemStack from, int count) {
        if (from.isEmpty()) return;
        ItemStack part = from.split(Math.min(count, from.getCount()));
        brain.snapLookPrecise(mate.position().add(0, 1.0, 0));
        ItemEntity thrown = self.drop(part, false, true);
        if (thrown == null) return;
        ignored.add(thrown.getUUID());
        brain.bag.remember(thrown);
        mate.expectGift(thrown);
    }

    /** 這件是不是正在幫隊友帶的。 */
    boolean reserved(ItemStack s) {
        return parcels.stream().anyMatch(p -> ItemStack.isSameItemSameTags(p.item(), s));
    }

    /** 改成帶去給隊友。已經在帶太多、或同一種在帶了回傳 false。 */
    boolean queueParcel(AiPlayer mate, ItemStack s, int count) {
        if (parcels.size() >= MAX_PARCELS || carrying(mate.getUUID(), s)) return false;
        parcels.add(new Parcel(mate.getUUID(), s.copyWithCount(Math.min(count, s.getCount()))));
        return true;
    }

    void expectGift(ItemEntity e) {
        gifts.add(e);
        nextScan = 0;
    }

    private boolean walkToDeliver() {
        for (Parcel p : parcels) {
            AiPlayer mate = AiManager.get(p.to());
            if (mate == null || mate.distanceTo(self) > 64 || AiMatch.isDowned(p.to())
                || !brain.zoneAllows(mate.position())) continue;
            brain.travel(mate.position(), 3);
            return true;
        }
        return false;
    }

    // ── 拿取規則 ─────────────────────────────────────────────────────────────

    /** 這個人想不想要這件東西（比身上的好、需要補充，而且放得下）。 */
    static boolean wants(AiPlayer p, ItemStack s) {
        if (s.isEmpty() || s.is(PGBlocks.REVIVE_CARD.get())) return false;
        if (s.getItem() instanceof BackpackItem) return Backpack.level(s) > Backpack.level(p);
        if (AiItems.isGun(s)) return gunSlotFor(p, s) >= 0;
        if (GunCompat.isAttachment(s)) {
            for (int g = HotbarRules.LARGE_A; g <= HotbarRules.LARGE_B; g++) {
                if (AiItems.attachmentUpgrade(p.getInventory().getItem(g), s)) return true;
            }
            return false;
        }
        if (s.getItem() instanceof ArmorItem armor) {
            double score = AiItems.armorScore(s);
            if (score <= AiItems.armorScore(p.getItemBySlot(armor.getEquipmentSlot())) + 0.1) return false;
            Inventory inv = p.getInventory();
            for (int i = 5; i < 36; i++) { // 背包裡已經有一件一樣好的備用
                ItemStack o = inv.getItem(i);
                if (o.getItem() instanceof ArmorItem a && a.getEquipmentSlot() == armor.getEquipmentSlot()
                    && AiItems.armorScore(o) >= score - 0.1) return false;
            }
            return true;
        }
        if (s.is(GunCompat.AMMO)) return AiAmmoManager.accepts(p, s) && hasRoom(p, s);
        if (AiItems.isMedical(s)) return AiItems.countMedical(p) < AiBag.MAX_MEDICAL && hasRoom(p, s);
        if (AiItems.isBattery(s)) return AiItems.countBatteries(p) < AiBag.MAX_BATTERIES && hasRoom(p, s);
        if (AiItems.isCore(s)) return AiItems.findCore(p) < 0 && hasRoom(p, s); // 進化核心不能堆疊，身上有一個就不再拿
        return switch (HotbarRules.kind(s)) {
            case THROWABLE -> AiItems.isThrowable(s) && AiItems.countThrowables(p) < AiBag.MAX_THROWABLES && hasRoom(p, s);
            case SPECIAL -> AiSupport.canUse(SpecialItem.typeOf(s)) && SpecialSlot.get(p).isEmpty();
            case MELEE -> p.getInventory().getItem(HotbarRules.PISTOL).isEmpty();
            default -> false;
        };
    }

    private static boolean hasRoom(AiPlayer p, ItemStack s) {
        if (com.provinggrounds.modes.br.Capacity.fits(p, s) <= 0) return false; // 容量制（計劃書 34）
        Inventory inv = p.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack o = inv.getItem(i);
            if (!HotbarRules.allowedAt(p, i, s)) continue;
            if (o.isEmpty() || (ItemStack.isSameItemSameTags(o, s) && o.getCount() < o.getMaxStackSize())) return true;
        }
        return false;
    }


    /** 64 格內有站著、沒槍的 AI 隊友。 */
    private static boolean mateUnarmedNear(AiPlayer p) {
        for (AiPlayer m : TeamBlackboard.mates(p)) {
            if (m != p && !AiMatch.isDowned(m.getUUID()) && m.distanceToSqr(p) <= 64 * 64 && m.unarmed()) return true;
        }
        return false;
    }

    /** 兩把主武器：盡量一近一遠；手槍只在完全沒槍時拿。回傳要放進哪一格，不要回傳 -1。 */
    private static int gunSlotFor(AiPlayer p, ItemStack s) {
        Inventory inv = p.getInventory();
        ItemStack a = inv.getItem(HotbarRules.LARGE_A), b = inv.getItem(HotbarRules.LARGE_B);
        String type = AiItems.gunType(s);
        if (type.equals("pistol")) return a.isEmpty() && b.isEmpty() ? HotbarRules.LARGE_A : -1;
        // 拿「第二把」主武器前先讓給附近沒槍的隊友；另一格是手槍（換主武器）不受限
        if (a.isEmpty()) return !b.isEmpty() && !AiItems.gunType(b).equals("pistol") && mateUnarmedNear(p) ? -1 : HotbarRules.LARGE_A;
        if (b.isEmpty()) return !AiItems.gunType(a).equals("pistol") && mateUnarmedNear(p) ? -1 : HotbarRules.LARGE_B;
        if (AiItems.gunType(a).equals("pistol")) return HotbarRules.LARGE_A;
        if (AiItems.gunType(b).equals("pistol")) return HotbarRules.LARGE_B;
        boolean ca = AiItems.isCloseRange(AiItems.gunType(a)), cb = AiItems.isCloseRange(AiItems.gunType(b));
        // 兩把同一類射程、新槍剛好是缺的那類：換掉備彈少的那把
        if (ca == cb && AiItems.isCloseRange(type) != ca && !type.equals("rpg")) {
            return AiItems.reserve(p, a) <= AiItems.reserve(p, b) ? HotbarRules.LARGE_A : HotbarRules.LARGE_B;
        }
        return -1;
    }

    /** 依優先順序拿一件想要的東西。沒有想拿的了回傳 false。 */
    private boolean takeOne(Container crate) {
        // 開局速發育：先拿槍和子彈，再護甲、醫療品，背包之後
        int[] order = brain.rushing() || (brain.support.cardsPending() && !brain.support.combatReady()) ? new int[] { 1, 3, 2, 4, 0, 5, 6 } : new int[] { 0, 1, 2, 3, 4, 5, 6 };
        for (int pass : order) {
            for (int i = 0; i < crate.getContainerSize(); i++) {
                ItemStack s = crate.getItem(i);
                if (s.isEmpty()) continue;
                boolean took = switch (pass) {
                    case 0 -> takeBackpack(crate, i, s);
                    case 1 -> takeGun(crate, i, s);
                    case 2 -> takeArmor(crate, i, s);
                    case 3 -> takeAmmo(crate, i, s);
                    case 4 -> (AiItems.isMedical(s) && AiItems.countMedical(self) < AiBag.MAX_MEDICAL
                        && insert(crate, i, AiBag.MAX_MEDICAL - AiItems.countMedical(self)))
                        || (AiItems.isBattery(s) && AiItems.countBatteries(self) < AiBag.MAX_BATTERIES
                        && insert(crate, i, AiBag.MAX_BATTERIES - AiItems.countBatteries(self)))
                        || (AiItems.isCore(s) && AiItems.findCore(self) < 0 && insert(crate, i, 1));
                    case 5 -> takeOther(crate, i, s);
                    default -> takeAttachment(crate, i, s);
                };
                if (took) {
                    crate.setChanged();
                    return true;
                }
            }
        }
        return false;
    }

    /** 走玩家的放置規則放進身上；放不下的留在箱子。 */
    private boolean insert(Container crate, int slot, int count) {
        ItemStack s = crate.getItem(slot);
        ItemStack part = s.copyWithCount(Math.min(count, s.getCount()));
        int moved = HotbarRules.insert(self, part).moved();
        if (moved <= 0) return false;
        com.provinggrounds.modes.br.PickupSound.play(self); // 拿東西的聲音（別人聽得到）
        ItemStack rest = s.copy();
        rest.shrink(moved);
        crate.setItem(slot, rest);
        return true;
    }

    private boolean takeBackpack(Container crate, int slot, ItemStack s) {
        return s.getItem() instanceof BackpackItem && Backpack.level(s) > Backpack.level(self) && insert(crate, slot, 1);
    }

    private boolean takeGun(Container crate, int slot, ItemStack s) {
        if (!AiItems.isGun(s)) return false;
        int into = gunSlotFor(self, s);
        if (into < 0) return false;
        Inventory inv = self.getInventory();
        ItemStack old = inv.getItem(into).copy();
        inv.setItem(into, s.copy());
        crate.setItem(slot, old);
        if (inv.selected == into) TaczBot.draw(self);
        return true;
    }

    private boolean takeArmor(Container crate, int slot, ItemStack s) {
        if (!(s.getItem() instanceof ArmorItem armor)) return false;
        EquipmentSlot es = armor.getEquipmentSlot();
        ItemStack worn = self.getItemBySlot(es);
        if (AiItems.armorScore(s) <= AiItems.armorScore(worn) + 0.1) return false;
        ItemStack old = worn.copy();
        self.setItemSlot(es, s.copy());
        crate.setItem(slot, old);
        return true;
    }

    private boolean takeAmmo(Container crate, int slot, ItemStack s) {
        int room = AiAmmoManager.remaining(self, s); // 只拿到上限為止，多的留在箱內
        return room > 0 && insert(crate, slot, room);
    }

    private boolean takeOther(Container crate, int slot, ItemStack s) {
        HotbarRules.Kind kind = HotbarRules.kind(s);
        if (kind == HotbarRules.Kind.THROWABLE) return AiItems.isThrowable(s) && AiItems.countThrowables(self) < AiBag.MAX_THROWABLES && insert(crate, slot, 1);
        if (kind == HotbarRules.Kind.SPECIAL) { // 只撿會用的；特殊道具欄滿了就放不進去
            return AiSupport.canUse(SpecialItem.typeOf(s)) && insert(crate, slot, s.getCount());
        }
        if (kind == HotbarRules.Kind.MELEE) {
            return self.getInventory().getItem(HotbarRules.PISTOL).isEmpty() && insert(crate, slot, 1);
        }
        return false;
    }

    private boolean takeAttachment(Container crate, int slot, ItemStack s) {
        if (!GunCompat.isAttachment(s)) return false;
        for (int g = HotbarRules.LARGE_A; g <= HotbarRules.LARGE_B; g++) {
            ItemStack gun = self.getInventory().getItem(g);
            if (!AiItems.attachmentUpgrade(gun, s)) continue;
            ItemStack old = GunCompat.installAttachment(self, gun, s.copyWithCount(1));
            if (old == null) continue;
            ItemStack rest = s.copy();
            rest.shrink(1);
            if (rest.isEmpty()) {
                crate.setItem(slot, old); // 換下來的舊配件放回原處
            } else {
                crate.setItem(slot, rest);
                if (!old.isEmpty()) {
                    HotbarRules.insert(self, old);
                    if (!old.isEmpty()) HotbarRules.dropAtFeet(self, old);
                }
            }
            return true;
        }
        return false;
    }

    /** 背包裡有比身上好的護甲（隊友給的、撿到的）就換上。 */
    private void equipSpareArmor() {
        Inventory inv = self.getInventory();
        for (int i = 5; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (!AiItems.usable(self, i) || !(s.getItem() instanceof ArmorItem armor)) continue;
            EquipmentSlot es = armor.getEquipmentSlot();
            ItemStack worn = self.getItemBySlot(es);
            if (AiItems.armorScore(s) > AiItems.armorScore(worn) + 0.1) {
                ItemStack old = worn.copy();
                self.setItemSlot(es, s.copy());
                inv.setItem(i, old);
            }
        }
    }

    /** 除錯面板用。 */
    int sharedItems() { return parcels.size() + gifts.size(); }
}
