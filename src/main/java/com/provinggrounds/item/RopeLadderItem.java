package com.provinggrounds.item;

import com.provinggrounds.core.DiveLock;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.List;

/**
 * 檔案: RopeLadderItem.java
 * 目的: 戰術拋繩梯（投擲物）：按住右鍵 0.25 秒後放開投出，鉤住 8 格內的牆面／窗沿並往下展開繩梯。
 *   屬於 provinggrounds:throwable 標籤（放第 5 格、投擲物輪盤）。身法中（飛撲、窺探、攀爬、滑牆）不能丟。
 */
public class RopeLadderItem extends Item {

    /** 至少要按住這麼久才丟得出去（tick）。 */
    public static final int PREPARE_TICKS = 5;
    private static final float SPEED = 1.35f;

    public RopeLadderItem(Properties props) {
        super(props);
    }

    @Override
    public int getUseDuration(ItemStack stack) {
        return 72000;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.NONE; // 與自製手榴彈同一套第一人稱持握（無矛的拉弓位移）
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (DiveLock.weaponsLocked(player)) return InteractionResultHolder.fail(stack);
        player.startUsingItem(hand);
        if (!level.isClientSide()) {
            level.playSound(null, player.getX(), player.getY() + 1.4, player.getZ(), SoundEvents.CHAIN_STEP, SoundSource.PLAYERS, 0.6f, 1.3f);
        }
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeLeft) {
        if (getUseDuration(stack) - timeLeft < PREPARE_TICKS || DiveLock.weaponsLocked(entity) || level.isClientSide()) return;
        RopeLadderProjectile.throwFrom(level, entity, stack, SPEED);
        if (entity instanceof Player p) {
            p.getCooldowns().addCooldown(this, 8);
            p.awardStat(Stats.ITEM_USED.get(this));
            if (p.getAbilities().instabuild) return;
        }
        stack.shrink(1);
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.literal("按住右鍵後放開投出，鉤住 8 格內牆面／窗沿，向下展開最多 15 格繩梯，整條共 50 血，打任何一節都扣同一條，爆炸直接炸斷").withStyle(ChatFormatting.GRAY));
    }
}
