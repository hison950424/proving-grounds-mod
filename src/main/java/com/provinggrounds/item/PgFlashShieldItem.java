package com.provinggrounds.item;

import com.provinggrounds.special.SpecialRegistry;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.BlocksAttacks;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * 檔案: PgFlashShieldItem.java
 * 目的: 原生戰術閃光盾（耐打值 50；長按右鍵完成蓄力後觸發前方扇形致盲震盪並損毀盾牌）。
 */
public final class PgFlashShieldItem extends Item {

    private static final int CHARGE_TICKS = 20;

    public PgFlashShieldItem(Item.Properties props) {
        super(props.stacksTo(1).durability(50)
            .delayedComponent(DataComponents.BLOCKS_ATTACKS, ctx -> new BlocksAttacks(
                0.25F, 1.0F,
                List.of(new BlocksAttacks.DamageReduction(90.0F, Optional.empty(), 0.0F, 1.0F)),
                new BlocksAttacks.ItemDamageFunction(3.0F, 1.0F, 1.0F),
                Optional.of(ctx.getOrThrow(DamageTypeTags.BYPASSES_SHIELD)),
                Optional.of(SoundEvents.SHIELD_BLOCK),
                Optional.of(SoundEvents.SHIELD_BREAK)))
            .component(DataComponents.BREAK_SOUND, SoundEvents.SHIELD_BREAK));
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity user) {
        return CHARGE_TICKS;
    }

    @Override
    public ItemUseAnimation getUseAnimation(ItemStack stack) {
        return ItemUseAnimation.BLOCK;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        player.startUsingItem(hand);
        return InteractionResult.CONSUME;
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (!level.isClientSide() && level instanceof ServerLevel sl) {
            triggerConeFlash(sl, entity);
            level.playSound(null, entity.getX(), entity.getY() + 1.0, entity.getZ(),
                SoundEvents.SHIELD_BREAK.value(), SoundSource.PLAYERS, 0.9f, 1.0f);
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
            SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.1f, 1.9f);
        Vec3 front = eye.add(look.scale(1.6));
        sl.sendParticles(ColorParticleOption.create(ParticleTypes.FLASH, 0xFFFFFFFF), front.x, front.y, front.z, 1, 0, 0, 0, 0);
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
            target.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 45, 0, false, true, true));
            target.addEffect(new MobEffectInstance(SpecialRegistry.CONCUSSION, 55, 0, false, true, true));
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, TooltipDisplay display, Consumer<Component> tooltip, TooltipFlag flag) {
        tooltip.accept(Component.literal("舉盾格擋正面傷害；蓄滿右鍵釋放前方強光閃爍（單次觸發後碎裂）")
            .withStyle(ChatFormatting.GRAY));
    }
}
