package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: ClientGrenadeRelease.java（只在客戶端）
 * 目的: 投擲物用完後，右鍵一定要放開再按下才會用下一顆。防止「掐雷掐到在手上爆掉，右鍵還按著就自動拔下一顆、放開又丟出去」。
 *   做法：偵測到投擲物的使用「在右鍵還按著時結束」（手上爆、被打斷）就鎖住，直到右鍵放開；鎖住期間手持投擲物時取消右鍵使用。
 *   投擲物＝標籤 provinggrounds:throwable（含 lrtactical 的）。正常放開右鍵丟出不會被鎖（放開時右鍵本來就不是按著的）。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientGrenadeRelease {
    private static final TagKey<Item> THROWABLE = TagKey.create(Registries.ITEM, new ResourceLocation(ProvingGroundsMod.MOD_ID, "throwable"));
    private static boolean wasUsing, locked;

    private ClientGrenadeRelease() {}

    /** 重生時清掉（死亡當下右鍵還按著也不會留著鎖）。 */
    public static void reset() { wasUsing = false; locked = false; }

    private static boolean throwable(ItemStack s) { return !s.isEmpty() && s.is(THROWABLE); }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null) { wasUsing = false; locked = false; return; }
        boolean down = mc.options.keyUse.isDown();
        boolean using = p.isUsingItem() && throwable(p.getUseItem());
        if (wasUsing && !using && down) locked = true; // 右鍵還按著，使用卻結束了（手上爆、被打斷）
        if (!down) locked = false;
        wasUsing = using;
    }

    @SubscribeEvent
    public static void onUse(InputEvent.InteractionKeyMappingTriggered e) {
        if (!e.isUseItem()) return;
        LocalPlayer p = Minecraft.getInstance().player;
        // 0.88.41：按鍵處理比 ClientTickEvent.END 早。手上爆炸的那個 tick，使用狀態剛結束、onTick 還沒來得及上鎖，
        // 右鍵還按著就會在同一個 tick 直接拔下一顆；所以這裡先用同樣的條件現場判斷一次。
        if (p != null && wasUsing && Minecraft.getInstance().options.keyUse.isDown() && !(p.isUsingItem() && throwable(p.getUseItem()))) locked = true;
        if (!locked) return;
        if (p != null && (throwable(p.getMainHandItem()) || throwable(p.getOffhandItem()))) {
            e.setCanceled(true);
            e.setSwingHand(false);
        }
    }
}
