package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.core.EquipLock;
import com.provinggrounds.item.GrenadeItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: ClientEquipAnim.java（只在客戶端，計畫書 49 §1）
 * 目的: 讓第一人稱「舉起」動畫和 {@link EquipLock} 的冷卻一樣長：收起時間內手往下壓，取出時間內慢慢舉回原位。
 *   偵測條件與伺服器相同（換格，或同格換成另一種物品）；新物品是槍、刀、空手，或是創造模式就不播。
 *   手榴彈自己的手臂動畫（{@link ClientGrenadeHand}）向 {@link #raised} 問進度；其他非槍物品由這裡把手往下壓。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientEquipAnim {
    private static int lastSlot = -1;
    private static ItemStack lastStack = ItemStack.EMPTY;
    private static int start = -1000, put, draw;
    private static float pushed;

    private ClientEquipAnim() {}

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) { lastSlot = -1; lastStack = ItemStack.EMPTY; start = -1000; return; }
        ItemStack now = p.getMainHandItem();
        int slot = p.getInventory().selected;
        boolean switched = lastSlot >= 0 && (slot != lastSlot || (!lastStack.isEmpty() && !now.isEmpty() && !ItemStack.isSameItem(lastStack, now)));
        if (switched && !p.isCreative() && !EquipLock.exempt(now) && !(lastStack.isEmpty() && now.isEmpty())) {
            start = p.tickCount;
            put = EquipLock.putAway(lastStack);
            draw = EquipLock.draw(now);
        }
        lastSlot = slot;
        lastStack = now.copy();
    }

    /** 取出進度 0（還在收舊的）～1（完成）；沒有切換、創造模式回 1。 */
    public static float raised(LocalPlayer p, float pt) {
        if (p.isCreative() || draw <= 0) return 1f;
        float t = (p.tickCount - start + pt - put) / draw;
        return Mth.clamp(t, 0f, 1f);
    }

    /** 非手榴彈的主手物品：手往下壓（收起段壓到最低、取出段慢慢舉回）。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderHand(RenderHandEvent e) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return;
        if (e.getHand() == InteractionHand.OFF_HAND) {
            if (pushed != 0f) { e.getPoseStack().translate(0, pushed, 0); pushed = 0f; } // 還給副手，不連帶下壓
            return;
        }
        pushed = 0f;
        ItemStack h = p.getMainHandItem();
        if (p.isCreative() || h.isEmpty() || h.getItem() instanceof GrenadeItem || EquipLock.exempt(h)) return;
        float r = raised(p, e.getPartialTick());
        if (r >= 1f) return;
        float down = 0.6f * (1f - r * r * (3f - 2f * r));
        e.getPoseStack().translate(0, -down, 0);
        pushed = down;
    }
}
