package com.provinggrounds.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.List;

/**
 * 檔案: ImpactGrenadeItem.java
 * 目的: 瞬爆（撞擊式）手榴彈：動畫與破片手榴彈完全相同，但碰到方塊或活人立刻爆炸，不能掐雷。
 *   數值照 lrtactical RGN：半徑 3.5（傷害與炸方塊範圍同破片手榴彈換算成 7 格）、中心傷害 135、壽命 1200 tick（空中不自爆，只在碰方塊或人時爆）、不反彈、無直擊傷害。
 */
public class ImpactGrenadeItem extends FragGrenadeItem {
    public static final String ID_IMPACT = "provinggrounds:impact_grenade";
    public static final double IMPACT_CENTER_DAMAGE = 135;

    public ImpactGrenadeItem(Properties props) { super(props); }

    @Override public String throwableId() { return ID_IMPACT; }
    @Override public String assetName() { return "impact_grenade"; }
    @Override public boolean cookable() { return false; }
    @Override public boolean impactDetonate() { return true; }
    @Override public int fuseTicks() { return 1200; } // 空中不自爆；1200 tick（60 秒）只是掉進虛空或卡住時的清除上限
    @Override public float directDamage() { return 0; }
    @Override protected double centerDamage() { return IMPACT_CENTER_DAMAGE; }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.literal("按住右鍵拔銷、放開投出；碰到方塊或人立刻爆炸，不能掐雷。傷害範圍約 7 格，中心 135 傷害隨距離衰減，隔牆不受傷").withStyle(ChatFormatting.GRAY));
    }
}
