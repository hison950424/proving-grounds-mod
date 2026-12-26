package com.provinggrounds.item;

import com.provinggrounds.special.AssaultSpecials;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.List;

/**
 * 檔案: IncendiaryGrenadeItem.java
 * 目的: 自製燃燒彈（AN-M14 外型；動畫、拔銷、高低拋、切換鎖定與破片手榴彈共用）：沒有引信、不能掐雷；
 *   撞到牆壁或天花板會反彈，撞到地板（往下落的碰撞）就直接爆，在落點形成半徑 4 格、持續 10 秒的火場（{@link IncendiaryZones}）。
 *   踩在火場裡的人每秒約受 5 點傷害（火場 4＋燒傷 1）並著火。不炸方塊、不傷牆後的人。
 */
public class IncendiaryGrenadeItem extends GrenadeItem {
    public static final String ID = "provinggrounds:incendiary_grenade";

    public IncendiaryGrenadeItem(Properties props) { super(props); }

    @Override public String throwableId() { return ID; }
    @Override public String assetName() { return "incendiary_grenade"; }
    @Override public boolean cookable() { return false; }
    @Override public boolean groundDetonate() { return true; }
    @Override public int fuseTicks() { return 1200; } // 空中不自爆；1200 tick 只是卡住或掉進虛空時的清除上限

    @Override
    public void explode(ServerLevel level, GrenadeEntity g) {
        ServerPlayer owner = g.getOwner() instanceof ServerPlayer sp ? sp : null;
        IncendiaryZones.start(level, g.position(), owner);
        FireFieldEntity field = new FireFieldEntity(com.provinggrounds.registry.PGBlocks.FIRE_FIELD.get(), level);
        field.setPos(g.getX(), g.getY(), g.getZ());
        level.addFreshEntity(field); // 外觀（客戶端畫火焰貼片）
        level.playSound(null, g.getX(), g.getY(), g.getZ(), SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 3.0f, 0.6f);
        level.playSound(null, g.getX(), g.getY(), g.getZ(), SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 1.2f, 1.6f);
        for (ServerPlayer t : level.players()) { // 附近的 AI 聽到就繞開火場
            if (t instanceof com.provinggrounds.modes.br.ai.AiPlayer ai && t.distanceToSqr(g) < 20 * 20) ai.avoidTrap(g.position(), IncendiaryZones.DURATION);
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.literal("按住右鍵拔銷、放開投出；沒有引信，碰牆會反彈，落到地板立刻爆開，留下半徑 4 格、持續 10 秒的火場。").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.literal("站在火場裡每秒受約 5 點傷害並著火；隔牆的人不受影響。").withStyle(ChatFormatting.DARK_GRAY));
    }
}
