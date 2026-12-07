package com.provinggrounds.item;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.core.EvoShieldSystem;
import com.provinggrounds.data.helper.PgItemDataHelper;
import com.provinggrounds.registry.PGBlocks;
import com.provinggrounds.registry.PgDataComponents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * 檔案: ArmorBatteryItem.java
 * 目的: APEX 式萬用「護甲電池」（單顆電量 75、同格上限堆疊 2 顆，支援殘量＋滿電混合堆疊）。
 *   v0.49.0：使用強型別 PgDataComponents.BATTERY_CHARGE 管理電量清單與模型分段電量判定。
 */
public class ArmorBatteryItem extends Item {

    public static final double MAX_CHARGE = BatteryCharges.MAX_CHARGE;
    public static final int MAX_STACK = BatteryCharges.MAX_STACK;
    public static final int PHASE1_TICKS = BatteryCharges.PHASE1_TICKS;
    public static final int PHASE2_TICKS = BatteryCharges.PHASE2_TICKS;
    public static final int PHASE3_TICKS = BatteryCharges.PHASE3_TICKS;
    public static final double CHARGE_PER_TICK = BatteryCharges.CHARGE_PER_TICK;
    private static final int MAX_USE_DURATION = 240;

    private static final Identifier BATTERY_SLOW_MOD = Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "battery_slow");
    private static final int CYAN_RGB = 0x38D9F5;

    private static final Map<UUID, Integer> ACTIVE_PHASE3_LEFT = new ConcurrentHashMap<>();

    public static void allowNextRelease() {
        BatteryCharges.allowNextRelease();
    }

    public static boolean consumeAllowNextRelease() {
        return BatteryCharges.consumeAllowNextRelease();
    }

    public ArmorBatteryItem(Properties props) {
        super(props.stacksTo(MAX_STACK));
    }

    // ── BatteryCharges DataComponent 讀寫與混合堆疊工具 ───────────────────────

    public static List<Double> readCharges(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof ArmorBatteryItem)) {
            return new ArrayList<>();
        }
        int count = Math.min(MAX_STACK, Math.max(1, stack.getCount()));
        List<Double> out = new ArrayList<>(count);
        PgDataComponents.BatteryChargeData data = PgItemDataHelper.getBatteryCharge(stack);
        if (data != null) {
            for (int i = 0; i < data.charges().size() && out.size() < count; i++) {
                double val = data.charges().get(i);
                if (val > 1e-4) out.add(Math.min(MAX_CHARGE, val));
            }
        }
        while (out.size() < count) out.add(MAX_CHARGE);
        Collections.sort(out);
        return out;
    }

    public static void writeCharges(ItemStack stack, List<Double> charges) {
        if (stack == null || stack.isEmpty()) return;
        List<Double> clean = new ArrayList<>();
        for (double d : charges) {
            if (d > 1e-4) clean.add(Math.min(MAX_CHARGE, d));
        }
        Collections.sort(clean);
        if (clean.size() > MAX_STACK) clean = new ArrayList<>(clean.subList(0, MAX_STACK));
        if (clean.isEmpty()) {
            stack.setCount(0);
            PgItemDataHelper.setBatteryCharge(stack, null);
            return;
        }
        stack.setCount(clean.size());
        boolean allFull = clean.stream().allMatch(v -> v >= MAX_CHARGE - 1e-4);
        if (allFull) {
            PgItemDataHelper.setBatteryCharge(stack, null);
        } else {
            PgItemDataHelper.setBatteryCharge(stack, new PgDataComponents.BatteryChargeData(clean));
        }
    }

    public static ItemStack ofCharges(double... charges) {
        ItemStack s = new ItemStack(PGBlocks.ARMOR_BATTERY.get(), Math.max(1, charges.length));
        List<Double> list = new ArrayList<>();
        for (double c : charges) list.add(c);
        writeCharges(s, list);
        return s;
    }

    public static double primaryCharge(ItemStack stack) {
        List<Double> list = readCharges(stack);
        return list.isEmpty() ? 0.0 : list.get(0);
    }

    public static float getChargeFraction(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return 1.0f;
        return (float) Math.max(0.0, Math.min(1.0, primaryCharge(stack) / MAX_CHARGE));
    }

    public static double totalCharge(ItemStack stack) {
        double sum = 0.0;
        for (double v : readCharges(stack)) sum += v;
        return sum;
    }

    public static boolean hasMixedCharges(ItemStack stack) {
        List<Double> list = readCharges(stack);
        if (list.size() < 2) return false;
        boolean hasPartial = false, hasFull = false;
        for (double v : list) {
            if (v < MAX_CHARGE - 1e-4) hasPartial = true;
            else hasFull = true;
        }
        return hasPartial && hasFull;
    }

    public static boolean hasAnyPartial(ItemStack stack) {
        for (double v : readCharges(stack)) {
            if (v < MAX_CHARGE - 1e-4) return true;
        }
        return false;
    }

    public static boolean canMerge(ItemStack a, ItemStack b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) return false;
        if (!(a.getItem() instanceof ArmorBatteryItem) || !(b.getItem() instanceof ArmorBatteryItem)) return false;
        return a.getCount() + b.getCount() <= MAX_STACK;
    }

    public static int mergeInto(ItemStack target, ItemStack source, int maxMove) {
        if (!canMerge(target, source) && !(target.getItem() instanceof ArmorBatteryItem && source.getItem() instanceof ArmorBatteryItem)) {
            return 0;
        }
        int room = MAX_STACK - target.getCount();
        int move = Math.min(room, Math.min(maxMove, source.getCount()));
        if (move <= 0) return 0;

        List<Double> tc = readCharges(target);
        List<Double> sc = readCharges(source);
        for (int i = 0; i < move && !sc.isEmpty(); i++) {
            tc.add(sc.remove(0));
        }
        writeCharges(target, tc);
        writeCharges(source, sc);
        return move;
    }

    @Nullable
    public static double[] splitChargeList(List<Double> charges, boolean rightClick) {
        return BatteryCharges.splitChargeList(charges, rightClick);
    }

    public static double consumeFromChargeList(List<Double> charges, double used) {
        return BatteryCharges.consumeFromChargeList(charges, used);
    }

    @Nullable
    public static ItemStack[] splitMixedStack(ItemStack slotStack, boolean rightClick) {
        List<Double> list = readCharges(slotStack);
        double[] res = splitChargeList(list, rightClick);
        if (res == null) return null;
        ItemStack taken = slotStack.copy();
        writeCharges(taken, List.of(res[0]));
        ItemStack remain = slotStack.copy();
        writeCharges(remain, List.of(res[1]));
        return new ItemStack[] { taken, remain };
    }

    public static boolean handleMenuClick(AbstractContainerMenu menu, int slotId, int button, ContainerInput type, Player player) {
        if (type != ContainerInput.PICKUP || (button != 0 && button != 1)) return false;
        if (slotId < 0 || slotId >= menu.slots.size()) return false;
        Slot slot = menu.slots.get(slotId);
        if (!slot.mayPickup(player)) return false;

        ItemStack slotStack = slot.getItem();
        ItemStack carried = menu.getCarried();

        if (carried.isEmpty() && slotStack.getItem() instanceof ArmorBatteryItem) {
            ItemStack[] split = splitMixedStack(slotStack, button == 1);
            if (split == null) return false;
            slot.set(split[1]);
            menu.setCarried(split[0]);
            slot.setChanged();
            return true;
        }

        if (!carried.isEmpty() && carried.getItem() instanceof ArmorBatteryItem
                && slotStack.getItem() instanceof ArmorBatteryItem && slot.mayPlace(carried)) {
            if (slotStack.getCount() + carried.getCount() > MAX_STACK) return false;
            int want = button == 1 ? 1 : carried.getCount();
            int moved = mergeInto(slotStack, carried, want);
            if (moved > 0) {
                slot.setChanged();
                return true;
            }
        }
        return false;
    }

    public static double consumeCharge(ItemStack stack, double used) {
        if (used <= 1e-6 || stack.isEmpty()) return 0.0;
        List<Double> charges = readCharges(stack);
        double spent = consumeFromChargeList(charges, used);
        if (spent > 0) writeCharges(stack, charges);
        return spent;
    }

    // ── Item 行為：三階段充能 ────────────────────────────────────────────────

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity user) {
        return MAX_USE_DURATION;
    }

    @Override
    public ItemUseAnimation getUseAnimation(ItemStack stack) {
        return ItemUseAnimation.NONE;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (readCharges(stack).isEmpty() || totalCharge(stack) <= 1e-4) {
            return InteractionResult.FAIL;
        }
        if (!EvoShieldSystem.hasAnyArmor(player)) {
            if (player instanceof ServerPlayer sp) {
                sp.sendOverlayMessage(Component.literal("未穿戴護甲，無法使用護甲電池").withStyle(ChatFormatting.RED));
            }
            return InteractionResult.FAIL;
        }
        if (EvoShieldSystem.totalMissingShield(player) <= 1e-4) {
            if (player instanceof ServerPlayer sp) {
                sp.sendOverlayMessage(Component.literal("護甲護盾已滿").withStyle(ChatFormatting.AQUA));
            }
            return InteractionResult.FAIL;
        }
        ACTIVE_PHASE3_LEFT.remove(player.getUUID());
        player.startUsingItem(hand);
        if (!level.isClientSide()) {
            level.playSound(null, player.getX(), player.getY() + 1.5, player.getZ(),
                com.provinggrounds.registry.PgSounds.ARMOR_BATTERY_START.get(), SoundSource.PLAYERS, 0.65f, 1.0f);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remainingUseTicks) {
        if (level.isClientSide() || !(entity instanceof ServerPlayer p)) return;

        Integer p3Left = ACTIVE_PHASE3_LEFT.get(p.getUUID());
        if (p3Left != null) {
            clearSpeedPenalty(p);
            int next = p3Left - 1;
            if (next <= 0) {
                ACTIVE_PHASE3_LEFT.remove(p.getUUID());
                p.stopUsingItem();
            } else {
                ACTIVE_PHASE3_LEFT.put(p.getUUID(), next);
            }
            return;
        }

        // 讀條中途脫下全部護甲 -> 立即自動暫停中斷
        if (!EvoShieldSystem.hasAnyArmor(p)) {
            pauseChannelImmediately(p, "未穿戴護甲，已自動暫停充能", ChatFormatting.YELLOW);
            return;
        }

        int elapsed = MAX_USE_DURATION - remainingUseTicks;
        if (elapsed < PHASE1_TICKS) {
            clearSpeedPenalty(p);
            if (EvoShieldSystem.totalMissingShield(p) <= 1e-4) {
                pauseChannelImmediately(p, "護甲護盾已滿", ChatFormatting.AQUA);
                return;
            }
            if (elapsed % 4 == 0 && level instanceof ServerLevel sl) {
                sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, p.getX(), p.getY() + 1.62, p.getZ(),
                    3, 0.18, 0.14, 0.18, 0.02);
            }
            return;
        }

        applySpeedPenalty(p);

        double missing = EvoShieldSystem.totalMissingShield(p);
        double available = primaryCharge(stack);
        if (missing <= 1e-4 || available <= 1e-4) {
            enterPhase3(p, level);
            return;
        }

        double budget = Math.min(CHARGE_PER_TICK, Math.min(missing, available));
        double injected = EvoShieldSystem.chargeByBattery(p, budget);
        if (injected > 1e-6) {
            consumeCharge(stack, injected);
        }

        if (level instanceof ServerLevel sl) {
            if (elapsed % 2 == 0) {
                DustParticleOptions cyanDust = new DustParticleOptions(CYAN_RGB, 0.85f);
                double t = ((elapsed - PHASE1_TICKS) % 14) / 14.0;
                double py = p.getY() + 1.75 - t * 1.45;
                double ang = elapsed * 0.55;
                sl.sendParticles(cyanDust,
                    p.getX() + Math.cos(ang) * 0.34, py, p.getZ() + Math.sin(ang) * 0.34,
                    2, 0.08, 0.05, 0.08, 0.01);
            }
            if ((elapsed - PHASE1_TICKS) % 10 == 0) {
                level.playSound(null, p.getX(), p.getY() + 1.2, p.getZ(),
                    com.provinggrounds.registry.PgSounds.ARMOR_BATTERY_CHARGE.get(), SoundSource.PLAYERS, 0.45f, 1.05f);
            }
        }

        if (stack.isEmpty() || totalCharge(stack) <= 1e-4 || EvoShieldSystem.totalMissingShield(p) <= 1e-4) {
            enterPhase3(p, level);
        }
    }

    private void pauseChannelImmediately(ServerPlayer p, String msg, ChatFormatting color) {
        ACTIVE_PHASE3_LEFT.remove(p.getUUID());
        clearSpeedPenalty(p);
        p.stopUsingItem();
        p.sendOverlayMessage(Component.literal(msg).withStyle(color));
        EvoShieldSystem.syncPlayerArmorState(p, true);
    }

    private void enterPhase3(ServerPlayer p, Level level) {
        clearSpeedPenalty(p);
        ACTIVE_PHASE3_LEFT.put(p.getUUID(), PHASE3_TICKS);
        level.playSound(null, p.getX(), p.getY() + 1.4, p.getZ(),
            com.provinggrounds.registry.PgSounds.ARMOR_BATTERY_COMPLETE.get(), SoundSource.PLAYERS, 0.72f, 1.0f);
        EvoShieldSystem.syncPlayerArmorState(p, true);
    }

    @Override
    public boolean releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeCharged) {
        ACTIVE_PHASE3_LEFT.remove(entity.getUUID());
        clearSpeedPenalty(entity);
        if (!level.isClientSide() && entity instanceof ServerPlayer p) {
            EvoShieldSystem.syncPlayerArmorState(p, true);
        }
        return false;
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        ACTIVE_PHASE3_LEFT.remove(entity.getUUID());
        clearSpeedPenalty(entity);
        if (!level.isClientSide() && entity instanceof ServerPlayer p) {
            EvoShieldSystem.syncPlayerArmorState(p, true);
        }
        return stack;
    }

    @Override
    public void inventoryTick(ItemStack stack, ServerLevel level, Entity entity, @Nullable EquipmentSlot slot) {
        if (entity instanceof LivingEntity le) {
            if (!le.isUsingItem() || le.getUseItem() != stack) {
                if (le.getUseItem().isEmpty() || !(le.getUseItem().getItem() instanceof ArmorBatteryItem)) {
                    clearSpeedPenalty(le);
                }
            }
        }
    }

    public static void clearPlayerState(UUID id) {
        ACTIVE_PHASE3_LEFT.remove(id);
    }

    private static void applySpeedPenalty(LivingEntity entity) {
        AttributeInstance attr = entity.getAttribute(Attributes.MOVEMENT_SPEED);
        if (attr != null && attr.getModifier(BATTERY_SLOW_MOD) == null) {
            attr.addTransientModifier(new AttributeModifier(
                BATTERY_SLOW_MOD, -0.40, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    public static void clearSpeedPenalty(LivingEntity entity) {
        AttributeInstance attr = entity.getAttribute(Attributes.MOVEMENT_SPEED);
        if (attr != null) attr.removeModifier(BATTERY_SLOW_MOD);
    }

    // ── 視覺：殘量條與懸停電量資訊 ───────────────────────────────────────────

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return hasAnyPartial(stack);
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        return (int) Math.max(1, Math.min(13, Math.round(13.0 * primaryCharge(stack) / MAX_CHARGE)));
    }

    @Override
    public int getBarColor(ItemStack stack) {
        return CYAN_RGB;
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, TooltipDisplay display, Consumer<Component> tooltip, TooltipFlag flag) {
        List<Double> charges = readCharges(stack);
        for (int i = 0; i < charges.size(); i++) {
            double c = charges.get(i);
            String prefix = charges.size() > 1 ? String.format("電芯 %d：", i + 1) : "剩餘電量：";
            ChatFormatting color = c >= MAX_CHARGE - 1e-4 ? ChatFormatting.AQUA : ChatFormatting.YELLOW;
            tooltip.accept(Component.literal(String.format("%s%.0f / %.0f", prefix, c, MAX_CHARGE)).withStyle(color));
        }
        tooltip.accept(Component.literal("單擊右鍵依 頭→胸→腿→靴 自動注入護盾（再按右鍵／數字鍵取消，受擊不中斷）").withStyle(ChatFormatting.GRAY));
        if (charges.size() > 1 && hasAnyPartial(stack)) {
            tooltip.accept(Component.literal("容器內：左鍵拿取殘量｜右鍵拿取滿電").withStyle(ChatFormatting.DARK_AQUA));
        }
    }
}
