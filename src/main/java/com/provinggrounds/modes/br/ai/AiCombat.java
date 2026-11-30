package com.provinggrounds.modes.br.ai;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.compat.LrBot;
import com.provinggrounds.compat.TaczBot;
import com.provinggrounds.core.TeamManager;
import com.provinggrounds.modes.br.HotbarRules;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * 檔案: AiCombat.java
 * 目的: AI 的交戰：選槍、瞄準（中／強有提前量）、開槍節奏、走位、近戰、投擲物與爆破掩體、追擊與包抄。
 */
final class AiCombat {

    private final AiBrain brain;
    private final AiPlayer self;

    // 瞄準誤差與點放
    private float errYaw, errPitch;
    private long errUntil;
    private int burst;
    private long holdFireUntil;
    // 走位
    private double strafe = 1;
    private long strafeUntil;
    private long nextMelee;
    // 投擲
    private long nextThrow;
    private int throwTicks = -1;
    @Nullable private Vec3 throwAt;

    AiCombat(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    /** 挑要處理的敵人：看得到的優先、再看新舊與距離；太久以前的情報放棄。 */
    @Nullable
    AiSenses.Contact chooseTarget() {
        AiSenses.Contact best = null;
        double bestScore = Double.MAX_VALUE;
        int keep = self.difficulty.memoryTicks + 80;
        for (AiSenses.Contact c : brain.senses.contacts.values()) {
            long age = brain.now - c.seenTick;
            if (c.visible && age > 4) c.visible = false;
            if (!c.visible && age > keep) continue;
            double score = c.predicted(brain.now).distanceTo(self.position()) + (c.visible ? 0 : 100 + age * 0.5);
            if (c.shared) score += 20;
            if (score < bestScore) {
                bestScore = score;
                best = c;
            }
        }
        return best;
    }

    /** 依距離挑第 1、2 格裡有子彈的槍；都沒有回傳 -1。爆破武器只留給掩體。 */
    int bestGunSlot(double dist) {
        int best = -1;
        double bestScore = Double.MAX_VALUE;
        for (int slot = HotbarRules.LARGE_A; slot <= HotbarRules.LARGE_B; slot++) {
            ItemStack gun = self.getInventory().getItem(slot);
            if (!AiItems.hasAmmo(self, gun)) continue;
            String type = AiItems.gunType(gun);
            if (type.equals("rpg") && dist < 10) continue; // 太近用爆破武器會炸到自己
            double score = Math.abs(AiItems.preferredRange(type) - dist);
            if (TaczBot.loaded(gun) == 0) score += 15;
            if (type.equals("rpg")) score += 60;
            if (self.getInventory().selected == slot) score -= 5; // 避免一直切來切去
            if (score < bestScore) {
                bestScore = score;
                best = slot;
            }
        }
        return best;
    }

    /** 對目標採取行動。回傳 false = 這 tick 不管他（讓出給其他行為）。 */
    boolean engage(AiSenses.Contact c) {
        return c.visible ? fight(c) : pursue(c);
    }

    // ── 看得到敵人 ───────────────────────────────────────────────────────────

    private boolean fight(AiSenses.Contact c) {
        long now = brain.now;
        AiDifficulty d = self.difficulty;
        Vec3 pos = c.predicted(now);
        Vec3 aim = pos.add(0, c.aimHeight, 0);
        double dist = self.position().distanceTo(pos);
        if (now - c.since < d.reactionTicks && !c.shared) { // 反應時間
            brain.lookAt(aim);
            return true;
        }
        int slot = bestGunSlot(dist);
        if (slot < 0) return meleeOrFlee(c, dist);
        brain.select(slot);
        ItemStack gun = self.getMainHandItem();
        String type = AiItems.gunType(gun);
        if (d != AiDifficulty.WEAK) aim = aim.add(c.vel.scale(Math.min(12, dist / 14.0 + 1))); // 提前量
        brain.lookAt(aim);
        TaczBot.aim(self, dist > 9);

        if (TaczBot.loaded(gun) == 0) {
            if (!TaczBot.isReloading(self)) TaczBot.reload(self);
        } else if (now >= holdFireUntil && brain.angleTo(aim) < Math.max(5, Math.atan(1.0 / Math.max(1, dist)) * Mth.RAD_TO_DEG * 1.5)
            && !teammateInLine(aim)) {
            fire(aim, dist);
        }
        moveInFight(pos, dist, AiItems.preferredRange(type));
        brain.support.combatSpecials(c, dist);
        if (d == AiDifficulty.WEAK && dist > 8 && dist < 24 && self.getRandom().nextInt(300) == 0) {
            startThrow(AiItems.EXPLOSIVES, pos);
        }
        return true;
    }

    private void fire(Vec3 aim, double dist) {
        long now = brain.now;
        AiDifficulty d = self.difficulty;
        if (now >= errUntil) {
            float spread = d.aimError * (self.hurtTime > 0 ? 1.6f : 1f);
            errYaw = (float) self.getRandom().nextGaussian() * spread;
            errPitch = (float) self.getRandom().nextGaussian() * spread * 0.7f;
            errUntil = now + 4;
        }
        Vec3 delta = aim.subtract(self.getEyePosition());
        double h = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
        float yaw = (float) (Mth.atan2(delta.z, delta.x) * Mth.RAD_TO_DEG) - 90f + errYaw;
        float pitch = (float) -(Mth.atan2(delta.y, h) * Mth.RAD_TO_DEG) + errPitch;
        self.setSprinting(false);
        brain.sprint = false;
        switch (TaczBot.shoot(self, pitch, yaw)) {
            case FIRED -> {
                int max = switch (d) { case WEAK -> 3; case MEDIUM -> 5; case STRONG -> 8; };
                if (dist > 30) max = Math.max(1, max / 2);
                if (++burst >= max) {
                    burst = 0;
                    holdFireUntil = now + switch (d) { case WEAK -> 18; case MEDIUM -> 9; case STRONG -> 4; };
                }
            }
            case NEED_DRAW -> {
                TaczBot.draw(self);
                holdFireUntil = now + 5;
            }
            case NEED_BOLT -> TaczBot.bolt(self);
            case NO_AMMO -> TaczBot.reload(self);
            case FAILED -> holdFireUntil = now + 10;
            default -> {}
        }
    }

    /** 射線上有隊友就先不開槍。 */
    private boolean teammateInLine(Vec3 aim) {
        Vec3 eye = self.getEyePosition();
        for (ServerPlayer p : self.serverLevel().players()) {
            if (p == self || p.isSpectator() || !TeamManager.get().isSameTeam(p.getUUID(), self.getUUID())) continue;
            if (p.getBoundingBox().inflate(0.3).clip(eye, aim).isPresent()) return true;
        }
        return false;
    }

    private void moveInFight(Vec3 enemy, double dist, double preferred) {
        long now = brain.now;
        AiDifficulty d = self.difficulty;
        Vec3 to = new Vec3(enemy.x - self.getX(), 0, enemy.z - self.getZ()).normalize();
        if (d == AiDifficulty.WEAK) {
            brain.move = dist > preferred ? to : Vec3.ZERO;
            return;
        }
        if (now >= strafeUntil) {
            strafe = self.getRandom().nextBoolean() ? 1 : -1;
            strafeUntil = now + (d == AiDifficulty.STRONG ? 8 : 18) + self.getRandom().nextInt(14);
        }
        Vec3 side = new Vec3(-to.z, 0, to.x).scale(strafe);
        double forward = dist > preferred + 5 ? 0.9 : dist < preferred - 5 ? -0.7 : 0;
        if (d == AiDifficulty.STRONG) {
            // 小隊分工：第 1 位正面壓制，其他人往兩側繞
            int role = AiSquad.mates(self).indexOf(self) % 3;
            if (role > 0 && dist > 10) {
                side = new Vec3(-to.z, 0, to.x).scale(role == 1 ? 1 : -1);
                forward = 0.35;
            } else if (role == 0) {
                side = side.scale(0.7);
            }
            if (dist < 10 && self.onGround() && self.getRandom().nextInt(30) == 0) brain.jump = true;
        }
        Vec3 m = to.scale(forward).add(side);
        brain.move = m.lengthSqr() > 1 ? m.normalize() : m;
        if (self.horizontalCollision && self.onGround()) {
            brain.jump = true;
            strafe = -strafe;
        }
    }

    private boolean meleeOrFlee(AiSenses.Contact c, double dist) {
        boolean hasMelee = self.getInventory().getItem(HotbarRules.PISTOL).is(GunCompat.MELEE);
        Vec3 pos = c.predicted(brain.now);
        if (hasMelee && dist < 12) {
            brain.select(HotbarRules.PISTOL);
            brain.lookAt(pos.add(0, c.aimHeight, 0));
            brain.walkTo(pos, 1.2);
            if (dist < 2.2 && brain.now >= nextMelee && c.visible) {
                Player target = self.serverLevel().getPlayerByUUID(c.id); // 正看著的敵人
                if (target != null) LrBot.swing(self, target);
                nextMelee = brain.now + 16;
            }
            return true;
        }
        if (dist < 22) { // 沒子彈：拉開距離
            Vec3 away = self.position().add(self.position().subtract(pos).normalize().scale(14));
            brain.travel(away, 2);
            return true;
        }
        return false;
    }

    // ── 脫離視線 ─────────────────────────────────────────────────────────────

    private boolean pursue(AiSenses.Contact c) {
        long now = brain.now;
        long age = now - c.seenTick;
        AiDifficulty d = self.difficulty;
        TaczBot.aim(self, false);
        // 弱：直線追最後目擊點；中／強：超過記憶時間後只靠最後位置＋移動向量推算
        Vec3 estimate = d == AiDifficulty.WEAK ? c.pos : c.predicted(now);
        double dist = self.position().distanceTo(estimate);
        if (dist < 2.5 && age > 20) { // 到了沒看到人：放棄這筆情報
            brain.senses.contacts.remove(c.id);
            return false;
        }
        if (bestGunSlot(dist) < 0) return false;
        if (d != AiDifficulty.WEAK && !c.rough && age < 100 && dist > 7 && dist < 34) {
            BlockPos cover = breakableCover(estimate.add(0, 1, 0));
            if (cover != null) {
                if (shootRpg(Vec3.atCenterOf(cover))) return true;
                if (startThrow(AiItems.EXPLOSIVES, Vec3.atCenterOf(cover))) return true;
            }
            // 躲起來了：中丟手榴彈逼位；強先封退路（燃燒瓶丟在他移動的前方）
            if (d == AiDifficulty.STRONG && age > 15 && startThrow(AiItems.FIRE, estimate.add(c.vel.scale(25)))) return true;
            if (age > 25 && startThrow(AiItems.EXPLOSIVES, estimate)) return true;
            if (d == AiDifficulty.STRONG && age > 15 && startThrow(AiItems.FLASH, estimate)) return true;
        }
        if (d == AiDifficulty.WEAK && !c.rough && age < 60 && dist > 8 && dist < 22 && self.getRandom().nextInt(100) == 0
            && startThrow(AiItems.EXPLOSIVES, estimate)) return true;
        if (!c.rough) brain.support.pursuitSpecials(c, estimate, dist);

        int slot = bestGunSlot(Math.min(dist, 15));
        if (slot >= 0) brain.select(slot);
        ItemStack gun = self.getMainHandItem();
        if (AiItems.isGun(gun) && TaczBot.loaded(gun) < 8 && AiItems.reserve(self, gun) > 0 && !TaczBot.isReloading(self)) {
            TaczBot.reload(self);
        }
        Vec3 goal = estimate;
        if (d == AiDifficulty.STRONG) {
            Vec3 ahead = estimate.add(c.vel.scale(35)); // 往他撤退的方向截
            Vec3 to = new Vec3(estimate.x - self.getX(), 0, estimate.z - self.getZ()).normalize();
            int role = AiSquad.mates(self).indexOf(self) % 3;
            double offset = role == 0 ? 0 : role == 1 ? 12 : -12;
            goal = dist > 12 ? ahead.add(-to.z * offset, 0, to.x * offset) : ahead;
        }
        brain.walkTo(goal, 2);
        if (dist < 28) brain.lookAt(estimate.add(0, 1.4, 0));
        return true;
    }

    /** 自己跟目標點之間第一個擋住的方塊如果是可破壞掩體（木、玻璃、雪）就回傳它。 */
    @Nullable
    private BlockPos breakableCover(Vec3 target) {
        BlockHitResult hit = self.serverLevel().clip(new ClipContext(self.getEyePosition(), target,
            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, self));
        if (hit.getType() != HitResult.Type.BLOCK || hit.getLocation().distanceTo(target) > 6) return null;
        BlockState s = self.serverLevel().getBlockState(hit.getBlockPos());
        boolean breakable = s.is(BlockTags.PLANKS) || s.is(BlockTags.LOGS) || s.is(BlockTags.WOODEN_STAIRS) || s.is(BlockTags.WOODEN_SLABS)
            || s.is(BlockTags.WOODEN_DOORS) || s.is(BlockTags.WOODEN_FENCES) || s.is(Blocks.SNOW_BLOCK)
            || s.getSoundType() == SoundType.GLASS;
        return breakable ? hit.getBlockPos() : null;
    }

    private boolean shootRpg(Vec3 target) {
        for (int slot = HotbarRules.LARGE_A; slot <= HotbarRules.LARGE_B; slot++) {
            ItemStack gun = self.getInventory().getItem(slot);
            if (!AiItems.hasAmmo(self, gun) || !AiItems.gunType(gun).equals("rpg") || target.distanceTo(self.position()) < 9) continue;
            brain.select(slot);
            brain.lookAt(target);
            if (TaczBot.loaded(gun) == 0) {
                if (!TaczBot.isReloading(self)) TaczBot.reload(self);
            } else if (brain.angleTo(target) < 4 && brain.now >= holdFireUntil) {
                fire(target, target.distanceTo(self.position()));
            }
            return true;
        }
        return false;
    }

    /** 受擊但沒看到人：轉向來源方向警戒；中／強往那邊搜索。 */
    void investigateAlert(AiSenses.Alert alert) {
        int slot = bestGunSlot(20);
        if (slot >= 0) brain.select(slot);
        Vec3 point = self.position().add(alert.dir().scale(18));
        if (self.difficulty == AiDifficulty.STRONG && brain.support.moveToCover(self.position().add(alert.dir().scale(24)))) {
            brain.lookAt(point.add(0, 1.4, 0));
            return;
        }
        if (self.difficulty != AiDifficulty.WEAK && brain.now - alert.tick() > 20) brain.walkTo(point, 3);
        brain.lookAt(point.add(0, 1.4, 0));
    }

    // ── 投擲物 ───────────────────────────────────────────────────────────────

    /** 拿指定種類的投擲物朝 target 丟（照玩家流程：換到第 5 格、按住、放開）。 */
    boolean startThrow(java.util.Set<String> ids, Vec3 target) {
        if (throwTicks >= 0 || brain.now < nextThrow || self.position().distanceTo(target) < 6) return false;
        int from = AiItems.findThrowable(self, ids);
        if (from < 0) return false;
        brain.select(HotbarRules.THROW);
        HotbarRules.wheelSelect(self, HotbarRules.THROW, from);
        ItemStack stack = self.getInventory().getItem(HotbarRules.THROW);
        if (!ids.contains(AiItems.throwableId(stack))) return false;
        self.gameMode.useItem(self, self.serverLevel(), stack, InteractionHand.MAIN_HAND);
        throwTicks = 0;
        throwAt = target;
        nextThrow = brain.now + switch (self.difficulty) { case WEAK -> 400; case MEDIUM -> 200; case STRONG -> 120; };
        return true;
    }

    /** 投擲進行中回傳 true（這 tick 只做投擲）。 */
    boolean tickThrow() {
        if (throwTicks < 0 || throwAt == null) return false;
        double dx = throwAt.x - self.getX(), dz = throwAt.z - self.getZ(), dy = throwAt.y - self.getEyeY();
        double h = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90f;
        float pitch = (float) (-(Mth.atan2(dy, h) * Mth.RAD_TO_DEG) - Math.min(30, h * 0.8)); // 拋物線抬高
        brain.look(yaw, pitch);
        if (++throwTicks >= 24) {
            self.releaseUsingItem();
            throwTicks = -1;
            throwAt = null;
        }
        return true;
    }
}
