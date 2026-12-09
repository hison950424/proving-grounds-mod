package com.provinggrounds.client;

import com.mojang.blaze3d.platform.Window;
import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.lwjgl.sdl.SDLError;
import org.lwjgl.sdl.SDLVideo;
import org.lwjgl.sdl.SDL_Rect;
import org.lwjgl.system.MemoryStack;

import java.nio.IntBuffer;

/**
 * 檔案: BorderlessWindowEnforcer.java
 * 目的: 遊戲載入完成後把視窗設成「無邊框全螢幕」（主螢幕原生解析度、高度多 1 像素防閃爍、桌面座標對齊），只套用一次：
 *   - 載入完成後第一次能判斷時，邊框、尺寸或位置與主螢幕不符才套用；已正確就不動；
 *   - 之後玩家最大化、縮放、移動視窗都不再重設（{@link BorderlessWindowPolicy.StartupGate} 鎖住）；
 *   - 原版「全螢幕」選項一律改回關閉（F11、影像設定按鈕都一樣），進入全螢幕的要求由 mixin/WindowFullscreenMixin 擋下。
 *   規則在 {@link BorderlessWindowPolicy}；SDL 呼叫都在渲染（主）執行緒。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class BorderlessWindowEnforcer {

    /** 套用前的等待檢查間隔（毫秒）；套用或判定正確後就不再檢查。選項改動另外每個 tick 立即處理。 */
    private static final long CHECK_INTERVAL_MS = 100L;

    private static final BorderlessWindowPolicy.StartupGate GATE = new BorderlessWindowPolicy.StartupGate();
    private static long lastCheckMs;

    private BorderlessWindowEnforcer() {}

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (!BorderlessWindowPolicy.enabled()) return;
        enforceFullscreenOptionOff(Minecraft.getInstance());
    }

    @SubscribeEvent
    public static void onRenderFrame(RenderFrameEvent.Post event) {
        if (!BorderlessWindowPolicy.enabled() || GATE.done()) return;
        long now = System.currentTimeMillis();
        if (now - lastCheckMs < CHECK_INTERVAL_MS) return;
        lastCheckMs = now;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return;
        enforceFullscreenOptionOff(mc);
        applyOnceAfterStartup(mc.isGameLoadFinished(), mc.getWindow());
    }

    /** 原版全螢幕選項維持關閉，影像設定畫面的按鈕同步顯示「關」。 */
    private static void enforceFullscreenOptionOff(Minecraft mc) {
        if (mc == null || mc.options == null) return;
        try {
            if (!mc.options.fullscreen().get()) return;
            mc.options.fullscreen().set(false);
            mc.options.save();
            if (mc.gui != null && mc.gui.screen() instanceof VideoSettingsScreen video) {
                video.updateFullscreenButton(false);
            }
        } catch (RuntimeException e) {
            ProvingGroundsMod.LOGGER.debug("Borderless: failed to reset fullscreen option", e);
        }
    }

    /** 遊戲載入完成後只判斷一次：不符就套用一次，已正確就不動；之後永遠不再重設視窗。 */
    private static void applyOnceAfterStartup(boolean gameLoadFinished, Window window) {
        if (!gameLoadFinished || window == null) return;
        long handle = window.handle();
        if (handle == 0L) return;
        BorderlessWindowPolicy.Rect display = primaryDisplayBounds();
        BorderlessWindowPolicy.Step step = GATE.check(true, readState(handle), display);
        if (step.decision() == BorderlessWindowPolicy.Decision.ALREADY_CORRECT) {
            ProvingGroundsMod.LOGGER.info("Borderless: window already matches primary display, no reset needed");
            return;
        }
        if (step.decision() != BorderlessWindowPolicy.Decision.APPLY) return;
        BorderlessWindowPolicy.Plan plan = step.plan();

        if (plan.leaveSdlFullscreen() && !SDLVideo.SDL_SetWindowFullscreen(handle, false)) {
            ProvingGroundsMod.LOGGER.warn("Borderless: failed to leave SDL fullscreen: {}", SDLError.SDL_GetError());
        }
        if (plan.restore() && !SDLVideo.SDL_RestoreWindow(handle)) {
            ProvingGroundsMod.LOGGER.warn("Borderless: failed to restore window: {}", SDLError.SDL_GetError());
        }
        if (plan.removeBorder() && !SDLVideo.SDL_SetWindowBordered(handle, false)) {
            ProvingGroundsMod.LOGGER.warn("Borderless: failed to remove window decorations: {}", SDLError.SDL_GetError());
        }
        BorderlessWindowPolicy.Rect target = BorderlessWindowPolicy.target(display);
        if (plan.moveResize()) {
            if (!SDLVideo.SDL_SetWindowSize(handle, target.w(), target.h())) {
                ProvingGroundsMod.LOGGER.warn("Borderless: failed to resize window: {}", SDLError.SDL_GetError());
            }
            if (!SDLVideo.SDL_SetWindowPosition(handle, target.x(), target.y())) {
                ProvingGroundsMod.LOGGER.debug("Borderless: window manager declined positioning: {}", SDLError.SDL_GetError());
            }
        }
        window.syncWindow();
        ProvingGroundsMod.LOGGER.info("Applied borderless fullscreen window once at {},{} {}x{} (display {}x{} + {}px overscan)",
            target.x(), target.y(), target.w(), target.h(), display.w(), display.h(), BorderlessWindowPolicy.OVERSCAN_PX);
    }

    private static BorderlessWindowPolicy.Rect primaryDisplayBounds() {
        int id = SDLVideo.SDL_GetPrimaryDisplay();
        if (id == 0) return null;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            SDL_Rect r = SDL_Rect.malloc(stack);
            if (!SDLVideo.SDL_GetDisplayBounds(id, r)) return null;
            return new BorderlessWindowPolicy.Rect(r.x(), r.y(), r.w(), r.h());
        }
    }

    private static BorderlessWindowPolicy.State readState(long handle) {
        long flags = SDLVideo.SDL_GetWindowFlags(handle);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer a = stack.mallocInt(1);
            IntBuffer b = stack.mallocInt(1);
            int x = 0, y = 0, w = 0, h = 0;
            if (SDLVideo.SDL_GetWindowPosition(handle, a, b)) {
                x = a.get(0);
                y = b.get(0);
            }
            if (SDLVideo.SDL_GetWindowSize(handle, a, b)) {
                w = a.get(0);
                h = b.get(0);
            }
            return new BorderlessWindowPolicy.State(
                (flags & SDLVideo.SDL_WINDOW_FULLSCREEN) != 0L,
                (flags & SDLVideo.SDL_WINDOW_BORDERLESS) == 0L,
                (flags & SDLVideo.SDL_WINDOW_MAXIMIZED) != 0L,
                (flags & SDLVideo.SDL_WINDOW_MINIMIZED) != 0L,
                new BorderlessWindowPolicy.Rect(x, y, w, h));
        }
    }
}
