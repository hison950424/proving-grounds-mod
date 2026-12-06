package com.provinggrounds.events;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Display;
import net.minecraft.world.level.storage.TagValueOutput;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/**
 * 檔案: LegacyCleanup.java
 * 目的: 清掉已經移除的功能留在世界裡的東西（伺服器端，實體載入時檢查）。
 *   舊版跑酷開始／結束方塊（計畫書 6 D1）曾整個移除（現在 block/ParkourBlock 重做，新排行榜標籤 pg_course_board 不受影響）：方塊本身會自動消失（物品不存在了），
 *   但開始方塊上方的排行榜文字（TextDisplay，標籤 pg_parkour_board，文字開頭「跑酷排行榜」）會留著，這裡在它載入時刪掉。
 *   注意：跑庫塔（venue/Parkour）的排行榜也用同一個標籤，但文字是「跑庫塔排行榜」，不會被刪。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class LegacyCleanup {

    private LegacyCleanup() {}

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        if (!(event.getEntity() instanceof Display.TextDisplay t) || !t.entityTags().contains("pg_parkour_board")) return;
        TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, t.registryAccess());
        t.saveWithoutId(out);
        CompoundTag data = out.buildResult();
        String text = data.read("text", ComponentSerialization.CODEC)
            .map(net.minecraft.network.chat.Component::getString)
            .orElseGet(() -> data.getStringOr("text", ""));
        if (text.contains("跑酷排行榜")) event.setCanceled(true);
    }
}
