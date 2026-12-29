package com.provinggrounds.modes.br;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.config.PGConfig;
import com.provinggrounds.data.MapRegistry;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.ai.AISoundEventBus;
import com.provinggrounds.special.GlowManager;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.block.BellBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BellAttachType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 檔案: MapBells.java
 * 目的: 緋櫻古城的地圖機制「鐘樓」（第 22 批）。開局由 {@link MapHazards#begin} 呼叫 {@link #place}，在地圖上找幾處開闊平地蓋石磚鐘樓
 *   （3×3 平台＋四根矮牆柱＋屋頂，鐘掛在屋頂下），對局結束 {@link MapHazards#stop} 呼叫 {@link #restore} 完整還原原本的方塊。
 *   玩家右鍵敲鐘（手上不能拿槍，拿槍右鍵是開鏡；或按 F 鍵）：鐘聲傳得很遠（AI 也聽得到），而且鐘周圍一段距離內
 *   「敲鐘者以外所有敵人」對敲鐘者整隊發光幾秒（外框穿牆看得到、不顯示在地圖；被暴露的人會收到提示）。同一座鐘有冷卻。
 *   沒有鐘樓的地圖、非大逃殺進行中，這裡完全不作用。數值在 [battle_royale.map_hazards]。
 *   執行者：伺服器。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class MapBells {

    private MapBells() {}

    private record Saved(BlockPos pos, BlockState old) {}

    /** 蓋鐘樓改過的方塊（還原用，依序記錄、反向還原）。 */
    private static final List<Saved> SAVED = new ArrayList<>();
    /** 鐘的位置 → 下次可敲的世界時間。 */
    private static final Map<BlockPos, Long> BELLS = new HashMap<>();
    /** 鐘樓所有方塊（不給打壞）。 */
    private static final Set<BlockPos> TOWER = new HashSet<>();
    @Nullable private static ServerLevel placedIn;

    // ═════════════════════════════════════════════════════════════════════════
    // 蓋與還原
    // ═════════════════════════════════════════════════════════════════════════

    /** 在地圖上蓋鐘樓（開局呼叫）。找不到合適地點就少蓋，不會報錯。 */
    public static void place(ServerLevel level, MapRegistry.BRMap map) {
        restore(); // 保險：上一局沒還原乾淨的話先還原
        int want = PGConfig.SERVER.hazardBellCount.get();
        if (want <= 0) return;
        RandomSource r = level.getRandom();
        double minGap = Math.max(60.0, map.radius * 0.30);
        List<BlockPos> bases = new ArrayList<>();
        for (int n = 0; n < want; n++) {
            for (int tries = 0; tries < 40; tries++) {
                double a = r.nextDouble() * Math.PI * 2;
                double d = map.radius * (0.12 + r.nextDouble() * 0.58);
                int cx = Mth.floor(map.centerX + Math.cos(a) * d), cz = Mth.floor(map.centerZ + Math.sin(a) * d);
                int base = flatBase(level, cx, cz);
                if (base == Integer.MIN_VALUE) continue;
                BlockPos at = new BlockPos(cx, base, cz);
                boolean far = true;
                for (BlockPos o : bases) {
                    double dx = o.getX() - cx, dz = o.getZ() - cz;
                    if (dx * dx + dz * dz < minGap * minGap) { far = false; break; }
                }
                if (!far) continue;
                build(level, at);
                bases.add(at);
                break;
            }
        }
        placedIn = level;
        ProvingGroundsMod.LOGGER.info("[MapBells] 鐘樓 {} 座：{}", bases.size(), bases);
    }

    /** 對局結束：把鐘樓還原成原本的方塊。可重複呼叫。 */
    public static void restore() {
        ServerLevel level = placedIn;
        if (level != null) {
            for (int i = SAVED.size() - 1; i >= 0; i--) {
                Saved s = SAVED.get(i);
                level.setBlock(s.pos(), s.old(), 2 | 16);
            }
        }
        SAVED.clear();
        BELLS.clear();
        TOWER.clear();
        placedIn = null;
    }

    /**
     * 這個位置適不適合蓋：3×3 地面高度差最多 1、地面不是流體且頂面穩固、上方 4 層只有空氣／可取代的植物／樹葉。
     * 回傳平台上方第一層的 Y（鐘樓牆柱底），不合適回 {@link Integer#MIN_VALUE}。
     */
    private static int flatBase(ServerLevel level, int cx, int cz) {
        int hi = Integer.MIN_VALUE, lo = Integer.MAX_VALUE;
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            int h = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, cx + dx, cz + dz);
            hi = Math.max(hi, h);
            lo = Math.min(lo, h);
        }
        if (hi - lo > 1 || hi < level.getMinBuildHeight() + 3 || hi > level.getMaxBuildHeight() - 8) return Integer.MIN_VALUE;
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            BlockPos g = new BlockPos(cx + dx, hi - 2, cz + dz); // 平台下面那一格要是穩固的地面
            BlockState gs = level.getBlockState(g);
            if (!gs.getFluidState().isEmpty() || !gs.isFaceSturdy(level, g, Direction.UP)) return Integer.MIN_VALUE;
            for (int y = hi - 1; y <= hi + 3; y++) {
                BlockPos p = new BlockPos(cx + dx, y, cz + dz);
                BlockState s = level.getBlockState(p);
                if (y == hi - 1 && (!s.getFluidState().isEmpty() || s.hasBlockEntity())) return Integer.MIN_VALUE;
                if (y >= hi && !(s.isAir() || s.canBeReplaced() || s.is(BlockTags.LEAVES))) return Integer.MIN_VALUE;
                if (y >= hi && !s.getFluidState().isEmpty()) return Integer.MIN_VALUE;
            }
        }
        return hi;
    }

    private static void set(ServerLevel level, BlockPos pos, BlockState state) {
        SAVED.add(new Saved(pos.immutable(), level.getBlockState(pos)));
        level.setBlock(pos, state, 2 | 16);
        TOWER.add(pos.immutable());
    }

    private static void build(ServerLevel level, BlockPos c) {
        int base = c.getY();
        BlockState brick = Blocks.STONE_BRICKS.defaultBlockState();
        BlockState wall = Blocks.STONE_BRICK_WALL.defaultBlockState();
        BlockState slab = Blocks.STONE_BRICK_SLAB.defaultBlockState();
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            int x = c.getX() + dx, z = c.getZ() + dz;
            boolean corner = dx != 0 && dz != 0;
            set(level, new BlockPos(x, base - 1, z), brick);              // 平台（取代地表一層）
            for (int y = base; y <= base + 2; y++) {
                BlockPos p = new BlockPos(x, y, z);
                if (corner && y <= base + 2) set(level, p, wall);          // 四角矮牆柱
                else if (!level.getBlockState(p).isAir()) set(level, p, Blocks.AIR.defaultBlockState()); // 清掉植物與樹葉
            }
            set(level, new BlockPos(x, base + 3, z), dx == 0 && dz == 0 ? brick : slab); // 屋頂（中心整格好掛鐘）
        }
        BlockPos bell = new BlockPos(c.getX(), base + 2, c.getZ());
        BlockState bs = Blocks.BELL.defaultBlockState()
            .setValue(BellBlock.ATTACHMENT, BellAttachType.CEILING)
            .setValue(BellBlock.FACING, Direction.NORTH);
        set(level, bell, bs);
        BELLS.put(bell.immutable(), 0L);
    }

    // ═════════════════════════════════════════════════════════════════════════
    // 敲鐘
    // ═════════════════════════════════════════════════════════════════════════

    @SubscribeEvent
    public static void onUse(PlayerInteractEvent.RightClickBlock event) {
        if (BELLS.isEmpty() || event.getLevel().isClientSide || event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!(event.getEntity() instanceof ServerPlayer p) || !BELLS.containsKey(event.getPos())) return;
        event.setCanceled(true); // 由這裡處理，不讓原版再敲一次
        event.setCancellationResult(InteractionResult.SUCCESS);
        ring(p, event.getPos());
    }

    /** 鐘樓的方塊不給打壞（創造模式不擋）。 */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (TOWER.isEmpty() || !TOWER.contains(event.getPos()) || event.getPlayer().isCreative()) return;
        event.setCanceled(true);
    }

    private static void ring(ServerPlayer p, BlockPos pos) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        ServerLevel level = p.serverLevel();
        if (level != placedIn || !br.isInPlay() || p.isSpectator() || !br.isAliveParticipant(p.getUUID())) return;
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof BellBlock bell)) return; // 鐘已被炸掉
        long now = level.getGameTime();
        long ready = BELLS.getOrDefault(pos, 0L);
        if (now < ready) {
            p.displayClientMessage(Component.literal("鐘還在餘震，" + (int) Math.ceil((ready - now) / 20.0) + " 秒後才能再敲")
                .withStyle(ChatFormatting.GRAY), true);
            return;
        }
        PGConfig c = PGConfig.SERVER;
        BELLS.put(pos, now + c.hazardBellCooldown.get() * 20L);
        bell.attemptToRing(level, pos, Direction.NORTH); // 原版鐘聲與搖晃動畫（鐘聲遠處也聽得到，有方向）
        AISoundEventBus.noise(p, Vec3.atCenterOf(pos));

        double r = c.hazardBellRadius.get();
        double rr = r * r;
        Vec3 center = Vec3.atCenterOf(pos);
        int exposed = 0;
        for (ServerPlayer o : GlowManager.enemies(p)) {
            if (o.level() != level || !o.isAlive() || o.position().distanceToSqr(center) > rr) continue;
            GlowManager.add(o, GlowManager.Audience.TEAM, p, false, c.hazardBellGlowSeconds.get());
            exposed++;
        }
        p.displayClientMessage(Component.literal(exposed > 0
                ? "🔔 鐘聲響起！暴露了 " + exposed + " 名附近的敵人（" + c.hazardBellGlowSeconds.get() + " 秒）"
                : "🔔 鐘聲響起，附近沒有敵人（但聲音傳得很遠）")
            .withStyle(ChatFormatting.GOLD), true);
    }
}
