package com.provinggrounds.events;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.config.PGConfig;
import com.provinggrounds.modes.br.ai.AISoundEventBus;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraftforge.event.entity.item.ItemTossEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: DropSound.java
 * 目的: 丟棄物品會發出聲音（各模式都適用）：用原版世界音效，附近約 16 格內的玩家聽得到、分得出方向（客戶端方向音效照常處理）；
 *   選高音調的布料／裝備音，不用重低音；AI 也聽得到（當腳步等級的聲響）。
 *   只在丟棄真的生效時才發聲：LOWEST 優先且不收被取消的事件，所以被規則擋下放回背包、特殊道具丟出即銷毀都沒有聲音。
 *   每位玩家 3 tick 內只發一次，拖曳整批丟棄不會洗版。距離設定在 [action_sounds] drop_range_v1，0＝關閉。
 *   執行者：伺服器。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class DropSound {

    private static final Map<UUID, Long> LAST = new HashMap<>();

    private DropSound() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onToss(ItemTossEvent event) {
        if (event.isCanceled() || !(event.getPlayer() instanceof ServerPlayer p) || p.isSpectator()) return;
        if (event.getEntity().getItem().isEmpty()) return;
        double range = PGConfig.SERVER.dropSoundRange.get();
        if (range <= 0) return;
        long now = p.server.getTickCount();
        Long last = LAST.get(p.getUUID());
        if (last != null && now - last >= 0 && now - last < 3) return;
        LAST.put(p.getUUID(), now);
        if (LAST.size() > 256) LAST.keySet().removeIf(id -> p.server.getPlayerList().getPlayer(id) == null);
        // 原版音量 1.0 ＝ 16 格內聽得到，其餘按比例
        float volume = (float) Math.min(3.0, range / 16.0);
        float pitch = 1.15f + p.getRandom().nextFloat() * 0.2f;
        p.serverLevel().playSound(null, event.getEntity().getX(), event.getEntity().getY(), event.getEntity().getZ(),
            SoundEvents.ARMOR_EQUIP_GENERIC, SoundSource.PLAYERS, volume, pitch);
        AISoundEventBus.dropped(p, range);
    }
}
