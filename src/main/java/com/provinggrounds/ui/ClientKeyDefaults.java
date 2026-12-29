package com.provinggrounds.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.config.PGClientConfig;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.settings.KeyModifier;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 檔案: ClientKeyDefaults.java
 * 目的: Proving Grounds 的預設按鍵（使用者指定），新版第一次開遊戲時自動套用一次（客戶端設定 default_keys_applied_v1）。
 *   套用後玩家自己在按鍵設定改的都會保留，不會再被蓋掉。
 *
 *   使用者指定：使用特殊物品 E、丟棄 Q、投擲物格 G、TACZ 切換射擊模式 B、TACZ 倍鏡倍率 V、趴下 C、物品欄（背包）Tab、
 *              靜走 Shift、蹲下 Ctrl（疾跑鍵不綁定，改成自動奔跑）。
 *   為了不撞鍵，另外調整（原本會和上面撞在一起）：
 *     TACZ 匍匐（原本 C）→ 不綁定（趴下改用本模組的 C）
 *     TACZ 近戰（原本 V，和倍鏡倍率撞）→ F；原版「主副手交換」F 已經沒有作用（副手不能放東西）→ 不綁定
 *     原版玩家列表（原本 Tab）→ `（數字 1 左邊那個鍵）
 *   找不到的按鍵（例如沒裝 TACZ）直接略過。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientKeyDefaults {

    private ClientKeyDefaults() {}

    private static boolean checked;

    /**
     * 聲音方向更準：第一次開新版遊戲時幫玩家打開原版的「方向性音訊」（選項 → 音效 → 方向性音訊，HRTF），
     * 戴耳機時前後、上下的聲音方向更容易分辨。之後玩家自己關掉不會再被打開。
     */
    private static void applyDirectionalAudio(Minecraft mc) {
        if (PGClientConfig.CLIENT.directionalAudioApplied.get()) return;
        if (!mc.options.directionalAudio().get()) {
            mc.options.directionalAudio().set(true);
            mc.options.save();
            mc.getSoundManager().reload(); // 重新開啟音效裝置才會生效
        }
        PGClientConfig.CLIENT.directionalAudioApplied.set(true);
        PGClientConfig.CLIENT.directionalAudioApplied.save();
        ProvingGroundsMod.LOGGER.info("Enabled directional audio (HRTF).");
    }

    /**
     * 第二批預設按鍵（計畫書 5）：互動鍵 F；原本綁在 F 的 TACZ 槍托近戰改到 X、原版主副手交換不綁定。
     * 只做一次；玩家之後自己改的都保留。
     */
    private static void applyKeysV2(Minecraft mc) {
        if (PGClientConfig.CLIENT.defaultKeysV2Applied.get()) return;
        InputConstants.Key f = InputConstants.getKey("key.keyboard.f");
        for (KeyMapping km : mc.options.keyMappings) {
            switch (km.getName()) {
                case "key.provinggrounds.interact" -> km.setKeyModifierAndCode(KeyModifier.NONE, f);
                case "key.tacz.melee.desc" -> { if (km.getKey().equals(f)) km.setKeyModifierAndCode(KeyModifier.NONE, InputConstants.getKey("key.keyboard.x")); }
                case "key.swapOffhand" -> { if (km.getKey().equals(f)) km.setKeyModifierAndCode(KeyModifier.NONE, InputConstants.UNKNOWN); }
                default -> { }
            }
        }
        KeyMapping.resetMapping();
        mc.options.save();
        PGClientConfig.CLIENT.defaultKeysV2Applied.set(true);
        PGClientConfig.CLIENT.defaultKeysV2Applied.save();
        ProvingGroundsMod.LOGGER.info("Applied Proving Grounds default key bindings v2 (interact = F).");
    }

    /** 第三批預設按鍵（使用者回饋）：標點 X；原本綁在 X 的 TACZ 槍托近戰改到 Y。只做一次。 */
    private static void applyKeysV3(Minecraft mc) {
        if (PGClientConfig.CLIENT.defaultKeysV3Applied.get()) return;
        InputConstants.Key x = InputConstants.getKey("key.keyboard.x");
        for (KeyMapping km : mc.options.keyMappings) {
            if (km.getName().equals("key.tacz.melee.desc") && km.getKey().equals(x)) km.setKeyModifierAndCode(KeyModifier.NONE, InputConstants.getKey("key.keyboard.y"));
            if (km.getName().equals("key.provinggrounds.ping")) km.setKeyModifierAndCode(KeyModifier.NONE, x);
        }
        KeyMapping.resetMapping();
        mc.options.save();
        PGClientConfig.CLIENT.defaultKeysV3Applied.set(true);
        PGClientConfig.CLIENT.defaultKeysV3Applied.save();
        ProvingGroundsMod.LOGGER.info("Applied Proving Grounds default key bindings v3 (ping = X, melee = Y).");
    }

    /**
     * 第四批預設按鍵（使用者指定，第 23 批）：特殊物品 Q→E、丟棄 G→Q、新增 G＝切投擲物格（長按開輪盤）。
     * 只在按鍵還是舊預設時才換（玩家自己改過的保留）；換完若別的按鍵（含 TACZ）占了 E／Q／G 就解除綁定，避免一鍵觸發兩件事
     * （原版物品欄 key.inventory 例外：它若被玩家改到這些鍵，只記警告不動）。只做一次。
     */
    private static void applyKeysV4(Minecraft mc) {
        if (PGClientConfig.CLIENT.defaultKeysV4Applied.get()) return;
        InputConstants.Key q = InputConstants.getKey("key.keyboard.q");
        InputConstants.Key e = InputConstants.getKey("key.keyboard.e");
        InputConstants.Key g = InputConstants.getKey("key.keyboard.g");
        for (KeyMapping km : mc.options.keyMappings) {
            switch (km.getName()) {
                case "key.provinggrounds.special" -> { if (km.getKey().equals(q)) km.setKeyModifierAndCode(KeyModifier.NONE, e); }
                case "key.drop" -> { if (km.getKey().equals(g)) km.setKeyModifierAndCode(KeyModifier.NONE, q); }
                case "key.provinggrounds.throw_slot" -> km.setKeyModifierAndCode(KeyModifier.NONE, g);
                default -> { }
            }
        }
        for (KeyMapping km : mc.options.keyMappings) {
            String n = km.getName();
            if (n.equals("key.provinggrounds.special") || n.equals("key.drop") || n.equals("key.provinggrounds.throw_slot")) continue;
            InputConstants.Key k = km.getKey();
            if (km.getKeyModifier() != KeyModifier.NONE || !(k.equals(q) || k.equals(e) || k.equals(g))) continue;
            if (n.equals("key.inventory")) {
                ProvingGroundsMod.LOGGER.warn("Key {} is bound to the inventory key; it conflicts with the new defaults (E/Q/G).", k.getName());
                continue;
            }
            ProvingGroundsMod.LOGGER.info("Unbound {} (was {}) because of the new default keys.", n, k.getName());
            km.setKeyModifierAndCode(KeyModifier.NONE, InputConstants.UNKNOWN);
        }
        KeyMapping.resetMapping();
        mc.options.save();
        PGClientConfig.CLIENT.defaultKeysV4Applied.set(true);
        PGClientConfig.CLIENT.defaultKeysV4Applied.save();
        ProvingGroundsMod.LOGGER.info("Applied Proving Grounds default key bindings v4 (special = E, drop = Q, throwable slot = G).");
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (checked || event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.options == null) return;
        checked = true;
        try {
            applyDirectionalAudio(mc);
            applyKeysV2(mc);
            applyKeysV3(mc);
            applyKeysV4(mc);
            com.provinggrounds.compat.ClientGunAim.applyDotCrosshairOnce();
            com.provinggrounds.compat.ClientGunAim.hideTaczInteractText(); // 不顯示 TACZ 的「按 [鍵] 互動」
            if (PGClientConfig.CLIENT.defaultKeysApplied.get()) return;
        } catch (IllegalStateException e) {
            checked = false; // 設定還沒載入，下個 tick 再試
            return;
        }
        Map<String, String> want = new LinkedHashMap<>();
        want.put("key.provinggrounds.special", "key.keyboard.e");
        want.put("key.drop", "key.keyboard.q");
        want.put("key.provinggrounds.throw_slot", "key.keyboard.g");
        want.put("key.tacz.fire_select.desc", "key.keyboard.b");
        want.put("key.tacz.zoom.desc", "key.keyboard.v");
        want.put("key.provinggrounds.prone", "key.keyboard.c");
        want.put("key.inventory", "key.keyboard.tab");
        want.put("key.provinggrounds.quiet_walk", "key.keyboard.left.shift"); // 靜走
        want.put("key.sneak", "key.keyboard.left.control");           // 蹲下
        want.put("key.sprint", "key.keyboard.unknown");               // 自動奔跑，不需要疾跑鍵
        // 避免撞鍵
        want.put("key.tacz.crawl.desc", "key.keyboard.unknown");
        want.put("key.tacz.melee.desc", "key.keyboard.y");
        want.put("key.provinggrounds.ping", "key.keyboard.x");

        want.put("key.swapOffhand", "key.keyboard.unknown");
        want.put("key.playerlist", "key.keyboard.grave.accent");

        int applied = 0;
        for (KeyMapping km : mc.options.keyMappings) {
            String key = want.get(km.getName());
            if (key == null) continue;
            km.setKeyModifierAndCode(KeyModifier.NONE, key.equals("key.keyboard.unknown") ? InputConstants.UNKNOWN : InputConstants.getKey(key));
            applied++;
        }
        KeyMapping.resetMapping();
        mc.options.save();
        PGClientConfig.CLIENT.defaultKeysApplied.set(true);
        PGClientConfig.CLIENT.defaultKeysApplied.save();
        ProvingGroundsMod.LOGGER.info("Applied Proving Grounds default key bindings ({} keys).", applied);
    }
}
