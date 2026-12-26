package com.provinggrounds.item;

import com.provinggrounds.core.BlockProtection;
import com.provinggrounds.special.DeployedStructures;
import com.provinggrounds.special.SpecialRegistry;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.List;

/**
 * 檔案: FragGrenadeItem.java（計畫書 44）
 * 目的: 破片手榴彈（數值照 lrtactical M67）：準備 5 tick、引信 60 tick（可掐雷）、出手 1.1／重力 0.07、反彈 70%、
 *   半徑 3.5、中心傷害 185 隨距離線性衰減、直擊 6。爆炸中心到目標被方塊（含道具臨時地形）完整擋住就不受傷；
 *   炸不炸方塊走 {@link BlockProtection#mineBlast}（大廳「炸毀方塊」設定：全部或只有投擲物）。
 */
public class FragGrenadeItem extends GrenadeItem {

    public static final String ID = "provinggrounds:frag_grenade";
    public static final double RADIUS = 3.5, CENTER_DAMAGE = 185;
    /** 傷害範圍（照原版爆炸的算法為半徑的 2 倍，中心 185 往外線性衰減）；炸方塊仍用 RADIUS。 */
    public static final double DAMAGE_RANGE = RADIUS * 2;
    /** 炸方塊範圍：與傷害範圍相同。 */
    public static final double BLOCK_RADIUS = DAMAGE_RANGE;

    public FragGrenadeItem(Properties props) {
        super(props);
    }

    @Override
    public String throwableId() { return ID; }

    /** 引信 60 tick（3 秒；原 2.5 秒 +0.5 秒，使用者指示）。 */
    @Override public int fuseTicks() { return 60; }

    protected double centerDamage() { return CENTER_DAMAGE; }

    @Override
    public float directDamage() { return 6; }

    @Override
    public void explode(ServerLevel level, GrenadeEntity g) {
        Vec3 c = g.position().add(0, 0.1, 0);
        net.minecraft.world.damagesource.DamageSource src = level.damageSources().explosion(g, g.getOwner() instanceof LivingEntity o ? o : null);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, g.getBoundingBox().inflate(DAMAGE_RANGE + 1))) {
            if (!e.isAlive() || e.isSpectator()) continue;
            double d = e.getBoundingBox().getCenter().distanceTo(c);
            if (d > DAMAGE_RANGE || !exposed(level, c, e)) continue;
            e.hurt(src, (float) (centerDamage() * (1.0 - d / DAMAGE_RANGE)));
        }
        BlockProtection.mineBlast(level, c, BLOCK_RADIUS, true); // 0.88.23：方塊直接消失，沒有粒子與掉落
        // 特效散布範圍與傷害範圍一致
        double sp = DAMAGE_RANGE * 0.4;
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, c.x, c.y, c.z, 1, 0, 0, 0, 0.0);
        level.sendParticles(ParticleTypes.EXPLOSION, c.x, c.y, c.z, 40, sp, sp * 0.7, sp, 0.0);
        level.sendParticles(ParticleTypes.SMOKE, c.x, c.y + 0.3, c.z, 80, sp, sp * 0.7, sp, 0.04);
        level.playSound(null, c.x, c.y, c.z, SpecialRegistry.GRENADE_EXPLODE.get(), SoundSource.PLAYERS, 5.0f, 1.0f);
    }

    /** 爆點到目標中心或眼睛有一條沒被擋住就算暴露；道具放的臨時地形也算擋。 */
    private static boolean exposed(ServerLevel level, Vec3 from, LivingEntity target) {
        if (DeployedStructures.shielded(level, from, target)) return false;
        for (int i = 0; i < 2; i++) {
            Vec3 end = i == 0 ? target.getBoundingBox().getCenter() : target.getEyePosition();
            if (level.clip(new ClipContext(from, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, target)).getType() == HitResult.Type.MISS) return true;
        }
        return false;
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.literal("按住右鍵拉環、放開投出；繼續按住可以掐雷（引信 3 秒，燒完在手上爆）。傷害範圍約 7 格，中心 185 傷害隨距離衰減，隔牆不受傷").withStyle(ChatFormatting.GRAY));
    }
}
