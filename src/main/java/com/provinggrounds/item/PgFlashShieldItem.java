package com.provinggrounds.item;

import com.provinggrounds.special.SpecialRegistry;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ToolAction;
import net.minecraftforge.common.ToolActions;

import javax.annotation.Nullable;
import java.util.List;

/**
 * 檔案: PgFlashShieldItem.java
 * 目的: 原生戰術閃光盾（耐打值 50；長按右鍵完成蓄力後觸發前方扇形致盲震盪並損毀盾牌）。
 */
public final class PgFlashShieldItem extends Item {

    private static final int CHARGE_TICKS = 20;

    public PgFlashShieldItem() {
        super(new Item.Properties().stacksTo(1).durability(50));
    }

    @Override
    public int getUseDuration(ItemStack stack) {
        return CHARGE_TICKS;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.BLOCK;
    }

    @Override
    public boolean canPerformAction(ItemStack stack, ToolAction toolAction) {
        return ToolActions.DEFAULT_SHIELD_ACTIONS.contains(toolAction);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (!level.isClientSide && level instanceof ServerLevel sl) {
            triggerConeFlash(sl, entity);
            level.playSound(null, entity.getX(), entity.getY() + 1.0, entity.getZ(),
                SoundEvents.SHIELD_BREAK, SoundSource.PLAYERS, 0.9f, 1.0f);
            if (!(entity instanceof Player p) || !p.getAbilities().instabuild) {
                stack.shrink(1);
            }
        }
        return stack;
    }

    private static void triggerConeFlash(ServerLevel sl, LivingEntity user) {
        Vec3 eye = user.getEyePosition();
        Vec3 look = user.getLookAngle().normalize();
        sl.playSound(null, user.getX(), user.getY() + 1.2, user.getZ(),
            SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 1.1f, 1.9f);
        Vec3 front = eye.add(look.scale(1.6));
        sl.sendParticles(ParticleTypes.FLASH, front.x, front.y, front.z, 1, 0, 0, 0, 0);
        for (LivingEntity target : sl.getEntitiesOfClass(LivingEntity.class, user.getBoundingBox().inflate(10.0))) {
            if (target == user || !target.isAlive() || target.isSpectator()) continue;
            Vec3 toTarget = target.getEyePosition().subtract(eye);
            double dist = toTarget.length();
            if (dist < 1e-4 || dist > 10.0) continue;
            if (look.dot(toTarget.normalize()) < 0.42) continue;
            if (sl.clip(new ClipContext(eye, target.getEyePosition(), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, user))
                .getType() != HitResult.Type.MISS) {
                continue;
            }
            // 與原規格一致：閃光盾效果為一般閃光彈的一半時間
            target.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 45, 0, false, true, true));
            target.addEffect(new MobEffectInstance(SpecialRegistry.CONCUSSION.get(), 55, 0, false, true, true));
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.literal("舉盾格擋正面傷害；蓄滿右鍵釋放前方強光閃爍（單次觸發後碎裂）")
            .withStyle(ChatFormatting.GRAY));
    }
}
