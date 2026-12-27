package com.provinggrounds.item;

import com.provinggrounds.block.RopeLadderBlock;
import com.provinggrounds.registry.PGBlocks;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * 檔案: RopeLadderProjectile.java
 * 目的: 飛行中的戰術拋繩梯。碰到方塊就嘗試展開（RopeLadderBlock.deployFromImpact）；
 *   鉤不住、太遠或 4 秒沒碰到東西就退還給投擲者。會穿過人物，不因擦到人而提前展開。
 */
public class RopeLadderProjectile extends ThrowableItemProjectile {

    private static final int LIFE_TICKS = 80;

    /** 投擲者出手時的眼睛位置（算距離用；重新載入後就用碰撞當下的位置）。 */
    @Nullable private Vec3 origin;

    public RopeLadderProjectile(EntityType<? extends RopeLadderProjectile> type, Level level) {
        super(type, level);
    }

    static void throwFrom(Level level, LivingEntity owner, ItemStack stack, float speed) {
        RopeLadderProjectile e = new RopeLadderProjectile(PGBlocks.ROPE_LADDER_PROJECTILE.get(), level);
        Vec3 look = owner.getLookAngle();
        e.setOwner(owner);
        e.setItem(stack.copyWithCount(1));
        e.origin = owner.getEyePosition();
        // 從眼睛位置出手：貼著牆丟時不會生成在牆裡面
        e.setPos(owner.getX(), owner.getEyeY() - 0.12, owner.getZ());
        e.setDeltaMovement(look.scale(speed).add(0.0, 0.08, 0.0));
        level.addFreshEntity(e);
        level.playSound(null, owner.getX(), owner.getY() + 1.4, owner.getZ(), SoundEvents.SNOWBALL_THROW, SoundSource.PLAYERS, 0.72f, 0.8f);
    }

    @Override
    protected Item getDefaultItem() {
        return PGBlocks.ROPE_LADDER.get();
    }

    @Override
    protected float getGravity() {
        return 0.06f;
    }

    @Override
    protected boolean canHitEntity(Entity target) {
        return false;
    }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide() && !isRemoved() && tickCount >= LIFE_TICKS) {
            refund();
            discard();
        }
    }

    @Override
    protected void onHitBlock(BlockHitResult hit) {
        if (!(level() instanceof ServerLevel level) || isRemoved()) return;
        String why = RopeLadderBlock.deployReason(level, hit, origin != null ? origin : position());
        if (why != null) {
            if (getOwner() instanceof ServerPlayer p) p.displayClientMessage(net.minecraft.network.chat.Component.literal(why), true); // 告訴投擲者為什麼被退回
            refund();
        }
        discard();
    }

    private void refund() {
        ItemStack back = getItem().copyWithCount(1);
        if (getOwner() instanceof ServerPlayer p && p.isAlive()) {
            // 創造模式本來就沒有消耗，不用退
            if (!p.getAbilities().instabuild && !p.getInventory().add(back)) {
                level().addFreshEntity(new ItemEntity(level(), p.getX(), p.getY() + 0.5, p.getZ(), back));
            }
        } else {
            spawnAtLocation(back);
        }
        level().playSound(null, getX(), getY(), getZ(), SoundEvents.CHAIN_BREAK, SoundSource.PLAYERS, 0.7f, 1.3f);
    }
}
