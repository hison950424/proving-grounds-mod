package com.provinggrounds.item;

import com.provinggrounds.core.DiveLock;
import com.provinggrounds.core.MeleeReach;
import com.provinggrounds.core.WallClimb;
import com.provinggrounds.events.MeleeDrawSpeed;
import com.provinggrounds.network.MeleeGlassPacket;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.function.Consumer;

/**
 * 檔案: PgMeleeItem.java
 * 目的: 原生戰術近戰武器（戰術匕首／爪刀／球棒）：
 *   - 不附加額外原版移速屬性，移速統一由 BRMovement 與 MeleeDrawSpeed 管理。
 *   - 支援左鍵快砍與右鍵重擊（>= 100f 觸發標記，由 events/MeleeReach 套用設定傷害與背刺倍率）。
 */
public final class PgMeleeItem extends Item {

    public enum Style {
        DAGGER("tactical_dagger", 10, 14, "輕巧迅捷的戰術近戰匕首"),
        KARAMBIT("karambit", 8, 12, "出刀迅速、適合連擊的爪刀"),
        BASEBALL_BAT("baseball_bat", 14, 18, "具沉重打擊力道的戰術球棒");

        public final String id;
        public final int lightCooldown;
        public final int heavyCooldown;
        public final String descZh;

        Style(String id, int lightCooldown, int heavyCooldown, String descZh) {
            this.id = id;
            this.lightCooldown = lightCooldown;
            this.heavyCooldown = heavyCooldown;
            this.descZh = descZh;
        }
    }

    private final Style style;

    public PgMeleeItem(Style style, Item.Properties props) {
        super(props.stacksTo(1));
        this.style = style;
    }

    public Style style() {
        return style;
    }

    @Override
    public boolean onEntitySwing(ItemStack stack, LivingEntity entity, InteractionHand hand) {
        if (!entity.level().isClientSide() && entity instanceof ServerPlayer sp) {
            if (DiveLock.fireLocked(sp) || WallClimb.isClimbing(sp)) return true;
            MeleeGlassPacket.breakLookedGlass(sp, true);
        }
        return false;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (player instanceof ServerPlayer sp && (DiveLock.fireLocked(sp) || WallClimb.isClimbing(sp))) {
            return InteractionResult.FAIL;
        }
        player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, true);
        player.getCooldowns().addCooldown(stack, style.heavyCooldown);
        if (!level.isClientSide() && player instanceof ServerPlayer sp) {
            MeleeGlassPacket.breakLookedGlass(sp, true);
            Entity hit = findTarget(sp, MeleeReach.REACH);
            if (hit != null) {
                boolean lobbyProp = com.provinggrounds.core.GameManager.get().isInLobby()
                    && (hit instanceof net.minecraft.world.entity.decoration.HangingEntity
                        || hit instanceof net.minecraft.world.entity.decoration.ArmorStand);
                if (!lobbyProp) {
                    hit.hurt(sp.damageSources().playerAttack(sp), 100.0f);
                    level.playSound(null, hit.getX(), hit.getY() + 1.0, hit.getZ(),
                        SoundEvents.PLAYER_ATTACK_STRONG, SoundSource.PLAYERS, 0.85f, 0.9f);
                }
            } else {
                level.playSound(null, sp.getX(), sp.getY() + 1.2, sp.getZ(),
                    SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 0.55f, 1.15f);
            }
        }
        return level.isClientSide() ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER;
    }

    @Nullable
    private static Entity findTarget(ServerPlayer sp, double reach) {
        Vec3 eye = sp.getEyePosition();
        Vec3 look = sp.getLookAngle();
        Vec3 end = eye.add(look.scale(reach + 0.5));
        AABB box = sp.getBoundingBox().expandTowards(look.scale(reach + 0.5)).inflate(0.5);
        EntityHitResult ehr = ProjectileUtil.getEntityHitResult(sp, eye, end, box,
            e -> !e.isSpectator() && e.isPickable() && e != sp && MeleeReach.within(sp, e, 0.1), reach * reach + 1.0);
        return ehr != null ? ehr.getEntity() : null;
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, TooltipDisplay display, Consumer<Component> tooltip, TooltipFlag flag) {
        tooltip.accept(Component.literal(style.descZh).withStyle(ChatFormatting.GRAY));
        tooltip.accept(Component.literal("左鍵輕擊｜右鍵重擊（有效攻擊距離 1.75 格）").withStyle(ChatFormatting.DARK_AQUA));
    }
}
