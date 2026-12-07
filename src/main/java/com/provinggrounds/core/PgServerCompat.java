package com.provinggrounds.core;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Prediction;
import net.minecraft.world.clock.WorldClock;
import net.minecraft.world.clock.WorldClocks;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.Set;

/**
 * 檔案: PgServerCompat.java
 * 目的: 計畫書 v0.49.0 (MC 26.3 API 適配共用工具)：
 *   集中處理 ServerPlayer.level().getServer()、PermissionSet OP 檢核、
 *   teleportTo(Set&lt;Relative&gt;, resetCamera) 與 Player.drop(..., Prediction)。
 */
public final class PgServerCompat {

    private PgServerCompat() {}

    @Nullable
    public static MinecraftServer server(@Nullable Player player) {
        return player == null ? null : player.level().getServer();
    }

    public static boolean hasOp(@Nullable Player player) {
        return player instanceof ServerPlayer sp && sp.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    public static boolean hasOp(@Nullable CommandSourceStack src) {
        return src != null && src.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    public static CommandSourceStack opSource(ServerPlayer player) {
        return player.createCommandSourceStack().withPermission(LevelBasedPermissionSet.GAMEMASTER);
    }

    public static void teleport(ServerPlayer player, ServerLevel level, double x, double y, double z, float yaw, float pitch) {
        player.teleportTo(level, x, y, z, Set.of(), yaw, pitch, false);
    }

    public static void dropItem(Player player, ItemStack stack, boolean dropAround) {
        player.drop(stack, dropAround, Prediction.SERVER_ONLY);
    }

    public static void playNotify(ServerPlayer player, SoundEvent sound, SoundSource source, float vol, float pitch) {
        player.connection.send(new ClientboundSoundPacket(
            BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound),
            source,
            player.getX(), player.getY(), player.getZ(),
            vol, pitch, player.level().getRandom().nextLong()
        ));
    }

    public static CompoundTag saveStack(HolderLookup.Provider registries, ItemStack stack) {
        if (stack == null || stack.isEmpty()) return new CompoundTag();
        Tag tag = ItemStack.CODEC.encodeStart(registries.createSerializationContext(NbtOps.INSTANCE), stack).result().orElse(null);
        return tag instanceof CompoundTag ct ? ct : new CompoundTag();
    }

    public static ItemStack loadStack(HolderLookup.Provider registries, CompoundTag tag) {
        if (tag == null || tag.isEmpty()) return ItemStack.EMPTY;
        return ItemStack.CODEC.parse(registries.createSerializationContext(NbtOps.INSTANCE), tag).result().orElse(ItemStack.EMPTY);
    }

    public static long getOverworldDayTime(MinecraftServer server) {
        Holder<WorldClock> clock = overworldClock(server);
        return clock == null ? 0L : server.clockManager().getInstance(clock).totalTicks();
    }

    public static void setOverworldDayTime(MinecraftServer server, long time) {
        Holder<WorldClock> clock = overworldClock(server);
        if (clock != null) server.clockManager().setTotalTicks(clock, time);
    }

    @Nullable
    public static Holder<WorldClock> overworldClock(MinecraftServer server) {
        return server.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK).get(WorldClocks.OVERWORLD).orElse(null);
    }

    public static boolean hasAnyArmor(LivingEntity entity) {
        for (EquipmentSlot slot : EvoShieldSystem.SLOTS) {
            if (!entity.getItemBySlot(slot).isEmpty()) return true;
        }
        return false;
    }

    public static int equippedArmorCount(LivingEntity entity) {
        int n = 0;
        for (EquipmentSlot slot : EvoShieldSystem.SLOTS) {
            if (!entity.getItemBySlot(slot).isEmpty()) n++;
        }
        return n;
    }

    public static int colorRgb(@Nullable ChatFormatting cf) {
        if (cf == null) return 0xFFFFFF;
        var tc = net.minecraft.world.scores.TeamColor.byName(cf.name().toLowerCase(java.util.Locale.ROOT));
        return tc == null ? 0xFFFFFF : tc.rgb();
    }

    /** MC 26.3 GuiGraphicsExtractor.text 需要完整 ARGB（Alpha = 0xFF），否則 alpha=0 文字會完全消失。 */
    public static int colorArgb(@Nullable ChatFormatting cf) {
        return 0xFF000000 | (colorRgb(cf) & 0x00FFFFFF);
    }
}
