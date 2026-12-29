package com.provinggrounds.modes.br;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.block.PortBlocks;
import com.provinggrounds.config.PGConfig;
import com.provinggrounds.core.BlockBudget;
import com.provinggrounds.data.BRLayoutStore;
import com.provinggrounds.data.BRMapLayout;
import com.provinggrounds.data.BRMapPresets;
import com.provinggrounds.data.HarborPort;
import com.provinggrounds.data.HarborWorks;
import com.provinggrounds.data.MapRegistry;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.network.CargoShipPacket;
import com.provinggrounds.network.PGNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 檔案: CargoShip.java
 * 目的: 鐵灣港城的地圖機制「貨輪定時靠港」（第 29 批）。
 *   開局依佈局紀錄選一處海岸（{@link HarborPort}），用方塊蓋碼頭、龍門吊並挖出航道；全部經過方塊帳本，對局結束或當機後都會還原，不必重新生成地圖。
 *   貨輪航行時只有客戶端畫面（ui/CargoShipRenderer，依這裡送的階段與時間推算位置），靠妥後換成真的方塊可以上船，離港前再換回去。
 *   吊臂把物資貨櫃逐個吊到碼頭：貨櫃＝空投箱方塊的另一種外觀，沿用空投的開箱、AI 爭奪、爆炸搬移與清理（{@link AirdropManager#placeCargo}）。
 *   碼頭已在圈外、縮圈前來不及卸完、決賽圈時不靠港。數值在 [battle_royale.map_hazards] cargo_*。
 * 執行者：伺服器。
 */
public final class CargoShip {

    private CargoShip() {}

    /** 順序會送給客戶端，不可改。 */
    public enum Phase { NONE, WAITING, SAIL_IN, DOCKING, UNLOADING, STAYING, UNDOCKING, SAIL_OUT, ENDED }

    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    /** 換成方塊（或收回）前後，客戶端畫的船多留幾 tick，避免閃一下空白。 */
    private static final int SWAP_TICKS = 12;
    private static final int COLUMNS_PER_TICK = 48;

    @Nullable private static ServerLevel level;
    @Nullable private static HarborPort.Site site;
    private static Phase phase = Phase.NONE;
    /** 目前階段已過 tick。 */
    private static int age;
    private static int waitTicks, containers;
    private static boolean warned;

    private static final ArrayDeque<Runnable> BUILD = new ArrayDeque<>();
    private static final ArrayDeque<HarborWorks.Cell> PLACE = new ArrayDeque<>();
    /** 貨輪方塊取代掉的原本方塊（離港時還原）。 */
    private static final LinkedHashMap<BlockPos, BlockState> BEFORE = new LinkedHashMap<>();
    private static final ArrayDeque<BlockPos> REMOVE = new ArrayDeque<>();

    // ═════════════════════════════════════════════════════════════════════════
    // 選址
    // ═════════════════════════════════════════════════════════════════════════

    private record Cached(long seed, int cx, int cz, List<HarborPort.Site> sites) {}
    private static final Map<Integer, Cached> SITES = new HashMap<>();

    /** 這張圖能蓋碼頭的位置（沒有佈局紀錄、不是鐵灣港城就是空的）；結果依佈局快取。 */
    private static List<HarborPort.Site> sites(net.minecraft.server.MinecraftServer server, MapRegistry.BRMap map) {
        BRMapPresets.Preset preset = BRMapPresets.byDisplayName(map.name);
        if (preset == null || preset.theme() != BRMapPresets.Theme.HARBOR) return List.of();
        int[] c = map.gridCenter();
        BRMapLayout.Plan plan = BRLayoutStore.get(server).find(map.id, preset, c[0], c[1]);
        if (plan == null) return List.of();
        Cached old = SITES.get(map.id);
        if (old != null && old.seed == plan.preset.seed() && old.cx == c[0] && old.cz == c[1]) return old.sites;
        List<HarborPort.Site> found = HarborPort.sites(plan);
        SITES.put(map.id, new Cached(plan.preset.seed(), c[0], c[1], found));
        return found;
    }

    /** 大地圖特色欄用：這張圖的碼頭蓋不蓋得成。 */
    public static boolean available(MapRegistry.BRMap map) {
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        return server != null && !sites(server, map).isEmpty();
    }

    /** 抽幾個點比對實際地面與佈局紀錄：舊版本生成、或被大幅改過的地形不蓋。 */
    private static boolean matches(ServerLevel level, HarborPort.Site s, BRMapLayout.Plan plan) {
        int bad = 0, n = 0;
        for (int[] p : new int[][] { { -15, 4 }, { 0, 4 }, { 15, 4 }, { -15, 14 }, { 0, 14 }, { 15, 14 }, { 0, -s.walk() - 2 }, { 0, -s.walk() / 2 }, { 0, 30 }, { 40, 16 }, { -40, 16 } }) {
            int x = s.x(p[0], p[1]), z = s.z(p[0], p[1]);
            level.getChunk(x >> 4, z >> 4);
            int y = level.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z) - 1;
            n++;
            if (Math.abs(y - plan.surfaceY(x, z)) > 2) bad++;
        }
        return bad * 3 <= n;
    }

    // ═════════════════════════════════════════════════════════════════════════
    // 生命週期
    // ═════════════════════════════════════════════════════════════════════════

    /** 開局呼叫；一定要在 BlockLedger.beginMatch 之後（結束與當機才會還原）。 */
    public static void begin(ServerLevel in, MapRegistry.BRMap map) {
        reset();
        if (MapHazards.kind() != MapHazards.Kind.CARGO) return;
        containers = PGConfig.SERVER.cargoContainers.get();
        BRMapPresets.Preset preset = BRMapPresets.byDisplayName(map.name);
        int[] c = map.gridCenter();
        BRMapLayout.Plan plan = preset == null ? null : BRLayoutStore.get(in.getServer()).find(map.id, preset, c[0], c[1]);
        if (plan != null) for (HarborPort.Site s : sites(in.getServer(), map)) if (matches(in, s, plan)) { site = s; break; }
        if (site == null) {
            ProvingGroundsMod.LOGGER.warn("[CargoShip] 地圖 #{} {} 沒有可用的碼頭位置（佈局紀錄{}），這局沒有貨輪；備份世界後用 /pg map generate regen {} harbor 重新生成即可。",
                map.id, map.name, plan == null ? "不存在" : "存在但海岸不合適或地形不符", map.id);
            return;
        }
        level = in;
        setPhase(Phase.WAITING);
        waitTicks = PGConfig.SERVER.cargoFirstDelay.get() * 20;
        planBuild(in, site);
        ProvingGroundsMod.LOGGER.info("[CargoShip] 碼頭位置 {}，待施工 {} 批", site, BUILD.size());
    }

    /** 對局結束或強制停止：方塊由 BlockLedger 還原，貨櫃由 AirdropManager.cleanupAll 清掉。可重複呼叫。 */
    public static void stop() {
        boolean was = site != null;
        reset();
        if (was) PGNetwork.sendToAll(CargoShipPacket.none());
    }

    private static void reset() {
        level = null;
        site = null;
        phase = Phase.NONE;
        age = 0;
        waitTicks = 0;
        warned = false;
        BUILD.clear();
        PLACE.clear();
        BEFORE.clear();
        REMOVE.clear();
    }

    public static boolean active() { return site != null; }

    // ── 碼頭施工 ────────────────────────────────────────────────────────────

    /** 先挖航道，再蓋棧橋與碼頭；排進佇列分到後面的 tick 做（開局準備階段有好幾秒）。 */
    private static void planBuild(ServerLevel lv, HarborPort.Site s) {
        List<long[]> cols = new ArrayList<>();
        for (long c : HarborPort.channel(s)) {
            int u = HarborPort.cellU(c), v = HarborPort.cellV(c);
            cols.add(new long[] { s.x(u, v), s.z(u, v) });
        }
        cols.sort(Comparator.<long[]>comparingLong(a -> a[0] >> 4).thenComparingLong(a -> a[1] >> 4)); // 同區塊一起做
        for (int i = 0; i < cols.size(); i += COLUMNS_PER_TICK) {
            List<long[]> part = cols.subList(i, Math.min(cols.size(), i + COLUMNS_PER_TICK));
            BUILD.add(() -> { for (long[] a : part) dig(lv, (int) a[0], (int) a[1], s.waterY() - HarborPort.CLEAR + 1, s.waterY()); });
        }
        BUILD.add(() -> {
            for (int u = -HarborPort.QUAY; u <= HarborPort.QUAY; u++) for (int v = 0; v <= HarborPort.DEPTH; v++) dig(lv, s.x(u, v), s.z(u, v), s.deckY() + 1, s.waterY());
        });
        BUILD.add(() -> buildWalkway(lv, s));
        List<HarborWorks.Cell> quay = HarborWorks.quay();
        for (int i = 0; i < quay.size(); i += 250) {
            List<HarborWorks.Cell> part = quay.subList(i, Math.min(quay.size(), i + 250));
            BUILD.add(() -> { for (HarborWorks.Cell c : part) quayCell(lv, s, c); });
        }
        BUILD.add(() -> {
            for (HarborWorks.Rung r : HarborWorks.ladders()) {
                BlockPos p = s.at(r.u(), s.waterY() + r.y(), r.v());
                BlockState st = lv.getBlockState(p);
                BlockState rung = Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, direction(s, r.du(), r.dv()))
                    .setValue(LadderBlock.WATERLOGGED, st.getFluidState().is(FluidTags.WATER));
                if (st.canBeReplaced() && rung.canSurvive(lv, p)) lv.setBlock(p, rung, FLAGS);
            }
        });
    }

    /** 把一欄從 fromY 起的自然方塊清掉（水面以下補水）；有方塊實體的不動。 */
    private static void dig(ServerLevel lv, int x, int z, int fromY, int waterY) {
        int top = Math.min(lv.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z), waterY + 24); // getHeight 會載入區塊
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int y = Math.max(top, waterY); y >= fromY; y--) {
            BlockState st = lv.getBlockState(p.set(x, y, z));
            BlockState want = y <= waterY ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState();
            if (st == want || st.isAir() && y > waterY || st.hasBlockEntity() || st.getDestroySpeed(lv, p) < 0) continue;
            lv.setBlock(p.immutable(), want, FLAGS);
        }
    }

    private static void quayCell(ServerLevel lv, HarborPort.Site s, HarborWorks.Cell c) {
        BlockPos p = s.at(c.u(), s.waterY() + c.y(), c.v());
        BlockState st = lv.getBlockState(p);
        if (c.y() < HarborPort.DECK && !st.canBeReplaced()) return; // 樁柱只補在水裡
        if (!st.hasBlockEntity()) lv.setBlock(p, c.part().state(), FLAGS);
    }

    private static void buildWalkway(ServerLevel lv, HarborPort.Site s) {
        Direction up = direction(s, 0, -1);
        for (HarborWorks.Step step : HarborWorks.walkway(s)) {
            for (int u = -HarborPort.WALK_HALF; u <= HarborPort.WALK_HALF; u++) {
                BlockPos p = s.at(u, step.y(), step.v());
                dig(lv, p.getX(), p.getZ(), step.y() + 1, s.waterY());
                if (step.stair()) {
                    lv.setBlock(p, Blocks.STONE_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, up), FLAGS);
                    p = p.below();
                }
                if (!lv.getBlockState(p).hasBlockEntity()) lv.setBlock(p, PortBlocks.Part.CONCRETE.state(), FLAGS);
                if (step.v() % 6 == 0 && Math.abs(u) == HarborPort.WALK_HALF) { // 樁柱
                    for (int y = p.getY() - 1; y > s.waterY() - 10; y--) {
                        BlockPos q = new BlockPos(p.getX(), y, p.getZ());
                        if (!lv.getBlockState(q).canBeReplaced()) break;
                        lv.setBlock(q, PortBlocks.Part.CONCRETE.state(), FLAGS);
                    }
                }
            }
            if (step.v() % 12 == 0) { // 欄邊的燈
                for (int u : new int[] { -HarborPort.WALK_HALF, HarborPort.WALK_HALF }) lv.setBlock(s.at(u, step.y() + 1, step.v()), PortBlocks.Part.LAMP.state(), FLAGS);
            }
        }
        // 接岸處：地面比路面低一格時鋪一排半磚
        for (int u = -HarborPort.WALK_HALF; u <= HarborPort.WALK_HALF; u++) {
            BlockPos p = s.at(u, s.walk() > 0 ? s.walkY(s.walk()) : s.deckY(), -s.walk() - 1);
            BlockState below = lv.getBlockState(p.below());
            if (lv.getBlockState(p).canBeReplaced() && !below.canBeReplaced() && below.getFluidState().isEmpty()) {
                lv.setBlock(p, Blocks.SMOOTH_STONE_SLAB.defaultBlockState(), FLAGS);
            }
        }
    }

    private static Direction direction(HarborPort.Site s, int du, int dv) {
        return Direction.getNearest(HarborPort.dx(s.turn(), du, dv), 0, HarborPort.dz(s.turn(), du, dv));
    }

    // ═════════════════════════════════════════════════════════════════════════
    // 每 tick（登機準備、飛機、進行中都會呼叫；circle 為 null＝還沒進第一階段，只施工不計時）
    // ═════════════════════════════════════════════════════════════════════════

    public static void tick(@Nullable Circle circle, AirdropManager drops) {
        ServerLevel lv = level;
        HarborPort.Site s = site;
        if (lv == null || s == null) return;
        if (!BUILD.isEmpty()) {
            if (BlockBudget.take(300) > 0) BUILD.poll().run();
            return;
        }
        if (circle == null) {
            if (age++ % 20 == 0) sync();
            return;
        }
        if (phase != Phase.WAITING && phase != Phase.ENDED && age % 200 == 0) keepLoaded(lv, s);
        switch (phase) {
            case WAITING -> {
                if (over(circle, s)) {
                    setPhase(Phase.ENDED);
                    return;
                }
                if (waitTicks > 0) waitTicks--;
                if ((waitTicks <= 0 || lastChance(circle, s)) && age % 20 == 0 && canArrive(circle, s)) {
                    keepLoaded(lv, s);
                    drops.removeCargo(); // 上一趟剩下的空貨櫃收走，空出卸貨位置
                    setPhase(Phase.SAIL_IN);
                    say("貨輪正駛向碼頭，約 " + sailTicks() / 20 + " 秒後靠港，將卸下 " + containers + " 個高階物資貨櫃！" + where(s), ChatFormatting.YELLOW);
                    horn(1.0f);
                    return;
                }
            }
            case SAIL_IN -> {
                if (age >= sailTicks()) {
                    PLACE.addAll(HarborWorks.ship(s.side()));
                    for (int i = 0; i < containers; i++) PLACE.addAll(HarborWorks.supply(s.side(), i));
                    setPhase(Phase.DOCKING);
                    return;
                }
            }
            case DOCKING -> {
                if (placeShip(lv, s)) {
                    freeEntities(lv, s);
                    setPhase(Phase.UNLOADING);
                    say("貨輪已靠港，吊臂開始卸貨！" + where(s), ChatFormatting.YELLOW);
                    horn(1.2f);
                    return;
                }
            }
            case UNLOADING -> {
                int pick = HarborWorks.picksAt(age, containers), drop = HarborWorks.dropsAt(age, containers);
                if (pick >= 0) {
                    for (HarborWorks.Cell c : HarborWorks.supply(s.side(), pick)) {
                        BlockPos p = s.at(c.u(), s.waterY() + c.y(), c.v());
                        if (lv.getBlockState(p).is(PortBlocks.Part.SUPPLY.state().getBlock())) lv.setBlock(p, Blocks.AIR.defaultBlockState(), FLAGS);
                    }
                    soundAt(lv, s, HarborWorks.slotU(s.side(), pick), HarborPort.SHIP_V, SoundEvents.PISTON_EXTEND, 0.6f);
                }
                if (drop >= 0) dropContainer(lv, s, drop, drops);
                if (age >= containers * HarborWorks.CYCLE) {
                    warned = false;
                    setPhase(Phase.STAYING);
                    return;
                }
            }
            case STAYING -> {
                int stay = PGConfig.SERVER.cargoStaySeconds.get() * 20;
                if (!warned && age >= stay - 200) {
                    warned = true;
                    say("貨輪即將離港，船上的人請儘快下船！", ChatFormatting.GOLD);
                    horn(1.0f);
                }
                if (age >= stay) {
                    setPhase(Phase.UNDOCKING);
                    return;
                }
            }
            case UNDOCKING -> {
                if (age == SWAP_TICKS) {
                    REMOVE.addAll(BEFORE.keySet());
                }
                if (age > SWAP_TICKS && removeShip(lv)) {
                    setPhase(Phase.SAIL_OUT);
                    return;
                }
            }
            case SAIL_OUT -> {
                if (age >= sailTicks()) {
                    waitTicks = PGConfig.SERVER.cargoIntervalSeconds.get() * 20;
                    setPhase(Phase.WAITING);
                    return;
                }
            }
            default -> {}
        }
        age++;
        if (age % 20 == 0) sync();
    }

    private static int sailTicks() { return PGConfig.SERVER.cargoSailSeconds.get() * 20; }

    private static void setPhase(Phase p) {
        phase = p;
        age = 0;
        if (level != null) sync();
    }

    private static void sync() {
        HarborPort.Site s = site;
        if (s != null) PGNetwork.sendToAll(new CargoShipPacket(s, phase, age, sailTicks(), containers));
    }

    /** 碼頭已經在圈外、或進入決賽圈：這局不會再來。 */
    private static boolean over(Circle c, HarborPort.Site s) {
        return c.inFinal() || c.finished() || c.started() && c.isOutside(s.x(0, HarborWorks.DROP_V), s.z(0, HarborWorks.DROP_V));
    }

    /** 下一圈還包含碼頭，或縮圈前來得及靠港卸完再留 15 秒給大家搶，才進港。 */
    private static boolean canArrive(Circle c, HarborPort.Site s) {
        if (c.nextRadius() < 0) return false;
        double d = Math.hypot(s.x(0, HarborWorks.DROP_V) - c.nextX(), s.z(0, HarborWorks.DROP_V) - c.nextZ());
        if (d <= c.nextRadius()) return true;
        return !c.isShrinking() && c.secondsLeft() >= visitSeconds();
    }

    /** 航行、卸貨再加 15 秒讓人搶。 */
    private static int visitSeconds() { return PGConfig.SERVER.cargoSailSeconds.get() + containers * HarborWorks.CYCLE / 20 + 15; }

    /** 碼頭不在下一圈內、再等就來不及在縮圈前卸完：不等排定時間，提早進港。 */
    private static boolean lastChance(Circle c, HarborPort.Site s) {
        return !c.isShrinking() && c.secondsLeft() <= visitSeconds() + 3
            && Math.hypot(s.x(0, HarborWorks.DROP_V) - c.nextX(), s.z(0, HarborWorks.DROP_V) - c.nextZ()) > c.nextRadius();
    }

    private static void keepLoaded(ServerLevel lv, HarborPort.Site s) {
        BlockPos p = s.at(0, s.waterY(), 9);
        lv.getChunkSource().addRegionTicket(TicketType.PORTAL, new ChunkPos(p), 3, p); // 15 秒自動失效，不會存檔
    }

    // ── 靠港與離港 ──────────────────────────────────────────────────────────

    private static boolean placeShip(ServerLevel lv, HarborPort.Site s) {
        int n = BlockBudget.take(PLACE.size());
        for (int i = 0; i < n; i++) {
            HarborWorks.Cell c = PLACE.poll();
            BlockPos p = s.at(c.u(), s.waterY() + c.y(), c.v());
            BlockState old = lv.getBlockState(p);
            if (old.hasBlockEntity() || old.getBlock() instanceof PortBlocks.PortBlock) continue;
            BEFORE.put(p, old);
            lv.setBlock(p, c.part().state(), FLAGS);
        }
        return PLACE.isEmpty();
    }

    /** 收回船的方塊（只收還是船的格子），水與空氣放回原樣。 */
    private static boolean removeShip(ServerLevel lv) {
        int n = BlockBudget.take(REMOVE.size());
        for (int i = 0; i < n; i++) {
            BlockPos p = REMOVE.poll();
            BlockState old = BEFORE.get(p);
            if (old != null && lv.getBlockState(p).getBlock() instanceof PortBlocks.PortBlock) lv.setBlock(p, old, FLAGS);
        }
        if (!REMOVE.isEmpty()) return false;
        BEFORE.clear();
        return true;
    }

    private static AABB box(HarborPort.Site s, int u0, int y0, int v0, int u1, int y1, int v1) {
        return new AABB(s.at(u0, y0, v0)).minmax(new AABB(s.at(u1, y1, v1)));
    }

    /** 船變成方塊時卡在船身裡的人移到甲板上。 */
    private static void freeEntities(ServerLevel lv, HarborPort.Site s) {
        int deck = s.deckY() + 1;
        for (LivingEntity e : lv.getEntitiesOfClass(LivingEntity.class, box(s, -HarborPort.SHIP_LEN, s.waterY() - 2, HarborPort.SHIP_V - HarborPort.SHIP_HALF,
            HarborPort.SHIP_LEN, s.waterY() + 11, HarborPort.SHIP_V + HarborPort.SHIP_HALF))) {
            if (e.isSpectator()) continue;
            if (e.getY() >= deck - 0.05 && lv.noCollision(e, e.getBoundingBox().deflate(0.05))) continue;
            if (!shipColumn(s, e.blockPosition())) continue;
            for (int y = deck; y < deck + 14; y++) {
                if (!lv.noCollision(e, e.getBoundingBox().move(0, y - e.getY(), 0).deflate(0.05))) continue;
                e.teleportTo(e.getX(), y, e.getZ());
                e.resetFallDistance();
                break;
            }
        }
    }

    private static boolean shipColumn(HarborPort.Site s, BlockPos p) {
        return Math.abs(s.u(p.getX(), p.getZ())) <= HarborPort.SHIP_LEN && Math.abs(s.v(p.getX(), p.getZ()) - HarborPort.SHIP_V) <= HarborPort.SHIP_HALF;
    }

    private static void dropContainer(ServerLevel lv, HarborPort.Site s, int i, AirdropManager drops) {
        int u = HarborWorks.slotU(s.side(), i);
        BlockPos center = s.at(u, s.waterY() + HarborWorks.BOX_Y, HarborWorks.DROP_V);
        // 站在卸貨位置的人推到靠船那側的走道
        Vec3 aside = Vec3.atBottomCenterOf(s.at(u, s.deckY() + 1, HarborWorks.DROP_V + 3));
        for (LivingEntity e : lv.getEntitiesOfClass(LivingEntity.class, new AABB(center).inflate(1))) {
            if (!e.isSpectator()) e.teleportTo(aside.x, aside.y, aside.z);
        }
        drops.placeCargo(center);
        soundAt(lv, s, u, HarborWorks.DROP_V, SoundEvents.ANVIL_LAND, 0.5f);
        if (i == containers - 1) say(containers + " 個物資貨櫃已全部卸到碼頭！" + where(s), ChatFormatting.YELLOW);
    }

    // ── 查詢 ────────────────────────────────────────────────────────────────

    /** 大地圖標記：碼頭位置、貨輪是否正在進港或靠港、顯示文字。 */
    public record Point(int x, int z, boolean busy, String name) {}

    @Nullable
    public static Point mapPoint() {
        HarborPort.Site s = site;
        if (s == null) return null;
        String name = switch (phase) {
            case SAIL_IN -> "貨輪進港中";
            case DOCKING, UNLOADING -> "貨輪卸貨中";
            case STAYING -> "貨輪停靠中";
            case UNDOCKING, SAIL_OUT -> "貨輪離港";
            default -> "碼頭";
        };
        return new Point(s.x(0, 5), s.z(0, 5), phase.ordinal() >= Phase.SAIL_IN.ordinal() && phase.ordinal() <= Phase.STAYING.ordinal(), name);
    }

    /** 這格不能放墓碑：貨輪停靠範圍（離港會懸空）與卸貨位置。 */
    public static boolean blocksTombstone(BlockPos p) {
        HarborPort.Site s = site;
        if (s == null || Math.abs(p.getY() - s.waterY()) > 14) return false;
        if (shipColumn(s, p)) return true;
        int v = s.v(p.getX(), p.getZ());
        return Math.abs(s.u(p.getX(), p.getZ())) <= HarborPort.QUAY && Math.abs(v - HarborWorks.DROP_V) <= 1;
    }

    /** 死在船上的人，墓碑改從碼頭靠船側的走道開始找位置；其他地方原樣回傳。 */
    public static BlockPos tombstoneStart(BlockPos p) {
        HarborPort.Site s = site;
        if (s == null || !BUILD.isEmpty() || Math.abs(p.getY() - s.waterY()) > 14 || !shipColumn(s, p)) return p;
        return s.at(s.u(p.getX(), p.getZ()), s.deckY() + 1, HarborWorks.DROP_V + 3);
    }

    /** 這格是貨輪或碼頭的方塊（空投不落在上面）。 */
    public static boolean isPort(BlockState st) { return st.getBlock() instanceof PortBlocks.PortBlock; }

    /** 測試指令：不等時間、不看縮圈，立刻讓貨輪進港。失敗回傳原因。 */
    @Nullable
    public static String force() {
        if (site == null) return "這局沒有貨輪機制（不是鐵灣港城，或沒有合適的碼頭位置，原因見伺服器日誌）。";
        if (!BattleRoyaleMode.get().isInPlay()) return "要等對局進入第一階段。";
        if (!BUILD.isEmpty()) return "碼頭還在施工。";
        if (phase != Phase.WAITING && phase != Phase.ENDED) return "貨輪已經在路上或靠港中。";
        var drops = BattleRoyaleMode.get().airdrops();
        if (drops != null) drops.removeCargo();
        keepLoaded(level, site);
        setPhase(Phase.SAIL_IN);
        say("貨輪正駛向碼頭，約 " + sailTicks() / 20 + " 秒後靠港，將卸下 " + containers + " 個高階物資貨櫃！" + where(site), ChatFormatting.YELLOW);
        horn(1.0f);
        return null;
    }

    // ── 廣播與音效 ──────────────────────────────────────────────────────────

    private static String where(HarborPort.Site s) { return "（X=" + s.x(0, 5) + "  Z=" + s.z(0, 5) + "）"; }

    private static void say(String text, ChatFormatting color) {
        BattleRoyaleMode.get().announce(Component.literal("[貨輪] ").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD)
            .append(Component.literal(text).withStyle(style -> style.withColor(color).withBold(false))));
    }

    /** 汽笛：全場聽得到。 */
    private static void horn(float pitch) {
        if (level == null) return;
        for (ServerPlayer p : level.getServer().getPlayerList().getPlayers()) p.playNotifySound(SoundEvents.RAID_HORN.value(), SoundSource.AMBIENT, 24f, 0.5f * pitch);
    }

    private static void soundAt(ServerLevel lv, HarborPort.Site s, int u, int v, SoundEvent sound, float pitch) {
        lv.playSound(null, s.at(u, s.deckY() + 2, v), sound, SoundSource.BLOCKS, 2f, pitch);
    }
}
