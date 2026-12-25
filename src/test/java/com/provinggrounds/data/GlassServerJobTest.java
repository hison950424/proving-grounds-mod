package com.provinggrounds.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 檔案: GlassServerJobTest.java  目的: 全伺服器玻璃更換的 region 檔頭解析與「區塊裡有沒有舊玻璃」判斷。 */
class GlassServerJobTest {

    private static CompoundTag chunk(String status, String... blocks) {
        ListTag palette = new ListTag();
        for (String b : blocks) {
            CompoundTag e = new CompoundTag();
            e.putString("Name", b);
            palette.add(e);
        }
        CompoundTag states = new CompoundTag();
        states.put("palette", palette);
        CompoundTag section = new CompoundTag();
        section.put("block_states", states);
        ListTag sections = new ListTag();
        sections.add(new CompoundTag()); // 沒有方塊資料的區段（只有光照）
        sections.add(section);
        CompoundTag c = new CompoundTag();
        c.putInt("DataVersion", 3465); // 1.20.1
        c.putString("Status", status);
        c.put("sections", sections);
        return c;
    }

    @Test
    void headerListsOnlyExistingChunksIncludingNegativeRegions() {
        byte[] header = new byte[4096];
        header[3] = 1;                    // 第 0 格
        header[(33 * 4) + 2] = 5;         // 第 33 格 = 區域內 (1, 1)
        header[4095] = 1;                 // 第 1023 格 = 區域內 (31, 31)
        assertEquals(List.of(new ChunkPos(-32, 64), new ChunkPos(-31, 65), new ChunkPos(-1, 95)),
            GlassServerJob.chunksIn(header, -1, 2));
        assertTrue(GlassServerJob.chunksIn(new byte[0], 0, 0).isEmpty(), "空的 region 檔");
    }

    @Test
    void onlyChunksWithOldGlassAreCandidates() {
        assertTrue(GlassServerJob.hasOldGlass(chunk("minecraft:full", "minecraft:stone", "minecraft:glass")));
        assertTrue(GlassServerJob.hasOldGlass(chunk("full", "minecraft:red_stained_glass_pane")));
        assertTrue(GlassServerJob.hasOldGlass(chunk("minecraft:full", "connectedglass:borderless_glass_light_gray_pane")));
        assertFalse(GlassServerJob.hasOldGlass(chunk("minecraft:full", "minecraft:stone", "minecraft:iron_bars",
            "provinggrounds:tactical_clear_glass", "provinggrounds:tactical_red_glass_pane")));
        assertFalse(GlassServerJob.hasOldGlass(chunk("minecraft:noise", "minecraft:glass")), "沒生成完的區塊不載入");
        CompoundTag old = new CompoundTag();
        old.putInt("DataVersion", 2586);
        assertTrue(GlassServerJob.hasOldGlass(old), "1.18 以前的格式一律載入檢查");
    }
}
