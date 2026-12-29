package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.achieve.AchCatalog;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.advancements.AdvancementsScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.sounds.SoundEvents;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * 檔案: ClientAchievementToast.java（只在客戶端）
 * 目的: 成就解鎖通知（第 35 批）：一次一張、排隊顯示，各停 4 秒；排位結算動畫播放中先等它播完。
 *   位置、大小、開關在「HUD 介面設定」的「成就通知」。
 *   另外把原版的進度畫面（L 鍵、暫停選單的「進度」）換成模組的成就畫面。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientAchievementToast {

    private static final int SHOW = 80, FADE = 8;
    private static final Deque<AchCatalog.Entry> QUEUE = new ArrayDeque<>();
    private static int ticks;

    private ClientAchievementToast() {}

    public static void push(String id) {
        AchCatalog.Entry e = AchCatalog.tier(id);
        if (e != null) QUEUE.add(e);
    }

    public static void clear() {
        QUEUE.clear();
        ticks = 0;
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        Minecraft mc = Minecraft.getInstance();
        if (e.phase != TickEvent.Phase.END || QUEUE.isEmpty() || mc.player == null || mc.isPaused() || ClientRankResult.playing() || ClientXpResult.playing()) return;
        if (ticks == 0) {
            boolean big = QUEUE.peek().tier().xp() >= 800;
            mc.getSoundManager().play(SimpleSoundInstance.forUI(big ? SoundEvents.UI_TOAST_CHALLENGE_COMPLETE : SoundEvents.PLAYER_LEVELUP, big ? 1f : 1.3f, 0.5f));
        }
        if (++ticks >= SHOW) {
            QUEUE.poll();
            ticks = 0;
        }
    }

    @SubscribeEvent
    public static void onHud(RenderGuiEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (QUEUE.isEmpty() || ticks == 0 || mc.player == null || mc.options.hideGui || ClientRankResult.playing() || ClientXpResult.playing()) return;
        GuiGraphics g = e.getGuiGraphics();
        int w = e.getWindow().getGuiScaledWidth(), h = e.getWindow().getGuiScaledHeight();
        if (!HudLayout.push(g, HudLayout.El.ACHIEVEMENT, w, h)) return;
        AchCatalog.Entry a = QUEUE.peek();
        Font font = mc.font;
        float t = ticks + e.getPartialTick();
        float in = Math.min(1f, Math.min(t, SHOW - t) / FADE);
        g.pose().pushPose();
        g.pose().translate((in - 1f) * 190f, 0, 0); // 從左邊滑入、滑出
        int x = 4, y = h / 2 - 44, tw = 176, th = 32;
        g.fill(x, y, x + tw, y + th, 0xE6101620);
        g.fill(x, y, x + 3, y + th, 0xFFE8D060);
        g.renderItem(new net.minecraft.world.item.ItemStack(a.tier().xp() >= 800 ? net.minecraft.world.item.Items.NETHER_STAR
            : net.minecraft.world.item.Items.GOLD_INGOT), x + 8, y + 8);
        g.drawString(font, "成就解鎖  +" + a.tier().xp() + " 經驗", x + 30, y + 6, 0xFFE8D060, false);
        g.drawString(font, font.plainSubstrByWidth(a.series().mode().title + "・" + a.tier().name(), tw - 34), x + 30, y + 18, 0xFFFFFFFF, false);
        g.pose().popPose();
        HudLayout.pop(g);
    }

    // ── 取代原版進度畫面 ──

    @SubscribeEvent
    public static void onOpening(ScreenEvent.Opening e) {
        if (e.getNewScreen() instanceof AdvancementsScreen) {
            e.setNewScreen(new AchievementScreen(e.getCurrentScreen() instanceof PauseScreen p ? p : null));
        }
    }

    @SubscribeEvent
    public static void onInit(ScreenEvent.Init.Post e) {
        if (!(e.getScreen() instanceof PauseScreen)) return;
        for (var l : e.getListenersList()) {
            if (l instanceof Button b && b.getMessage().getContents() instanceof TranslatableContents c && c.getKey().equals("gui.advancements")) {
                b.setMessage(Component.literal("成就"));
            }
        }
    }
}
