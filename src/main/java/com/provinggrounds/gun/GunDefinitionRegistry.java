package com.provinggrounds.gun;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.S2CGunDefinitionsSyncPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 檔案: GunDefinitionRegistry.java
 * 目的: 計畫書 47-02 雙端武器與配件 JSON 註冊表，提供純 Java JSON 解析、排序保存與 S2C 同步入口。
 */
public final class GunDefinitionRegistry {

    private static volatile Map<String, WeaponDefinition> weapons = Map.of();
    private static volatile Map<String, AttachmentDefinition> attachments = Map.of();

    private GunDefinitionRegistry() {}

    @Nullable
    public static WeaponDefinition getWeapon(@Nullable String id) {
        if (id == null || id.isBlank()) return null;
        return weapons.get(normalizeId(id));
    }

    @Nullable
    public static AttachmentDefinition getAttachment(@Nullable String id) {
        if (id == null || id.isBlank()) return null;
        return attachments.get(normalizeId(id));
    }

    public static Collection<WeaponDefinition> allWeapons() {
        return weapons.values();
    }

    public static Collection<AttachmentDefinition> allAttachments() {
        return attachments.values();
    }

    public static Map<String, WeaponDefinition> weaponMap() {
        return weapons;
    }

    public static Map<String, AttachmentDefinition> attachmentMap() {
        return attachments;
    }

    public static void replaceWeapons(Map<String, WeaponDefinition> loaded) {
        weapons = sortedImmutableCopy(loaded);
        ProvingGroundsMod.LOGGER.info("Loaded {} provinggrounds weapon definitions.", weapons.size());
    }

    public static void replaceAttachments(Map<String, AttachmentDefinition> loaded) {
        attachments = sortedImmutableCopy(loaded);
        ProvingGroundsMod.LOGGER.info("Loaded {} provinggrounds attachment definitions.", attachments.size());
    }

    public static void applySync(Map<String, WeaponDefinition> syncedWeapons,
                                 Map<String, AttachmentDefinition> syncedAttachments) {
        weapons = sortedImmutableCopy(syncedWeapons);
        attachments = sortedImmutableCopy(syncedAttachments);
        ProvingGroundsMod.LOGGER.debug("Synced {} weapons & {} attachments from server.", weapons.size(), attachments.size());
    }

    public static void syncToPlayer(ServerPlayer player) {
        if (player == null) return;
        PGNetwork.sendTo(player, new S2CGunDefinitionsSyncPacket(weapons, attachments));
    }

    public static void syncToAll(MinecraftServer server) {
        if (server == null) return;
        S2CGunDefinitionsSyncPacket pkt = new S2CGunDefinitionsSyncPacket(weapons, attachments);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            PGNetwork.sendTo(player, pkt);
        }
    }

    /** 將 JSON 物件解析為 {@link WeaponDefinition}；純 Java 無 Forge 依賴，可直接由單元測試驗證。 */
    public static WeaponDefinition parseWeaponJson(String fallbackId, JsonObject json) {
        String id = normalizeId(strOr(json, "id", fallbackId));
        WeaponCategory category = WeaponCategory.fromString(requireStr(json, "category", id));
        AmmoType ammo = AmmoType.fromString(requireStr(json, "ammo_type", id));
        float baseDamage = (float) requireNum(json, "base_damage", id);
        float hsMult = (float) numOr(json, "headshot_multiplier", 1.5);
        int pellets = Math.max(1, (int) numOr(json, "pellet_count", 1));
        int rpm = Math.max(1, (int) requireNum(json, "rpm", id));

        List<FireMode> fireModes = new ArrayList<>();
        if (json.has("fire_modes") && json.get("fire_modes").isJsonArray()) {
            for (JsonElement el : json.getAsJsonArray("fire_modes")) {
                FireMode mode = FireMode.fromString(el.getAsString());
                if (!fireModes.contains(mode)) fireModes.add(mode);
            }
        }
        if (fireModes.isEmpty()) fireModes.add(FireMode.SEMI);

        int magSize = Math.max(1, (int) requireNum(json, "magazine_size", id));
        int tacReload = Math.max(1, (int) numOr(json, "tactical_reload_ticks", 40));
        int empReload = Math.max(1, (int) numOr(json, "empty_reload_ticks", 55));
        int adsTicks = Math.max(1, (int) numOr(json, "ads_ticks", 5));
        double velocity = requireNum(json, "muzzle_velocity", id);
        double gravity = numOr(json, "gravity", 0.03);
        double hipSpread = numOr(json, "hip_spread", 3.5);
        double adsSpread = numOr(json, "ads_spread", 0.25);
        double recoilPitch = numOr(json, "recoil_pitch", 1.2);
        double recoilYaw = numOr(json, "recoil_yaw", 0.4);

        EnumMap<AttachmentSlot, List<String>> allowed = new EnumMap<>(AttachmentSlot.class);
        for (AttachmentSlot s : AttachmentSlot.values()) allowed.put(s, List.of());
        if (json.has("allowed_attachments") && json.get("allowed_attachments").isJsonObject()) {
            JsonObject obj = json.getAsJsonObject("allowed_attachments");
            for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
                AttachmentSlot slot = AttachmentSlot.fromString(e.getKey());
                if (slot == null || !e.getValue().isJsonArray()) continue;
                JsonArray arr = e.getValue().getAsJsonArray();
                List<String> list = new ArrayList<>(arr.size());
                for (JsonElement item : arr) {
                    String aid = normalizeId(item.getAsString());
                    if (!aid.isBlank() && !list.contains(aid)) list.add(aid);
                }
                allowed.put(slot, list);
            }
        }

        WeaponDefinition.WeaponSockets sockets = parseSockets(json, category, id);
        WeaponDefinition.AnimationProfile anim = parseAnimProfile(json, category);
        WeaponDefinition.BallisticsHeatProfile ballistics = parseBallisticsProfile(json, category);

        return new WeaponDefinition(
            id, category, ammo, baseDamage, hsMult, pellets, rpm, fireModes,
            magSize, tacReload, empReload, adsTicks, velocity, gravity,
            hipSpread, adsSpread, recoilPitch, recoilYaw, allowed,
            sockets, anim, ballistics
        );
    }

    private static WeaponDefinition.WeaponSockets parseSockets(JsonObject root, WeaponCategory cat, String id) {
        WeaponDefinition.WeaponSockets def = WeaponDefinition.WeaponSockets.defaultsFor(cat, id);
        if (!root.has("sockets") || !root.get("sockets").isJsonObject()) return def;
        JsonObject o = root.getAsJsonObject("sockets");
        return new WeaponDefinition.WeaponSockets(
            vec3Or(o, "muzzle_pos", def.muzzlePos()),
            vec3Or(o, "ejection_pos", def.ejectionPos()),
            vec3Or(o, "ejection_vel", def.ejectionVel()),
            anchorOr(o, "main_hand_grip", def.mainHandGrip()),
            anchorOr(o, "off_hand_hold", def.offHandHold()),
            vec3Or(o, "ads_eye_offset", def.adsEyeOffset()),
            (float) numOr(o, "canted_angle_deg", def.cantedAngleDeg()),
            strOr(o, "mag_item_id", def.magItemId()),
            strOr(o, "empty_mag_item_id", def.emptyMagItemId()),
            strOr(o, "ammo_item_id", def.ammoItemId()),
            strOr(o, "shell_item_id", def.shellItemId()),
            vec3Or(o, "mag_well_pos", def.magWellPos()),
            vec3Or(o, "slide_grip_pos", def.slideGripPos()),
            vec3Or(o, "slide_release_pos", def.slideReleasePos()),
            gripHandAnchorsOr(o),
            opticEyeOffsetsOr(o),
            opticViewmodelFovOr(o)
        );
    }

    /** sockets.optic_viewmodel_fov：{"scope_4x": 0.18, ...}，開鏡到位時第一人稱槍身 FOV 倍率（夾在 0.05～1.0）。 */
    private static Map<String, Float> opticViewmodelFovOr(JsonObject sockets) {
        if (!sockets.has("optic_viewmodel_fov") || !sockets.get("optic_viewmodel_fov").isJsonObject()) return Map.of();
        JsonObject m = sockets.getAsJsonObject("optic_viewmodel_fov");
        LinkedHashMap<String, Float> out = new LinkedHashMap<>();
        for (String key : m.keySet()) {
            if (!m.get(key).isJsonPrimitive() || !m.get(key).getAsJsonPrimitive().isNumber()) continue;
            out.put(normalizeId(key), Math.max(0.05f, Math.min(1.0f, m.get(key).getAsFloat())));
        }
        return out;
    }

    /** sockets.optic_eye_offsets：{"scope_4x": [x, y, z], ...}，裝該瞄具時的開鏡眼點。 */
    private static Map<String, WeaponDefinition.Vec3f> opticEyeOffsetsOr(JsonObject sockets) {
        if (!sockets.has("optic_eye_offsets") || !sockets.get("optic_eye_offsets").isJsonObject()) return Map.of();
        JsonObject m = sockets.getAsJsonObject("optic_eye_offsets");
        LinkedHashMap<String, WeaponDefinition.Vec3f> out = new LinkedHashMap<>();
        for (String key : m.keySet()) {
            WeaponDefinition.Vec3f v = vec3Or(m, key, null);
            if (v != null) out.put(normalizeId(key), v);
        }
        return out;
    }

    /** sockets.grip_hand_anchor：{"vertical_grip": {preset,pos,rot}, ...}，裝該前握把時副手吸附的位置。 */
    private static Map<String, WeaponDefinition.HandGripAnchor> gripHandAnchorsOr(JsonObject sockets) {
        if (!sockets.has("grip_hand_anchor") || !sockets.get("grip_hand_anchor").isJsonObject()) return Map.of();
        JsonObject m = sockets.getAsJsonObject("grip_hand_anchor");
        LinkedHashMap<String, WeaponDefinition.HandGripAnchor> out = new LinkedHashMap<>();
        for (String key : m.keySet()) {
            WeaponDefinition.HandGripPreset preset = key.contains("angled")
                ? WeaponDefinition.HandGripPreset.ANGLED_GRIP : WeaponDefinition.HandGripPreset.VERTICAL_GRIP;
            out.put(normalizeId(key), anchorOr(m, key, WeaponDefinition.HandGripAnchor.ofPreset(preset)));
        }
        return out;
    }

    private static WeaponDefinition.HandGripAnchor anchorOr(JsonObject obj, String field, WeaponDefinition.HandGripAnchor def) {
        if (!obj.has(field)) return def;
        JsonElement el = obj.get(field);
        if (el.isJsonArray()) {
            JsonArray arr = el.getAsJsonArray();
            if (arr.size() >= 3) {
                return new WeaponDefinition.HandGripAnchor(
                    new WeaponDefinition.Vec3f(arr.get(0).getAsFloat(), arr.get(1).getAsFloat(), arr.get(2).getAsFloat()),
                    def.rotDeg(),
                    def.preset()
                );
            }
            return def;
        }
        if (el.isJsonObject()) {
            JsonObject ao = el.getAsJsonObject();
            WeaponDefinition.HandGripPreset preset = ao.has("preset")
                ? WeaponDefinition.HandGripPreset.fromString(ao.get("preset").getAsString())
                : def.preset();
            WeaponDefinition.Vec3f basePos = ao.has("preset") ? preset.defaultPos : def.pos();
            WeaponDefinition.Vec3f baseRot = ao.has("preset") ? preset.defaultRotDeg : def.rotDeg();
            return new WeaponDefinition.HandGripAnchor(
                vec3Or(ao, "pos", basePos),
                vec3Or(ao, "rot", baseRot),
                preset
            );
        }
        return def;
    }

    private static WeaponDefinition.AnimationProfile parseAnimProfile(JsonObject root, WeaponCategory cat) {
        WeaponDefinition.AnimationProfile def = WeaponDefinition.AnimationProfile.defaultsFor(cat);
        if (!root.has("animation_profile") || !root.get("animation_profile").isJsonObject()) return def;
        JsonObject o = root.getAsJsonObject("animation_profile");
        return new WeaponDefinition.AnimationProfile(
            Math.max(1, (int) numOr(o, "draw_ticks", def.drawTicks())),
            Math.max(1, (int) numOr(o, "chamber_cycle_ticks", def.chamberCycleTicks())),
            Math.max(1, (int) numOr(o, "bolt_cycle_ticks", def.boltCycleTicks())),
            (float) numOr(o, "recoil_stiffness", def.recoilStiffness()),
            (float) numOr(o, "recoil_damping", def.recoilDamping()),
            (float) numOr(o, "slide_back_z", def.slideBackZ()),
            boolOr(o, "uses_slide_lock", def.usesSlideLock()),
            boolOr(o, "requires_bolt_cycle", def.requiresBoltCycle()),
            WeaponHandling.clampWeight((float) numOr(o, "weight_factor", def.weightFactor())),
            // recoil_class 優先；舊欄位 high_recoil_viewmodel_pitch 只在沒寫 recoil_class 時生效
            !o.has("recoil_class") && o.has("high_recoil_viewmodel_pitch")
                ? (boolOr(o, "high_recoil_viewmodel_pitch", false) ? RecoilClass.HEAVY : RecoilClass.STANDARD)
                : RecoilClass.parse(strOr(o, "recoil_class", null), def.recoilClass()),
            (float) Math.max(0.0, Math.min(6.0, numOr(o, "hip_kick_pitch_deg", def.hipKickPitchDeg()))),
            (float) Math.max(0.0, Math.min(2.4, numOr(o, "kick_back_px", def.kickBackPx())))
        );
    }

    private static WeaponDefinition.BallisticsHeatProfile parseBallisticsProfile(JsonObject root, WeaponCategory cat) {
        WeaponDefinition.BallisticsHeatProfile def = WeaponDefinition.BallisticsHeatProfile.defaultsFor(cat);
        if (!root.has("ballistics_profile") || !root.get("ballistics_profile").isJsonObject()) return def;
        JsonObject o = root.getAsJsonObject("ballistics_profile");
        int tracerRgb = def.tracerColorRgb();
        if (o.has("tracer_color") && o.get("tracer_color").isJsonPrimitive()) {
            String raw = o.get("tracer_color").getAsString().trim();
            if (raw.startsWith("#")) raw = raw.substring(1);
            else if (raw.startsWith("0x") || raw.startsWith("0X")) raw = raw.substring(2);
            try {
                tracerRgb = Integer.parseUnsignedInt(raw, 16) & 0x00FFFFFF;
            } catch (NumberFormatException ignored) {}
        }
        return new WeaponDefinition.BallisticsHeatProfile(
            Math.max(0.85, Math.min(1.0, numOr(o, "air_drag", def.airDrag()))),
            Math.max(0.25, Math.min(1.0, numOr(o, "canted_spread_multiplier", def.cantedSpreadMultiplier()))),
            tracerRgb,
            (float) numOr(o, "tracer_length", def.tracerLength()),
            (float) numOr(o, "tracer_width", def.tracerWidth()),
            (float) numOr(o, "heat_per_shot", def.heatPerShot()),
            (float) numOr(o, "suppressed_heat_factor", def.suppressedHeatFactor()),
            (float) numOr(o, "heat_cool_per_sec", def.heatCoolPerSec()),
            new WeaponDefinition.RecoilTracks(
                (float) Math.max(0.0, Math.min(5.0, numOr(o, "hip_cold_scale", def.recoil().hipColdScale()))),
                (float) Math.max(0.0, Math.min(8.0, numOr(o, "hip_max_scale", def.recoil().hipMaxScale()))),
                (float) Math.max(0.0, Math.min(1.0, numOr(o, "recoil_per_shot", def.recoil().perShot()))),
                (int) Math.max(0, Math.min(3000, numOr(o, "recoil_cooldown_ms", def.recoil().cooldownMs()))),
                (float) Math.max(0.1, Math.min(20.0, numOr(o, "recoil_decay_per_sec", def.recoil().decayPerSec()))),
                (float) Math.max(0.0, Math.min(30.0, numOr(o, "ads_climb_cap_deg", def.recoil().adsClimbCapDeg())))
            ),
            parseSprayProfile(o, def.spray())
        );
    }

    /** ballistics_profile.spray：腰射垂直封頂＋左右定點飄移（SprayPattern）。 */
    private static SprayPattern.Profile parseSprayProfile(JsonObject ballistics, SprayPattern.Profile def) {
        if (!ballistics.has("spray") || !ballistics.get("spray").isJsonObject()) return def;
        JsonObject o = ballistics.getAsJsonObject("spray");
        int lo = def.swayMinMs(), hi = def.swayMaxMs();
        if (o.has("sway_switch_window_ms") && o.get("sway_switch_window_ms").isJsonArray()
                && o.getAsJsonArray("sway_switch_window_ms").size() >= 2) {
            JsonArray w = o.getAsJsonArray("sway_switch_window_ms");
            lo = w.get(0).getAsInt();
            hi = w.get(1).getAsInt();
        }
        return new SprayPattern.Profile(
            (float) numOr(o, "max_vertical_pitch", def.maxVerticalPitch()),
            (float) numOr(o, "pitch_per_shot", def.pitchPerShot()),
            (float) numOr(o, "max_horizontal_yaw", def.maxHorizontalYaw()),
            lo, hi,
            (float) numOr(o, "horizontal_drift_speed", def.horizontalDriftSpeed()),
            (int) numOr(o, "recovery_time_ms", def.recoveryMs()),
            (int) numOr(o, "buildup_shots", def.buildupShots())
        ).sanitized();
    }

    private static WeaponDefinition.Vec3f vec3Or(JsonObject obj, String field, WeaponDefinition.Vec3f def) {
        if (!obj.has(field) || !obj.get(field).isJsonArray()) return def;
        JsonArray arr = obj.getAsJsonArray(field);
        if (arr.size() < 3) return def;
        return new WeaponDefinition.Vec3f(arr.get(0).getAsFloat(), arr.get(1).getAsFloat(), arr.get(2).getAsFloat());
    }

    private static boolean boolOr(JsonObject obj, String field, boolean def) {
        return obj.has(field) && obj.get(field).isJsonPrimitive() ? obj.get(field).getAsBoolean() : def;
    }

    /** 將 JSON 物件解析為 {@link AttachmentDefinition}；純 Java 無 Forge 依賴，可直接由單元測試驗證。 */
    public static AttachmentDefinition parseAttachmentJson(String fallbackId, JsonObject json) {
        String id = normalizeId(strOr(json, "id", fallbackId));
        String slotRaw = requireStr(json, "slot", id);
        AttachmentSlot slot = AttachmentSlot.fromString(slotRaw);
        if (slot == null) {
            throw new IllegalArgumentException("Invalid attachment slot '" + slotRaw + "' in " + id);
        }
        double adsFov = numOr(json, "ads_fov_multiplier", 1.0);
        double adsSpeed = numOr(json, "ads_speed_bonus", 0.0);
        double spreadMult = numOr(json, "spread_multiplier", 1.0);
        double recoilMult = numOr(json, "recoil_multiplier", 1.0);
        int magBonus = Math.max(0, (int) numOr(json, "magazine_bonus", 0));
        double soundRangeMult = numOr(json, "sound_range_multiplier", 1.0);
        WeaponDefinition.HandGripAnchor offOverride = null;
        if (json.has("off_hand_override") && json.get("off_hand_override").isJsonObject()) {
            offOverride = anchorOr(json, "off_hand_override",
                WeaponDefinition.HandGripAnchor.ofPreset(WeaponDefinition.HandGripPreset.VERTICAL_GRIP));
        }
        java.util.EnumSet<WeaponCategory> classes = java.util.EnumSet.noneOf(WeaponCategory.class);
        if (json.has("weapon_classes") && json.get("weapon_classes").isJsonArray()) {
            for (JsonElement el : json.getAsJsonArray("weapon_classes")) {
                classes.add(WeaponCategory.fromString(el.getAsString()));
            }
        }
        return new AttachmentDefinition(id, slot, adsFov, adsSpeed, spreadMult, recoilMult, magBonus, soundRangeMult,
            offOverride, classes);
    }

    public static String normalizeId(String raw) {
        if (raw == null) return "";
        String trimmed = raw.trim().toLowerCase(Locale.ROOT);
        int colon = trimmed.indexOf(':');
        return colon >= 0 ? trimmed.substring(colon + 1) : trimmed;
    }

    private static <T> Map<String, T> sortedImmutableCopy(Map<String, T> source) {
        if (source == null || source.isEmpty()) return Map.of();
        List<String> keys = new ArrayList<>(source.keySet());
        Collections.sort(keys);
        LinkedHashMap<String, T> ordered = new LinkedHashMap<>();
        for (String k : keys) ordered.put(k, source.get(k));
        return Collections.unmodifiableMap(ordered);
    }

    private static String requireStr(JsonObject obj, String field, String ctx) {
        if (!obj.has(field) || !obj.get(field).isJsonPrimitive()) {
            throw new IllegalArgumentException("Missing string field '" + field + "' in " + ctx);
        }
        return obj.get(field).getAsString();
    }

    private static String strOr(JsonObject obj, String field, String def) {
        return obj.has(field) && obj.get(field).isJsonPrimitive() ? obj.get(field).getAsString() : def;
    }

    private static double requireNum(JsonObject obj, String field, String ctx) {
        if (!obj.has(field) || !obj.get(field).isJsonPrimitive()) {
            throw new IllegalArgumentException("Missing numeric field '" + field + "' in " + ctx);
        }
        return obj.get(field).getAsDouble();
    }

    private static double numOr(JsonObject obj, String field, double def) {
        return obj.has(field) && obj.get(field).isJsonPrimitive() ? obj.get(field).getAsDouble() : def;
    }
}
