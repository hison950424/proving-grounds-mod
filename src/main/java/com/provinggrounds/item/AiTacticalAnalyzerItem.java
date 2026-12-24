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
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.List;

/**
 * 檔案: AiTacticalAnalyzerItem.java
 * 目的: 管理員的「AI 戰術除錯分析儀」。對空氣右鍵 = 全場 AI 統計；對 AI 右鍵 = 該 AI 的即時診斷；
 *   蹲下＋右鍵 = 循環切換子系統開關；蹲下＋左鍵 = 匯出 JSON 戰報並歸零。只有 OP 或創造模式能用，
 *   只放在創造模式分頁，不進任何戰利品。全部在伺服器端處理，沒有新封包。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public class AiTacticalAnalyzerItem extends Item {

    public AiTacticalAnalyzerItem() {
        super(new Properties().stacksTo(1).rarity(Rarity.EPIC));
    }

    private static boolean check(ServerPlayer p) {
        if (AdminTools.allowed(p)) return true;
        p.sendSystemMessage(AdminTools.err("沒有權限（只有 OP 或創造模式能使用）。"));
        return false;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        // 一律用 consume：不揮手臂，才不會跟「蹲下＋左鍵匯出」混在一起
        if (level.isClientSide || !(player instanceof ServerPlayer p)) return InteractionResultHolder.consume(stack);
        if (!check(p)) return InteractionResultHolder.fail(stack);
        if (p.isShiftKeyDown()) {
            p.displayClientMessage(Component.literal("[AI 分析儀] " + AiMatchStatsTracker.cycleToggles()).withStyle(ChatFormatting.AQUA), true);
        } else {
            for (String line : AiMatchStatsTracker.report()) p.sendSystemMessage(Component.literal(line));
        }
        p.getCooldowns().addCooldown(this, 5);
        return InteractionResultHolder.consume(stack);
    }

    /** 對著 AI 右鍵：印出這一位的診斷（蹲不蹲都一樣）。 */
    @SubscribeEvent
    public static void onInteract(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getItemStack().getItem() instanceof AiTacticalAnalyzerItem item)) return;
        event.setCancellationResult(InteractionResult.CONSUME);
        event.setCanceled(true);
        if (!(event.getEntity() instanceof ServerPlayer p) || p.getCooldowns().isOnCooldown(item) || !check(p)) return;
        if (event.getTarget() instanceof AiPlayer ai) {
            for (String line : ai.tacticalSnapshot()) p.sendSystemMessage(Component.literal(line));
        } else {
            p.sendSystemMessage(Component.literal("[AI 分析儀] 這不是 AI。"));
        }
        p.getCooldowns().addCooldown(item, 10);
    }

    /** 左鍵揮動（對空氣、方塊、實體都會到這裡）：蹲著才匯出。 */
    @Override
    public boolean onEntitySwing(ItemStack stack, LivingEntity entity) {
        if (entity instanceof ServerPlayer p && p.isShiftKeyDown() && !p.getCooldowns().isOnCooldown(this) && check(p)) {
            String path = AiMatchStatsTracker.exportAndReset();
            p.sendSystemMessage(Component.literal(path == null ? "[AI 分析儀] 匯出失敗，統計沒有歸零（看伺服器紀錄）。"
                : "[AI 分析儀] 已匯出並歸零：" + path).withStyle(path == null ? ChatFormatting.RED : ChatFormatting.GREEN));
            p.getCooldowns().addCooldown(this, 40);
        }
        return false;
    }

    @Override
    public boolean onLeftClickEntity(ItemStack stack, Player player, Entity entity) {
        return true; // 拿著分析儀打不到人
    }

    @Override
    public boolean canAttackBlock(BlockState state, Level level, BlockPos pos, Player player) {
        return false; // 創造模式左鍵也不會打掉方塊
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.literal("右鍵：全場 AI 統計｜對 AI 右鍵：單隻診斷").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.literal("蹲下＋右鍵：切換子系統開關｜蹲下＋左鍵：匯出戰報並歸零").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.literal("只有 OP 或創造模式能使用").withStyle(ChatFormatting.DARK_GRAY));
    }
}
