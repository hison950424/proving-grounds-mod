package com.provinggrounds.special;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 檔案: Targets.java
 * 目的: 特殊道具效果的「對象」：玩家（含 AI 機器人）與村民（含流浪商人）。
 *   所有道具選目標都從這裡拿，村民一律算敵人。村民靠行為才看得出來的效果在 VillagerEffects。
 */
public final class Targets {

    private Targets() {}

    /** 可以被特殊道具影響：活著、非觀戰的玩家，或村民。 */
    public static boolean valid(@Nullable Entity e) {
        return (e instanceof ServerPlayer || e instanceof AbstractVillager) && e.isAlive() && !e.isSpectator();
    }

    /** 這個世界裡全部的對象（複製一份，過程中有人死掉也安全）。 */
    public static List<LivingEntity> all(ServerLevel level) {
        List<LivingEntity> out = new ArrayList<>();
        for (ServerPlayer p : level.players()) if (valid(p)) out.add(p);
        out.addAll(level.getEntities(EntityTypeTest.forClass(AbstractVillager.class), Targets::valid));
        return out;
    }

    /** 範圍內（球形），含使用者自己。 */
    public static List<LivingEntity> around(ServerLevel level, Vec3 c, double r) {
        List<LivingEntity> out = all(level);
        out.removeIf(t -> t.position().distanceTo(c) > r);
        return out;
    }

    /** 範圍內（水平圓，上下 maxDy 格內）。 */
    public static List<LivingEntity> horizontal(ServerLevel level, Vec3 c, double r, double maxDy) {
        List<LivingEntity> out = all(level);
        out.removeIf(t -> {
            double dx = t.getX() - c.x, dz = t.getZ() - c.z;
            return dx * dx + dz * dz > r * r || Math.abs(t.getY() - c.y) > maxDy;
        });
        return out;
    }

    public static boolean enemy(ServerPlayer p, LivingEntity t) {
        return t != p && valid(t) && !Engines.ally(p, t);
    }

    @Nullable
    public static LivingEntity nearestEnemy(ServerPlayer p, double radius) {
        LivingEntity best = null;
        double bestDist = radius * radius;
        for (LivingEntity t : all(p.level())) {
            if (!enemy(p, t)) continue;
            double d = t.distanceToSqr(p);
            if (d <= bestDist) {
                bestDist = d;
                best = t;
            }
        }
        return best;
    }

    /** 用 UUID 找回對象（玩家找全伺服器，村民找指定世界）。 */
    @Nullable
    public static LivingEntity find(ServerLevel level, UUID id) {
        ServerPlayer p = level.getServer().getPlayerList().getPlayer(id);
        if (p != null) return p;
        return level.getEntity(id) instanceof AbstractVillager v ? v : null;
    }

    public static void teleport(LivingEntity e, Vec3 pos, float yaw, float pitch) {
        if (e.isPassenger()) e.stopRiding();
        if (e instanceof ServerPlayer p) {
            com.provinggrounds.core.PgServerCompat.teleport(p, p.level(), pos.x, pos.y, pos.z, yaw, pitch);
        } else {
            e.teleportTo(pos.x, pos.y, pos.z);
            e.setYRot(yaw);
            e.setXRot(pitch);
            e.setYHeadRot(yaw);
        }
        e.fallDistance = 0;
    }

    /** 提示文字只給玩家。 */
    public static void msg(LivingEntity e, String text, ChatFormatting color) {
        if (e instanceof ServerPlayer p) p.sendOverlayMessage(Component.literal(text).withStyle(color));
    }
}
