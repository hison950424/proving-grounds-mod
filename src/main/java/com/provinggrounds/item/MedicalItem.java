package com.provinggrounds.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.List;

/**
 * 檔案: MedicalItem.java（0.89.5）
 * 目的: 自製醫療用品，取代 lrtactical 的 AI-2 與 Surv12：
 *   小型＝繃帶：讀條 4 秒回復 30、堆疊 4；大型＝治療針：讀條 7 秒補滿、堆疊 2。
 *   繼承進化核心（EvolutionCoreItem）以共用「單擊開始讀條、胸口收攏的第一／第三人稱動畫、讀條中取消、不被受傷打斷」的整套流程，
 *   只換成：血量沒缺不能用、讀條到時間回血並消耗一個。TaCZ 動畫沿用電池的狀態機，模型是原創（geo_models/item/medical_*_geo.json）。
 *   AI 判斷「進化核心」一律用 AiItems.isCore（已排除本類別）。
 */
public class MedicalItem extends EvolutionCoreItem {

    public static final int BANDAGE_TICKS = 80;   // 4 秒
    public static final int SYRINGE_TICKS = 140;  // 7 秒
    public static final float BANDAGE_HEAL = 30f;
    public static final float SYRINGE_HEAL = 1000f; // 補滿（遠大於血量上限）

    private final boolean large;

    public MedicalItem(boolean large, Properties props) {
        super(props);
        this.large = large;
    }

    public boolean isLarge() { return large; }

    public int useTicks() { return large ? SYRINGE_TICKS : BANDAGE_TICKS; }

    public float heal() { return large ? SYRINGE_HEAL : BANDAGE_HEAL; }

    @Override
    public int getMaxStackSize(ItemStack stack) {
        return large ? 2 : 4;
    }

    @Override
    public int getUseDuration(ItemStack stack) {
        return useTicks();
    }

    @Override
    public void initializeClient(java.util.function.Consumer<net.minecraftforge.client.extensions.common.IClientItemExtensions> consumer) {
        consumer.accept(new net.minecraftforge.client.extensions.common.IClientItemExtensions() {
            @Override
            public net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer getCustomRenderer() {
                net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer r = com.provinggrounds.compat.PgGrenadeClient.medicalRenderer(large);
                return r != null ? r : net.minecraftforge.client.extensions.common.IClientItemExtensions.super.getCustomRenderer();
            }
        });
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (stack.isEmpty()) return InteractionResultHolder.fail(stack);
        if (player.getHealth() >= player.getMaxHealth()) {
            if (!level.isClientSide) player.displayClientMessage(Component.literal("血量已滿，不需要使用").withStyle(ChatFormatting.YELLOW), true);
            return InteractionResultHolder.fail(stack);
        }
        player.startUsingItem(hand);
        if (!level.isClientSide) {
            level.playSound(null, player.getX(), player.getY() + 1.5, player.getZ(),
                com.provinggrounds.special.SpecialRegistry.ARMOR_BATTERY_START.get(), SoundSource.PLAYERS, 0.5f, large ? 1.3f : 1.1f);
        }
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remainingUseTicks) {
        if (level.isClientSide || !(entity instanceof ServerPlayer p)) return;
        if (p.getHealth() >= p.getMaxHealth()) { // 讀條中被別的方式補滿：不浪費
            ArmorBatteryItem.clearSpeedPenalty(p);
            p.stopUsingItem();
            return;
        }
        ArmorBatteryItem.applySpeedPenalty(p);
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeCharged) {
        ArmorBatteryItem.clearSpeedPenalty(entity);
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        ArmorBatteryItem.clearSpeedPenalty(entity);
        if (!level.isClientSide) {
            if (entity.getHealth() < entity.getMaxHealth()) {
                entity.heal(heal());
                level.playSound(null, entity.getX(), entity.getY() + 1.4, entity.getZ(),
                    com.provinggrounds.special.SpecialRegistry.ARMOR_BATTERY_COMPLETE.get(), SoundSource.PLAYERS, 0.6f, large ? 1.2f : 1.0f);
                if (!(entity instanceof Player pl) || !pl.getAbilities().instabuild) stack.shrink(1);
            }
        }
        return stack;
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.literal(large ? "讀條 7 秒補滿血量，單次消耗，最多疊 2 個" : "讀條 4 秒回復 30 HP，單次消耗，最多疊 4 個").withStyle(ChatFormatting.GREEN));
        tooltip.add(Component.literal("單擊右鍵開始讀條（再按右鍵／數字鍵取消；被打也不會中斷）；血量滿了不能用").withStyle(ChatFormatting.GRAY));
    }
}
