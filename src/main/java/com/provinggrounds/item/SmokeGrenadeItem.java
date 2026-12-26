package com.provinggrounds.item;

import com.provinggrounds.registry.PGBlocks;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.List;

/**
 * 檔案: SmokeGrenadeItem.java
 * 目的: 自製煙霧彈（動畫、拔銷、高低拋、切換鎖定與破片手榴彈共用）：引信 1 秒、可掐雷；丟出後剩餘引信超過 0.3 秒就縮成 0.3 秒，
 *   不到 0.3 秒維持剩餘時間，所以丟出後最慢 0.3 秒內形成煙團（{@link SmokeCloudEntity}）。掐到時間到還沒丟：垂直掉在腳下立刻形成煙團。
 *   不傷人、不炸方塊。
 */
public class SmokeGrenadeItem extends GrenadeItem {
    public static final String ID = "provinggrounds:smoke_grenade";
    public static final int MAX_AFTER_THROW = 6; // 0.3 秒

    public SmokeGrenadeItem(Properties props) { super(props); }

    @Override public String throwableId() { return ID; }
    @Override public String assetName() { return "smoke_grenade"; }
    @Override public int fuseTicks() { return 20; }
    @Override public int throwFuse(int remaining) { return Math.min(remaining, MAX_AFTER_THROW); }
    @Override public boolean dropAtFeetOnCook() { return true; }
    @Override public boolean lingers() { return true; }

    @Override
    public void explode(ServerLevel level, GrenadeEntity g) {
        SmokeCloudEntity c = new SmokeCloudEntity(PGBlocks.SMOKE_CLOUD.get(), level);
        c.setPos(g.getX(), g.getY(), g.getZ());
        c.follow(g.getId());
        level.addFreshEntity(c);
        level.playSound(null, g.getX(), g.getY(), g.getZ(), net.minecraft.sounds.SoundEvents.FIRE_EXTINGUISH, net.minecraft.sounds.SoundSource.PLAYERS, 2.5f, 0.7f);
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.literal("按住右鍵拔銷、放開投出；丟出後 0.3 秒內形成煙團（半徑 6 格，持續約 21 秒）。可以掐雷（1 秒），掐到爆會直接在腳下冒煙。不傷人").withStyle(ChatFormatting.GRAY));
    }
}
