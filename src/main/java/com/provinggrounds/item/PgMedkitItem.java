package com.provinggrounds.item;

import com.provinggrounds.core.DiveLock;
import com.provinggrounds.core.WallClimb;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.function.Consumer;

/**
 * 檔案: PgMedkitItem.java
 * 目的: 原生戰術醫療用品（AI-2 / CAR / Surv12）：
 *   - 單次消耗、無冷卻，支援單擊右鍵自動讀條（MultiPlayerGameModeMixin）與再按右鍵／切槽取消。
 *   - 數值對齊大逃殺規格：AI-2 (40t/+20HP/x4)、CAR (100t/+50HP/x2)、Surv12 (160t/+100HP/x1)。
 */
public final class PgMedkitItem extends Item {

    public enum Tier {
        AI2("ai2", 40, 20.0f, 4, "AI-2 急救包"),
        CARFAK("carfak", 100, 50.0f, 2, "CAR 急救包"),
        SURV12("surv12", 160, 100.0f, 1, "Surv12 野戰手術包");

        public final String id;
        public final int useTicks;
        public final float healAmount;
        public final int maxStack;
        public final String labelZh;

        Tier(String id, int useTicks, float healAmount, int maxStack, String labelZh) {
            this.id = id;
            this.useTicks = useTicks;
            this.healAmount = healAmount;
            this.maxStack = maxStack;
            this.labelZh = labelZh;
        }
    }

    private final Tier tier;

    public PgMedkitItem(Tier tier, Item.Properties props) {
        super(props.stacksTo(tier.maxStack));
        this.tier = tier;
    }

    public Tier tier() {
        return tier;
    }

    public static boolean isMedkit(@Nullable ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getItem() instanceof PgMedkitItem;
    }

    public static int useTicks(@Nullable ItemStack stack) {
        return stack != null && stack.getItem() instanceof PgMedkitItem m ? m.tier.useTicks : 0;
    }

    public static float healAmount(@Nullable ItemStack stack) {
        return stack != null && stack.getItem() instanceof PgMedkitItem m ? m.tier.healAmount : 0.0f;
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity user) {
        return tier.useTicks;
    }

    @Override
    public ItemUseAnimation getUseAnimation(ItemStack stack) {
        return ItemUseAnimation.BOW;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer sp && (DiveLock.weaponsLocked(sp) || WallClimb.isClimbing(sp))) {
            return InteractionResult.FAIL;
        }
        if (player.getHealth() >= player.getMaxHealth() - 0.01f) {
            if (player instanceof ServerPlayer sp) {
                sp.sendSystemMessage(Component.literal("生命值已滿").withStyle(ChatFormatting.GREEN), true);
            }
            return InteractionResult.FAIL;
        }
        player.startUsingItem(hand);
        if (!level.isClientSide()) {
            level.playSound(null, player.getX(), player.getY() + 1.0, player.getZ(),
                SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 0.55f, 1.25f);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (!level.isClientSide()) {
            entity.heal(tier.healAmount);
            level.playSound(null, entity.getX(), entity.getY() + 1.0, entity.getZ(),
                SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.65f, 1.35f);
        }
        if (!(entity instanceof Player p) || !p.getAbilities().instabuild) {
            stack.shrink(1);
        }
        return stack;
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, TooltipDisplay display, Consumer<Component> tooltip, TooltipFlag flag) {
        tooltip.accept(Component.literal(String.format("使用時間：%.1f 秒｜回復 %.0f HP", tier.useTicks / 20.0, tier.healAmount))
            .withStyle(ChatFormatting.GREEN));
        tooltip.accept(Component.literal("單擊右鍵自動讀條（再按右鍵或切槽取消）")
            .withStyle(ChatFormatting.GRAY));
    }
}
