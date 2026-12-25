package com.provinggrounds.item;

import com.provinggrounds.core.EvoShieldSystem;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: ArmorBatteryItem.java
 * 目的: APEX 式萬用「護甲電池」（單顆電量 45、小型同格堆疊 4 顆、大型 2 顆，支援殘量＋滿電混合堆疊）。
 *   - 階段 1（0~15 tick）：舉至頭側並釋放電弧粒子（不耗電、可正常移動）。
 *   - 階段 2（15~62 tick）：線性 45/47 每 tick 依「頭 -> 胸 -> 腿 -> 靴」補盾，移動速度降至 60%，受擊不中斷。
 *     殘量用罄且身上仍有電芯／護盾仍未滿時無縫切入下一顆；全滿或用盡立刻進階段 3。
 *   - 階段 3（8 tick 收尾）：恢復速度並播放完成音效，結束讀條回歸手持武器。
 */
public class ArmorBatteryItem extends Item {

    public static final String TAG_CHARGES = "BatteryCharges";
    public static final double MAX_CHARGE = BatteryCharges.MAX_CHARGE;
    public static final int MAX_STACK = BatteryCharges.MAX_STACK;
    public static final int PHASE1_TICKS = BatteryCharges.PHASE1_TICKS;
    public static final int PHASE2_TICKS = BatteryCharges.PHASE2_TICKS;
    public static final int PHASE3_TICKS = BatteryCharges.PHASE3_TICKS;
    public static final double CHARGE_PER_TICK = BatteryCharges.CHARGE_PER_TICK;

    private static final UUID BATTERY_SLOW_MOD = UUID.fromString("b74b92e1-61f3-4b88-90c4-41d2e8a71902");
    private static final Vector3f CYAN = new Vector3f(0.22f, 0.85f, 0.96f);

    private static final Map<UUID, Integer> ACTIVE_PHASE3_LEFT = new ConcurrentHashMap<>();

    public static void allowNextRelease() {
        BatteryCharges.allowNextRelease();
    }

    public static boolean consumeAllowNextRelease() {
        return BatteryCharges.consumeAllowNextRelease();
    }

    public ArmorBatteryItem(boolean large, Properties props) {
        super(props.stacksTo(large ? BatteryCharges.LARGE_STACK : BatteryCharges.SMALL_STACK));
        this.large = large;
    }

    // ── BatteryCharges NBT 讀寫與混合堆疊工具（可獨立單測）────────────────────

    public static List<Double> readCharges(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof ArmorBatteryItem)) {
            return new ArrayList<>();
        }
        int count = Math.min(stack.getMaxStackSize(), Math.max(1, stack.getCount()));
        List<Double> out = new ArrayList<>(count);
        CompoundTag tag = stack.getTag();
        if (tag != null && tag.contains(TAG_CHARGES, Tag.TAG_LIST)) {
            ListTag list = tag.getList(TAG_CHARGES, Tag.TAG_DOUBLE);
            for (int i = 0; i < list.size() && out.size() < count; i++) {
                double val = list.getDouble(i);
                if (val > 1e-4) out.add(Math.min(MAX_CHARGE, val));
            }
        }
        while (out.size() < count) out.add(MAX_CHARGE);
        Collections.sort(out); // index 0 永遠為最低殘量，方便右鍵／左鍵拿取與優先消耗
        return out;
    }

    public static void writeCharges(ItemStack stack, List<Double> charges) {
        if (stack == null || stack.isEmpty()) return;
        List<Double> clean = new ArrayList<>();
        for (double d : charges) {
            if (d > 1e-4) clean.add(Math.min(MAX_CHARGE, d));
        }
        Collections.sort(clean);
        int cap = stack.getMaxStackSize();
        if (clean.size() > cap) clean = new ArrayList<>(clean.subList(0, cap));
        if (clean.isEmpty()) {
            stack.setCount(0);
            stack.removeTagKey(TAG_CHARGES);
            return;
        }
        stack.setCount(clean.size());
        boolean allFull = clean.stream().allMatch(v -> v >= MAX_CHARGE - 1e-4);
        if (allFull) {
            stack.removeTagKey(TAG_CHARGES);
            if (stack.getTag() != null && stack.getTag().isEmpty()) stack.setTag(null);
        } else {
            ListTag list = new ListTag();
            for (double v : clean) list.add(DoubleTag.valueOf(Math.round(v * 100.0) / 100.0));
            stack.getOrCreateTag().put(TAG_CHARGES, list);
        }
    }

    public static ItemStack ofCharges(double... charges) {
        ItemStack s = new ItemStack(com.provinggrounds.registry.PGBlocks.ARMOR_BATTERY.get(), Math.max(1, charges.length));
        List<Double> list = new ArrayList<>();
        for (double c : charges) list.add(c);
        writeCharges(s, list);
        return s;
    }

    public static double primaryCharge(ItemStack stack) {
        List<Double> list = readCharges(stack);
        return list.isEmpty() ? 0.0 : list.get(0);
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
        if (!(a.getItem() instanceof ArmorBatteryItem) || a.getItem() != b.getItem()) return false;
        return a.getCount() + b.getCount() <= a.getMaxStackSize();
    }

    public static int mergeInto(ItemStack target, ItemStack source, int maxMove) {
        if (target.getItem() != source.getItem() || !(target.getItem() instanceof ArmorBatteryItem)) {
            return 0;
        }
        int room = target.getMaxStackSize() - target.getCount();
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

    /** 從電量清單優先消耗最低殘量（index 0），用罄自動推升下一顆；回傳實際消耗量。 */
    public static double consumeFromChargeList(List<Double> charges, double used) {
        return BatteryCharges.consumeFromChargeList(charges, used);
    }

    /**
     * 混合堆疊分拆（回傳 {拿起的游標物, 留在格內的物}；若雙滿電應交由原版處理，回傳 null）。
     * - rightClick == false（左鍵）：拿取最低殘量電池
     * - rightClick == true （右鍵）：拿取最高電量（滿電）電池
     */
    @Nullable
    public static ItemStack[] splitMixedStack(ItemStack slotStack, boolean rightClick) {
        List<Double> list = readCharges(slotStack);
        double[] res = splitChargeList(list, rightClick);
        if (res == null) return null; // 雙滿電或單顆：交由原版
        ItemStack taken = slotStack.copy();
        writeCharges(taken, List.of(res[0]));
        ItemStack remain = slotStack.copy();
        List<Double> rest = new ArrayList<>();
        for (int i = 1; i < res.length; i++) rest.add(res[i]);
        writeCharges(remain, rest);
        return new ItemStack[] { taken, remain };
    }

    /** 處理容器點擊中的「殘量／滿電分拿」與「同類電池在堆疊上限內合併」。回傳 true 代表攔截並取消原版點擊。 */
    public static boolean handleMenuClick(AbstractContainerMenu menu, int slotId, int button, ClickType type, Player player) {
        if (type != ClickType.PICKUP || (button != 0 && button != 1)) return false;
        if (slotId < 0 || slotId >= menu.slots.size()) return false;
        Slot slot = menu.slots.get(slotId);
        if (!slot.mayPickup(player)) return false;

        ItemStack slotStack = slot.getItem();
        ItemStack carried = menu.getCarried();

        // 情況 A：空游標拿取「含殘量」的 2 顆護甲電池
        if (carried.isEmpty() && slotStack.getItem() instanceof ArmorBatteryItem) {
            ItemStack[] split = splitMixedStack(slotStack, button == 1);
            if (split == null) return false; // 雙滿電或單顆：交由原版（左鍵整疊、右鍵單顆）
            slot.set(split[1]);
            menu.setCarried(split[0]);
            slot.setChanged();
            return true;
        }

        // 情況 B：游標拿著電池點到另一格電池 → 支援殘量與滿電混合合併成最多堆疊上限顆
        if (!carried.isEmpty() && carried.getItem() instanceof ArmorBatteryItem
                && slotStack.getItem() == carried.getItem() && slot.mayPlace(carried)) {
            if (slotStack.getCount() + carried.getCount() > slotStack.getMaxStackSize()) return false;
            int want = button == 1 ? 1 : carried.getCount();
            int moved = mergeInto(slotStack, carried, want);
            if (moved > 0) {
                slot.setChanged();
                return true;
            }
        }
        return false;
    }

    /** 單步消耗最優先的那一顆電池（index 0），同時寫回 NBT；用盡後自動刪除並將下顆上推。 */
    public static double consumeCharge(ItemStack stack, double used) {
        if (used <= 1e-6 || stack.isEmpty()) return 0.0;
        List<Double> charges = readCharges(stack);
        double spent = consumeFromChargeList(charges, used);
        if (spent > 0) writeCharges(stack, charges);
        return spent;
    }

    // ── Item 行為：讀條到時間才一次生效 ──────────────────────────────────────

    /** 小電讀條 3 秒、大電 5 秒（與 APEX 相同）；時間到才瞬間補盾，期間被槍打中就中斷。 */
    public static final int SMALL_USE_TICKS = 60, LARGE_USE_TICKS = 100;
    /** 小電一次補的護盾；大電直接補滿。 */
    public static final double SMALL_HEAL = 15.0;
    /** 護盾已滿時再用電池得到的升級值（累積傷害）。 */
    public static final double SMALL_UPGRADE = 25.0, LARGE_UPGRADE = 70.0;

    private final boolean large;

    public boolean isLarge() { return large; }

    @Override
    public int getUseDuration(ItemStack stack) {
        return large ? LARGE_USE_TICKS : SMALL_USE_TICKS;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.NONE; // 我們自訂 1P/3P 舉向頭側姿勢，避免原版進食晃動
    }

    /** 護盾已滿時，這個玩家是否還能靠電池累積升級值（只在大逃殺進行中，且還沒滿級）。 */
    private static boolean canUpgrade(Player p) {
        return p instanceof ServerPlayer sp && com.provinggrounds.modes.BattleRoyaleMode.get().isRunning()
            && !EvoShieldSystem.isMaxEvo(sp);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (stack.isEmpty()) return InteractionResultHolder.fail(stack);
        if (!EvoShieldSystem.hasAnyArmor(player)) {
            if (!level.isClientSide) player.displayClientMessage(Component.literal("未穿戴護甲，無法使用護甲電池").withStyle(ChatFormatting.RED), true);
            return InteractionResultHolder.fail(stack);
        }
        if (EvoShieldSystem.totalMissingShield(player) <= 1e-4) {
            boolean upgradable = level.isClientSide ? true : canUpgrade(player); // 客戶端不判斷，交給伺服器
            if (!upgradable) {
                if (!level.isClientSide) player.displayClientMessage(Component.literal("護甲護盾已滿").withStyle(ChatFormatting.AQUA), true);
                return InteractionResultHolder.fail(stack);
            }
        }
        ACTIVE_PHASE3_LEFT.remove(player.getUUID());
        player.startUsingItem(hand);
        if (!level.isClientSide) {
            level.playSound(null, player.getX(), player.getY() + 1.5, player.getZ(),
                com.provinggrounds.special.SpecialRegistry.ARMOR_BATTERY_START.get(), SoundSource.PLAYERS, 0.65f, 1.0f);
        }
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remainingUseTicks) {
        if (level.isClientSide || !(entity instanceof ServerPlayer p)) return;

        if (!EvoShieldSystem.hasAnyArmor(p)) { // 讀條中脫下全部護甲：立刻停
            cancelChannel(p, "未穿戴護甲，已停止充能", ChatFormatting.YELLOW);
            return;
        }
        if (EvoShieldSystem.totalMissingShield(p) <= 1e-4 && !canUpgrade(p)) { // 讀條中護盾被補滿（例如修復包）
            cancelChannel(p, "護甲護盾已滿", ChatFormatting.AQUA);
            return;
        }

        int elapsed = getUseDuration(stack) - remainingUseTicks;
        applySpeedPenalty(p);
        if (level instanceof ServerLevel sl) {
            int total = getUseDuration(stack);
            float progress = Math.min(1f, elapsed / (float) total);
            Vector3f color = coreColor(p);
            // 胸口能量核心：粒子由外圍螺旋收進胸口，越接近完成收得越緊、越密
            if (elapsed % 2 == 0) {
                DustParticleOptions dust = new DustParticleOptions(color, 0.8f + 0.5f * progress);
                double radius = 0.75 * (1.0 - progress) + 0.12;
                for (int i = 0; i < 2; i++) {
                    double ang = elapsed * 0.5 + i * Math.PI;
                    sl.sendParticles(dust,
                        p.getX() + Math.cos(ang) * radius, p.getY() + 1.15 + Math.sin(elapsed * 0.3 + i) * 0.1, p.getZ() + Math.sin(ang) * radius,
                        1, 0.02, 0.02, 0.02, 0.0);
                }
            }
            // 音效隨讀秒升高：每 5 tick 一聲，音調 0.7 → 1.9
            if (elapsed % 5 == 0) {
                level.playSound(null, p.getX(), p.getY() + 1.2, p.getZ(),
                    com.provinggrounds.special.SpecialRegistry.ARMOR_BATTERY_CHARGE.get(), SoundSource.PLAYERS,
                    0.35f + 0.25f * progress, chargePitch(progress));
            }
        }
    }

    /** 讀條音調：進度 0→1 對應 0.7→1.9（升高）。 */
    public static float chargePitch(float progress) {
        return 0.7f + 1.2f * Math.max(0f, Math.min(1f, progress));
    }

    /** 能量核心光色：依胸甲護盾等級（白／藍／紫／紅），沒穿甲用青色。 */
    public static Vector3f coreColor(LivingEntity e) {
        EvoShieldSystem.Tier t = EvoShieldSystem.tierOf(e.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST));
        if (t == EvoShieldSystem.Tier.NONE) return CYAN;
        int c = t.color;
        // 白、深藍、深紫、深紅在粒子上偏暗，往亮處提一點
        float r = ((c >> 16) & 0xFF) / 255f, g = ((c >> 8) & 0xFF) / 255f, b = (c & 0xFF) / 255f;
        if (t != EvoShieldSystem.Tier.T1) { r = Math.min(1f, r * 1.3f + 0.1f); g = Math.min(1f, g * 1.3f + 0.1f); b = Math.min(1f, b * 1.3f + 0.1f); }
        return new Vector3f(r, g, b);
    }

    /** 完成瞬間：一圈光從胸口擴散到全身（多層環往外推＋由下往上掃）。 */
    private static void burstFromChest(ServerLevel sl, ServerPlayer p) {
        Vector3f color = coreColor(p);
        for (int ring = 0; ring < 3; ring++) {
            DustParticleOptions dust = new DustParticleOptions(color, 1.1f);
            double radius = 0.25 + ring * 0.3;
            for (int i = 0; i < 16; i++) {
                double ang = i * Math.PI / 8;
                sl.sendParticles(dust, p.getX() + Math.cos(ang) * radius, p.getY() + 1.15, p.getZ() + Math.sin(ang) * radius, 1, 0, 0, 0, 0);
            }
        }
        for (int i = 0; i < 20; i++) {
            double ang = i * Math.PI / 10;
            sl.sendParticles(ParticleTypes.END_ROD, p.getX(), p.getY() + 1.15, p.getZ(), 0, Math.cos(ang), 0.0, Math.sin(ang), 0.25);
        }
        for (int i = 0; i < 10; i++) { // 全身上下掃
            DustParticleOptions dust = new DustParticleOptions(color, 1.0f);
            sl.sendParticles(dust, p.getX(), p.getY() + 0.1 + i * 0.19, p.getZ(), 3, 0.35, 0.03, 0.35, 0.0);
        }
    }

    private static void cancelChannel(ServerPlayer p, String msg, ChatFormatting color) {
        ACTIVE_PHASE3_LEFT.remove(p.getUUID());
        clearSpeedPenalty(p);
        p.stopUsingItem();
        p.displayClientMessage(Component.literal(msg).withStyle(color), true);
        EvoShieldSystem.syncPlayerArmorState(p, true);
    }

    /** 已經充完、正在收尾（現在讀條到時間就一次生效，沒有收尾階段）。 */
    public static boolean finishing(UUID id) { return ACTIVE_PHASE3_LEFT.containsKey(id); }

    /** 電量寫在 NBT 上會一直變：不要因此重播拿起動畫、也不要中斷使用。 */
    @Override
    public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        return slotChanged || oldStack.getItem() != newStack.getItem();
    }

    @Override
    public boolean canContinueUsing(ItemStack oldStack, ItemStack newStack) {
        return !newStack.isEmpty() && oldStack.getItem() == newStack.getItem();
    }

    /** 模型用：電池現在是一次用完，永遠顯示滿電外觀。 */
    public static float chargeFraction(ItemStack stack) {
        return 1f;
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeCharged) {
        ACTIVE_PHASE3_LEFT.remove(entity.getUUID());
        clearSpeedPenalty(entity);
        if (!level.isClientSide && entity instanceof ServerPlayer p) {
            EvoShieldSystem.syncPlayerArmorState(p, true);
        }
    }

    /** 讀條時間到：瞬間生效（缺盾就補，護盾已滿就加升級值），消耗一顆。 */
    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        ACTIVE_PHASE3_LEFT.remove(entity.getUUID());
        clearSpeedPenalty(entity);
        if (!level.isClientSide && entity instanceof ServerPlayer p) {
            double missing = EvoShieldSystem.totalMissingShield(p);
            boolean used = false;
            if (missing > 1e-4) {
                double amount = large ? missing : Math.min(missing, SMALL_HEAL);
                used = EvoShieldSystem.chargeByBattery(p, amount) > 0;
            } else if (canUpgrade(p)) {
                EvoShieldSystem.accumulateEvoDamage(p, large ? LARGE_UPGRADE : SMALL_UPGRADE);
                p.displayClientMessage(Component.literal(String.format("護甲升級值 +%.0f", large ? LARGE_UPGRADE : SMALL_UPGRADE))
                    .withStyle(ChatFormatting.AQUA), true);
                used = true;
            }
            if (used) {
                level.playSound(null, p.getX(), p.getY() + 1.4, p.getZ(),
                    com.provinggrounds.special.SpecialRegistry.ARMOR_BATTERY_COMPLETE.get(), SoundSource.PLAYERS, 0.72f, 1.0f);
                if (level instanceof ServerLevel sl) burstFromChest(sl, p);
                // 只移除用掉的那一顆，其餘殘量電池保留原電量（不可整個清掉 NBT，否則剩下的會變滿電）
                List<Double> left = readCharges(stack);
                if (!left.isEmpty()) left.remove(0);
                writeCharges(stack, left);
            }
            EvoShieldSystem.syncPlayerArmorState(p, true);
        }
        return stack;
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slotId, boolean isSelected) {
        if (!level.isClientSide && entity instanceof LivingEntity le) {
            if (!le.isUsingItem() || le.getUseItem() != stack) {
                // 保險清速：沒在使用電池就不可殘留 60% 緩速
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
                BATTERY_SLOW_MOD, "pg_battery_slow", -0.40, AttributeModifier.Operation.MULTIPLY_TOTAL));
        }
    }

    public static void clearSpeedPenalty(LivingEntity entity) {
        AttributeInstance attr = entity.getAttribute(Attributes.MOVEMENT_SPEED);
        if (attr != null) attr.removeModifier(BATTERY_SLOW_MOD);
    }

    // ── 視覺：殘量條與懸停電量資訊 ───────────────────────────────────────────

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return false; // 一次用完，沒有殘量
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        return (int) Math.max(1, Math.min(13, Math.round(13.0 * totalCharge(stack) / (MAX_CHARGE * Math.max(1, stack.getCount())))));
    }

    @Override
    public int getBarColor(ItemStack stack) {
        return 0x38D9F5;
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.literal(large
            ? "讀條 5 秒，時間到護盾瞬間補滿；護盾已滿時 +70 升級值"
            : "讀條 3 秒，時間到護盾瞬間補 15；護盾已滿時 +25 升級值").withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.literal("單擊右鍵開始讀條（再按右鍵／數字鍵取消；被打也不會中斷，倒地、飛撲、攀爬才會）").withStyle(ChatFormatting.GRAY));
    }
}
