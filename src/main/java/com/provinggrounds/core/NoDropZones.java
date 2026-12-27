package com.provinggrounds.core;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: NoDropZones.java（伺服器，0.88.49）
 * 目的: 本模組的破壞機制（炸方塊、臨時建築到期與坍塌、子彈／近戰打壞玻璃與耐久方塊）引發的連鎖破壞一律不掉物品。
 *   做法：破壞當下在附近劃一個短時間的「不掉落區」，區內剛生成的方塊類掉落物（甘蔗、仙人掌、火把、花草等）直接取消。
 *   只取消「沒有投擲者的方塊物品」：玩家死亡掉落、手動丟物（有投擲者）、怪物戰利品、槍械彈藥與物資箱內容物（非方塊物品）不受影響。
 *   新增破壞機制時，破壞後呼叫 {@link #mark}。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class NoDropZones {
    private record Zone(ServerLevel level, AABB box, long until) {}
    private static final List<Zone> ZONES = new ArrayList<>();

    private NoDropZones() {}

    /** 單一方塊：左右各 4 格、上下 8 格（甘蔗、仙人掌整柱）內 2 秒。 */
    public static void mark(ServerLevel level, BlockPos pos) {
        mark(level, new AABB(pos).inflate(4, 8, 4), 40);
    }

    public static void mark(ServerLevel level, AABB box, int ticks) {
        long until = level.getGameTime() + ticks;
        for (int i = ZONES.size() - 1; i >= 0 && i >= ZONES.size() - 32; i--) { // 同一帶連續破壞：延長舊的就好，不無限增加
            Zone z = ZONES.get(i);
            if (z.level == level && z.box.contains(box.minX, box.minY, box.minZ) && z.box.contains(box.maxX, box.maxY, box.maxZ)) {
                if (z.until < until) ZONES.set(i, new Zone(level, z.box, until));
                return;
            }
        }
        ZONES.add(new Zone(level, box, until));
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onItemJoin(EntityJoinLevelEvent event) {
        if (ZONES.isEmpty() || event.loadedFromDisk() || !(event.getLevel() instanceof ServerLevel sl)
            || !(event.getEntity() instanceof ItemEntity item)) return;
        if (item.getOwner() != null || !(item.getItem().getItem() instanceof BlockItem)) return; // 玩家丟的、非方塊物品不管
        long now = sl.getGameTime();
        ZONES.removeIf(z -> z.until < now);
        for (Zone z : ZONES) {
            if (z.level == sl && z.box.contains(item.position())) { event.setCanceled(true); return; }
        }
    }
}
