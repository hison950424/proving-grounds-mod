package com.provinggrounds.mixin;

import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 檔案: TaczBulletHoleRangeMixin.java（伺服器端）
 * 目的: 讓子彈彈孔不受距離與客戶端粒子設定限制。TACZ 用 ServerLevel.sendParticles(彈孔, …) 一般版：
 *   伺服器只送給 32 格內的玩家，客戶端還會依「粒子」設定（減少／最小）隨機丟掉、相機離命中點超過 32 格也丟。
 *   這裡改成對每位玩家用「強制顯示」版本（overrideLimiter＝true：距離放寬到 512 格、客戶端不丟）。
 *   只改彈孔（BulletHoleOption）那一次呼叫，其他粒子（火花等）照舊。沒裝 TACZ 或方法對不上時略過（@Pseudo、require = 0）。
 *   SRG 名與開發名各寫一份（無 refmap），執行時只會有一份對得上。
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.entity.EntityKineticBullet", remap = false)
public abstract class TaczBulletHoleRangeMixin {

    @Redirect(method = "onHitBlock(Lnet/minecraft/world/phys/BlockHitResult;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;m_8767_(Lnet/minecraft/core/particles/ParticleOptions;DDDIDDDD)I", remap = false),
        remap = false, require = 0)
    private int provinggrounds$holeSrg(ServerLevel level, ParticleOptions o, double x, double y, double z, int n, double dx, double dy, double dz, double speed) {
        return send(level, o, x, y, z, n, dx, dy, dz, speed);
    }

    @Redirect(method = "onHitBlock(Lnet/minecraft/world/phys/BlockHitResult;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;sendParticles(Lnet/minecraft/core/particles/ParticleOptions;DDDIDDDD)I", remap = false),
        remap = false, require = 0)
    private int provinggrounds$holeDev(ServerLevel level, ParticleOptions o, double x, double y, double z, int n, double dx, double dy, double dz, double speed) {
        return send(level, o, x, y, z, n, dx, dy, dz, speed);
    }

    private static int send(ServerLevel level, ParticleOptions o, double x, double y, double z, int n, double dx, double dy, double dz, double speed) {
        if (!"tacz:bullet_hole".equals(String.valueOf(net.minecraftforge.registries.ForgeRegistries.PARTICLE_TYPES.getKey(o.getType())))) {
            return level.sendParticles(o, x, y, z, n, dx, dy, dz, speed); // 火花等其他粒子照舊
        }
        int sent = 0;
        for (ServerPlayer p : level.players()) {
            if (level.sendParticles(p, o, true, x, y, z, n, dx, dy, dz, speed)) sent++;
        }
        return sent;
    }
}
