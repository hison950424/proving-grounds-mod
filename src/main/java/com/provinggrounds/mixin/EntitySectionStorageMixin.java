package com.provinggrounds.mixin;

import com.provinggrounds.special.SpecialHooks;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * 檔案: EntitySectionStorageMixin.java
 * 目的: 巨大化（30 倍）：原版找實體時只翻查詢範圍附近幾格的區段，打巨人上半身的子彈會找不到他。
 *   場上有巨人時把「要翻哪些區段」的範圍放大（實際有沒有碰到仍照原本的範圍判定）。
 *   forEachAccessibleNonEmptySection = m_188362_。
 */
@Mixin(EntitySectionStorage.class)
public abstract class EntitySectionStorageMixin {

    @ModifyVariable(method = { "forEachAccessibleNonEmptySection", "m_188362_" }, at = @At("HEAD"), argsOnly = true, remap = false)
    private AABB provinggrounds$widenForGiants(AABB box) {
        if (!SpecialHooks.serverGiant && !SpecialHooks.clientGiant) return box;
        return new AABB(box.minX - 10, box.minY - 56, box.minZ - 10, box.maxX + 10, box.maxY, box.maxZ + 10);
    }
}
