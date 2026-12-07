package com.provinggrounds.item;

import com.provinggrounds.compat.SmokeTweaks;
import com.provinggrounds.core.DiveLock;
import com.provinggrounds.core.WallClimb;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.function.Consumer;

/**
 * 檔案: PgThrowableItem.java
 * 目的: 原生戰術投擲物（M67 破片 / RGN 碰炸 / 汽油彈 / 閃光彈 / M18 煙霧彈），
 *   支援長按右鍵拔銷蓄力與可掐雷延遲引爆，並提供 AI 統一投擲與彈道參數介面。
 */
public final class PgThrowableItem extends Item {

    public enum Kind {
        M67("m67", 50, 1.10f, 0.07f, 5.5f, false, true, "長按可掐雷，延遲後強力破片爆炸"),
        RGN("rgn", 45, 1.25f, 0.07f, 6.0f, true, false, "投出後碰撞地面或目標即快速引爆"),
        MOLOTOV("molotov", 80, 1.15f, 0.07f, 4.2f, true, false, "落地碎裂產生持續燃燒火焰區"),
        FLASH_GRENADE("flash_grenade", 24, 1.15f, 0.07f, 16.0f, false, false, "強光致盲與震盪耳鳴，背對可減輕效果"),
        SMOKE_GRENADE("smoke_grenade", 10, 1.05f, 0.07f, 6.0f, false, false, "展開大範圍戰術濃煙掩護視線");

        public final String id;
        public final int fuseTicks;
        public final float speed;
        public final float gravity;
        public final float effectRadius;
        public final boolean impactDetonate;
        public final boolean cookable;
        public final String descZh;

        Kind(String id, int fuseTicks, float speed, float gravity, float effectRadius,
             boolean impactDetonate, boolean cookable, String descZh) {
            this.id = id;
            this.fuseTicks = fuseTicks;
            this.speed = speed;
            this.gravity = gravity;
            this.effectRadius = effectRadius;
            this.impactDetonate = impactDetonate;
            this.cookable = cookable;
            this.descZh = descZh;
        }
    }

    private static final int PREPARE_TICKS = 5;
    private final Kind kind;

    public PgThrowableItem(Kind kind, Item.Properties props) {
        super(props.stacksTo(4));
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }

    @Nullable
    public static Kind kindOf(@Nullable ItemStack stack) {
        return stack != null && stack.getItem() instanceof PgThrowableItem item ? item.kind : null;
    }

    /** 給 AI 計算掐雷時間的規格 { 預備 tick, 引信 tick, 初速, 重力 }；非可掐雷回傳 null。 */
    @Nullable
    public static double[] cookSpec(@Nullable ItemStack stack) {
        Kind k = kindOf(stack);
        if (k == null || !k.cookable) return null;
        return new double[] { PREPARE_TICKS, k.fuseTicks, k.speed, k.gravity };
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity user) {
        return 72000;
    }

    @Override
    public ItemUseAnimation getUseAnimation(ItemStack stack) {
        return ItemUseAnimation.SPEAR;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer sp && (DiveLock.weaponsLocked(sp) || WallClimb.isClimbing(sp))) {
            return InteractionResult.FAIL;
        }
        player.startUsingItem(hand);
        if (!level.isClientSide()) {
            level.playSound(null, player.getX(), player.getY() + 1.4, player.getZ(),
                com.provinggrounds.registry.PgSounds.THROWABLE_PIN_PULL.get(), SoundSource.PLAYERS, 0.75f, 1.0f);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remainingUseTicks) {
        if (level.isClientSide() || !kind.cookable) return;
        int held = Math.max(0, getUseDuration(stack, entity) - remainingUseTicks);
        if (held >= PREPARE_TICKS + kind.fuseTicks) {
            entity.stopUsingItem();
            PgThrowableEntity.spawnDetonatedAt(level, entity, kind, stack.copyWithCount(1));
            if (!(entity instanceof Player p) || !p.getAbilities().instabuild) {
                stack.shrink(1);
            }
        }
    }

    @Override
    public boolean releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeLeft) {
        int held = Math.max(0, getUseDuration(stack, entity) - timeLeft);
        if (held < PREPARE_TICKS) return false;
        if (!level.isClientSide()) {
            int fuse = kind == Kind.SMOKE_GRENADE
                ? SmokeTweaks.fuseTicks()
                : (kind.cookable ? Math.max(6, kind.fuseTicks - (held - PREPARE_TICKS)) : kind.fuseTicks);
            throwEntity(level, entity, stack, fuse, kind.speed);
            if (entity instanceof Player p) {
                p.getCooldowns().addCooldown(stack, 8);
                if (!p.getAbilities().instabuild) stack.shrink(1);
            } else {
                stack.shrink(1);
            }
        }
        return true;
    }

    public static PgThrowableEntity throwEntity(Level level, LivingEntity thrower, ItemStack sourceStack, int fuseTicks, float speed) {
        Kind kind = sourceStack.getItem() instanceof PgThrowableItem t ? t.kind : Kind.M67;
        PgThrowableEntity entity = new PgThrowableEntity(level, thrower, kind, sourceStack.copyWithCount(1));
        entity.setLife(fuseTicks);
        entity.setGravity(kind.gravity);
        entity.setShouldBounce(!kind.impactDetonate);
        entity.setBounceFactor(0.55f);
        Vec3 look = thrower.getLookAngle().normalize();
        entity.setPos(thrower.getX() + look.x * 0.35, thrower.getEyeY() - 0.12, thrower.getZ() + look.z * 0.35);
        entity.setDeltaMovement(look.scale(speed).add(0.0, 0.08, 0.0));
        level.addFreshEntity(entity);
        level.playSound(null, thrower.getX(), thrower.getY() + 1.4, thrower.getZ(),
            com.provinggrounds.registry.PgSounds.THROWABLE_THROW.get(), SoundSource.PLAYERS, 0.72f, 1.0f);
        return entity;
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, TooltipDisplay display, Consumer<Component> tooltip, TooltipFlag flag) {
        tooltip.accept(Component.literal(kind.descZh).withStyle(ChatFormatting.GRAY));
    }
}
