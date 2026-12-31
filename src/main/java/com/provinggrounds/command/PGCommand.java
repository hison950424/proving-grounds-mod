package com.provinggrounds.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.config.PGConfig;
import com.provinggrounds.core.GameManager;
import com.provinggrounds.core.TeamManager;
import com.provinggrounds.data.MapRegistry;
import com.provinggrounds.data.MarkerScanJob;
import com.provinggrounds.data.PlayerDataManager;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.CirclePreset;
import com.provinggrounds.modes.br.LootSpawner;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.Locale;

/**
 * 檔案: PGCommand.java
 * 目的: 管理員指令（OP 等級 2 以上）。
 *   /pg reload | reset | status | mode <mode>
 *   /pg migrate_glass [半徑|loaded|br:<id>|arena:<id>]   把外部與原版玻璃換成自製戰術玻璃
 *   /pg migrate_glass all confirm | status | cancel      一次換完整個伺服器（所有維度、含未載入區塊）
 *   /pg glass [restore]   被打破的玻璃（原版與模組；數量／立刻修復；每局開始自動修）
 *   /pg map  list | set <id> <x> <z> <radius> [name] | here <id> <radius> [name] | remove <id>
 *            | render <id> | render cancel   （產生大地圖／小地圖俯視圖）
 *   /pg loot add [map] | remove [map] | list [map] | count [map] | clear <map> confirm
 *   /pg loot import <map>   舊 Datapack 箱子 marker 轉成點位，存檔確認後刪掉 marker
 *   /pg loot markers import <map> | purge <map> confirm | cancel   （分開做：只匯入／只刪除）
 *   /pg team join <players> <team> | leave <players> | list | clear
 *   /pg br   start <map> [fast|standard|slow] [normal|competitive] | stop
 *   /pg stats [player]
 */
public class PGCommand {

    private static final String PREFIX = "[PG] ";
    private static final java.util.function.Predicate<CommandSourceStack> OP = src -> src.hasPermission(2);

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
            Commands.literal("pg")
                // 每個管理指令各自要求 OP（權限 2）；只有 /pg result（重看本場數據）所有玩家都能用
                .then(Commands.literal("result").executes(ctx -> result(ctx.getSource())))

                .then(Commands.literal("reload").requires(OP).executes(ctx -> reload(ctx.getSource())))
                .then(Commands.literal("reset").requires(OP).executes(ctx -> reset(ctx.getSource())))
                .then(Commands.literal("status").requires(OP).executes(ctx -> status(ctx.getSource())))
                // 被打破的玻璃：查看數量／立刻修復（平常每局開始會自動修）
                .then(Commands.literal("glass").requires(OP)
                    .executes(ctx -> {
                        int n = com.provinggrounds.data.BlockLedger.get(ctx.getSource().getServer()).size();
                        ok(ctx.getSource(), "目前記錄了 " + n + " 個要還原的方塊（比賽結束或下一局開始時會還原）。", false);
                        return n;
                    })
                    .then(Commands.literal("record").executes(ctx -> { // 測試用：手動開始記錄整個主世界（restore 停止並還原）
                        com.provinggrounds.data.BlockLedger.beginMatch(ctx.getSource().getServer(), pos -> true);
                        ok(ctx.getSource(), "開始記錄主世界所有方塊變化；/pg glass restore 停止並還原。", true);
                        return 1;
                    }))
                    .then(Commands.literal("restore").executes(ctx -> {
                        int n = com.provinggrounds.data.BlockLedger.endMatch(ctx.getSource().getServer());

                        ok(ctx.getSource(), "已還原 " + n + " 個方塊。", true);
                        return n;
                    })))
                // 彈藥分類檢查
                .then(Commands.literal("minidm_special").requires(OP)
                    .then(Commands.argument("on", com.mojang.brigadier.arguments.BoolArgumentType.bool()).executes(ctx -> {
                        boolean on = com.mojang.brigadier.arguments.BoolArgumentType.getBool(ctx, "on");
                        com.provinggrounds.config.PGConfig.SERVER.venueSpecialDrops.set(on);
                        com.provinggrounds.config.PGConfig.SERVER.venueSpecialDrops.save();
                        com.provinggrounds.core.LobbyManager.get().broadcast();
                        ok(ctx.getSource(), "迷你死鬥特殊道具掉落：" + (on ? "開啟" : "關閉"), true);
                        return 1;
                    }))
                    .executes(ctx -> {
                        ok(ctx.getSource(), "迷你死鬥特殊道具掉落目前：" + (com.provinggrounds.config.PGConfig.SERVER.venueSpecialDrops.get() ? "開啟" : "關閉") + "（/pg minidm_special true|false 切換）", false);
                        return 1;
                    }))
                .then(Commands.literal("ammo").requires(OP).executes(ctx -> {
                    for (String line : com.provinggrounds.compat.AmmoCategories.report()) ok(ctx.getSource(), line, false);
                    return 1;
                }))

                .then(Commands.literal("mode").requires(OP)
                    .then(Commands.argument("mode", StringArgumentType.word())
                        .suggests((ctx, builder) -> {
                            for (GameManager.GameMode m : GameManager.GameMode.values()) {
                                if (m != GameManager.GameMode.NONE) builder.suggest(m.name().toLowerCase(Locale.ROOT));
                            }
                            return builder.buildFuture();
                        })
                        .executes(ctx -> setMode(ctx.getSource(), StringArgumentType.getString(ctx, "mode")))))

                .then(mapCommands().requires(OP))
                .then(lootCommands().requires(OP))
                .then(teamCommands().requires(OP))
                .then(brCommands().requires(OP))

                .then(Commands.literal("stats").requires(OP)
                    .executes(ctx -> stats(ctx.getSource(), ctx.getSource().getPlayerOrException()))
                    .then(Commands.argument("player", EntityArgument.player())
                        .executes(ctx -> stats(ctx.getSource(), EntityArgument.getPlayer(ctx, "player")))))
                .then(Commands.literal("rank")
                    .executes(ctx -> showRank(ctx.getSource(), ctx.getSource().getPlayerOrException()))
                    // 管理員：不用打一場就能看結算動畫（只播給自己看，不改任何分數）
                    .then(Commands.literal("preview").requires(OP)
                        .then(Commands.argument("before", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 9999))
                            .then(Commands.argument("after", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 9999))
                                .executes(ctx -> {
                                    com.provinggrounds.network.PGNetwork.sendTo(ctx.getSource().getPlayerOrException(), new com.provinggrounds.network.RankResultPacket("動畫預覽",
                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "before"),
                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "after"), false));
                                    return 1;
                                }))))
                    .then(Commands.argument("player", EntityArgument.player())
                        .executes(ctx -> showRank(ctx.getSource(), EntityArgument.getPlayer(ctx, "player")))))

                // 管理員：不用打一場就能看經驗動畫（只播給自己看，不改經驗；先後兩個數字是累計經驗）
                .then(Commands.literal("xp").requires(OP)
                    .then(Commands.literal("preview")
                        .then(Commands.argument("before", com.mojang.brigadier.arguments.LongArgumentType.longArg(0, 9_999_999L))
                            .then(Commands.argument("after", com.mojang.brigadier.arguments.LongArgumentType.longArg(0, 9_999_999L))
                                .executes(ctx -> {
                                    long b = com.mojang.brigadier.arguments.LongArgumentType.getLong(ctx, "before");
                                    long a = Math.max(b, com.mojang.brigadier.arguments.LongArgumentType.getLong(ctx, "after"));
                                    int endLevel = PlayerDataManager.levelFor(a), startLevel = Math.max(PlayerDataManager.levelFor(b), endLevel - 23);
                                    long[] thr = new long[endLevel - startLevel + 2];
                                    for (int i = 0; i < thr.length; i++) thr[i] = PlayerDataManager.levelStartXp(startLevel + i);
                                    com.provinggrounds.network.PGNetwork.sendTo(ctx.getSource().getPlayerOrException(),
                                        new com.provinggrounds.network.XpResultPacket("動畫預覽", b, a, startLevel, thr));
                                    return 1;
                                })))))

                // 管理員：不用真的解鎖就能看成就通知（只跳給自己看，不改進度與經驗；第 35 批）
                .then(Commands.literal("achievement").requires(OP)
                    .then(Commands.literal("preview")
                        .then(Commands.argument("id", StringArgumentType.greedyString())
                            .suggests((ctx, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(
                                com.provinggrounds.achieve.AchCatalog.all().stream().map(e -> e.tier().id()), b))
                            .executes(ctx -> {
                                String id = StringArgumentType.getString(ctx, "id");
                                if (com.provinggrounds.achieve.AchCatalog.tier(id) == null) {
                                    ctx.getSource().sendFailure(Component.literal("沒有這個成就：" + id));
                                    return 0;
                                }
                                com.provinggrounds.network.PGNetwork.sendTo(ctx.getSource().getPlayerOrException(), new com.provinggrounds.network.AchievementUnlockPacket(id));
                                return 1;
                            }))))

                // 管理員工具物品（B6～B10）
                .then(Commands.literal("give").requires(OP)
                    .then(Commands.literal("tool")
                        .then(Commands.argument("name", StringArgumentType.word())
                            .suggests((ctx, b) -> {
                                for (var t : com.provinggrounds.item.AdminToolItem.Tool.values()) b.suggest(t.id);
                                b.suggest("all");
                                return b.buildFuture();
                            })
                            .executes(ctx -> giveTool(ctx.getSource(), StringArgumentType.getString(ctx, "name"))))))
                // 建築復原指令（與建築復原工具共用）
                .then(Commands.literal("build").requires(OP)
                    .then(Commands.literal("undo").executes(ctx -> {
                        var p = ctx.getSource().getPlayerOrException();
                        ctx.getSource().sendSuccess(() -> com.provinggrounds.admin.build.BuildingCatalog.undo(p), false);
                        return 1;
                    })))
                // 把外部 connectedglass 與原版玻璃換成自製戰術玻璃（要在移除外部玻璃模組之前執行）
                .then(Commands.literal("migrate_glass").requires(OP)
                    .executes(ctx -> migrateGlass(ctx.getSource(), "256"))
                    .then(Commands.literal("all")
                        .executes(ctx -> {
                            ctx.getSource().sendSuccess(() -> Component.literal(PREFIX + "這會把整個伺服器（所有地圖、大廳、所有維度）的 connectedglass 與原版玻璃"
                                + "全部換成自製戰術玻璃，不能復原。請先關服備份 world 資料夾，確定後輸入：").withStyle(ChatFormatting.YELLOW)
                                .append(Component.literal("/pg migrate_glass all confirm").withStyle(s -> s.withColor(ChatFormatting.AQUA).withUnderlined(true)
                                    .withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, "/pg migrate_glass all confirm")))), false);
                            return 1;
                        })
                        .then(Commands.literal("confirm").executes(ctx -> {
                            String err = com.provinggrounds.data.GlassServerJob.start(ctx.getSource().getServer(), ctx.getSource());
                            if (err != null) { fail(ctx.getSource(), err); return 0; }
                            return 1;
                        })))
                    .then(Commands.literal("status").executes(ctx -> {
                        ok(ctx.getSource(), com.provinggrounds.data.GlassServerJob.statusText(), false);
                        return 1;
                    }))
                    .then(Commands.literal("cancel").executes(ctx -> {
                        if (com.provinggrounds.data.GlassServerJob.cancel()) return 1;
                        fail(ctx.getSource(), com.provinggrounds.data.GlassServerJob.statusText());
                        return 0;
                    }))
                    .then(Commands.argument("target", StringArgumentType.greedyString()) // word() 不收冒號，br:<id> 會打不進去
                        .suggests((ctx, b) -> {
                            b.suggest("256");
                            b.suggest("512");
                            b.suggest("loaded");
                            for (var m : MapRegistry.get(ctx.getSource().getServer()).all()) {
                                b.suggest("br:" + m.id);
                            }
                            for (var a : com.provinggrounds.modes.arena.ArenaMapRegistry.get(ctx.getSource().getServer()).customMaps()) {
                                b.suggest("arena:" + a.id());
                            }
                            return b.buildFuture();
                        })
                        .executes(ctx -> migrateGlass(ctx.getSource(), StringArgumentType.getString(ctx, "target")))))
                // 復原最近一次刪除的浮空文字（與 B10 物品共用同一段程式）
                .then(Commands.literal("text").requires(OP)
                    .then(Commands.literal("undo").executes(ctx -> {
                        Component msg = com.provinggrounds.admin.FloatText.undo(ctx.getSource().getServer());
                        ctx.getSource().sendSuccess(() -> msg, true);
                        return 1;
                    })))
        );
    }

    private static int giveTool(CommandSourceStack src, String name) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var p = src.getPlayerOrException();
        int given = 0;
        for (var t : com.provinggrounds.item.AdminToolItem.Tool.values()) {
            if (!name.equals("all") && !name.equals(t.id)) continue;
            var stack = new net.minecraft.world.item.ItemStack(com.provinggrounds.registry.PGBlocks.ADMIN_TOOLS.get(t).get());
            if (!p.getInventory().add(stack)) p.drop(stack, false);
            given++;
        }
        if (given == 0) {
            fail(src, "沒有這個工具：" + name + "（可用：float_text、text_eraser、spawn_placer、spawn_viewer、text_undo、spawn_remover、crate_converter、map_painter、building_placer、building_undo、all）");
            return 0;
        }
        ok(src, "已給予 " + given + " 個管理工具。", false);
        return given;
    }

    private static int migrateGlass(CommandSourceStack src, String target) {
        if (com.provinggrounds.data.GlassServerJob.isRunning()) {
            fail(src, com.provinggrounds.data.GlassServerJob.statusText());
            return 0;
        }
        // 對局中轉換會被賽後還原蓋掉；還沒修回的破玻璃先修回，才會一起被轉換
        if (com.provinggrounds.data.BlockLedger.recording()) {
            fail(src, "對局進行中（或正在記錄方塊變化），請結束後再轉換玻璃。");
            return 0;
        }
        com.provinggrounds.data.BlockLedger.get(src.getServer()).restoreAll(src.getServer().overworld());
        var res = com.provinggrounds.data.GlassMigration.migrateByArg(src.getLevel(), src.getPosition(), target);
        if (res == null) {
            fail(src, "無效的遷移範圍：「" + target + "」（支援半徑數字如 256、loaded、br:<id> 或 arena:<id>）。");
            return 0;
        }
        ok(src, "已掃描 " + res.chunksScanned() + " 個區塊，共成功轉換 " + res.convertedCount() + " 塊玻璃方塊為自製戰術玻璃。", true);
        if (res.chunksSkipped() > 0) {
            src.sendSuccess(() -> Component.literal(PREFIX + "範圍內還有 " + res.chunksSkipped()
                + " 個區塊沒載入、沒有轉換。請走到那附近再執行一次，全部轉完才能移除外部玻璃模組。").withStyle(ChatFormatting.YELLOW), false);
        }
        if (!res.perVariant().isEmpty()) {
            StringBuilder breakdown = new StringBuilder("明細：");
            res.perVariant().forEach((v, c) -> breakdown.append(v.id).append("×").append(c).append(" "));
            ok(src, breakdown.toString().trim(), false);
        }
        if (!res.unmatchedExternal().isEmpty()) {
            StringBuilder rem = new StringBuilder("未匹配殘留玻璃（需手動更換）：");
            res.unmatchedExternal().forEach((id, c) -> rem.append(id).append("×").append(c).append(" "));
            src.sendSuccess(() -> Component.literal(PREFIX + rem.toString().trim()).withStyle(ChatFormatting.YELLOW), false);
        }
        return res.convertedCount();
    }
    // ═════════════════════════════════════════════════════════════════════════
    // 基本
    // ═════════════════════════════════════════════════════════════════════════

    private static int reload(CommandSourceStack src) {
        try {
            PGConfig.SERVER_SPEC.afterReload();
            com.provinggrounds.compat.AmmoCategories.rebuild(); // 玩家端要重新進入伺服器才會更新
            ok(src, "設定已重載。", true);
            ProvingGroundsMod.LOGGER.info("Config reloaded by {}", src.getTextName());
        } catch (Exception e) {
            fail(src, "重載失敗：" + e.getMessage());
            ProvingGroundsMod.LOGGER.error("Config reload failed", e);
        }
        return 1;
    }

    /** /pg result：把最近一場的數據再送給自己（重新開啟本場數據畫面，並在聊天欄顯示精簡版）。 */
    private static int result(CommandSourceStack src) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var r = BattleRoyaleMode.get().lastResult();
        if (r == null) {
            fail(src, "伺服器重啟後還沒有打完任何一場。");
            return 0;
        }
        var p = src.getPlayerOrException();
        com.provinggrounds.network.PGNetwork.sendTo(p, new com.provinggrounds.network.MatchResultPacket(r, true));
        for (Component line : BattleRoyaleMode.resultChatLines(r)) p.sendSystemMessage(line);
        for (var row : r.rows()) if (row.id().equals(p.getUUID())) p.sendSystemMessage(BattleRoyaleMode.ownResultLine(row));
        return 1;
    }

    private static int reset(CommandSourceStack src) {
        BattleRoyaleMode.get().forceStop(true); // 管理員重置：同步清掉箱子
        GameManager.get().reset();
        ok(src, "遊戲狀態已重置，回到大廳。", true);
        ProvingGroundsMod.LOGGER.info("Game reset by {}", src.getTextName());
        return 1;
    }

    private static int status(CommandSourceStack src) {
        GameManager gm = GameManager.get();
        BattleRoyaleMode br = BattleRoyaleMode.get();
        String msg = String.format("版本 v%s | 狀態: %s | 模式: %s | 玩家數: %d",
            ProvingGroundsMod.version(), gm.getState(), gm.getMode(), gm.getActivePlayerCount());
        if (br.isRunning() && br.getMap() != null) {
            msg += String.format(" | BR 階段: %s | 地圖 #%d", br.getPhase(), br.getMap().id);
        }
        ok(src, msg, false);
        // 速度資訊（A1）：BR 內走路／疾跑速度與縮圈圈邊速度上限
        PGConfig c = PGConfig.SERVER;
        double walk = 4.317 * c.brSpeedMultiplier.get();
        double sprint = c.brSprintSpeed();
        double zoneMax = sprint * c.brStandardSpeed.get();
        ok(src, String.format("BR 速度：走路約 %.1f 格/秒、疾跑約 %.1f 格/秒（原版 × %.2f）；縮圈圈邊最快 %.1f 格/秒（疾跑 × %.2f）",
            walk, sprint, c.brSpeedMultiplier.get(), zoneMax, c.brStandardSpeed.get()), false);
        // 防具耐久（A14）：直接讀實際的最大耐久，順便確認倍率有生效
        int helmet = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_HELMET).getMaxDamage();
        ok(src, String.format("防具耐久倍率 ×%.1f（鐵頭盔最大耐久 %d，原版 165）", c.armorDurabilityMultiplier.get(), helmet), false);
        return 1;
    }

    private static int setMode(CommandSourceStack src, String modeName) {
        if (!GameManager.get().isInLobby()) {
            fail(src, "只能在大廳切換模式。");
            return 0;
        }
        GameManager.GameMode mode;
        try {
            mode = GameManager.GameMode.valueOf(modeName.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            fail(src, "未知模式: " + modeName + "。可用：battle_royale, tdm, dom, gk");
            return 0;
        }
        if (mode == GameManager.GameMode.NONE) {
            fail(src, "無效模式。");
            return 0;
        }
        if (mode == GameManager.GameMode.BATTLE_ROYALE) {
            fail(src, "BR 請用 /pg br start <地圖編號> [fast|standard|slow] [normal|competitive]");
            return 0;
        }
        GameManager.get().startGame(mode);
        ok(src, "已切換至模式: " + mode + "（此模式尚未實作，Phase 2）", true);
        return 1;
    }

    // ═════════════════════════════════════════════════════════════════════════
    // /pg map
    // ═════════════════════════════════════════════════════════════════════════

    private static LiteralArgumentBuilder<CommandSourceStack> mapCommands() {
        return Commands.literal("map")
            .then(Commands.literal("list").executes(ctx -> mapList(ctx.getSource())))
            .then(Commands.literal("set")
                .then(Commands.argument("id", IntegerArgumentType.integer(1))
                    .then(Commands.argument("x", DoubleArgumentType.doubleArg())
                        .then(Commands.argument("z", DoubleArgumentType.doubleArg())
                            .then(Commands.argument("radius", DoubleArgumentType.doubleArg(10))
                                .executes(ctx -> mapSet(ctx, DoubleArgumentType.getDouble(ctx, "x"),
                                    DoubleArgumentType.getDouble(ctx, "z"), null))
                                .then(Commands.argument("name", StringArgumentType.greedyString())
                                    .executes(ctx -> mapSet(ctx, DoubleArgumentType.getDouble(ctx, "x"),
                                        DoubleArgumentType.getDouble(ctx, "z"), StringArgumentType.getString(ctx, "name")))))))))
            .then(Commands.literal("here")
                .then(Commands.argument("id", IntegerArgumentType.integer(1))
                    .then(Commands.argument("radius", DoubleArgumentType.doubleArg(10))
                        .executes(ctx -> mapSet(ctx, ctx.getSource().getPosition().x, ctx.getSource().getPosition().z, null))
                        .then(Commands.argument("name", StringArgumentType.greedyString())
                            .executes(ctx -> mapSet(ctx, ctx.getSource().getPosition().x, ctx.getSource().getPosition().z,
                                StringArgumentType.getString(ctx, "name")))))))
            // 開局等待區（計畫書 10）：站在要當等待區的地方執行；clear 改回自動搭屏障平台
            .then(Commands.literal("waiting").requires(OP)
                .then(Commands.argument("id", IntegerArgumentType.integer(1))
                    .executes(ctx -> mapWaiting(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "id"), false))
                    .then(Commands.literal("clear").executes(ctx -> mapWaiting(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "id"), true)))))
            .then(Commands.literal("remove")
                .then(Commands.argument("id", IntegerArgumentType.integer(1))
                    .executes(ctx -> mapRemove(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "id")))))
            // 產生大地圖／小地圖用的俯視圖
            .then(Commands.literal("render")
                .then(Commands.literal("cancel").requires(OP).executes(ctx -> {
                    if (com.provinggrounds.data.MapRenderJob.cancel()) return 1;
                    fail(ctx.getSource(), "目前沒有地圖在產生。");
                    return 0;
                }))
                .then(Commands.argument("id", IntegerArgumentType.integer(1))
                    .executes(ctx -> mapRender(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "id")))))
            // 程序化生成 7 張區域密集主題地圖（300 / 400 / 500 / 600 / 700 / 霓虹深城 200 / 焦土廢城 400 格）
            .then(Commands.literal("generate").requires(OP)
                .then(Commands.literal("list").executes(ctx -> mapGenerateList(ctx.getSource())))
                .then(Commands.literal("all").executes(ctx -> mapGenerateAll(ctx.getSource())))
                .then(Commands.literal("regen")
                    .executes(ctx -> mapGenerateRegenAll(ctx.getSource()))
                    .then(Commands.argument("id", IntegerArgumentType.integer(1))
                        .then(Commands.argument("preset", StringArgumentType.word())
                            .executes(ctx -> mapGenerateRegenOne(ctx.getSource(),
                                IntegerArgumentType.getInteger(ctx, "id"),
                                StringArgumentType.getString(ctx, "preset"))))))
                // 只搬祭壇：建築與物資點不動，不用整張重製
                .then(Commands.literal("altars").executes(ctx -> mapMoveAltars(ctx.getSource())))
                .then(Commands.literal("status").executes(ctx -> {
                    ok(ctx.getSource(), com.provinggrounds.data.BRMapGenerator.statusText(), false);
                    return 1;
                }))
                .then(Commands.literal("cancel").executes(ctx -> {
                    if (com.provinggrounds.data.BRMapGenerator.cancel(ctx.getSource())) return 1;
                    fail(ctx.getSource(), "目前沒有地圖在生成。");
                    return 0;
                }))
                .then(Commands.argument("preset", StringArgumentType.word())
                    .executes(ctx -> mapGenerateOne(ctx.getSource(), StringArgumentType.getString(ctx, "preset")))))
            // 重建大逃殺地圖各區塊天空與方塊光照（修復殘留地面陰影）
            .then(Commands.literal("relight").requires(OP)
                .executes(ctx -> mapRelightDefault(ctx.getSource()))
                .then(Commands.literal("all").executes(ctx -> mapRelightAll(ctx.getSource())))
                .then(Commands.literal("status").executes(ctx -> {
                    ok(ctx.getSource(), com.provinggrounds.data.MapRelightJob.statusText(), false);
                    return 1;
                }))
                .then(Commands.literal("cancel").executes(ctx -> {
                    if (com.provinggrounds.data.MapRelightJob.cancel(ctx.getSource())) return 1;
                    fail(ctx.getSource(), "目前沒有正在修復光照的地圖。");
                    return 0;
                }))
                .then(Commands.argument("id", IntegerArgumentType.integer(1))
                    .executes(ctx -> mapRelightOne(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "id")))))
            .then(Commands.literal("label").requires(OP)
                .then(Commands.literal("add")
                    .then(Commands.argument("id", IntegerArgumentType.integer(1))
                        .then(Commands.argument("x", DoubleArgumentType.doubleArg())
                            .then(Commands.argument("z", DoubleArgumentType.doubleArg())
                                .then(Commands.argument("name", StringArgumentType.greedyString())
                                    .executes(ctx -> mapLabelAdd(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "id"),
                                        DoubleArgumentType.getDouble(ctx, "x"), DoubleArgumentType.getDouble(ctx, "z"),
                                        StringArgumentType.getString(ctx, "name"))))))))
                .then(Commands.literal("remove")
                    .then(Commands.argument("id", IntegerArgumentType.integer(1))
                        .then(Commands.argument("name", StringArgumentType.greedyString())
                            .executes(ctx -> mapLabelRemove(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "id"),
                                StringArgumentType.getString(ctx, "name"))))))
                .then(Commands.literal("list")
                    .then(Commands.argument("id", IntegerArgumentType.integer(1))
                        .executes(ctx -> mapLabelList(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "id"))))));
    }

    private static int mapLabelAdd(CommandSourceStack src, int id, double x, double z, String name) {
        MapRegistry reg = MapRegistry.get(src.getServer());
        MapRegistry.BRMap map = reg.getMap(id);
        if (map == null) { fail(src, "找不到地圖 #" + id + "。"); return 0; }
        String clean = name.trim();
        if (clean.isEmpty() || clean.length() > 24) { fail(src, "區域名稱需為 1～24 個字。"); return 0; }
        reg.setLabel(map, clean, x, z);
        com.provinggrounds.network.MapLabelsPacket.broadcast(src.getServer(), map);
        ok(src, String.format("已在地圖 #%d 的 (%.0f, %.0f) 設定區域名稱「%s」。", id, x, z, clean), true);
        return 1;
    }

    private static int mapLabelRemove(CommandSourceStack src, int id, String name) {
        MapRegistry reg = MapRegistry.get(src.getServer());
        MapRegistry.BRMap map = reg.getMap(id);
        if (map == null) { fail(src, "找不到地圖 #" + id + "。"); return 0; }
        if (!reg.removeLabel(map, name)) { fail(src, "地圖 #" + id + " 沒有名為「" + name.trim() + "」的區域。"); return 0; }
        com.provinggrounds.network.MapLabelsPacket.broadcast(src.getServer(), map);
        ok(src, "已刪除地圖 #" + id + " 的區域名稱「" + name.trim() + "」。", true);
        return 1;
    }

    private static int mapLabelList(CommandSourceStack src, int id) {
        MapRegistry.BRMap map = MapRegistry.get(src.getServer()).getMap(id);
        if (map == null) { fail(src, "找不到地圖 #" + id + "。"); return 0; }
        if (map.labels.isEmpty()) { ok(src, "地圖 #" + id + " 目前沒有區域名稱。", false); return 1; }
        ok(src, "地圖 #" + id + " 的區域名稱（共 " + map.labels.size() + " 個）：", false);
        for (MapRegistry.RegionLabel lb : map.labels) {
            ok(src, String.format("  %s  (%.0f, %.0f)", lb.name(), lb.x(), lb.z()), false);
        }
        return 1;
    }

    private static int mapGenerateList(CommandSourceStack src) {
        ok(src, "可一鍵生成的大逃殺地圖預設（/pg map generate all｜原地升級 /pg map generate regen）：", false);
        for (var p : com.provinggrounds.data.BRMapPresets.all()) {
            int bldCount = p.districts().stream().mapToInt(d -> d.buildingIds().size()).sum();
            ok(src, String.format("  %s (%d 格)「%s」：區數 %d｜大建築 %d 棟｜復活祭壇 %d 座",
                p.key(), p.radius(), p.displayName(), p.districts().size(), bldCount, p.altarCount()), false);
        }
        return com.provinggrounds.data.BRMapPresets.all().size();
    }

    private static int mapGenerateAll(CommandSourceStack src) {
        String err = com.provinggrounds.data.BRMapGenerator.startAll(src.getServer(), src);
        if (err != null) { fail(src, err); return 0; }
        return 1;
    }

    private static int mapGenerateRegenAll(CommandSourceStack src) {
        String err = com.provinggrounds.data.BRMapGenerator.startRegenAll(src.getServer(), src);
        if (err != null) { fail(src, err); return 0; }
        return 1;
    }

    private static int mapMoveAltars(CommandSourceStack src) {
        String err = com.provinggrounds.data.BRMapGenerator.startRegenAllLayers(src.getServer(),
            com.provinggrounds.data.BRMapGenerator.LAYER_ALTAR, src);
        if (err != null) { fail(src, err); return 0; }
        return 1;
    }

    private static int mapGenerateRegenOne(CommandSourceStack src, int mapId, String token) {
        var preset = com.provinggrounds.data.BRMapPresets.byKeyOrSize(token);
        if (preset == null) {
            fail(src, "找不到地圖預設「" + token + "」。可用：harbor(300)、desert(400)、arctic(500)、imperial(600)、continent(700)、neon(200)、wasteland(400)、yamabuki");
            return 0;
        }
        String err = com.provinggrounds.data.BRMapGenerator.startRegenOne(src.getServer(), mapId, preset, src);
        if (err != null) { fail(src, err); return 0; }
        return 1;
    }

    private static int mapGenerateOne(CommandSourceStack src, String token) {
        var preset = com.provinggrounds.data.BRMapPresets.byKeyOrSize(token);
        if (preset == null) {
            fail(src, "找不到地圖預設「" + token + "」。可用：harbor(300)、desert(400)、arctic(500)、imperial(600)、continent(700)、neon(200)、wasteland(400)、yamabuki");
            return 0;
        }
        String err = com.provinggrounds.data.BRMapGenerator.startSingle(src.getServer(), preset, src);
        if (err != null) { fail(src, err); return 0; }
        return 1;
    }

    private static int mapRelightDefault(CommandSourceStack src) {
        MapRegistry reg = MapRegistry.get(src.getServer());
        java.util.Set<String> presetNames = new java.util.HashSet<>();
        for (var p : com.provinggrounds.data.BRMapPresets.all()) presetNames.add(p.displayName());
        java.util.List<MapRegistry.BRMap> targets = new java.util.ArrayList<>();
        for (MapRegistry.BRMap m : reg.all()) {
            if (presetNames.contains(m.name)) targets.add(m);
        }
        if (targets.isEmpty()) targets.addAll(reg.all());
        String err = com.provinggrounds.data.MapRelightJob.startList(src.getServer(), targets, src);
        if (err != null) { fail(src, err); return 0; }
        return 1;
    }

    private static int mapRelightAll(CommandSourceStack src) {
        java.util.List<MapRegistry.BRMap> targets = new java.util.ArrayList<>(MapRegistry.get(src.getServer()).all());
        String err = com.provinggrounds.data.MapRelightJob.startList(src.getServer(), targets, src);
        if (err != null) { fail(src, err); return 0; }
        return 1;
    }

    private static int mapRelightOne(CommandSourceStack src, int mapId) {
        MapRegistry.BRMap m = resolveMap(src, mapId);
        if (m == null) return 0;
        String err = com.provinggrounds.data.MapRelightJob.startList(src.getServer(), java.util.List.of(m), src);
        if (err != null) { fail(src, err); return 0; }
        return 1;
    }

    private static int mapRender(CommandSourceStack src, int mapId) {
        if (!GameManager.get().isInLobby() || BattleRoyaleMode.get().isRunning()) {
            fail(src, "遊戲進行中不能產生地圖，請在大廳時執行。");
            return 0;
        }
        if (com.provinggrounds.data.BRMapGenerator.isRunning()) {
            fail(src, "地圖生成作業尚未結束，完成後會自動繪製俯視圖。");
            return 0;
        }
        if (com.provinggrounds.data.MapRelightJob.isRunning()) {
            fail(src, "光照修復作業進行中，請等完成後再執行。");
            return 0;
        }
        MapRegistry.BRMap m = resolveMap(src, mapId);
        if (m == null) return 0;
        String error = com.provinggrounds.data.MapRenderJob.start(src.getServer(), m, src);
        if (error != null) {
            fail(src, error);
            return 0;
        }
        return 1;
    }

    private static int mapList(CommandSourceStack src) {
        MapRegistry reg = MapRegistry.get(src.getServer());
        if (reg.all().isEmpty()) {
            ok(src, "尚未登記任何地圖。", false);
            return 0;
        }
        ok(src, "已登記地圖：", false);
        for (MapRegistry.BRMap m : reg.all()) {
            MutableComponent line = Component.literal(String.format("  #%d %s  中心 (%.0f, %.0f)  半徑 %.0f  點位 %d",
                m.id, m.name, m.centerX, m.centerZ, m.radius, m.lootPoints.size()));
            src.sendSuccess(() -> teleportLink(line, m.centerX, 200, m.centerZ), false);
        }
        return reg.all().size();
    }

    private static int mapSet(CommandContext<CommandSourceStack> ctx, double x, double z, @Nullable String name) {
        CommandSourceStack src = ctx.getSource();
        int id = IntegerArgumentType.getInteger(ctx, "id");
        double radius = DoubleArgumentType.getDouble(ctx, "radius");
        MapRegistry reg = MapRegistry.get(src.getServer());
        boolean existed = reg.getMap(id) != null;
        MapRegistry.BRMap m = reg.setMap(id, name != null ? name : (existed ? null : "地圖 " + id), x, z, radius);
        ok(src, String.format("%s地圖 #%d %s：中心 (%.0f, %.0f)，半徑 %.0f",
            existed ? "已更新" : "已新增", m.id, m.name, m.centerX, m.centerZ, m.radius), true);
        return 1;
    }

    private static int mapWaiting(CommandSourceStack src, int id, boolean clear) {
        MapRegistry reg = MapRegistry.get(src.getServer());
        MapRegistry.BRMap target = reg.getMap(id);
        if (target == null) { fail(src, "沒有 #" + id + " 這張地圖。"); return 0; }
        reg.setWaiting(target, clear ? null : BlockPos.containing(src.getPosition()));
        ok(src, clear ? "已清除 #" + id + " 的等待區，開局時自動搭平台。" : "已設定 #" + id + " 的等待區：" + target.waitingPos.toShortString(), true);
        return 1;
    }

    private static int mapRemove(CommandSourceStack src, int id) {
        if (BattleRoyaleMode.get().isRunning() && BattleRoyaleMode.get().getMap() != null
            && BattleRoyaleMode.get().getMap().id == id) {
            fail(src, "這張地圖正在進行 BR，不能刪除。");
            return 0;
        }
        MapRegistry reg = MapRegistry.get(src.getServer());
        MapRegistry.BRMap target = reg.getMap(id);
        if (target != null && reg.removeMap(id)) {
            com.provinggrounds.data.AltarLedger ledger = com.provinggrounds.data.AltarLedger.get(src.getServer());
            for (BlockPos ap : new java.util.ArrayList<>(ledger.entries())) {
                if (target.contains(ap.getX() + 0.5, ap.getZ() + 0.5)) ledger.remove(ap);
            }
            com.provinggrounds.network.MenuRequestPacket.sendToAll(src.getServer());
            com.provinggrounds.core.LobbyManager.get().broadcast();
            com.provinggrounds.core.LobbyManager.get().broadcastLobbyMapImage(src.getServer());
            ok(src, "已刪除地圖 #" + id + "「" + target.name + "」（連同戰利品點位與祭壇紀錄）。", true);
            return 1;
        }
        fail(src, "找不到地圖 #" + id + "。");
        return 0;
    }

    // ═════════════════════════════════════════════════════════════════════════
    // /pg loot
    // ═════════════════════════════════════════════════════════════════════════

    private static LiteralArgumentBuilder<CommandSourceStack> lootCommands() {
        return Commands.literal("loot")
            .then(Commands.literal("add")
                .executes(ctx -> lootAdd(ctx.getSource(), null))
                .then(Commands.argument("map", IntegerArgumentType.integer(1))
                    .executes(ctx -> lootAdd(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "map")))))
            .then(Commands.literal("remove")
                .executes(ctx -> lootRemove(ctx.getSource(), null))
                .then(Commands.argument("map", IntegerArgumentType.integer(1))
                    .executes(ctx -> lootRemove(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "map")))))
            .then(Commands.literal("list")
                .executes(ctx -> lootList(ctx.getSource(), null))
                .then(Commands.argument("map", IntegerArgumentType.integer(1))
                    .executes(ctx -> lootList(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "map")))))
            // 模擬開 N 個箱子，統計內容（調整 loot table 用，不用進遊戲開箱）
            .then(Commands.literal("simulate")
                .then(Commands.argument("tier", StringArgumentType.word())
                    .suggests((ctx, b) -> { for (String s : new String[] { "low", "mid", "high", "airdrop" }) b.suggest(s); return b.buildFuture(); })
                    .then(Commands.argument("count", IntegerArgumentType.integer(1, 10000))
                        .executes(ctx -> com.provinggrounds.modes.br.LootSimulator.run(ctx.getSource(),
                            StringArgumentType.getString(ctx, "tier"), IntegerArgumentType.getInteger(ctx, "count"))))))
            .then(Commands.literal("count")
                .executes(ctx -> lootCount(ctx.getSource(), null))
                .then(Commands.argument("map", IntegerArgumentType.integer(1))
                    .executes(ctx -> lootCount(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "map")))))
            .then(Commands.literal("clear")
                .then(Commands.argument("map", IntegerArgumentType.integer(1))
                    .executes(ctx -> {
                        fail(ctx.getSource(), "這會刪除該地圖全部點位。確定的話請在最後加上 confirm。");
                        return 0;
                    })
                    .then(Commands.literal("confirm")
                        .executes(ctx -> lootClear(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "map"))))))
            // 一步完成：舊 marker 轉成點位 → 存檔 → 刪掉已確認的 marker
            .then(Commands.literal("import")
                .then(Commands.argument("map", IntegerArgumentType.integer(1))
                    .executes(ctx -> markerJob(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "map"), MarkerScanJob.Mode.MIGRATE))))
            // 舊 Datapack 的箱子 marker：匯入成點位 / 刪除 / 取消
            .then(Commands.literal("markers")
                .then(Commands.literal("import").requires(OP)
                    .then(Commands.argument("map", IntegerArgumentType.integer(1))
                        .executes(ctx -> markerJob(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "map"), MarkerScanJob.Mode.IMPORT))))
                .then(Commands.literal("purge").requires(OP)
                    .then(Commands.argument("map", IntegerArgumentType.integer(1))
                        .executes(ctx -> {
                            fail(ctx.getSource(), "這會刪除該地圖範圍內所有舊箱子 marker（無法復原）。建議先 import。確定的話請在最後加上 confirm。");
                            return 0;
                        })
                        .then(Commands.literal("confirm")
                            .executes(ctx -> markerJob(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "map"), MarkerScanJob.Mode.PURGE)))))
                .then(Commands.literal("cancel").requires(OP).executes(ctx -> {
                    if (MarkerScanJob.cancel()) return 1;
                    fail(ctx.getSource(), "目前沒有 marker 掃描在進行。");
                    return 0;
                })));
    }

    private static int markerJob(CommandSourceStack src, int mapId, MarkerScanJob.Mode mode) {
        if (!GameManager.get().isInLobby() || BattleRoyaleMode.get().isRunning()) {
            fail(src, "遊戲進行中不能掃描 marker，請在大廳時執行。");
            return 0;
        }
        MapRegistry.BRMap m = resolveMap(src, mapId);
        if (m == null) return 0;
        String error = MarkerScanJob.start(src.getServer(), m, mode, src);
        if (error != null) {
            fail(src, error);
            return 0;
        }
        return 1;
    }

    /** 指定編號就用那張；沒指定就用執行者所在位置的地圖。 */
    @Nullable
    private static MapRegistry.BRMap resolveMap(CommandSourceStack src, @Nullable Integer mapId) {
        MapRegistry reg = MapRegistry.get(src.getServer());
        MapRegistry.BRMap m = mapId != null ? reg.getMap(mapId) : reg.findAt(src.getPosition().x, src.getPosition().z);
        if (m == null) {
            fail(src, mapId != null ? "找不到地圖 #" + mapId + "。" : "你不在任何已登記地圖的範圍內，請在指令後加上地圖編號。");
        }
        return m;
    }

    private static int lootAdd(CommandSourceStack src, @Nullable Integer mapId) {
        // 與箱子生成點放置物品（B8）共用同一段程式
        Component msg = com.provinggrounds.admin.AdminTools.addLootPoint(src.getServer(), BlockPos.containing(src.getPosition()), mapId);
        src.sendSuccess(() -> msg, false);
        return msg.getStyle().getColor() == net.minecraft.network.chat.TextColor.fromLegacyFormat(ChatFormatting.GREEN) ? 1 : 0;
    }

    private static int lootRemove(CommandSourceStack src, @Nullable Integer mapId) {
        MapRegistry.BRMap m = resolveMap(src, mapId);
        if (m == null) return 0;
        BlockPos removed = MapRegistry.get(src.getServer()).removeNearestPoint(m, BlockPos.containing(src.getPosition()), 3);
        if (removed == null) {
            fail(src, "附近 3 格內沒有點位。");
            return 0;
        }
        ok(src, String.format("已刪除點位 (%d, %d, %d)，地圖 #%d 剩 %d 個。",
            removed.getX(), removed.getY(), removed.getZ(), m.id, m.lootPoints.size()), false);
        return 1;
    }

    private static int lootList(CommandSourceStack src, @Nullable Integer mapId) {
        MapRegistry.BRMap m = resolveMap(src, mapId);
        if (m == null) return 0;
        ok(src, String.format("地圖 #%d %s 共 %d 個點位（點擊傳送，最多列出 30 個）：", m.id, m.name, m.lootPoints.size()), false);
        int shown = 0;
        for (BlockPos p : m.lootPoints) {
            if (shown++ >= 30) break;
            MutableComponent line = Component.literal(String.format("  (%d, %d, %d)", p.getX(), p.getY(), p.getZ()));
            src.sendSuccess(() -> teleportLink(line, p.getX() + 0.5, p.getY(), p.getZ() + 0.5), false);
        }
        return m.lootPoints.size();
    }

    private static int lootCount(CommandSourceStack src, @Nullable Integer mapId) {
        MapRegistry.BRMap m = resolveMap(src, mapId);
        if (m == null) return 0;
        PGConfig c = PGConfig.SERVER;
        ok(src, String.format("地圖 #%d %s：點位 %d 個，本局預期 %.0f 箱（生成機率 %.0f%%，木/鐵/金 權重 %d/%d/%d）",
            m.id, m.name, m.lootPoints.size(), LootSpawner.expectedCrates(m), c.lootSpawnChance.get() * 100,
            c.lootWeightLow.get(), c.lootWeightMid.get(), c.lootWeightHigh.get()), false);
        java.util.List<com.provinggrounds.data.HotZones.Zone> cands = m.hotCandidates();
        java.util.List<com.provinggrounds.data.HotZones.Zone> hot = m.hotZones();
        if (cands.isEmpty()) ok(src, "沒有物資熱點（點位太少、或是手工匯入的地圖／設定關閉）", false);
        else ok(src, String.format("熱點每場開局從 %d 個大區域候選中隨機抽 %d 處（隨地圖大小，最少 1 處，盡量避開上一場抽過的）。%s",
            cands.size(), m.hotPlannedCount(), hot.isEmpty() ? "目前沒有對局，沒有抽出的熱點；下面列出候選。" : "下面是這一場抽到的。"), false);
        java.util.List<com.provinggrounds.data.HotZones.Zone> shown = hot.isEmpty() ? cands : hot;
        for (int i = 0; i < shown.size(); i++) {
            com.provinggrounds.data.HotZones.Zone z = shown.get(i);
            int inside = 0;
            for (BlockPos p : m.lootPoints) if (z.contains(p.getX() + 0.5, p.getZ() + 0.5)) inside++;
            int extra = 0;
            for (BlockPos p : m.hotExtra) if (com.provinggrounds.data.HotLoot.inside(z, p)) extra++;
            ok(src, String.format((hot.isEmpty() ? "候選 %d：中心" : "熱點 %d：中心") + " (%.0f, %.0f) 半徑 %.0f 格，內有 %d 個點位（其中加密 %d 個；高階權重 ×%.1f、生成機率 ×%.2f）",
                i + 1, z.x(), z.z(), z.r(), inside, extra, c.hotHighWeightMultiplier.get(), m.hotSpawnMultiplier()), false);
        }
        if (!cands.isEmpty() && !m.hotDoubled) ok(src, "這張圖還沒用新版重製，熱點沿用舊規則（出箱率較高、物資點沒有加密）；完整重製後才會加密。", false);
        else if (!cands.isEmpty()) ok(src, "候選區域的加密點只有「這場抽到的熱點」會啟用；舊版重製的地圖候選只有當時的 2～3 處，完整重製後才會變成每個大城區一個。", false);
        return m.lootPoints.size();
    }

    private static int lootClear(CommandSourceStack src, int mapId) {
        MapRegistry reg = MapRegistry.get(src.getServer());
        MapRegistry.BRMap m = reg.getMap(mapId);
        if (m == null) {
            fail(src, "找不到地圖 #" + mapId + "。");
            return 0;
        }
        int n = reg.clearPoints(m);
        ok(src, "已清空地圖 #" + mapId + " 的 " + n + " 個點位。", true);
        return n;
    }

    // ═════════════════════════════════════════════════════════════════════════
    // /pg team
    // ═════════════════════════════════════════════════════════════════════════

    private static LiteralArgumentBuilder<CommandSourceStack> teamCommands() {
        return Commands.literal("team")
            .then(Commands.literal("join")
                .then(Commands.argument("players", EntityArgument.players())
                    .then(Commands.argument("team", StringArgumentType.word())
                        .suggests((ctx, b) -> {
                            for (String s : new String[] { "solo", "1", "2", "3", "4", "red", "blue", "green", "yellow" }) b.suggest(s);
                            return b.buildFuture();
                        })
                        .executes(ctx -> teamJoin(ctx.getSource(), EntityArgument.getPlayers(ctx, "players"),
                            StringArgumentType.getString(ctx, "team"))))))
            .then(Commands.literal("leave")
                .then(Commands.argument("players", EntityArgument.players())
                    .executes(ctx -> teamLeave(ctx.getSource(), EntityArgument.getPlayers(ctx, "players")))))
            .then(Commands.literal("list").executes(ctx -> teamList(ctx.getSource())))
            .then(Commands.literal("clear").executes(ctx -> {
                TeamManager.get().clearAssignments();
                ok(ctx.getSource(), "已清空所有分隊（沒有隊伍的玩家開局時會是孤狼）。", true);
                return 1;
            }));
    }

    private static int teamJoin(CommandSourceStack src, Collection<ServerPlayer> players, String teamName) {
        if (BattleRoyaleMode.get().isRunning() && BattleRoyaleMode.get().getPhase() != BattleRoyaleMode.Phase.PREPARING) {
            fail(src, "遊戲進行中不能換隊。");
            return 0;
        }
        TeamManager.Team team = TeamManager.Team.parse(teamName);
        if (team == null) {
            fail(src, "未知隊伍：" + teamName + "。可用：隊伍編號（1、2、3…）、red, blue, green, yellow, solo");
            return 0;
        }
        for (ServerPlayer p : players) TeamManager.get().assignTeam(p, team);
        com.provinggrounds.core.LobbyManager.get().broadcast();
        ok(src, players.size() + " 位玩家已加入 " + team.displayName + "。", true);
        return players.size();
    }

    private static int teamLeave(CommandSourceStack src, Collection<ServerPlayer> players) {
        for (ServerPlayer p : players) TeamManager.get().unassign(p);
        com.provinggrounds.core.LobbyManager.get().broadcast();
        ok(src, players.size() + " 位玩家已離開隊伍（開局時會是孤狼）。", true);
        return players.size();
    }

    private static int teamList(CommandSourceStack src) {
        ok(src, "目前分隊（未分隊 = 孤狼）：", false);
        java.util.TreeMap<Integer, TeamManager.Team> teams = new java.util.TreeMap<>();
        for (ServerPlayer p : src.getServer().getPlayerList().getPlayers()) {
            TeamManager.get().getTeam(p).ifPresent(t -> teams.put(t.id, t));
        }
        for (TeamManager.Team t : teams.values()) {
            StringBuilder names = new StringBuilder();
            for (ServerPlayer p : TeamManager.get().getTeamPlayers(t, src.getServer())) {
                if (names.length() > 0) names.append("、");
                names.append(p.getGameProfile().getName());
            }
            if (names.length() == 0) continue;
            src.sendSuccess(() -> Component.literal("  " + t.displayName + "：").withStyle(t.color)
                .append(Component.literal(names.toString()).withStyle(ChatFormatting.WHITE)), false);
        }
        return 1;
    }

    // ═════════════════════════════════════════════════════════════════════════
    // /pg br
    // ═════════════════════════════════════════════════════════════════════════

    private static LiteralArgumentBuilder<CommandSourceStack> brCommands() {
        return Commands.literal("br")
            .then(Commands.literal("start")
                .then(Commands.argument("map", IntegerArgumentType.integer(1))
                    .executes(ctx -> brStart(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "map"), "standard", "normal"))
                    .then(Commands.argument("preset", StringArgumentType.word())
                        .suggests((ctx, b) -> b.suggest("fast").suggest("standard").suggest("slow").buildFuture())
                        .executes(ctx -> brStart(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "map"),
                            StringArgumentType.getString(ctx, "preset"), "normal"))
                        .then(Commands.argument("variant", StringArgumentType.word())
                            .suggests((ctx, b) -> b.suggest("normal").suggest("competitive").buildFuture())
                            .executes(ctx -> brStart(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "map"),
                                StringArgumentType.getString(ctx, "preset"), StringArgumentType.getString(ctx, "variant")))))))
            .then(Commands.literal("stop").executes(ctx -> {
                if (!BattleRoyaleMode.get().isRunning()) {
                    fail(ctx.getSource(), "目前沒有進行中的 BR。");
                    return 0;
                }
                BattleRoyaleMode.get().forceStop(true);
                GameManager.get().reset();
                ok(ctx.getSource(), "BR 已強制結束，玩家已還原。", true);
                return 1;
            }))
            .then(Commands.literal("airdrop").executes(ctx -> {
                // 測試用：不等時間窗，立刻在當前圈內投下一個空投
                String error = BattleRoyaleMode.get().forceAirdrop();
                if (error != null) {
                    fail(ctx.getSource(), error);
                    return 0;
                }
                ok(ctx.getSource(), "已投下一個空投。", true);
                return 1;
            }))
            .then(Commands.literal("ship").executes(ctx -> {
                // 測試用：鐵灣港城的貨輪立刻進港（不看時間與縮圈）
                String error = com.provinggrounds.modes.br.CargoShip.force();
                if (error != null) {
                    fail(ctx.getSource(), error);
                    return 0;
                }
                ok(ctx.getSource(), "貨輪開始進港。", true);
                return 1;
            }));
    }

    private static int brStart(CommandSourceStack src, int mapId, String presetName, String variantName) {
        CirclePreset preset;
        BattleRoyaleMode.Variant variant;
        try {
            preset = CirclePreset.valueOf(presetName.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            fail(src, "未知縮圈方案：" + presetName + "。可用：fast, standard, slow");
            return 0;
        }
        try {
            variant = BattleRoyaleMode.Variant.valueOf(variantName.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            fail(src, "未知模式：" + variantName + "。可用：normal, competitive");
            return 0;
        }
        String error = BattleRoyaleMode.get().start(src.getServer(), mapId, preset, variant);
        if (error != null) {
            fail(src, error);
            return 0;
        }
        ok(src, "BR 已開始。", true);
        return 1;
    }

    // ═════════════════════════════════════════════════════════════════════════
    // /pg stats
    // ═════════════════════════════════════════════════════════════════════════

    private static int stats(CommandSourceStack src, ServerPlayer target) {
        PlayerDataManager.PlayerStats s = PlayerDataManager.get().getStats(target);
        int lv = s.getLevel();
        ok(src, String.format("%s：Lv.%d（XP %d / 下一級 %d）｜擊殺 %d 死亡 %d 助攻 %d｜K/D %.2f｜勝場 %d",
            target.getGameProfile().getName(), lv, s.xp, PlayerDataManager.xpForNextLevel(lv),
            s.kills, s.deaths, s.assists, s.getKD(), s.wins), false);
        return 1;
    }

    private static int showRank(CommandSourceStack src, ServerPlayer target) {
        PlayerDataManager.PlayerStats s = PlayerDataManager.get().getStats(target);
        src.sendSuccess(() -> Component.literal("── " + target.getGameProfile().getName() + " 競技排位段位 ──")
            .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD), false);
        for (com.provinggrounds.modes.br.RankSystem.Queue q : com.provinggrounds.modes.br.RankSystem.Queue.values()) {
            PlayerDataManager.RankStats rs = s.rank(q);
            var tier = rs.tier();
            src.sendSuccess(() -> Component.literal(String.format("  %s：%s（%d RP｜最高 %d｜%d 勝 / %d 場）",
                q.displayName, com.provinggrounds.modes.br.RankLevel.nameOf(rs.rp), rs.rp, rs.peakRp, rs.wins, rs.games))
                .withStyle(tier.color), false);
        }
        return 1;
    }

    // ═════════════════════════════════════════════════════════════════════════
    // 小工具
    // ═════════════════════════════════════════════════════════════════════════

    private static Component teleportLink(MutableComponent text, double x, double y, double z) {
        String cmd = String.format(Locale.ROOT, "/tp @s %.1f %.1f %.1f", x, y, z);
        return text.withStyle(style -> style
            .withColor(ChatFormatting.AQUA)
            .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, cmd))
            .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("點擊傳送"))));
    }

    private static void ok(CommandSourceStack src, String msg, boolean broadcastToOps) {
        src.sendSuccess(() -> Component.literal(PREFIX + msg), broadcastToOps);
    }

    private static void fail(CommandSourceStack src, String msg) {
        src.sendFailure(Component.literal(PREFIX + msg));
    }
}
