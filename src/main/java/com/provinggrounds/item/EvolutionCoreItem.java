package com.provinggrounds.item;

import com.provinggrounds.core.EvoShieldSystem;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.util.List;

/**
 * 檔案: EvolutionCoreItem.java
 * 目的: 進化核心（0.63.0）：讀條 5 秒，時間到護甲進化進度 +150，消耗一個；不能堆疊；紅甲（或進度滿級）時不能用。
 *   讀條姿勢、粒子、減速與取消方式都沿用護甲電池（胸口插核心；被打不中斷，倒地、飛撲、攀爬、取消才停）。
 *   只有大逃殺進行中、存活的參賽者能用。
 */
public class EvolutionCoreItem extends Item {

    public static final int USE_TICKS = 100;
    public static final double PROGRESS = 150.0;

    public EvolutionCoreItem(Properties props) {
        super(props.stacksTo(1));
    }

    @Override
    public int getUseDuration(ItemStack stack) {
        return USE_TICKS;
    }

    @Override
    public net.minecraft.world.item.UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.NONE;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (stack.isEmpty()) return InteractionResultHolder.fail(stack);
        if (!level.isClientSide && player instanceof ServerPlayer sp && !EvoShieldSystem.coreUsable(sp)) {
            player.displayClientMessage(Component.literal(EvoShieldSystem.hasAnyArmor(sp) ? "紅甲（或進度已滿）不能再使用進化核心，或目前不在大逃殺中"
                : "未穿戴護甲，無法使用進化核心").withStyle(ChatFormatting.RED), true);
            return InteractionResultHolder.fail(stack);
        }
        player.startUsingItem(hand);
        if (!level.isClientSide) {
            level.playSound(null, player.getX(), player.getY() + 1.5, player.getZ(),
                com.provinggrounds.special.SpecialRegistry.ARMOR_BATTERY_START.get(), SoundSource.PLAYERS, 0.65f, 0.8f);
        }
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remainingUseTicks) {
        if (level.isClientSide || !(entity instanceof ServerPlayer p)) return;
        if (!EvoShieldSystem.coreUsable(p)) { // 讀條中脫甲、升到紅甲、離開對局
            ArmorBatteryItem.clearSpeedPenalty(p);
            p.stopUsingItem();
            p.displayClientMessage(Component.literal("進化核心已停止").withStyle(ChatFormatting.YELLOW), true);
            EvoShieldSystem.syncPlayerArmorState(p, true);
            return;
        }
        int elapsed = USE_TICKS - remainingUseTicks;
        ArmorBatteryItem.applySpeedPenalty(p);
        if (level instanceof ServerLevel sl) {
            float progress = Math.min(1f, elapsed / (float) USE_TICKS);
            Vector3f color = ArmorBatteryItem.coreColor(p);
            if (elapsed % 2 == 0) {
                DustParticleOptions dust = new DustParticleOptions(color, 0.8f + 0.5f * progress);
                double radius = 0.75 * (1.0 - progress) + 0.12;
                for (int i = 0; i < 2; i++) {
                    double ang = elapsed * 0.5 + i * Math.PI;
                    sl.sendParticles(dust, p.getX() + Math.cos(ang) * radius, p.getY() + 1.15 + Math.sin(elapsed * 0.3 + i) * 0.1,
                        p.getZ() + Math.sin(ang) * radius, 1, 0.02, 0.02, 0.02, 0.0);
                }
            }
            if (elapsed % 5 == 0) {
                level.playSound(null, p.getX(), p.getY() + 1.2, p.getZ(), com.provinggrounds.special.SpecialRegistry.ARMOR_BATTERY_CHARGE.get(),
                    SoundSource.PLAYERS, 0.35f + 0.25f * progress, ArmorBatteryItem.chargePitch(progress) * 0.85f);
            }
        }
    }

    @Override
    public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        return slotChanged || oldStack.getItem() != newStack.getItem();
    }

    @Override
    public boolean canContinueUsing(ItemStack oldStack, ItemStack newStack) {
        return !newStack.isEmpty() && oldStack.getItem() == newStack.getItem();
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeCharged) {
        ArmorBatteryItem.clearSpeedPenalty(entity);
        if (!level.isClientSide && entity instanceof ServerPlayer p) EvoShieldSystem.syncPlayerArmorState(p, true);
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        ArmorBatteryItem.clearSpeedPenalty(entity);
        if (!level.isClientSide && entity instanceof ServerPlayer p) {
            if (EvoShieldSystem.coreUsable(p)) {
                EvoShieldSystem.accumulateEvoDamage(p, PROGRESS);
                p.displayClientMessage(Component.literal(String.format("進化進度 +%.0f", PROGRESS)).withStyle(ChatFormatting.LIGHT_PURPLE), true);
                level.playSound(null, p.getX(), p.getY() + 1.4, p.getZ(),
                    com.provinggrounds.special.SpecialRegistry.ARMOR_BATTERY_COMPLETE.get(), SoundSource.PLAYERS, 0.72f, 0.85f);
                if (level instanceof ServerLevel sl) ArmorBatteryItem.burstFromChest(sl, p);
                stack.shrink(1);
            }
            EvoShieldSystem.syncPlayerArmorState(p, true);
        }
        return stack;
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slotId, boolean isSelected) {
        if (!level.isClientSide && entity instanceof LivingEntity le && !le.isUsingItem()) {
            if (le.getUseItem().isEmpty() || !(le.getUseItem().getItem() instanceof ArmorBatteryItem || le.getUseItem().getItem() instanceof EvolutionCoreItem)) {
                ArmorBatteryItem.clearSpeedPenalty(le);
            }
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.literal("讀條 5 秒，進化進度 +150；紅甲時不能用，不能堆疊").withStyle(ChatFormatting.LIGHT_PURPLE));
        tooltip.add(Component.literal("單擊右鍵開始讀條（再按右鍵／數字鍵取消；被打也不會中斷）").withStyle(ChatFormatting.GRAY));
    }
}
