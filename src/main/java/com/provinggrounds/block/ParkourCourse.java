package com.provinggrounds.block;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.arena.ArenaManager;
import com.provinggrounds.modes.br.ai.AiPlayer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Display;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import javax.annotation.Nullable;
import java.util.*;

/**
 * 檔案: ParkourCourse.java
 * 目的: 跑酷方塊的計時、檢查點、返回、終點與排行榜（全部在伺服器端）。
 *   - 踩起點：計時歸零（站在上面一直歸零，離開才開始跑秒）。
 *   - 踩檢查點：記住重生位置。踩返回方塊：傳回最後的檢查點（沒有就回起點），計時繼續。
 *   - 踩終點：停止計時、記個人最佳、更新起點上方排行榜。同一玩家 1 秒內只處理一次。
 *   - 沒踩過起點就踩其他跑酷方塊：只提示，不做事。
 *   - 連結（選用）：拿終點方塊右鍵起點再放下，這個終點就只認那個起點；沒連結的終點任何起點都能用。
 *   存檔：world/data/provinggrounds_parkour_blocks.dat（跟跑庫塔分開）。執行者：玩家。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class ParkourCourse {

    private static final String BOARD_TAG = "pg_course_board";
    private static final int TOP = 10, END_COOLDOWN = 20, HINT_TICKS = 40, RETURN_COOLDOWN = 20;

    /** 玩家正在跑的一輪。 */
    private static final class Run {
        final BlockPos start;
        long startTick;
        @Nullable BlockPos checkpoint;
        Run(BlockPos start, long now) { this.start = start; this.startTick = now; }
    }

    private static final Map<UUID, Run> RUNS = new HashMap<>();
    private static final Map<UUID, BlockPos> PENDING = new HashMap<>();   // 選取中的起點
    private static final Map<UUID, BlockPos> STEPPED = new HashMap<>();   // stepOn 記下、下一個 tick 處理
    private static final Map<UUID, Long> END_UNTIL = new HashMap<>();
    private static final Map<UUID, Long> HINT_UNTIL = new HashMap<>();    // 提示顯示中，秒數先不蓋掉
    private static final Map<UUID, Long> RETURN_UNTIL = new HashMap<>();

    private ParkourCourse() {}

    // ── 存檔 ──

    public static final class Data extends SavedData {
        private static final SavedDataType<Data> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "provinggrounds_parkour_blocks"),
            Data::new,
            CompoundTag.CODEC.xmap(Data::load, d -> d.save(new CompoundTag()))
        );
        /** 終點 → 指定的起點。 */
        final Map<BlockPos, BlockPos> links = new HashMap<>();
        /** 起點 → 排行榜（玩家名字 → 最佳 tick）。 */
        final Map<BlockPos, Map<String, Long>> boards = new HashMap<>();

        static Data get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(TYPE);
        }

        static Data load(CompoundTag tag) {
            Data d = new Data();
            for (Tag t : tag.getListOrEmpty("links")) {
                if (!(t instanceof CompoundTag c)) continue;
                d.links.put(BlockPos.of(c.getLongOr("end", 0L)), BlockPos.of(c.getLongOr("start", 0L)));
            }
            for (Tag t : tag.getListOrEmpty("boards")) {
                if (!(t instanceof CompoundTag c)) continue;
                Map<String, Long> b = new HashMap<>();
                CompoundTag best = c.getCompoundOrEmpty("best");
                for (String k : best.keySet()) b.put(k, best.getLongOr(k, 0L));
                d.boards.put(BlockPos.of(c.getLongOr("start", 0L)), b);
            }
            return d;
        }

        public CompoundTag save(CompoundTag tag) {
            ListTag linkList = new ListTag();
            links.forEach((end, start) -> {
                CompoundTag c = new CompoundTag();
                c.putLong("end", end.asLong());
                c.putLong("start", start.asLong());
                linkList.add(c);
            });
            tag.put("links", linkList);
            ListTag boardList = new ListTag();
            boards.forEach((start, b) -> {
                CompoundTag c = new CompoundTag();
                c.putLong("start", start.asLong());
                CompoundTag best = new CompoundTag();
                b.forEach(best::putLong);
                c.put("best", best);
                boardList.add(c);
            });
            tag.put("boards", boardList);
            return tag;
        }
    }

    // ── 方塊回呼 ──

    static void stepped(ServerPlayer p, BlockPos pos) {
        STEPPED.put(p.getUUID(), pos.immutable());
    }

    static void select(ServerPlayer p, BlockPos start) {
        PENDING.put(p.getUUID(), start.immutable());
        hint(p, "已選取跑酷起點，現在放下終點方塊就會連結", ChatFormatting.GREEN);
    }

    static void placed(ServerPlayer p, BlockPos pos, ParkourBlock.Kind kind) {
        Data d = Data.get(p.level().getServer());
        if (kind == ParkourBlock.Kind.START) {
            d.boards.put(pos.immutable(), new HashMap<>());
            d.setDirty();
            updateBoard(p.level(), pos, d);
        } else if (kind == ParkourBlock.Kind.END) {
            BlockPos start = PENDING.remove(p.getUUID());
            if (start != null && p.level().getBlockState(start).getBlock() instanceof ParkourBlock b
                    && b.kind() == ParkourBlock.Kind.START) {
                d.links.put(pos.immutable(), start);
                d.setDirty();
                hint(p, "已連結跑酷起點與終點", ChatFormatting.GREEN);
            }
        }
    }

    static void removed(ServerLevel level, BlockPos pos, ParkourBlock.Kind kind) {
        Data d = Data.get(level.getServer());
        if (kind == ParkourBlock.Kind.START) {
            d.boards.remove(pos);
            d.links.values().removeIf(pos::equals);
            d.setDirty();
            removeBoard(level, pos);
        } else if (kind == ParkourBlock.Kind.END && d.links.remove(pos) != null) {
            d.setDirty();
        }
    }

    // ── tick ──

    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p instanceof AiPlayer) return;
        UUID id = p.getUUID();
        BlockPos stepped = STEPPED.remove(id);
        if (p.isSpectator() || !p.isAlive() || BattleRoyaleMode.get().isAliveParticipant(id) || ArenaManager.isParticipant(id)) {
            RUNS.remove(id);
            return;
        }
        ServerLevel level = p.level();
        // 站著不動時 stepOn 不一定會觸發，所以也看腳下
        if (stepped == null && p.onGround()) stepped = p.getOnPos().immutable();
        if (stepped != null && level.getBlockState(stepped).getBlock() instanceof ParkourBlock block) {
            handle(p, level, stepped, block.kind());
        }
        Run r = RUNS.get(id);
        long now = level.getGameTime();
        if (r != null && now % 2 == 0 && now > r.startTick && now >= HINT_UNTIL.getOrDefault(id, 0L)) {
            p.sendOverlayMessage(Component.literal("跑酷 " + format(now - r.startTick)).withStyle(ChatFormatting.YELLOW));
        }
    }

    private static void handle(ServerPlayer p, ServerLevel level, BlockPos pos, ParkourBlock.Kind kind) {
        UUID id = p.getUUID();
        long now = level.getGameTime();
        Run r = RUNS.get(id);
        if (kind == ParkourBlock.Kind.START) {
            if (r == null || !r.start.equals(pos)) {
                RUNS.put(id, new Run(pos, now));
                hint(p, "跑酷開始！", ChatFormatting.GREEN);
            } else {
                r.startTick = now;
                r.checkpoint = null;
            }
            return;
        }
        if (r == null) {
            if (now >= HINT_UNTIL.getOrDefault(id, 0L)) hint(p, "請先踩踏跑酷起點方塊", ChatFormatting.RED);
            return;
        }
        if (kind == ParkourBlock.Kind.CHECKPOINT) {
            if (!pos.equals(r.checkpoint)) {
                r.checkpoint = pos;
                hint(p, "已記錄檢查點", ChatFormatting.AQUA);
                com.provinggrounds.core.PgServerCompat.playNotify(p, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.6f, 1.2f);
            }
        } else if (kind == ParkourBlock.Kind.RETURN) {
            if (now < RETURN_UNTIL.getOrDefault(id, 0L)) return;
            RETURN_UNTIL.put(id, now + RETURN_COOLDOWN);
            BlockPos back = r.checkpoint != null ? r.checkpoint : r.start;
            com.provinggrounds.core.PgServerCompat.teleport(p, level, back.getX() + 0.5, back.getY() + 1.0, back.getZ() + 0.5, p.getYRot(), p.getXRot());
            p.resetFallDistance();
            hint(p, r.checkpoint != null ? "返回檢查點" : "返回起點", ChatFormatting.AQUA);
        } else if (kind == ParkourBlock.Kind.END) {
            if (now < END_UNTIL.getOrDefault(id, 0L)) return;
            END_UNTIL.put(id, now + END_COOLDOWN);
            Data d = Data.get(level.getServer());
            BlockPos linked = d.links.get(pos);
            if (linked != null && !linked.equals(r.start)) {
                hint(p, "這個終點屬於另一個起點", ChatFormatting.RED);
                return;
            }
            RUNS.remove(id);
            finish(p, level, d, r.start, now - r.startTick);
        }
    }

    private static void finish(ServerPlayer p, ServerLevel level, Data d, BlockPos start, long ticks) {
        String name = p.getGameProfile().name();
        Map<String, Long> board = d.boards.computeIfAbsent(start, k -> new HashMap<>());
        Long best = board.get(name);
        boolean record = best == null || ticks < best;
        if (record) {
            board.put(name, ticks);
            d.setDirty();
            updateBoard(level, start, d);
        }
        String text = "完成！" + format(ticks) + (record ? "（新紀錄）" : "（最佳 " + format(best) + "）");
        hint(p, text, record ? ChatFormatting.GOLD : ChatFormatting.GREEN); // 提示顯示期間，「請先踩起點」不會蓋掉
        p.sendSystemMessage(Component.literal("[跑酷] " + text).withStyle(ChatFormatting.GREEN));
        com.provinggrounds.core.PgServerCompat.playNotify(p, record ? SoundEvents.UI_TOAST_CHALLENGE_COMPLETE : SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.6f, 1.2f);
    }

    private static void hint(ServerPlayer p, String text, ChatFormatting color) {
        HINT_UNTIL.put(p.getUUID(), p.level().getGameTime() + HINT_TICKS);
        p.sendOverlayMessage(Component.literal(text).withStyle(color));
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        RUNS.remove(id);
        PENDING.remove(id);
        STEPPED.remove(id);
        END_UNTIL.remove(id);
        HINT_UNTIL.remove(id);
        RETURN_UNTIL.remove(id);
    }

    private static String format(long ticks) {
        return String.format("%d:%05.2f", ticks / 1200, (ticks % 1200) / 20.0);
    }

    // ── 排行榜（起點上方的文字顯示實體） ──

    private static void removeBoard(ServerLevel level, BlockPos start) {
        AABB box = new AABB(start).inflate(0.5, 5, 0.5);
        for (Display.TextDisplay t : level.getEntitiesOfClass(Display.TextDisplay.class, box, e -> e.entityTags().contains(BOARD_TAG))) t.discard();
    }

    private static void updateBoard(ServerLevel level, BlockPos start, Data d) {
        removeBoard(level, start);
        List<Map.Entry<String, Long>> list = new ArrayList<>(d.boards.getOrDefault(start, Map.of()).entrySet());
        list.sort(Map.Entry.comparingByValue());
        StringBuilder sb = new StringBuilder("跑酷排行榜");
        if (list.isEmpty()) sb.append("\n（還沒有紀錄）");
        for (int i = 0; i < Math.min(TOP, list.size()); i++) {
            sb.append("\n").append(i + 1).append(". ").append(list.get(i).getKey()).append("  ").append(format(list.get(i).getValue()));
        }
        CompoundTag tag = new CompoundTag();
        ListTag tags = new ListTag();
        tags.add(StringTag.valueOf(BOARD_TAG));
        tag.put("Tags", tags);
        tag.putString("billboard", "center");
        tag.putInt("line_width", 260);
        tag.store("text", ComponentSerialization.CODEC, Component.literal(sb.toString()).withStyle(ChatFormatting.GOLD));
        int lines = 1 + Math.max(1, Math.min(TOP, list.size()));
        // 用指令生成（跟跑庫塔排行榜同一種做法）；CompoundTag 轉字串會自動處理引號與換行
        var src = level.getServer().createCommandSourceStack().withLevel(level).withSuppressedOutput().withPermission(LevelBasedPermissionSet.OWNER);
        level.getServer().getCommands().performPrefixedCommand(src, String.format(Locale.ROOT, "summon minecraft:text_display %.2f %.2f %.2f %s",
            start.getX() + 0.5, start.getY() + 1.6 + lines * 0.27, start.getZ() + 0.5, tag));
    }
}
