package com.provinggrounds.events;

import com.provinggrounds.config.PGConfig;
import com.provinggrounds.network.ActionSoundSyncPacket;
import com.provinggrounds.network.PGNetwork;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: ActionSounds.java
 * 目的: 讓旁邊的人聽到跟使用者第一人稱「一模一樣」的醫療品與投擲物預備聲音，而且有方向與遠近。
 *   做法：使用者的客戶端播放動畫音效時回報是哪個聲音（ActionSoundPacket），伺服器檢查他確實正在使用這類物品，
 *   再轉給距離內的其他玩家，在使用者身上播同一個聲音檔。距離設定在 [battle_royale.action_sounds]，0 = 關閉。
 *   執行者：伺服器。
 */
public final class ActionSounds {

    /** 每位玩家一秒內最多轉送幾個聲音（防止亂發）。 */
    private static final int MAX_PER_SECOND = 20;
    private static final Map<UUID, long[]> RATE = new HashMap<>(); // [起算秒, 次數]

    private ActionSounds() {}

    public static boolean isMedical(ItemStack s) {
        return !s.isEmpty() && (s.getItem() instanceof com.provinggrounds.item.MedicalItem || s.getItem().getClass().getName().equals("me.xjqsh.lrtactical.item.ConsumableItem"));
    }

    public static boolean isThrowable(ItemStack s) {
        return !s.isEmpty() && s.getItem().getClass().getName().equals("me.xjqsh.lrtactical.item.ThrowableItem");
    }

    public static void relay(ServerPlayer p, ResourceLocation sound, float volume, float pitch) {
        if (p.isSpectator() || !p.isUsingItem()) return;
        double range;
        if (isMedical(p.getUseItem())) range = PGConfig.SERVER.medicalSoundRange.get();
        else if (isThrowable(p.getUseItem())) range = PGConfig.SERVER.throwableSoundRange.get();
        else return;
        if (range <= 0 || !Float.isFinite(volume) || !Float.isFinite(pitch)) return;

        long second = System.currentTimeMillis() / 1000;
        long[] r = RATE.computeIfAbsent(p.getUUID(), k -> new long[2]);
        if (r[0] != second) { r[0] = second; r[1] = 0; }
        if (++r[1] > MAX_PER_SECOND) return;

        ActionSoundSyncPacket packet = new ActionSoundSyncPacket(p.getId(), sound,
            Math.max(0f, Math.min(1f, volume)), Math.max(0.5f, Math.min(2f, pitch)), (int) Math.ceil(range));
        for (ServerPlayer o : p.serverLevel().players()) {
            if (o != p && o.distanceToSqr(p) <= range * range) PGNetwork.sendTo(o, packet);
        }
    }
}
