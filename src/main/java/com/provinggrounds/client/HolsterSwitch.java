package com.provinggrounds.client;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.anim.HolsterTransition;
import com.provinggrounds.core.DiveLock;
import com.provinggrounds.gun.GunDataHelper;
import com.provinggrounds.gun.WeaponCategory;
import com.provinggrounds.gun.WeaponDefinition;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ScrollWheelHandler;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;

/**
 * 檔案: HolsterSwitch.java
 * 目的: 收槍過渡（{@link HolsterTransition}）的客戶端入口：
 *   - 持槍時按數字鍵或滾輪切格，先攔下輸入（原版不換格、伺服器也還不知道），保留原槍播收槍；
 *     收完才真的切到「最終目標槽位」（ClientTickEvent.Pre 在 gameMode.tick 送出手持格之前處理）。
 *   - 收槍中連續切格只更新目標；切回原槍平滑收回、不重播切槍。
 *   - 目標是槍：切過去後由 ClientGunAnim 播切槍上甩；目標是一般物品／方塊／空手：呼叫原版 itemUsed 讓它
 *     略過「先放下舊物品」，直接從下方約 2.5 tick 抬起（原版每 tick +0.4）。
 *   - 被伺服器或其他功能改了選取格、身法、死亡、旁觀：立即結束收槍（身法等例外照樣切到目標）。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class HolsterSwitch {

    public static final HolsterTransition STATE = new HolsterTransition();

    private HolsterSwitch() {}

    /** 收槍中（含切回原槍的收回）：原槍不能開火、開鏡、換彈。 */
    public static boolean locked() {
        return STATE.active();
    }

    /** 畫面用的收槍姿勢偏移（右手座標系）；沒在收槍回傳 null。 */
    public static float[] poseOffset() {
        if (!STATE.active()) return null;
        return HolsterTransition.holsterPose(STATE.pistol(), STATE.weight(System.currentTimeMillis()));
    }

    private static boolean canIntercept(Minecraft mc, LocalPlayer p) {
        if (p == null || mc.gui.screen() != null || p.isSpectator() || !p.isAlive()) return false;
        if (PossessClientState.isPossessing()) return false;
        if (DiveLock.maneuvering(p) || DiveLock.weaponsLocked(p)) return false;
        return GunDataHelper.isNativeGun(p.getMainHandItem());
    }

    private static boolean isPistol(ItemStack gun) {
        WeaponDefinition def = GunDataHelper.resolveWeapon(gun);
        return def == null || def.category() == WeaponCategory.PISTOL;
    }

    private static void request(LocalPlayer p, int slot) {
        Inventory inv = p.getInventory();
        int cur = inv.getSelectedSlot();
        if (STATE.request(cur, slot, isPistol(p.getMainHandItem()), System.currentTimeMillis())) {
            com.provinggrounds.ui.ClientGunInput.clearAdsToggle();
        }
    }

    /** 數字鍵：在原版 handleKeybinds 之前吃掉。 */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onClientTickPre(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        update(p);
        if (!canIntercept(mc, p)) return;
        boolean save = mc.options.keySaveHotbarActivator.isDown(), load = mc.options.keyLoadHotbarActivator.isDown();
        if (p.hasInfiniteMaterials() && (save || load)) return; // 創造模式存取快捷欄組合鍵交給原版
        for (int i = 0; i < mc.options.keyHotbarSlots.length && i < Inventory.getSelectionSize(); i++) {
            boolean pressed = false;
            while (mc.options.keyHotbarSlots[i].consumeClick()) pressed = true;
            if (pressed) request(p, i);
        }
        update(p);
    }

    /** 滾輪：取消原版換格，自己依原版規則從「目前最終目標」往下推。排在洗腦等鎖定之後（已取消的不會進來）。 */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onScroll(InputEvent.MouseScrollingEvent event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (!canIntercept(mc, p)) return;
        int wx = event.getAccumulatedScrollX(), wy = event.getAccumulatedScrollY();
        if (wx == 0 && wy == 0) return;
        int wheel = wy == 0 ? -wx : wy;
        int base = STATE.active() ? STATE.targetSlot() : p.getInventory().getSelectedSlot();
        request(p, ScrollWheelHandler.getNextScrollWheelSelection(wheel, base, Inventory.getSelectionSize()));
        event.setCanceled(true);
    }

    /** 推進狀態機：每個 tick 開頭與每個渲染幀（ClientGunAnim.tick）都會呼叫。 */
    public static void update(LocalPlayer p) {
        if (!STATE.active()) return;
        if (p == null || p.isSpectator() || !p.isAlive()) {
            STATE.reset();
            return;
        }
        Inventory inv = p.getInventory();
        // 選取格被別人改掉（伺服器、輪盤）或原槍不見了：尊重那個結果，結束收槍
        if (inv.getSelectedSlot() != STATE.fromSlot() || !GunDataHelper.isNativeGun(p.getMainHandItem())) {
            STATE.reset();
            return;
        }
        long now = System.currentTimeMillis();
        boolean interrupted = DiveLock.maneuvering(p) || DiveLock.weaponsLocked(p) || PossessClientState.isPossessing();
        if (STATE.returnDone(now) || (interrupted && STATE.targetSlot() == STATE.fromSlot())) {
            STATE.reset();
            return;
        }
        if (STATE.holsterDone(now) || interrupted) {
            int target = STATE.targetSlot();
            STATE.reset();
            if (target >= 0 && target < Inventory.getSelectionSize() && target != inv.getSelectedSlot()) {
                inv.setSelectedSlot(target);
                // 原版會先把舊物品（這把槍）放下 3 tick 再抬新物品：已經收好了，直接從下方抬起
                p.itemUsed(InteractionHand.MAIN_HAND);
            }
        }
    }
}
