package com.provinggrounds.item;

import com.provinggrounds.config.PGConfig;
import com.provinggrounds.special.SpecialRegistry;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractGlassBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.List;

/**
 * 檔案: FlashGrenadeItem.java
 * 目的: 自製閃光彈（動畫、拔銷、高低拋、切換鎖定與破片手榴彈共用）：引信 1.5 秒（30 tick）、可掐雷；掐到時間到還沒丟，
 *   會先丟出並在持有者眼前爆炸，所以自己會被自盲（沿用 {@link GrenadeItem#onUseTick}）。不傷人、不炸方塊。
 *   爆炸時範圍內「看得到爆點」的活人（玩家與 AI）獲得兩個效果：
 *   致盲 {@link SpecialRegistry#FLASH_BLIND}（客戶端畫全螢幕白／黑，快結束時由外往內消散）與
 *   耳鳴 {@link SpecialRegistry#TINNITUS}（聽不到聲音、只有耳鳴聲；比致盲多 [flash_grenade] tinnitus_extra_ticks，預設 20 tick＝1 秒）。
 *   數值：範圍 48 格（照 lrtactical）；致盲 100→2 tick（5 秒→0.1 秒）依距離線性遞減；
 *   爆點不在目標的螢幕上就不致盲（仍會耳鳴）；在螢幕邊緣（距中心超過 75%）致盲時間減半。穿過玻璃算看得到。
 */
public class FlashGrenadeItem extends GrenadeItem {
    public static final String ID = "provinggrounds:flash_grenade";

    public FlashGrenadeItem(Properties props) { super(props); }

    @Override public String throwableId() { return ID; }
    @Override public String assetName() { return "flash_grenade"; }
    @Override public int fuseTicks() { return 30; }

    @Override
    public void explode(ServerLevel level, GrenadeEntity g) {
        Vec3 c = g.position().add(0, 0.15, 0);
        double radius = PGConfig.SERVER.flashRadius.get();
        level.playSound(null, c.x, c.y, c.z, SpecialRegistry.GRENADE_FLASH.get(), SoundSource.PLAYERS, 5.0f, 1.0f);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.FLASH, c.x, c.y, c.z, 1, 0, 0, 0, 0);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(c, c).inflate(radius))) {
            if (!e.isAlive()) continue;
            Vec3 eye = e.getEyePosition();
            double dist = eye.distanceTo(c);
            if (dist > radius || !canSee(level, c, eye)) continue;
            int base = (int) Math.round(lerp(PGConfig.SERVER.flashBlindMax.get(), PGConfig.SERVER.flashBlindMin.get(), dist / radius));
            int blind = 0;
            if (dist < 1.0e-3) blind = base; // 貼在眼睛上（掐雷自盲）：一定全額
            else {
                double edge = screenEdge(e, c.subtract(eye));
                if (edge >= 0) blind = edge > PGConfig.SERVER.flashEdge.get() ? base / 2 : base; // 螢幕邊緣減半；不在螢幕上（<0）不致盲
            }
            int ring = (blind > 0 ? blind : base) + PGConfig.SERVER.flashTinnitusExtra.get(); // 耳鳴＝致盲＋1 秒（視角外沒致盲時用距離時間）
            if (blind > 0) apply(e, SpecialRegistry.FLASH_BLIND.get(), blind);
            apply(e, SpecialRegistry.TINNITUS.get(), ring);
        }
    }

    /** 爆點在目標螢幕上的位置：回傳 0（正中心）～1（螢幕邊緣，取水平垂直較大者）；不在螢幕內回傳 -1。以固定視野 90、寬高比設定值估算。 */
    private static double screenEdge(LivingEntity e, Vec3 to) {
        Vec3 f = e.getLookAngle();
        Vec3 r = f.cross(new Vec3(0, 1, 0));
        r = r.lengthSqr() < 1.0e-6 ? new Vec3(1, 0, 0) : r.normalize();
        Vec3 u = r.cross(f).normalize();
        double z = to.dot(f);
        if (z <= 1.0e-3) return -1;
        double halfV = Math.tan(Math.toRadians(PGConfig.SERVER.flashFov.get() / 2.0));
        double nx = Math.abs(to.dot(r) / z) / (halfV * PGConfig.SERVER.flashAspect.get());
        double ny = Math.abs(to.dot(u) / z) / halfV;
        double m = Math.max(nx, ny);
        return m <= 1.0 ? m : -1;
    }

    private static double lerp(double max, double min, double f) { return max - (max - min) * Math.max(0, Math.min(1, f)); }

    /** 沒有更長的才覆蓋（連續閃光不縮短）；不顯示圖示與粒子。 */
    private static void apply(LivingEntity e, net.minecraft.world.effect.MobEffect eff, int ticks) {
        MobEffectInstance cur = e.getEffect(eff);
        if (cur != null && cur.getDuration() >= ticks) return;
        e.addEffect(new MobEffectInstance(eff, ticks, 0, false, false, false));
    }

    /** 爆點到眼睛之間沒有擋住：整塊透明的玻璃與玻璃片不擋；有鏤空的方塊照子彈的貼圖像素判定（BulletShapes）。 */
    private static boolean canSee(ServerLevel level, Vec3 from, Vec3 to) {
        Vec3 start = from;
        for (int i = 0; i < 10; i++) {
            var r = level.clip(new ClipContext(start, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, null));
            if (r.getType() == HitResult.Type.MISS) return true;
            BlockPos p = r.getBlockPos();
            BlockState hit = level.getBlockState(p);
            // 0.88.32：有鏤空的方塊（柵欄、柵欄門、鐵柵欄、有窗洞的門）與子彈同一套判定：視線只要穿得過空洞就算看得到，被實心像素擋住就不算
            var holes = com.provinggrounds.core.BulletShapes.shape(hit);
            if (holes != null) {
                if (holes.clip(start, to, p) != null) return false;
            } else if (!seeThrough(hit)) return false;
            Vec3 dir = to.subtract(start);
            if (dir.lengthSqr() < 1.0e-6) return true;
            start = r.getLocation().add(dir.normalize().scale(0.05));
        }
        return false;
    }

    private static boolean seeThrough(BlockState s) {
        Object b = s.getBlock();
        return b instanceof AbstractGlassBlock || b instanceof IronBarsBlock || BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath().contains("glass");
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.literal("按住右鍵拔銷、放開投出；引信 1.5 秒，爆炸時看得到爆點的人會被閃白（或閃黑）並耳鳴、暫時聽不到聲音。").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.literal("掐雷超過 1.5 秒會在自己眼前爆炸，自己也會被閃到。").withStyle(ChatFormatting.DARK_GRAY));
    }
}
