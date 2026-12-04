package com.provinggrounds.core;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.network.KillNoticePacket;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;

/**
 * 檔案: KillSourceResolver.java
 * 目的: Phase 4 [P4-02] 依 DamageSource 與攻擊者主手物品解析具體的武器／致死來源名稱、圖示物品與特殊擊殺旗標（近戰／投擲物／特殊道具）。
 */
public final class KillSourceResolver {

    public record Resolved(String label, ItemStack weaponIcon, int extraFlags) {}

    private KillSourceResolver() {}

    public static Resolved resolve(@Nullable ServerPlayer killer, @Nullable DamageSource source, @Nullable String fallbackCause) {
        if (source != null) {
            if (source.is(DamageTypes.OUTSIDE_BORDER)) {
                return new Resolved("[毒圈]", ItemStack.EMPTY, 0);
            }
            if (source.is(DamageTypeTags.IS_FALL)) {
                return new Resolved("[墜落]", ItemStack.EMPTY, 0);
            }
            if (source.is(DamageTypes.FELL_OUT_OF_WORLD)) {
                return new Resolved("[虛空]", ItemStack.EMPTY, 0);
            }
            if (source.is(DamageTypes.DROWN)) {
                return new Resolved("[溺水]", ItemStack.EMPTY, 0);
            }
            if (source.is(DamageTypes.IN_FIRE) || source.is(DamageTypes.ON_FIRE) || source.is(DamageTypes.LAVA)) {
                return new Resolved("[灼燒]", ItemStack.EMPTY, 0);
            }

            Entity direct = source.getDirectEntity();
            if (direct != null) {
                ResourceLocation typeId = BuiltInRegistries.ENTITY_TYPE.getKey(direct.getType());
                if (typeId != null && "provinggrounds".equals(typeId.getNamespace())) {
                    String path = typeId.getPath();
                    String name = switch (path) {
                        case "mine" -> "[地雷]";
                        case "boom_melon" -> "[炸彈西瓜]";
                        case "decoy" -> "[誘餌]";
                        default -> "[" + cleanName(direct.getDisplayName().getString(), "特殊道具") + "]";
                    };
                    return new Resolved(name, ItemStack.EMPTY, KillNoticePacket.SPECIAL);
                }
                if (typeId != null && ("lrtactical".equals(typeId.getNamespace()) || "suffuse".equals(typeId.getNamespace()))) {
                    String path = typeId.getPath();
                    String gName = throwableLabel(path, direct.getDisplayName().getString());
                    return new Resolved(gName, ItemStack.EMPTY, KillNoticePacket.THROWABLE);
                }
            }

            // 特殊道具／系統自訂 msgId
            String msgId = source.getMsgId();
            if ("sonic_boom".equals(msgId) || "magic".equals(msgId) || "indirectMagic".equals(msgId)) {
                return new Resolved("[特殊道具]", ItemStack.EMPTY, KillNoticePacket.SPECIAL);
            }

            if (source.is(DamageTypeTags.IS_EXPLOSION)) {
                return new Resolved("[破片手雷]", ItemStack.EMPTY, KillNoticePacket.THROWABLE);
            }

            // 槍械子彈（TACZ）
            if (source.is(GunCompat.BULLET_DAMAGE) && killer != null) {
                ItemStack held = killer.getMainHandItem().copyWithCount(1);
                String gunLabel = weaponBracketName(held, "槍械");
                return new Resolved(gunLabel, held, 0);
            }

            // 近戰攻擊（刀械或徒手）
            if (killer != null && direct == killer) {
                ItemStack held = killer.getMainHandItem().copyWithCount(1);
                String meleeName = held.isEmpty() ? "[近戰處決]" : weaponBracketName(held, "近戰");
                return new Resolved(meleeName, held, KillNoticePacket.MELEE);
            }
        }

        if (killer != null) {
            ItemStack held = killer.getMainHandItem().copyWithCount(1);
            if (!held.isEmpty()) {
                int extra = held.is(GunCompat.MELEE) ? KillNoticePacket.MELEE : 0;
                return new Resolved(weaponBracketName(held, "淘汰"), held, extra);
            }
        }

        if (fallbackCause != null && !fallbackCause.isBlank()) {
            String tag = switch (fallbackCause) {
                case "BLEED" -> "[失血]";
                case "TEAM_WIPE" -> "[全隊陣亡]";
                case "LOGOUT" -> "[離線]";
                default -> "[" + fallbackCause + "]";
            };
            return new Resolved(tag, ItemStack.EMPTY, 0);
        }
        return new Resolved("[淘汰]", ItemStack.EMPTY, 0);
    }

    private static String throwableLabel(String path, String displayName) {
        String p = path.toLowerCase(java.util.Locale.ROOT);
        if (p.contains("m67") || p.contains("frag") || p.contains("rgn")) return "[破片手雷]";
        if (p.contains("molotov") || p.contains("incendiary")) return "[燃燒彈]";
        if (p.contains("flash")) return "[閃光彈]";
        if (p.contains("smoke")) return "[煙霧彈]";
        if (p.contains("m24")) return "[M24 手雷]";
        return "[" + cleanName(displayName, "投擲物") + "]";
    }

    private static String weaponBracketName(ItemStack stack, String fallback) {
        if (stack == null || stack.isEmpty()) return "[" + fallback + "]";
        String raw = stack.getHoverName().getString();
        return "[" + cleanName(raw, fallback) + "]";
    }

    private static String cleanName(String raw, String fallback) {
        if (raw == null) return fallback;
        String s = raw.replace("[", "").replace("]", "").trim();
        return s.isEmpty() ? fallback : s;
    }
}
