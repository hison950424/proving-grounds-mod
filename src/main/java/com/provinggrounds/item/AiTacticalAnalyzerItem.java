package com.provinggrounds.item;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.admin.AdminTools;
import com.provinggrounds.modes.br.ai.AiMatchStatsTracker;
import com.provinggrounds.modes.br.ai.AiPlayer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import java.util.function.Consumer;

/**
 * 檔案: AiTacticalAnalyzerItem.java
 * 目的: 管理員的「AI 戰術除錯分析儀」。對空氣右鍵 = 全場 AI 統計；對 AI 右鍵 = 該 AI 的即時診斷；
 *   蹲下＋右鍵 = 循環切換子系統開關；蹲下＋左鍵 = 匯出 JSON 戰報並歸零。只有 OP 或創造模式能用，
 *   只放在創造模式分頁，不進任何戰利品。全部在伺服器端處理，沒有新封包。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public class AiTacticalAnalyzerItem extends Item {

    public AiTacticalAnalyzerItem(Properties props) {
        super(props.stacksTo(1).rarity(Rarity.EPIC));
    }

    private static boolean check(ServerPlayer p) {
        if (AdminTools.allowed(p)) return true;
        p.sendSystemMessage(AdminTools.err("沒有權限（只有 OP 或創造模式能使用）。"));
        return false;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide() || !(player instanceof ServerPlayer p)) return InteractionResult.CONSUME;
        if (!check(p)) return InteractionResult.FAIL;
        if (p.isShiftKeyDown()) {
            p.sendSystemMessage(Component.literal("[AI 分析儀] " + AiMatchStatsTracker.cycleToggles()).withStyle(ChatFormatting.AQUA), true);
        } else {
            for (String line : AiMatchStatsTracker.report()) p.sendSystemMessage(Component.literal(line));
        }
        p.getCooldowns().addCooldown(stack, 5);
        return InteractionResult.CONSUME;
    }

    /** 對著 AI 右鍵：印出這一位的診斷（蹲不蹲都一樣）。 */
    @SubscribeEvent
    public static void onInteract(PlayerInteractEvent.EntityInteract event) {
        ItemStack stack = event.getItemStack();
        if (!(stack.getItem() instanceof AiTacticalAnalyzerItem)) return;
        event.setCancellationResult(InteractionResult.CONSUME);
        event.setCanceled(true);
        if (!(event.getEntity() instanceof ServerPlayer p) || p.getCooldowns().isOnCooldown(stack) || !check(p)) return;
        if (event.getTarget() instanceof AiPlayer ai) {
            for (String line : ai.tacticalSnapshot()) p.sendSystemMessage(Component.literal(line));
        } else {
            p.sendSystemMessage(Component.literal("[AI 分析儀] 這不是 AI。"));
        }
        p.getCooldowns().addCooldown(stack, 10);
    }

    /** 左鍵揮動（對空氣、方塊、實體都會到這裡）：蹲著才匯出。 */
    @Override
    public boolean onEntitySwing(ItemStack stack, LivingEntity entity, InteractionHand hand) {
        if (entity instanceof ServerPlayer p && p.isShiftKeyDown() && !p.getCooldowns().isOnCooldown(stack) && check(p)) {
            String path = AiMatchStatsTracker.exportAndReset();
            p.sendSystemMessage(Component.literal(path == null ? "[AI 分析儀] 匯出失敗，統計沒有歸零（看伺服器紀錄）。"
                : "[AI 分析儀] 已匯出並歸零：" + path).withStyle(path == null ? ChatFormatting.RED : ChatFormatting.GREEN));
            p.getCooldowns().addCooldown(stack, 40);
        }
        return false;
    }

    @Override
    public boolean onLeftClickEntity(ItemStack stack, Player player, Entity entity) {
        return true;
    }

    @Override
    public boolean canDestroyBlock(ItemStack stack, BlockState state, Level level, BlockPos pos, LivingEntity user) {
        return false;
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, TooltipDisplay display, Consumer<Component> tooltip, TooltipFlag flag) {
        tooltip.accept(Component.literal("右鍵：全場 AI 統計｜對 AI 右鍵：單隻診斷").withStyle(ChatFormatting.GRAY));
        tooltip.accept(Component.literal("蹲下＋右鍵：切換子系統開關｜蹲下＋左鍵：匯出戰報並歸零").withStyle(ChatFormatting.GRAY));
        tooltip.accept(Component.literal("只有 OP 或創造模式能使用").withStyle(ChatFormatting.DARK_GRAY));
    }
}
