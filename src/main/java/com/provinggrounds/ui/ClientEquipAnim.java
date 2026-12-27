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
 * 目的: 切換物品的「收起→取出」流程，和伺服器 {@link EquipLock} 完全同一套：
 *   切換快捷欄後先強制播完收起目前顯示的物品；收起期間再切格不重算，收完才看當下選的那一格、再播它的取出。
 *   所以瘋狂切換不會閃爍。手榴彈的手臂動畫向 {@link #holsterProgress}／{@link #shown}／{@link #raised} 問；其他非槍物品由這裡把手往下壓。
 *   創造模式沒有收起與取出。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientEquipAnim {
    private static int lastSlot = -1;
    private static ItemStack lastStack = ItemStack.EMPTY;
    private static ItemStack shown = ItemStack.EMPTY;
    private static int phaseStart = -1000, phaseEnd = -1000, draw;
    private static float pushed;

    private ClientEquipAnim() {}

    /** 重生（新的 LocalPlayer，tickCount 從 0）時清掉狀態：舊的 phaseEnd 是上一世的 tick，不清會讓手榴彈一直被判「還在舉起」。 */
    public static void reset() { lastSlot = -1; lastStack = ItemStack.EMPTY; shown = ItemStack.EMPTY; phaseStart = phaseEnd = -1000; draw = 0; pushed = 0; }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) { lastSlot = -1; lastStack = ItemStack.EMPTY; shown = ItemStack.EMPTY; phaseStart = phaseEnd = -1000; draw = 0; return; }
        ItemStack now = p.getMainHandItem();
        int slot = p.getInventory().selected;
        boolean switched = lastSlot >= 0 && (slot != lastSlot || (!lastStack.isEmpty() && !now.isEmpty() && !ItemStack.isSameItem(lastStack, now)));
        if (switched) {
            if (p.tickCount >= phaseEnd) { // 沒有收起流程：開始收起剛才顯示的物品
                shown = lastStack.copy();
                phaseStart = p.tickCount;
                phaseEnd = p.tickCount + EquipLock.putAway(shown);
            }
            draw = p.isCreative() || EquipLock.exempt(now) ? 0 : EquipLock.draw(now);
            if (p.isCreative()) phaseEnd = phaseStart = -1000;
            // 客戶端先預測鎖定：不等伺服器的冷卻封包回來（那段延遲裡的點擊原本會穿過去）；手榴彈與槍另有自己的預測
            else if (!(now.getItem() instanceof GrenadeItem) && EquipLock.lockable(now) && !(shown.isEmpty() && now.isEmpty()))
                p.getCooldowns().addCooldown(now.getItem(), Math.max(0, phaseEnd - p.tickCount) + draw);
        }
        lastSlot = slot;
        lastStack = now.copy();
    }

    /** 收起流程的進度 0～1；不在收起流程回 -1。 */
    public static float holsterProgress(LocalPlayer p, float pt) {
        if (p.isCreative() || phaseEnd <= phaseStart) return -1f;
        float t = p.tickCount + pt;
        return t >= phaseStart && t < phaseEnd ? (t - phaseStart) / (phaseEnd - phaseStart) : -1f;
    }

    /** 手上是槍而且舊的非槍物品還在收起（槍不能開火、開鏡、換彈；伺服器端同一套 EquipLock.gunPutting）。 */
    public static boolean gunPutting(net.minecraft.world.entity.player.Player p) {
        return p.tickCount < phaseEnd && !p.isCreative() && com.provinggrounds.modes.br.HotbarRules.isGun(p.getMainHandItem());
    }

    /** 收起流程中正在收的物品。 */
    public static ItemStack shown() { return shown; }

    /** 取出進度 0（還在收舊的）～1（完成）；沒有切換、創造模式回 1。 */
    public static float raised(LocalPlayer p, float pt) {
        if (p.isCreative() || draw <= 0) return 1f;
        float t = p.tickCount + pt;
        if (t < phaseEnd) return 0f;
        return Mth.clamp((t - phaseEnd) / draw, 0f, 1f);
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
        if (h.getItem() instanceof com.provinggrounds.item.EvolutionCoreItem && com.provinggrounds.compat.PgGrenadeClient.coreRenderer() != null) return;
        if (h.getItem() instanceof com.provinggrounds.item.ArmorBatteryItem b && com.provinggrounds.compat.PgGrenadeClient.batteryRenderer(b.isLarge()) != null) return; // 由 TaCZ 動畫處理
        if (h.getItem() instanceof com.provinggrounds.item.RopeLadderItem && com.provinggrounds.compat.PgGrenadeClient.ropeRenderer() != null) return; // 由 TaCZ 動畫處理
        float r = raised(p, e.getPartialTick());
        if (r >= 1f) return;
        float down = 0.6f * (1f - r * r * (3f - 2f * r));
        e.getPoseStack().translate(0, -down, 0);
        pushed = down;
    }
}
