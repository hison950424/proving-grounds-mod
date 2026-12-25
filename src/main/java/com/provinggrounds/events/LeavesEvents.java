package com.provinggrounds.events;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: LeavesEvents.java
 * 目的: 計畫書 31 原版樹葉：生物走得進去（碰撞箱在 BlockCollisionMixin 對生物改為空），身體在樹葉裡時緩速、緩降、不摔傷。
 *   雙端都跑（本機玩家的移動由客戶端決定）；不影響子彈、投擲物（它們的脈絡不是生物）與 maze_leaves（不在樹葉標籤內）。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class LeavesEvents {
    private static final Vec3 SLOW = new Vec3(0.99, 0.825, 0.99); // 原 0.6／0.5，0.62.2 起速度 ×1.65

    private LeavesEvents() {}

    @SubscribeEvent
    public static void onTick(LivingEvent.LivingTickEvent event) {
        LivingEntity e = event.getEntity();
        if (e.isSpectator() || e.isRemoved()) return;
        AABB box = e.getBoundingBox();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int x = (int) Math.floor(box.minX); x <= (int) Math.floor(box.maxX - 1e-6); x++)
            for (int y = (int) Math.floor(box.minY); y <= (int) Math.floor(box.maxY - 1e-6); y++)
                for (int z = (int) Math.floor(box.minZ); z <= (int) Math.floor(box.maxZ - 1e-6); z++) {
                    m.set(x, y, z);
                    if (e.level().getBlockState(m).is(BlockTags.LEAVES)) {
                        // 0.72.14：不再用 makeStuckInBlock——它每次移動後會把速度整個歸零，起跳速度被吃掉，在葉子裡跳不高。
                        // 改成只輕微縮減水平速度，垂直只限制下降（跳躍高度跟平常一樣）。
                        e.resetFallDistance();
                        Vec3 d = e.getDeltaMovement();
                        e.setDeltaMovement(d.x * SLOW.x, Math.max(d.y, -0.15), d.z * SLOW.z); // 緩降
                        return;
                    }
                }
    }
}
