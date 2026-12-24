package com.provinggrounds.data;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.block.TacticalGlassVariant;
import com.provinggrounds.core.GameManager;
import com.provinggrounds.core.PgGlassHelper;
import com.provinggrounds.core.TaskProgress;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.arena.ArenaMapGenerator;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.fml.ModList;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 檔案: GlassServerJob.java
 * 目的: 一鍵更換整個伺服器的玻璃（/pg migrate_glass all confirm、管理員控制台「系統維護」）。
 *   1. 先把世界存檔，再讀每個維度 region 檔的檔頭，列出所有存在的區塊（不會產生新地形）。
 *   2. 背景讀區塊存檔，只看調色盤裡有沒有舊玻璃；沒有的直接略過，不載入。
 *   3. 有舊玻璃的才載入並轉換，每 tick 限時；有對局時自動暫停，對局結束後繼續。
 *   重複執行是安全的（換過的不會再換）；中途取消或關服，已換的保留，再執行一次就會補完。
 * 執行者：伺服器（由 WorldEvents 每 tick 呼叫 tickCurrent）。
 */
public final class GlassServerJob {

    private static final String TITLE = "更換全伺服器玻璃";
    private static final int BUDGET_MS = 20;
    private static final int MAX_READS = 128;        // 同時在背景讀取的區塊數
    private static final int FLAT_SECTIONS = 2860;   // 1.18 起的區塊格式；更舊的看不懂調色盤，一律載入檢查
    private static final Pattern REGION = Pattern.compile("r\\.(-?\\d+)\\.(-?\\d+)\\.mca");

    private record Target(ServerLevel level, ChunkPos pos) {}
    private record Read(Target target, CompletableFuture<Boolean> hasOldGlass) {}

    @Nullable private static GlassServerJob current;

    private final MinecraftServer server;
    private final CommandSourceStack src;
    private final Deque<Target> pending = new ArrayDeque<>();
    private final Deque<Read> reads = new ArrayDeque<>();
    private final int total;
    private final long startMs = System.currentTimeMillis();
    private final Map<TacticalGlassVariant, Integer> counts = new EnumMap<>(TacticalGlassVariant.class);
    private final Map<String, Integer> unmatched = new LinkedHashMap<>();
    private int done, changedChunks, converted, errors;
    private boolean pausedNotice;

    private GlassServerJob(MinecraftServer server, CommandSourceStack src) throws IOException {
        this.server = server;
        this.src = src;
        Path root = server.getWorldPath(LevelResource.ROOT);
        for (ServerLevel level : server.getAllLevels()) {
            Path dir = DimensionType.getStorageFolder(level.dimension(), root).resolve("region");
            if (!Files.isDirectory(dir)) continue;
            List<Path> files;
            try (var stream = Files.list(dir)) { files = stream.toList(); }
            for (Path f : files) {
                Matcher m = REGION.matcher(f.getFileName().toString());
                if (!m.matches()) continue;
                byte[] header;
                try (InputStream in = Files.newInputStream(f)) { header = in.readNBytes(4096); }
                for (ChunkPos c : chunksIn(header, Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)))) {
                    pending.add(new Target(level, c));
                }
            }
        }
        total = pending.size();
    }

    /** region 檔頭（前 4096 位元組）裡有資料的區塊。 */
    static List<ChunkPos> chunksIn(byte[] header, int regionX, int regionZ) {
        List<ChunkPos> out = new ArrayList<>();
        ByteBuffer buf = ByteBuffer.wrap(header);
        for (int i = 0; i < 1024 && buf.remaining() >= 4; i++) {
            if (buf.getInt() != 0) out.add(new ChunkPos(regionX * 32 + (i & 31), regionZ * 32 + (i >> 5)));
        }
        return out;
    }

    /** 區塊存檔裡有沒有舊玻璃（只看調色盤的方塊名稱）。還沒生成完的區塊不算，避免載入時產生地形。 */
    static boolean hasOldGlass(CompoundTag chunk) {
        if (chunk.getInt("DataVersion") < FLAT_SECTIONS) return true;
        String status = chunk.getString("Status");
        if (!status.equals("full") && !status.equals("minecraft:full")) return false;
        for (Tag s : chunk.getList("sections", Tag.TAG_COMPOUND)) {
            ListTag palette = ((CompoundTag) s).getCompound("block_states").getList("palette", Tag.TAG_COMPOUND);
            for (int i = 0; i < palette.size(); i++) {
                ResourceLocation id = ResourceLocation.tryParse(palette.getCompound(i).getString("Name"));
                if (id == null) continue;
                if ("connectedglass".equals(id.getNamespace()) || PgGlassHelper.mapBlockIdToVariant(id) != null
                    || PgGlassHelper.mapPaneBlockIdToVariant(id) != null) return true;
            }
        }
        return false;
    }

    // ── 對外 ──

    public static boolean isRunning() { return current != null; }

    public static String statusText() {
        GlassServerJob j = current;
        if (j == null) return "目前沒有在更換全伺服器玻璃。";
        return String.format("更換全伺服器玻璃%s：%d / %d 區塊，已換 %d 塊",
            matchRunning() ? "（對局中暫停）" : "", j.done, j.total, j.converted);
    }

    /** 開始。成功回傳 null，否則回傳錯誤訊息。 */
    @Nullable
    public static String start(MinecraftServer server, CommandSourceStack src) {
        if (current != null) return statusText();
        if (matchRunning()) return "對局進行中（或正在記錄方塊變化），請結束後再更換玻璃。";
        if (BRMapGenerator.isRunning() || MapRelightJob.isRunning() || MapRenderJob.isRunning() || MarkerScanJob.isRunning()
            || MapImporter.isRunning() || ArenaMapGenerator.isRunning()) {
            return "有其他地圖作業進行中，請等它完成後再更換玻璃。";
        }
        BlockLedger.get(server).restoreAll(server.overworld()); // 還沒修回的破玻璃先修回，才會一起換
        if (!server.saveEverything(true, true, true)) return "世界存檔失敗，沒有開始更換。請先檢查硬碟空間與伺服器紀錄。";
        try {
            current = new GlassServerJob(server, src);
        } catch (IOException e) {
            ProvingGroundsMod.LOGGER.error("Glass migration: cannot list region files", e);
            return "讀取世界存檔失敗：" + e.getMessage();
        }
        current.say("開始更換全伺服器玻璃，共檢查 " + current.total + " 個區塊。伺服器可以照常使用，開始對局會自動暫停。"
            + "查看進度：/pg migrate_glass status，取消：/pg migrate_glass cancel。", ChatFormatting.YELLOW);
        if (!ModList.get().isLoaded("connectedglass")) {
            current.say("注意：現在沒有安裝 connectedglass，存檔裡這個模組的玻璃讀不到、換不了（會變成空氣），只會換原版玻璃。", ChatFormatting.RED);
        }
        return null;
    }

    public static boolean cancel() {
        GlassServerJob j = current;
        if (j == null) return false;
        current = null;
        BlockLedger.get(j.server).migrateGlass();
        TaskProgress.clear(j.server);
        j.say("已取消。已換的 " + j.converted + " 塊玻璃會保留；還沒換完，不要移除 connectedglass。", ChatFormatting.YELLOW);
        return true;
    }

    /** 伺服器關閉時呼叫。 */
    public static void reset() { current = null; }

    public static void tickCurrent() {
        GlassServerJob j = current;
        if (j != null && j.tick()) current = null;
    }

    private static boolean matchRunning() {
        return BlockLedger.recording() || !GameManager.get().isInLobby() || BattleRoyaleMode.get().isRunning();
    }

    // ── 每 tick ──

    /** 完成時回傳 true。 */
    private boolean tick() {
        if (matchRunning()) {
            if (!pausedNotice) {
                pausedNotice = true;
                TaskProgress.clear(server);
                say("對局開始，更換玻璃先暫停，結束後會自動繼續。", ChatFormatting.GRAY);
            }
            return false;
        }
        pausedNotice = false;
        BlockLedger.get(server).migrateGlass(); // 大廳裡剛被打破的舊玻璃，之後要還原成新玻璃

        while (reads.size() < MAX_READS && !pending.isEmpty()) {
            Target t = pending.poll();
            CompletableFuture<Boolean> f = t.level().getChunkSource().chunkMap.read(t.pos())
                .thenApply((Optional<CompoundTag> tag) -> tag.isPresent() && hasOldGlass(tag.get()));
            reads.add(new Read(t, f));
        }
        long deadline = System.nanoTime() + BUDGET_MS * 1_000_000L;
        while (!reads.isEmpty() && reads.peek().hasOldGlass().isDone() && System.nanoTime() < deadline) {
            Read r = reads.poll();
            done++;
            try {
                if (r.hasOldGlass().join()) convert(r.target());
            } catch (Exception e) {
                errors++;
                ProvingGroundsMod.LOGGER.error("Glass migration failed at {} chunk {}",
                    r.target().level().dimension().location(), r.target().pos(), e);
            }
        }
        if (!reads.isEmpty() || !pending.isEmpty()) {
            TaskProgress.update(server, TITLE, String.format("%d%%，已換 %d 塊", done * 100L / Math.max(1, total), converted),
                done / (float) Math.max(1, total));
            return false;
        }
        finish();
        return true;
    }

    private void convert(Target t) {
        LevelChunk chunk = t.level().getChunk(t.pos().x, t.pos().z);
        int n = GlassMigration.convertChunk(t.level(), chunk, t.pos().getMinBlockX(), t.level().getMinBuildHeight(), t.pos().getMinBlockZ(),
            t.pos().getMaxBlockX(), t.level().getMaxBuildHeight() - 1, t.pos().getMaxBlockZ(), null, counts, unmatched);
        converted += n;
        if (n > 0) changedChunks++;
    }

    private void finish() {
        BlockLedger.get(server).migrateGlass();
        boolean saved = server.saveEverything(true, true, true);
        TaskProgress.done(server, TITLE, "完成");
        say(String.format("更換完成：檢查 %d 個區塊，在 %d 個區塊換了 %d 塊玻璃，耗時 %d 秒。",
            total, changedChunks, converted, (System.currentTimeMillis() - startMs) / 1000), ChatFormatting.GREEN);
        if (!counts.isEmpty()) {
            StringBuilder sb = new StringBuilder("明細：");
            counts.forEach((v, c) -> sb.append(v.id).append("×").append(c).append(" "));
            say(sb.toString().trim(), ChatFormatting.GRAY);
        }
        if (!unmatched.isEmpty()) {
            StringBuilder sb = new StringBuilder("對不到的舊玻璃（要手動更換）：");
            unmatched.forEach((id, c) -> sb.append(id).append("×").append(c).append(" "));
            say(sb.toString().trim(), ChatFormatting.YELLOW);
        }
        if (errors > 0) say("有 " + errors + " 個區塊處理失敗（詳見伺服器紀錄），請再執行一次。", ChatFormatting.RED);
        if (!saved) say("世界存檔失敗，請檢查硬碟空間後執行 /save-all flush。", ChatFormatting.RED);
        if (errors > 0 || !unmatched.isEmpty() || !saved) {
            say("上面的問題處理完之前，不要移除 connectedglass。", ChatFormatting.RED);
        }
    }

    private void say(String msg, ChatFormatting color) {
        ProvingGroundsMod.LOGGER.info("[GlassServerJob] {}", msg);
        src.sendSuccess(() -> Component.literal("[PG] " + msg).withStyle(color), false);
    }
}
