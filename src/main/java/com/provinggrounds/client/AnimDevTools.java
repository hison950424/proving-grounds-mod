package com.provinggrounds.client;

import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.anim.AnimPreview;
import com.provinggrounds.client.anim.BedrockGeoModel;
import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.gun.GunDataHelper;
import com.provinggrounds.gun.WeaponDefinition;
import com.provinggrounds.ui.ClientGunAnim;
import com.provinggrounds.ui.ClientMeleeAnim;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.AddClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * 檔案: AnimDevTools.java
 * 目的: 動畫微調工具（只影響本機畫面）：
 *   1. 外部覆寫目錄 <遊戲目錄>/provinggrounds_anim_override，F3+T 時重讀覆寫檔與模組內動畫。
 *   2. 客戶端指令 /pganim：預覽手持槍械的任一動畫軌道（播放／循環／慢動作／定格／逐幀）。
 * 執行者: 客戶端。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class AnimDevTools {

    public static final String OVERRIDE_DIR_NAME = "provinggrounds_anim_override";

    private static final String README = """
        Proving Grounds 動畫覆寫資料夾

        把 *.animation.json（檔名要和模組內相同，例如 glock_17.animation.json）放在這裡，
        遊戲中按 F3+T 重新載入即生效。檔案裡有的動畫會蓋掉模組內同名動畫，沒寫到的照舊。
        檔案寫壞時會退回模組內版本，聊天欄會顯示原因。刪掉檔案再按 F3+T 即還原。

        槍械的手會鎖在槍上：手的位置以 idle 第 0 幀為準。idle／walk／sprint 的其他手臂關鍵幀、
        以及 equip／reload_* 的右手關鍵幀不會生效（要調握持位置請改 idle 第 0 幀）。
        """;

    private static final SuggestionProvider<CommandSourceStack> CLIP_NAMES = (context, builder) -> {
        BedrockKeyframeAnimator animator = heldAnimator();
        return SharedSuggestionProvider.suggest(animator == null ? List.of() : animator.clipNames(), builder);
    };

    private AnimDevTools() {}

    public static Path overrideDir() {
        return FMLPaths.GAMEDIR.get().resolve(OVERRIDE_DIR_NAME);
    }

    @SubscribeEvent
    public static void onAddReloadListeners(AddClientReloadListenersEvent event) {
        event.addListener(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "animations"),
            (ResourceManagerReloadListener) manager -> reloadAnimations());
    }

    /** 丟棄所有動畫與模型快取，下一幀重新讀取。 */
    public static void reloadAnimations() {
        Path dir = overrideDir();
        try {
            Files.createDirectories(dir);
            Path readme = dir.resolve("README.txt");
            if (!Files.exists(readme)) Files.writeString(readme, README, StandardCharsets.UTF_8);
        } catch (IOException e) {
            ProvingGroundsMod.LOGGER.warn("無法建立動畫覆寫資料夾 {}", dir, e);
        }
        BedrockKeyframeAnimator.setOverrideDir(dir);
        BedrockGeoModel.clearCache();
        ClientGunAnim.clearBedrockAnimators();
        ClientMeleeAnim.clearBedrockAnimator();

        // 立即讀一次，讓寫壞的覆寫檔當下就回報
        BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/glock_17.animation.json");
        BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/melee_base.animation.json");
        ProvingGroundsMod.LOGGER.info("動畫已重新載入，覆寫資料夾: {}", dir);
        for (String error : BedrockKeyframeAnimator.loadErrors()) {
            ProvingGroundsMod.LOGGER.warn("動畫讀取失敗: {}", error);
            say("§c[動畫] 讀取失敗，改用模組內版本：" + error);
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        AnimPreview.stop();
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterClientCommandsEvent event) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("pganim")
            .executes(c -> help())
            .then(Commands.literal("list").executes(c -> list()))
            .then(playNode("play", false))
            .then(playNode("loop", true))
            .then(Commands.literal("pause").executes(c -> control(AnimPreview::pause)))
            .then(Commands.literal("resume").executes(c -> control(AnimPreview::resume)))
            .then(Commands.literal("speed")
                .then(Commands.argument("rate", FloatArgumentType.floatArg(AnimPreview.MIN_SPEED, AnimPreview.MAX_SPEED))
                    .executes(c -> control(() -> AnimPreview.setSpeed(FloatArgumentType.getFloat(c, "rate"))))))
            .then(Commands.literal("seek")
                .then(Commands.argument("seconds", FloatArgumentType.floatArg(0.0f))
                    .executes(c -> control(() -> AnimPreview.seek(FloatArgumentType.getFloat(c, "seconds"))))))
            .then(Commands.literal("frame")
                .then(Commands.argument("number", IntegerArgumentType.integer(0))
                    .executes(c -> control(() -> AnimPreview.seek(IntegerArgumentType.getInteger(c, "number") / AnimPreview.FPS)))))
            .then(Commands.literal("step")
                .executes(c -> control(() -> AnimPreview.step(1)))
                .then(Commands.argument("frames", IntegerArgumentType.integer())
                    .executes(c -> control(() -> AnimPreview.step(IntegerArgumentType.getInteger(c, "frames"))))))
            .then(Commands.literal("stop").executes(c -> {
                AnimPreview.stop();
                return say("§a[動畫] 預覽結束");
            }))
            .then(Commands.literal("reload").executes(c -> {
                reloadAnimations();
                return say("§a[動畫] 已重新載入");
            }))
            .then(Commands.literal("path").executes(c -> say("§a[動畫] 覆寫資料夾：§f" + overrideDir().toAbsolutePath())));
        event.getDispatcher().register(root);
    }

    private static LiteralArgumentBuilder<CommandSourceStack> playNode(String name, boolean looping) {
        return Commands.literal(name)
            .then(Commands.argument("clip", StringArgumentType.word()).suggests(CLIP_NAMES)
                .executes(c -> play(c, looping, 1.0f))
                .then(Commands.argument("rate", FloatArgumentType.floatArg(AnimPreview.MIN_SPEED, AnimPreview.MAX_SPEED))
                    .executes(c -> play(c, looping, FloatArgumentType.getFloat(c, "rate")))));
    }

    private static int play(CommandContext<CommandSourceStack> context, boolean looping, float rate) {
        BedrockKeyframeAnimator animator = heldAnimator();
        if (animator == null) return say("§c[動畫] 請先手持支援的槍械（目前只有格洛克17）");
        String name = StringArgumentType.getString(context, "clip");
        BedrockKeyframeAnimator.AnimationClip clip = animator.getClip(name);
        if (clip == null) return say("§c[動畫] 沒有這條動畫：" + name + "（可用：" + String.join(", ", animator.clipNames()) + "）");
        AnimPreview.play(name, clip.animationLength(), looping, rate);
        return say(String.format(Locale.ROOT, "§a[動畫] %s %s，長度 %.2f 秒（%d 幀），倍率 %.2f",
            looping ? "循環" : "播放", name, clip.animationLength(),
            Math.round(clip.animationLength() * AnimPreview.FPS), AnimPreview.speed()));
    }

    private static int control(Runnable action) {
        if (!AnimPreview.isActive()) return say("§c[動畫] 目前沒有預覽，先用 /pganim play 或 loop");
        action.run();
        return say(String.format(Locale.ROOT, "§a[動畫] %s %.3f 秒（第 %d 幀）%s 倍率 %.2f",
            AnimPreview.clip(), AnimPreview.timeSec(), Math.round(AnimPreview.timeSec() * AnimPreview.FPS),
            AnimPreview.isPaused() ? "定格" : "播放中", AnimPreview.speed()));
    }

    private static int list() {
        BedrockKeyframeAnimator animator = heldAnimator();
        if (animator == null) return say("§c[動畫] 請先手持支援的槍械（目前只有格洛克17）");
        StringBuilder out = new StringBuilder("§a[動畫] 可預覽：");
        for (String name : animator.clipNames()) {
            out.append(String.format(Locale.ROOT, "\n §f%s §7%.2f 秒", name, animator.getClip(name).animationLength()));
        }
        return say(out.toString());
    }

    private static int help() {
        return say("§a[動畫] /pganim list｜play <動畫> [倍率]｜loop <動畫> [倍率]｜pause｜resume｜speed <倍率>"
            + "｜seek <秒>｜frame <幀>｜step [±幀]｜stop｜reload｜path");
    }

    @Nullable
    private static BedrockKeyframeAnimator heldAnimator() {
        var player = Minecraft.getInstance().player;
        if (player == null) return null;
        WeaponDefinition def = GunDataHelper.resolveWeapon(player.getMainHandItem());
        return def == null ? null : ClientGunAnim.resolveGunBedrockAnimator(def.id());
    }

    private static int say(String text) {
        var player = Minecraft.getInstance().player;
        if (player != null) player.sendSystemMessage(Component.literal(text));
        return 1;
    }
}
