package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/**
 * 檔案: ClientTeamColors.java
 * 目的: 隊友一律顯示藍色（使用者回饋；只在客戶端）。不管自己是哪一隊，畫面上的隊友都是藍色：
 *   頭上的名字、地圖上的隊友箭頭（MapRender）、擊殺紀錄裡的名字（HUD、KillHud）、標點（ClientPing）。
 *   敵人照原本的隊伍顏色。自己的名字（擊殺紀錄）也算隊友。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientTeamColors {

    /** 隊友的藍色（RGB）。 */
    public static final int MATE = 0x55AAFF;

    private ClientTeamColors() {}

    /** 這個名字是自己或同隊的人。 */
    public static boolean isMate(String name) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || name == null || name.isEmpty()) return false;
        if (name.equals(mc.player.getGameProfile().name())) return true;
        net.minecraft.world.scores.Team team = mc.player.getTeam();
        return team != null && team.getPlayers().contains(name);
    }

    /** 名字的顏色：隊友藍色，其他照原本。 */
    public static int colorFor(String name, int original) {
        return isMate(name) ? MATE : original;
    }

    /** 頭上的名字：隊友改成藍色。 */
    @SubscribeEvent
    public static void onNameTag(RenderNameTagEvent.CanRender event) {
        if (!(event.getEntity() instanceof Player p)) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || p == mc.player || !isMate(p.getGameProfile().name())) return;
        event.setContent(Component.literal(p.getGameProfile().name()).withStyle(Style.EMPTY.withColor(TextColor.fromRgb(MATE))));
    }

    /** 計畫書 N：AI 的頭上名字後面附強度標籤。只改內容；名條要不要顯示（距離、視線、隱藏）完全沿用原本規則。 */
    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOW)
    public static void onAiTierNameTag(RenderNameTagEvent.CanRender event) {
        if (!(event.getEntity() instanceof Player p)) return;
        String suffix = AiTierLabel.suffix(p.getGameProfile().name());
        if (suffix.isEmpty() || event.getContent() == null) return;
        event.setContent(event.getContent().copy().append(Component.literal(suffix)));
    }
}
