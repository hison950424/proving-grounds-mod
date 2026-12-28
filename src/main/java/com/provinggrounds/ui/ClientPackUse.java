package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.ClientBRState;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: ClientPackUse.java（只在客戶端，計畫書 45）
 * 目的: 背包畫面左鍵單擊補品／電池／核心：先送輪盤封包把物品換到第 4 格，等伺服器把快捷欄切過去、手上拿到那個物品，
 *   再呼叫一次 useItem 開始使用（背包不關）。等手上拿到最多 20 tick、再等取出完成（約 0.5～0.6 秒）；倒地、死亡或手上不是那個物品就放棄。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientPackUse {
    private static int target = -1, waited;
    private static ItemStack want = ItemStack.EMPTY;

    private ClientPackUse() {}

    /** 正在對局中且存活：大逃殺存活，或團隊模式參賽中。 */
    public static boolean playing() {
        if (ClientBRState.get().selfState() == ClientBRState.SELF_ALIVE) return true;
        Minecraft mc = Minecraft.getInstance();
        return com.provinggrounds.client.ClientArenaState.active() && mc.player != null && mc.player.isAlive() && !mc.player.isSpectator();
    }

    public static void begin(int slot, ItemStack stack) {
        target = slot;
        want = stack.copyWithCount(1);
        waited = 0;
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || target < 0) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.gameMode == null || ++waited > 70 || !playing()) { target = -1; return; }
        if (mc.player.getInventory().selected != target) return;
        ItemStack hand = mc.player.getMainHandItem();
        if (hand.isEmpty() || !ItemStack.isSameItemSameTags(hand, want)) return; // 伺服器還沒把物品換過來
        if (com.provinggrounds.core.EquipLock.locked(mc.player)) return; // 取出動畫還沒完成：等到可以用
        target = -1;
        if (!mc.player.isUsingItem()) mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
    }
}
