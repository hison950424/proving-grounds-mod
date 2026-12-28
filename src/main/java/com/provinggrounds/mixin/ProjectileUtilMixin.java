package com.provinggrounds.mixin;

import com.provinggrounds.core.SlimBody;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 檔案: ProjectileUtilMixin.java
 * 目的: 身體縮細（SlimBody）的命中判定，兩端都套用；移動碰撞箱本身不動。
 *   - 投擲物（手榴彈、特殊道具球、箭等，m_150175_）：用縮窄的方框。
 *   - 準心指著誰（原版近戰與右鍵，m_37287_）：用縮窄的方框，倒地、趴下、坐著的人維持原本大小。
 *   呼叫目標不能同時寫兩個名稱，所以開發環境與正式環境各一個注入（對不上的那個自動略過）。
 */
@Mixin(ProjectileUtil.class)
public abstract class ProjectileUtilMixin {

    private static final String PROJECTILE = "(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;F)Lnet/minecraft/world/phys/EntityHitResult;";
    private static final String PICK = "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;D)Lnet/minecraft/world/phys/EntityHitResult;";
    private static final String BOX = "()Lnet/minecraft/world/phys/AABB;";

    @Redirect(method = "m_150175_" + PROJECTILE, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;m_20191_" + BOX, remap = false), remap = false, require = 0)
    private static AABB provinggrounds$slimProjectile(Entity e) { return SlimBody.hitBox(e); }

    @Redirect(method = "getEntityHitResult" + PROJECTILE, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getBoundingBox" + BOX, remap = false), remap = false, require = 0)
    private static AABB provinggrounds$slimProjectileDev(Entity e) { return SlimBody.hitBox(e); }

    @Redirect(method = "m_37287_" + PICK, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;m_20191_" + BOX, remap = false), remap = false, require = 0)
    private static AABB provinggrounds$slimPick(Entity e) { return SlimBody.pickBox(e); }

    @Redirect(method = "getEntityHitResult" + PICK, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getBoundingBox" + BOX, remap = false), remap = false, require = 0)
    private static AABB provinggrounds$slimPickDev(Entity e) { return SlimBody.pickBox(e); }
}
