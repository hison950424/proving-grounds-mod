package com.provinggrounds.modes.br;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.block.MechanismConsoleBlock;
import com.provinggrounds.block.MechanismConsoleBlock.State;
import com.provinggrounds.config.PGConfig;
import com.provinggrounds.core.BlockBudget;
import com.provinggrounds.data.BRMapPresets;
import com.provinggrounds.data.CastleWorks;
import com.provinggrounds.data.CastleWorks.Cell;
import com.provinggrounds.data.CastleWorks.Mechanism;
import com.provinggrounds.data.MapRegistry;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.ai.AISoundEventBus;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: CastleMechanisms.java
 * 目的: 山吹城（機關城，第 27 批）的機關：三座橋、山道關門、大小城門。
 *   開局各自隨機開或關；拉機關台把「開」的關起來，過幾秒自動打開，之後冷卻一段時間才能再關；
 *   開局就關著的，拉一下就打開；縮圈開始時全部打開，縮圈期間不能關。數值在 [battle_royale.map_hazards] castle_*。
 *   位置不存檔，由 CastleWorks 依地圖種子重算；開局時世界裡找不到機關台（地形不是新版）就整局停用。
 *   BattleRoyaleMode 在方塊紀錄（BlockLedger）開始後呼叫 begin，所以中途當機也會被還原。
 */
public final class CastleMechanisms {

    private CastleMechanisms() {}

    /** 每排動作間隔（tick）、橋收回前的警告時間。 */
    private static final int ROW_TICKS = 2, BRIDGE_WARNING = 40;

    private static final class Unit {
        final Mechanism m;
        /** 目標狀態與目前已經「有方塊」的排數。 */
        boolean open;
        int solidRows;
        /** 還沒被拉過的開局關閉（不會自動打開，拉一下才開）。 */
        boolean sealed;
        long reopenAt = -1, readyAt, moveAt;

        Unit(Mechanism m) { this.m = m; }

        int wantRows() { return open == m.solidWhenOpen() ? m.rows().size() : 0; }

        boolean settled() { return solidRows == wantRows(); }
    }

    private static final List<Unit> UNITS = new ArrayList<>();
    @Nullable private static ServerLevel level;
    @Nullable private static BRMapPresets.Preset preset;
    private static int centerX, centerZ;
    private static long ticks;
    private static boolean shrinking;

    // ── 生命週期 ──────────────────────────────────────────────────────────────

    public static void begin(ServerLevel lv, MapRegistry.BRMap map) {
        reset();
        BRMapPresets.Preset p = map.castlePreset();
        if (p == null) return;
        int[] c = map.gridCenter();
        List<Mechanism> all = CastleWorks.mechanisms(p, c[0], c[1]);
        for (Mechanism m : all) {
            for (BlockPos at : m.consoles()) {
                if (lv.getBlockState(at).getBlock() instanceof MechanismConsoleBlock) continue;
                ProvingGroundsMod.LOGGER.warn("[CastleMechanisms] {} 的機關台不在 {}，地形與紀錄不符，這局停用機關", m.name(), at);
                return;
            }
        }
        level = lv;
        preset = p;
        centerX = c[0];
        centerZ = c[1];
        boolean on = PGConfig.SERVER.hazardsEnabled.get();
        double chance = PGConfig.SERVER.castleClosedChance.get();
        StringBuilder log = new StringBuilder();
        for (Mechanism m : all) {
            Unit u = new Unit(m);
            u.open = !on || lv.getRandom().nextDouble() >= chance;
            u.sealed = !u.open;
            force(u);
            UNITS.add(u);
            log.append(m.name()).append(u.open ? "＝開 " : "＝關 ");
        }
        ProvingGroundsMod.LOGGER.info("[CastleMechanisms] 開局狀態：{}", log);
    }

    /** 對局結束：全部打開。可重複呼叫。 */
    public static void stop() {
        if (level != null) {
            for (Unit u : UNITS) {
                u.open = true;
                u.sealed = false;
                u.reopenAt = -1;
                u.readyAt = 0;
                force(u);
            }
        }
        reset();
    }

    private static void reset() {
        UNITS.clear();
        level = null;
        preset = null;
        ticks = 0;
        shrinking = false;
    }

    /** 這局有機關（地形是新版山吹城）。 */
    public static boolean active() { return level != null; }

    /** 機關能不能操作（設定可關掉）。 */
    private static boolean playable() { return level != null && PGConfig.SERVER.hazardsEnabled.get(); }

    /** 每 tick 呼叫（飛機與進行階段）。 */
    public static void tick(boolean circleShrinking) {
        if (level == null) return;
        ticks++;
        if (circleShrinking && !shrinking) {
            boolean any = false;
            for (Unit u : UNITS) {
                if (!u.open) any = true;
                setOpen(u, true);
                u.sealed = false;
            }
            if (any) BattleRoyaleMode.get().announce(Component.literal("⚙ 縮圈開始，所有橋與城門都打開了").withStyle(ChatFormatting.GOLD));
        }
        shrinking = circleShrinking;
        for (Unit u : UNITS) {
            if (u.reopenAt >= 0 && ticks >= u.reopenAt) {
                setOpen(u, true);
                u.readyAt = ticks + PGConfig.SERVER.castleCooldownSeconds.get() * 20L;
            }
            if (!u.settled() && ticks >= u.moveAt) move(u);
            if (ticks % 10 == 0) refreshConsoles(u);
        }
    }

    private static void setOpen(Unit u, boolean open) {
        if (open) u.reopenAt = -1;
        if (u.open == open) return;
        u.open = open;
        u.moveAt = ticks;
        Vec3 at = Vec3.atCenterOf(u.m.center());
        level.playSound(null, at.x, at.y, at.z, open ? SoundEvents.IRON_DOOR_OPEN : SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 3.0f, 0.6f);
        refreshConsoles(u);
    }

    // ── 方塊動作 ──────────────────────────────────────────────────────────────

    /** 一次做完（開局、收場）。 */
    private static void force(Unit u) {
        boolean solid = u.wantRows() > 0;
        for (List<Cell> row : u.m.rows()) for (Cell c : row) set(u.m, c, solid);
        u.solidRows = u.wantRows();
        refreshConsoles(u);
    }

    /** 做下一排；方塊額度不夠或橋面位置有人就下次再試。 */
    private static void move(Unit u) {
        boolean place = u.solidRows < u.wantRows();
        List<Cell> row = u.m.rows().get(place ? u.solidRows : u.solidRows - 1);
        if (place) {
            for (LivingEntity e : inside(row)) {
                if (u.m.kind() == CastleWorks.Kind.BRIDGE) return; // 有人正好在橋面的位置（往下掉、爬繩）：等他離開
                pushOut(u.m, e);
            }
        }
        if (BlockBudget.take(row.size()) < row.size()) return;
        for (Cell c : row) set(u.m, c, place);
        u.solidRows += place ? 1 : -1;
        u.moveAt = ticks + ROW_TICKS;
        BlockPos at = row.get(row.size() / 2).pos();
        if ((u.solidRows & 1) == 0) level.playSound(null, at, SoundEvents.CHAIN_PLACE, SoundSource.BLOCKS, 1.6f, 0.7f);
    }

    private static List<LivingEntity> inside(List<Cell> row) {
        List<LivingEntity> out = new ArrayList<>();
        for (Cell c : row) {
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(c.pos()), e -> e.isAlive() && !e.isSpectator())) {
                if (!out.contains(e)) out.add(e);
            }
        }
        return out;
    }

    /** 關門時站在門板位置的人推到較近的那一側（門板 1 格厚，兩側是同高的門洞地面）。 */
    private static void pushOut(Mechanism m, LivingEntity e) {
        boolean alongX = m.across() == Direction.Axis.X;
        double mid = (alongX ? m.center().getX() : m.center().getZ()) + 0.5, at = alongX ? e.getX() : e.getZ();
        double to = mid + (at < mid ? -1 : 1) * (0.5 + e.getBbWidth() / 2 + 0.05);
        e.teleportTo(alongX ? to : e.getX(), e.getY(), alongX ? e.getZ() : to);
    }

    private static void set(Mechanism m, Cell c, boolean solid) {
        BlockState want = solid ? CastleWorks.solid(m, c.part()) : Blocks.AIR.defaultBlockState();
        if (level.getBlockState(c.pos()) != want) level.setBlock(c.pos(), want, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
    }

    private static void refreshConsoles(Unit u) {
        State want = !u.open ? State.CLOSED : ticks < u.readyAt || shrinking ? State.COOLDOWN : State.OPEN;
        for (BlockPos at : u.m.consoles()) {
            if (!level.isLoaded(at)) continue;
            BlockState s = level.getBlockState(at);
            if (s.getBlock() instanceof MechanismConsoleBlock && s.getValue(MechanismConsoleBlock.STATE) != want) {
                level.setBlock(at, s.setValue(MechanismConsoleBlock.STATE, want), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            }
        }
    }

    // ── 操作 ──────────────────────────────────────────────────────────────────

    /** 拉機關台（玩家與 AI 共用）。回傳有沒有動作。 */
    public static boolean use(ServerPlayer p, BlockPos at) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        if (!playable() || !br.isInPlay() || p.serverLevel() != level) {
            say(p, "機關只有在這張地圖的大逃殺進行中才能操作", ChatFormatting.GRAY);
            return false;
        }
        if (p.isSpectator() || !br.isAliveParticipant(p.getUUID()) || br.isDowned(p.getUUID())) return false;
        Unit u = null;
        for (Unit x : UNITS) if (x.m.consoles().contains(at)) u = x;
        if (u == null) return false;
        String name = u.m.name();
        if (!u.settled() || ticks < u.moveAt) {
            say(p, name + "正在動作中", ChatFormatting.YELLOW);
            return false;
        }
        if (!u.open) {
            if (!u.sealed) {
                say(p, name + "關閉中，" + seconds(u.reopenAt - ticks) + " 秒後自動打開", ChatFormatting.YELLOW);
                return false;
            }
            u.sealed = false;
            setOpen(u, true);
            u.readyAt = ticks + PGConfig.SERVER.castleCooldownSeconds.get() * 20L;
            say(p, "⚙ " + name + "打開了", ChatFormatting.GREEN);
        } else {
            if (shrinking) {
                say(p, "縮圈期間機關一律打開，不能關", ChatFormatting.YELLOW);
                return false;
            }
            if (ticks < u.readyAt) {
                say(p, name + "冷卻中，還要 " + seconds(u.readyAt - ticks) + " 秒", ChatFormatting.YELLOW);
                return false;
            }
            int secs = PGConfig.SERVER.castleCloseSeconds.get();
            boolean bridge = u.m.kind() == CastleWorks.Kind.BRIDGE;
            setOpen(u, false);
            u.reopenAt = ticks + secs * 20L;
            say(p, "⚙ " + name + (bridge ? "即將收起，" : "關上了，") + secs + " 秒後自動打開", ChatFormatting.GREEN);
            if (bridge) {
                u.moveAt = ticks + BRIDGE_WARNING;
                for (List<Cell> row : u.m.rows()) {
                    for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(row.get(0).pos()).inflate(7, 3, 7))) {
                        if (e instanceof ServerPlayer o && o != p) say(o, "⚠ " + name + "要收起來了，快離開橋面！", ChatFormatting.RED);
                    }
                }
            }
        }
        ProvingGroundsMod.LOGGER.info("[CastleMechanisms] {} 操作 {} → {}", p.getScoreboardName(), name, u.open ? "開" : "關");
        level.playSound(null, at, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 1.0f, 0.8f);
        AISoundEventBus.noise(p, Vec3.atCenterOf(at));
        return true;
    }

    private static long seconds(long t) { return Math.max(1, (t + 19) / 20); }

    private static void say(ServerPlayer p, String text, ChatFormatting color) {
        p.displayClientMessage(Component.literal(text).withStyle(color), true);
    }

    // ── 查詢 ──────────────────────────────────────────────────────────────────

    /** 大地圖標記（全體玩家都看得到開或關）。 */
    public record Point(String name, int x, int z, boolean open) {}

    public static List<Point> mapPoints() {
        if (level == null) return List.of();
        List<Point> out = new ArrayList<>(UNITS.size());
        for (Unit u : UNITS) out.add(new Point(u.m.name(), u.m.center().getX(), u.m.center().getZ(), u.open));
        return out;
    }

    @Nullable public static BRMapPresets.Preset preset() { return preset; }

    public static int centerX() { return centerX; }

    public static int centerZ() { return centerZ; }

    /** AI 選路用：機關的額外代價（格數）；0＝能走。 */
    public static double routeCost(int id) {
        Unit u = unit(id);
        if (u == null) return 0;
        if (passable(id)) return 0;
        // 開局關著的走過去拉一下就開；暫時關閉的要等，用剩餘秒數換算成走路距離
        return u.sealed ? 25 : 30 + Math.max(0, u.reopenAt - ticks) / 4.0;
    }

    /** 現在走得過去（打開而且動作做完了）。 */
    public static boolean passable(int id) {
        Unit u = unit(id);
        return u == null || u.open && u.settled();
    }

    /** 開局關著、要拉機關台才會開。 */
    public static boolean sealed(int id) {
        Unit u = unit(id);
        return u != null && u.sealed && playable();
    }

    /** 現在拉機關台就能關上（開著、動作做完、沒在冷卻、不在縮圈）。 */
    public static boolean canClose(int id) {
        Unit u = unit(id);
        return u != null && playable() && !shrinking && u.open && u.settled() && ticks >= u.moveAt && ticks >= u.readyAt;
    }

    /** 離這個位置最近的機關台。 */
    @Nullable
    public static BlockPos console(int id, Vec3 near) {
        Unit u = unit(id);
        if (u == null) return null;
        BlockPos best = null;
        for (BlockPos c : u.m.consoles()) if (best == null || c.distToCenterSqr(near) < best.distToCenterSqr(near)) best = c;
        return best;
    }

    @Nullable
    private static Unit unit(int id) {
        for (Unit u : UNITS) if (u.m.id() == id) return u;
        return null;
    }
}
