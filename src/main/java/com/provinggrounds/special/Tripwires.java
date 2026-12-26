package com.provinggrounds.special;

import com.provinggrounds.modes.br.HotbarRules;
import com.provinggrounds.special.entity.MineEntity;
import com.provinggrounds.special.entity.SpecialProjectile;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: Tripwires.java
 * 目的: 三種絆線（閃光／震盪／定身）：節點黏上方塊、兩個節點連線、放置失敗返還次數，以及敵人碰到線之後的觸發。
 *   節點本身是 MineEntity（偵測碰線、畫線、被打掉都在那裡）。
 */
public final class Tripwires {

    /** 兩個節點的最大距離（格）。 */
    public static final double RANGE = 10.0;
    /** 閃光彈引信（tick）與投在觸發者面前幾格。 */
    private static final int FLASH_DELAY = 10;
    private static final double FLASH_DISTANCE = 2.5;

    private record NodeKey(UUID owner, SpecialType type) {}
    /** 每個人每種絆線各自等第二個節點（不同種類不會互相連線）。 */
    private static final Map<NodeKey, UUID> PENDING = new HashMap<>();
    private record Flash(ServerLevel level, Vec3 pos, long end) {}
    private static final List<Flash> FLASHES = new ArrayList<>();

    private Tripwires() {}

    /** 節點碰到方塊：第一個等第二個；第二個在 10 格內而且中間沒有方塊就連成絆線。 */
    public static void nodeLanded(ServerLevel level, SpecialType type, Vec3 at, Direction face, @Nullable ServerPlayer owner) {
        if (owner == null) return;
        if (nearSpawn(at)) {
            refund(owner, type, 1);
            Targets.msg(owner, "重生點附近不能放絆線，已返還", ChatFormatting.YELLOW);
            return;
        }
        Vec3 pos = face == Direction.UP ? at : at.add(Vec3.atLowerCornerOf(face.getNormal()).scale(0.12));
        MineEntity node = MineEntity.create(level, type, owner, pos);
        node.setNoGravity(true); // 黏在牆上或天花板，不會掉下來
        level.addFreshEntity(node);
        level.playSound(null, pos.x, pos.y, pos.z, SoundEvents.TRIPWIRE_ATTACH, SoundSource.PLAYERS, 1f, 1.4f);
        NodeKey key = new NodeKey(owner.getUUID(), type);
        UUID before = PENDING.remove(key);
        if (before == null || !(level.getEntity(before) instanceof MineEntity first) || first.isRemoved()) {
            PENDING.put(key, node.getUUID());
            Targets.msg(owner, "再投出一個節點（10 格內）連成絆線", ChatFormatting.GOLD);
            return;
        }
        Vec3 a = first.wireEnd(), b = node.wireEnd();
        boolean clear = level.clip(new ClipContext(a, b, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner)).getType() == HitResult.Type.MISS;
        if (clear && a.distanceTo(b) <= RANGE) {
            first.setPartner(node.getUUID());
            node.setPartner(first.getUUID());
            Targets.msg(owner, "絆線已連上", ChatFormatting.GREEN);
            return;
        }
        first.discard();
        node.discard();
        refund(owner, type, 2);
        Targets.msg(owner, "放置失敗（兩個節點要在 10 格內、中間不能有方塊），已返還 2 次", ChatFormatting.YELLOW);
    }

    /** 團隊場地的重生點 5 格內不能放（跟地雷相同）。 */
    static boolean nearSpawn(Vec3 at) {
        var arena = com.provinggrounds.modes.arena.ArenaManager.current();
        return arena != null && arena.nearSpawn(at, 5.0);
    }

    /** 還 n 次：優先加回欄位裡同一個道具，放不進去才另給一個剩 n 次的。 */
    public static void refund(ServerPlayer owner, SpecialType type, int n) {
        if (DomGear.refundUses(owner, type, n)) return; // 佔點的整場道具
        ItemStack held = SpecialSlot.get(owner);
        if (SpecialItem.typeOf(held) == type && !DomGear.isGearStack(held) && SpecialItem.usesLeft(held) + n <= type.maxUses()) {
            SpecialSlot.set(owner, withUses(held.copy(), SpecialItem.usesLeft(held) + n));
            return;
        }
        ItemStack back = withUses(new ItemStack(SpecialRegistry.item(type)), n);
        if (!SpecialSlot.tryInsert(owner, back)) HotbarRules.dropAtFeet(owner, back);
    }

    /** 設定剩餘次數（全滿時拿掉標籤，跟全新的一樣）。 */
    static ItemStack withUses(ItemStack stack, int uses) {
        SpecialType t = SpecialItem.typeOf(stack);
        if (t != null && uses < t.maxUses()) stack.getOrCreateTag().putInt(SpecialItem.USES_TAG, uses);
        else if (stack.getTag() != null) stack.getTag().remove(SpecialItem.USES_TAG);
        return stack;
    }

    /** 敵人碰到絆線：閃光＝面前丟出閃光彈；震盪／定身＝在他腳下丟出震盪聲波彈／定身球。 */
    public static void trigger(ServerLevel level, SpecialType type, LivingEntity victim, @Nullable ServerPlayer owner) {
        Vec3 pos = victim.position().add(0, 0.5, 0);
        level.playSound(null, pos.x, pos.y, pos.z, SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.PLAYERS, 1f, 1.8f);
        if (type == SpecialType.FLASH_TRIPWIRE) flash(level, victim, owner);
        else SpecialProjectile.dropDown(level, type == SpecialType.QUAKE_TRIPWIRE ? SpecialType.SONIC_BOMB : SpecialType.ROOT_ORB, pos, owner);
    }

    private static void flash(ServerLevel level, LivingEntity victim, @Nullable ServerPlayer owner) {
        Vec3 from = victim.position().add(0, 0.3, 0), ahead = Vec3.directionFromRotation(0, victim.getYRot());
        Vec3 pos = from.add(ahead.scale(FLASH_DISTANCE));
        HitResult wall = level.clip(new ClipContext(from, pos, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, victim));
        if (wall.getType() != HitResult.Type.MISS) pos = wall.getLocation().subtract(ahead.scale(0.2)); // 面前有牆：停在牆前
        flashAt(level, pos, owner, ahead.scale(0.25).add(0, 0.1, 0), FLASH_DELAY);
    }

    /** 在 pos 放一顆 delay tick 後引爆的閃光彈；主人離線或沒有 LR Tactical 時用原版失明代替。 */
    static void flashAt(ServerLevel level, Vec3 pos, @Nullable ServerPlayer owner, Vec3 motion, int delay) {
        if (owner != null) { // 自製閃光彈（算在主人頭上）
            com.provinggrounds.item.GrenadeEntity.spawnAt(level, owner, new net.minecraft.world.item.ItemStack(com.provinggrounds.registry.PGBlocks.FLASH_GRENADE.get()), pos, motion, delay);
            return;
        }
        FLASHES.add(new Flash(level, pos, level.getServer().getTickCount() + (long) delay));
    }

    static void tick(long now) {
        for (Iterator<Flash> it = FLASHES.iterator(); it.hasNext(); ) {
            Flash f = it.next();
            if (f.end() > now) continue;
            it.remove();
            Vec3 c = f.pos();
            ZoneFx.burst(f.level(), c, 3.0, ZoneFx.WHITE, 6);
            f.level().playSound(null, c.x, c.y, c.z, SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.PLAYERS, 2f, 0.6f);
            for (LivingEntity t : Targets.around(f.level(), c, 14)) {
                Vec3 eye = t.getEyePosition();
                if (f.level().clip(new ClipContext(c, eye, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, t)).getType() != HitResult.Type.MISS) continue;
                int ticks = blindTicks(c.subtract(eye), t.getLookAngle());
                if (ticks > 0) t.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, ticks, 0, false, false, true));
            }
        }
    }

    /** 備用閃光：正面 80 刻、側面 45 刻、背對不受影響。 */
    static int blindTicks(Vec3 toFlash, Vec3 look) {
        double angle = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, toFlash.normalize().dot(look)))));
        return angle <= 75 ? 80 : angle <= 135 ? 45 : 0;
    }

    static void cleanup() {
        PENDING.clear();
        FLASHES.clear();
    }

}
