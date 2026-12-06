package com.provinggrounds.special.entity;

import com.provinggrounds.special.*;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * 檔案: SpecialProjectile.java
 * 目的: 特殊道具丟出去的投擲實體（計畫書 4、6、9）：
 *   - 球類品（臨時雪牆、擊退風暴彈、毒氣彈、定身球、磁人手榴彈）：碰到牆壁或天花板反彈 1 次，碰到地面馬上觸發！
 *   - 傳送珠：不受重力，飛到盡頭或再按 Q 傳送到正下方。
 *   - 炸彈包：穿過人、黏在碰到的方塊上，等主人再按一次使用鍵引爆（臭臭彈、龍息彈、緩速球也是球類品）。
 *   - 火焰鑽頭：不受重力、穿過玩家；碰到方塊後往內穿透最多 7 格，穿到對面才開始形成扇形灼燒（超過 7 格則失敗）。
 */
public class SpecialProjectile extends ThrowableItemProjectile {

    /** 可反彈球類彈到地板時，垂直速度低於這個值才算落地；超過這個 tick 數就地觸發（防卡死）。 */
    private static final double LAND_SPEED = 0.3;
    private static final int BOUNCE_TIMEOUT = 100;

    private Vec3 start;
    /** 球類品已經反彈的次數（最多反彈牆壁 1 次）。 */
    private int bounces = 0;
    /** 臨時雪牆：記錄上一個格子，沿途升起雪牆。 */
    private long lastSnowCol = Long.MIN_VALUE;
    private int lastSnowX, lastSnowZ;
    /** 火焰鑽頭：黏住後經過的 tick（-1 = 還在飛）、穿透後的對面出口位置與飛來的方向。 */
    private int stuckTicks = -1;
    private Vec3 drillExit, drillDir;

    public SpecialProjectile(EntityType<? extends SpecialProjectile> type, Level level) {
        super(type, level);
    }

    public static SpecialProjectile throwFrom(ServerPlayer owner, SpecialType kind, float speed) {
        SpecialProjectile e = new SpecialProjectile(SpecialRegistry.PROJECTILE.get(), owner.level());
        e.setOwner(owner);
        e.setPos(owner.getX(), owner.getEyeY() - 0.1, owner.getZ());
        e.setItem(new ItemStack(SpecialRegistry.item(kind)));
        e.shootFromRotation(owner, owner.getXRot(), owner.getYRot(), 0, speed, 0.5f);
        e.start = e.position();
        owner.level().addFreshEntity(e);
        return e;
    }

    /** 絆線觸發：在指定位置往下丟出一顆球（主人離線時可以是 null）。 */
    public static void dropDown(ServerLevel level, SpecialType kind, Vec3 pos, @Nullable ServerPlayer owner) {
        SpecialProjectile e = new SpecialProjectile(SpecialRegistry.PROJECTILE.get(), level);
        if (owner != null) e.setOwner(owner);
        e.setPos(pos.x, pos.y, pos.z);
        e.setItem(new ItemStack(SpecialRegistry.item(kind)));
        e.setDeltaMovement(0, -0.4, 0);
        e.start = e.position();
        level.addFreshEntity(e);
    }

    @Nullable
    public SpecialType kind() { return SpecialItem.typeOf(getItem()); }

    @Override
    protected Item getDefaultItem() { return SpecialRegistry.item(SpecialType.WIND_BOMB); }

    @Override
    protected double getDefaultGravity() {
        SpecialType k = kind();
        return k == SpecialType.WARP_PEARL || k == SpecialType.FIRE_DRILL || k == SpecialType.BLACK_HOLE ? 0.0 : 0.03;
    }

    /** 炸彈包穿過生物（只黏方塊）。 */
    @Override
    protected boolean canHitEntity(net.minecraft.world.entity.Entity e) {
        return kind() != SpecialType.BOMB_PACK && super.canHitEntity(e);
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel level) || isRemoved()) return;
        if (start == null) start = position();
        SpecialType k = kind();
        if (k != null) { // 飛行拖尾：客戶端畫的小光球（取代伺服器粒子）
            int trail = switch (k) {
                case WARP_PEARL -> 0x84F;
                case FIRE_DRILL -> 0xF82;
                case GAS_GRENADE, STINK_BOMB -> 0x8A3;
                case MAGNET_GRENADE, SLOW_BALL -> 0x5AF;
                case ROOT_ORB -> 0x4DA;
                case DRAGON_BOMB -> 0xC4F;
                case SNOW_WALL -> 0xEEF;
                case BOMB_PACK -> 0x889;
                default -> -1;
            };
            if (trail >= 0 && (k != SpecialType.BOMB_PACK || tickCount % 5 == 0)) com.provinggrounds.special.ZoneFx.zone(level, position(), com.provinggrounds.special.ZoneFx.SPHERE, 0.3, 0, trail, 2);
        }
        if (tickCount >= BOUNCE_TIMEOUT && k != null && k.isBounceBall() && k != SpecialType.SNOW_WALL) { // 彈太久：就地觸發
            burst(level, k, position(), null, getOwner() instanceof ServerPlayer o ? o : null);
            return;
        }
        if (k == SpecialType.BLACK_HOLE) {
            PlanGSpecials.tickBlackHole(level, this);
            return;
        }
        if (k == SpecialType.BOMB_PACK) {
            if (tickCount > 20 * 60 || !(getOwner() instanceof ServerPlayer o) || !o.isAlive()) { discard(); return; }
        } else if (k == SpecialType.STINK_BOMB) {
        } else if (k == SpecialType.DRAGON_BOMB) {
        } else if (k == SpecialType.SLOW_BALL) {
        } else if (k == SpecialType.SNOW_WALL) {
            SpecialConfig s = SpecialConfig.get();
            Vec3 pos = position();
            if (Math.hypot(pos.x - start.x, pos.z - start.z) >= s.snowRange.get()) { discard(); return; }
            int x = (int) Math.floor(pos.x), z = (int) Math.floor(pos.z);
            long key = ((long) x << 32) ^ (z & 0xffffffffL);
            if (key != lastSnowCol) {
                if (lastSnowCol != Long.MIN_VALUE && x != lastSnowX && z != lastSnowZ) // 斜著飛：補中間一格，牆才不會有縫（仍只有 1 格厚）
                    SpecialWorld.recordSnowColumn(level, x, lastSnowZ, pos.y, getDeltaMovement());
                lastSnowCol = key;
                lastSnowX = x;
                lastSnowZ = z;
                SpecialWorld.recordSnowColumn(level, x, z, pos.y, getDeltaMovement());
            }
        } else if (k == SpecialType.WARP_PEARL) {
            SpecialConfig s = SpecialConfig.get();
            double horiz = Math.hypot(getX() - start.x, getZ() - start.z);
            if (horiz >= s.pearlRange.get() || tickCount >= SpecialConfig.ticks(s.pearlSeconds)) warpBelow();
        } else if (k == SpecialType.GAS_GRENADE) {
        } else if (k == SpecialType.MAGNET_GRENADE) {
        } else if (k == SpecialType.FIRE_DRILL) {
            if (stuckTicks < 0) {
                if (tickCount >= NewSpecials.DRILL_FLY_TICKS) { discard(); return; }
            } else {
                setDeltaMovement(Vec3.ZERO);
                if (stuckTicks % 20 == 0) {
                    NewSpecials.drillBurn(level, drillExit, drillDir, getOwner() instanceof ServerPlayer o ? o : null);
                    level.playSound(null, drillExit.x, drillExit.y, drillExit.z, SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 0.7f, 0.7f);
                }
                if (stuckTicks % 2 == 0) NewSpecials.drillParticles(level, drillExit, drillDir);
                if (++stuckTicks >= NewSpecials.DRILL_STUCK_TICKS) { discard(); return; }
            }
        } else if (k == SpecialType.ROOT_ORB) {
        }
        if (getY() < level.getMinY() - 16) {
            if (k == SpecialType.WARP_PEARL) refund("傳送珠掉出世界，已退還");
            discard();
        }
    }

    @Override
    protected void onHit(HitResult hit) {
        SpecialType k0 = kind();
        if (k0 == SpecialType.FIRE_DRILL) { // 火焰鑽頭（計畫書 9）：穿過方塊（最厚 7 格）到對面才開始形成扇形傷害
            if (stuckTicks >= 0 || !(hit instanceof BlockHitResult bh) || !(level() instanceof ServerLevel lv)) return;
            Vec3 v = getDeltaMovement();
            drillDir = v.lengthSqr() < 1e-6 ? Vec3.atLowerCornerOf(bh.getDirection().getOpposite().getUnitVec3i()) : v.normalize();
            Vec3 entry = bh.getLocation();
            Vec3 exit = findDrillExit(lv, entry, drillDir, 7.0);
            if (exit == null) {
                lv.playSound(null, entry.x, entry.y, entry.z, SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 0.5f, 1.4f);
                if (getOwner() instanceof ServerPlayer o) {
                    o.sendSystemMessage(Component.literal("方塊太厚（超過 7 格），火焰鑽頭無法穿透").withStyle(ChatFormatting.YELLOW), true);
                }
                discard();
                return;
            }
            drillExit = exit;
            stuckTicks = 0;
            setDeltaMovement(Vec3.ZERO);
            setPos(entry.subtract(drillDir.scale(0.1)));
            lv.playSound(null, entry.x, entry.y, entry.z, SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 1f, 0.6f);
            lv.playSound(null, exit.x, exit.y, exit.z, SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 1f, 0.8f);
            return;
        }

        if (k0 == SpecialType.BLACK_HOLE) { // 碰到方塊或生物就停下來懸在那裡
            if (!level().isClientSide()) {
                setDeltaMovement(Vec3.ZERO);
                setNoGravity(true);
            }
            return;
        }
        if (k0 == SpecialType.BOMB_PACK) { // 黏在方塊上
            if (hit instanceof BlockHitResult bh && !level().isClientSide()) {
                Vec3 at = bh.getLocation().add(Vec3.atLowerCornerOf(bh.getDirection().getUnitVec3i()).scale(0.13));
                setNoGravity(true);
                setDeltaMovement(Vec3.ZERO);
                setPos(at.x, at.y, at.z);
                level().playSound(null, at.x, at.y, at.z, SoundEvents.SLIME_BLOCK_PLACE, SoundSource.PLAYERS, 0.8f, 0.8f);
            }
            return;
        }

        // 可反彈的球類（計畫書 G 第二章）：撞牆、天花板一律彈性反射、不提前引爆，彈到地板（垂直速度夠慢）才觸發；
        // 超過 100 tick 在 tick() 強制觸發。臨時雪牆維持舊規則（反彈 1 次、碰地馬上觸發）。
        if (k0 != null && k0.isBounceBall() && hit instanceof BlockHitResult bh && level() instanceof ServerLevel lv) {
            Direction face = bh.getDirection();
            boolean fresh = k0 != SpecialType.SNOW_WALL;
            boolean landed = face == Direction.UP; // 計畫書 H 一-3：碰到地板一律馬上觸發（不再看垂直速度）
            if (!landed && (fresh || (face != Direction.UP && bounces < 1))) {
                bounces++;
                Vec3 n = Vec3.atLowerCornerOf(face.getUnitVec3i());
                Vec3 vel = getDeltaMovement();
                double dot = vel.dot(n);
                Vec3 refl = vel.subtract(n.scale(2.0 * dot)).scale(face == Direction.UP ? 0.75 : 0.7);
                Vec3 pos = bh.getLocation().add(n.scale(0.15));
                setPos(pos.x, pos.y, pos.z);
                setDeltaMovement(refl);
                lv.playSound(null, pos.x, pos.y, pos.z, SoundEvents.SLIME_BLOCK_HIT, SoundSource.PLAYERS, 0.7f, 1.3f);
                return;
            }
        }

        super.onHit(hit);
        if (!(level() instanceof ServerLevel level) || isRemoved()) return;
        burst(level, kind(), hit.getLocation(), hit, getOwner() instanceof ServerPlayer p ? p : null);
    }

    /** 落地（或超過 5 秒）：依道具種類觸發效果。 */
    private void burst(ServerLevel level, @Nullable SpecialType k, Vec3 at, @Nullable HitResult hit, @Nullable ServerPlayer owner) {
        if (k == SpecialType.SNOW_WALL) {
            SpecialWorld.recordSnowColumn(level, (int) Math.floor(at.x), (int) Math.floor(at.z), at.y, getDeltaMovement());
            discard();
        } else if (k == SpecialType.WIND_BOMB) {
            Engines.shockwave(level, at, SpecialConfig.get().windShockRadius.get(), owner);
            discard();
        } else if (k == SpecialType.GAS_GRENADE) {
            SpecialWorld.addGas(level, at, owner);
            discard();
        } else if (k == SpecialType.ROOT_ORB) {
            NewSpecials.rootBurst(level, at);
            discard();
        } else if (k == SpecialType.MAGNET_GRENADE) {
            Plan9Specials.magnetBurst(level, at);
            discard();
        } else if (k == SpecialType.STINK_BOMB) {
            Plan15Specials.stinkBurst(level, at, owner);
            discard();
        } else if (k == SpecialType.DRAGON_BOMB) {
            Plan15Specials.dragonBurst(level, at, owner);
            discard();
        } else if (k == SpecialType.SLOW_BALL) {
            Plan15Specials.slowBurst(level, at, owner);
            discard();
        } else if (k != null && k.isTripwire()) { // 碰到方塊黏住成為絆線節點；打到生物就掉在原地
            PlanGSpecials.nodeLanded(level, k, at, hit instanceof BlockHitResult bh ? bh.getDirection() : Direction.UP, owner);
            discard();
        } else if (k == SpecialType.SONIC_BOMB) {
            PlanGSpecials.sonicBurst(level, at);
            discard();
        } else if (k == SpecialType.UPDRAFT || k == SpecialType.QUICK_CEMENT || k == SpecialType.SPRING_PAD || k == SpecialType.FREEZE_BOMB
                || k == SpecialType.STATIC_COIL) {
            PlanGSpecials.landed(level, k, at, owner, start == null ? Vec3.ZERO : at.subtract(start));
            discard();
        } else if (k == SpecialType.WARP_PEARL) {
            if (hit instanceof BlockHitResult bh) {
                Vec3 n = Vec3.atLowerCornerOf(bh.getDirection().getUnitVec3i());
                warpTo(at.add(n.scale(0.5)));
            } else {
                warpTo(at);
            }
        } else {
            discard();
        }
    }

    /** 沿著鑽頭方向往方塊內推進（每步 0.25 格，最遠 maxThick 格），找到第一個空方塊當作對面出口；穿不過去回傳 null。 */
    @Nullable
    private static Vec3 findDrillExit(ServerLevel level, Vec3 entry, Vec3 dir, double maxThick) {
        boolean enteredSolid = false;
        for (double d = 0.1; d <= maxThick + 0.25; d += 0.25) {
            Vec3 pt = entry.add(dir.scale(d));
            BlockPos bp = BlockPos.containing(pt);
            boolean solid = !level.getBlockState(bp).getCollisionShape(level, bp).isEmpty();
            if (solid) enteredSolid = true;
            else if (enteredSolid) return pt;
        }
        return null;
    }

    /** 再按一次使用鍵、超過距離或時間：傳送到正下方第一個方塊上。 */
    public void warpBelow() {
        if (!(level() instanceof ServerLevel level)) return;
        BlockPos.MutableBlockPos m = BlockPos.containing(position()).mutable();
        while (m.getY() > level.getMinY()) {
            if (!level.getBlockState(m).getCollisionShape(level, m).isEmpty()) {
                warpTo(new Vec3(getX(), m.getY() + 1.0, getZ()));
                return;
            }
            m.move(0, -1, 0);
        }
        refund("下方沒有可以站的地方，傳送取消（已退還傳送珠）");
        discard();
    }

    private void warpTo(Vec3 pos) {
        if (getOwner() instanceof ServerPlayer p && p.isAlive() && p.level() == level()) {
            if (p.isPassenger()) p.stopRiding();
            p.teleportTo(pos.x, pos.y, pos.z);
            p.fallDistance = 0;
            level().playSound(null, pos.x, pos.y, pos.z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1f, 1f);
        }
        SpecialUse.forgetPearl(this);
        discard();
    }

    private void refund(String msg) {
        SpecialUse.forgetPearl(this);
        if (getOwner() instanceof ServerPlayer p) {
            ItemStack back = new ItemStack(SpecialRegistry.item(SpecialType.WARP_PEARL));
            if (!com.provinggrounds.special.DomGear.refund(p) && !SpecialSlot.tryInsert(p, back))
                com.provinggrounds.modes.br.HotbarRules.dropAtFeet(p, back);
            p.sendSystemMessage(Component.literal(msg).withStyle(ChatFormatting.YELLOW), true);
        }
    }
}
