package com.provinggrounds.core;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.HotbarRules;
import com.provinggrounds.modes.br.ai.AiPlayer;
import com.provinggrounds.network.ArmorShieldSyncPacket;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.registry.PGBlocks;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.ArmorMaterials;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: EvoShieldSystem.java
 * 目的: APEX 式全身進化護甲系統（Evo Shield）。
 *   - 全身制：整套只有一池護盾，存在胸甲的 NBT 上（其他部位只是外觀）。
 *       T1 皮革（白）30，進度 150 升 T2；T2 鐵（藍）45，450 升 T3；T3 鑽石（紫）60，900 升 T4（進度＝累計傷害＋擊倒／扶人各 50＋進化核心 150）；T4 獄髓（紅）75（0.71.7 起各級 +15）
 *   - 任何傷害（子彈、近戰、爆炸、毒圈）都先扣這一池，打穿與 0 護盾直擊皆 1:1 進本體 HP。
 *   - （已取消）護甲不再被動恢復，只能靠電池與修復道具。
 *   - 只管玩家（含 AI 敵人）；倒地中不擋傷害。護甲修復包讓該件護盾上限 +25%、強化版讓該件多擋 1.5% 子彈傷害。
 *   - 僅大逃殺啟用傷害累積進化；非 BR 模式沿用既有固定階護甲與護盾池，不進化。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class EvoShieldSystem {

    public static final String TAG_SHIELD = "pg_evo_shield";
    public static final int PASSIVE_DELAY_TICKS = 8 * 20; // 160 ticks
    public static final double PASSIVE_REGEN_PER_TICK = 3.0 / 20.0; // +3 HP/s
    /** 被動恢復每幾 tick 結算一次（一次補足這段時間的量，避免每 tick 都同步裝備）。 */
    public static final int PASSIVE_REGEN_EVERY = 10;

    /** 部位順序：0=HEAD, 1=CHEST, 2=LEGS, 3=FEET。 */
    public static final EquipmentSlot[] SLOTS = {
        EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };
    /** 部位護盾分攤比例（總和 1.00）：頭 20% / 胸 40% / 腿 28% / 靴 12%。 */
    public static final double[] SLOT_SHARE = { 0.0, 1.0, 0.0, 0.0 };

    /** 進化門檻（累計有效對敵傷害）。 */
    public static final double EVO_T2_THRESHOLD = 150.0;
    public static final double EVO_T3_THRESHOLD = 450.0;
    public static final double EVO_T4_THRESHOLD = 900.0;

    public enum Tier {
        NONE(0, 0, 0, 0, 0, 0xFF666E7A),
        T1(1, 0, 30, 0, 0, 0xFFF2F5F8),   // 白（皮革）
        T2(2, 0, 45, 0, 0, 0xFF2A5CD6),   // 藍（鐵）
        T3(3, 0, 60, 0, 0, 0xFF7B2FC9),  // 紫（鑽石）
        T4(4, 0, 75, 0, 0, 0xFFB01E1E);  // 紅（獄髓）

        public final int level;
        public final double head, chest, legs, feet;
        public final int color;

        Tier(int level, double head, double chest, double legs, double feet, int color) {
            this.level = level;
            this.head = head;
            this.chest = chest;
            this.legs = legs;
            this.feet = feet;
            this.color = color;
        }

        public double maxForSlot(int idx) {
            return switch (idx) {
                case 0 -> head;
                case 1 -> chest;
                case 2 -> legs;
                case 3 -> feet;
                default -> 0;
            };
        }

        public double totalMax() { return head + chest + legs + feet; }

        public Tier next() {
            return switch (this) {
                case NONE -> T1;
                case T1 -> T2;
                case T2 -> T3;
                case T3, T4 -> T4;
            };
        }
    }

    public record SingleHitResult(double absorbed, double hpDamage, boolean brokeSlot) {}

    public record DistributedHitResult(double absorbed, double hpDamage, int brokeMask, int hitMask) {}

    private static final class PlayerState {
        long lastCombatTick = -10000L;
        double evoDamage = 0.0;
        int lastBrokenMask = -1;
        long lastBatteryChargeTick = -100L;
        int hitSlotMask = 0;
        long hitFlashUntilTick = 0L;
        boolean chargingBattery = false;
        int pulse = 0; // 一次性畫面邊框脈衝：1 電池／核心完成、2 升級、4 護盾吃到傷害
        int lastSyncHash = Integer.MIN_VALUE;
        long lastSyncTick = -100L;
    }

    private static final Map<UUID, PlayerState> STATES = new ConcurrentHashMap<>();

    private EvoShieldSystem() {}

    // ── 純邏輯與數值計算（可直接由 JUnit 單元測試驗證）────────────────────────

    public static int slotIndex(@Nullable EquipmentSlot slot) {
        if (slot == null) return -1;
        return switch (slot) {
            case HEAD -> 0;
            case CHEST -> 1;
            case LEGS -> 2;
            case FEET -> 3;
            default -> -1;
        };
    }

    public static Tier tierForMaterial(@Nullable ArmorMaterial material) {
        if (material == null) return Tier.NONE;
        if (material == ArmorMaterials.LEATHER || material == ArmorMaterials.TURTLE) return Tier.T1;
        if (material == ArmorMaterials.IRON || material == ArmorMaterials.CHAIN || material == ArmorMaterials.GOLD) return Tier.T2;
        if (material == ArmorMaterials.DIAMOND) return Tier.T3;
        if (material == ArmorMaterials.NETHERITE) return Tier.T4;
        return Tier.T1;
    }

    public static Tier tierOf(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof ArmorItem armor)) return Tier.NONE;
        return tierForMaterial(armor.getMaterial());
    }

    @Nullable
    public static Item armorItemFor(Tier tier, EquipmentSlot slot) {
        return switch (tier) {
            case T1 -> switch (slot) {
                case HEAD -> Items.LEATHER_HELMET;
                case CHEST -> Items.LEATHER_CHESTPLATE;
                case LEGS -> Items.LEATHER_LEGGINGS;
                case FEET -> Items.LEATHER_BOOTS;
                default -> null;
            };
            case T2 -> switch (slot) {
                case HEAD -> Items.IRON_HELMET;
                case CHEST -> Items.IRON_CHESTPLATE;
                case LEGS -> Items.IRON_LEGGINGS;
                case FEET -> Items.IRON_BOOTS;
                default -> null;
            };
            case T3 -> switch (slot) {
                case HEAD -> Items.DIAMOND_HELMET;
                case CHEST -> Items.DIAMOND_CHESTPLATE;
                case LEGS -> Items.DIAMOND_LEGGINGS;
                case FEET -> Items.DIAMOND_BOOTS;
                default -> null;
            };
            case T4 -> switch (slot) {
                case HEAD -> Items.NETHERITE_HELMET;
                case CHEST -> Items.NETHERITE_CHESTPLATE;
                case LEGS -> Items.NETHERITE_LEGGINGS;
                case FEET -> Items.NETHERITE_BOOTS;
                default -> null;
            };
            default -> null;
        };
    }

    public static Tier targetTierForDamage(double cumulativeDamage) {
        if (cumulativeDamage >= EVO_T4_THRESHOLD) return Tier.T4;
        if (cumulativeDamage >= EVO_T3_THRESHOLD) return Tier.T3;
        if (cumulativeDamage >= EVO_T2_THRESHOLD) return Tier.T2;
        return Tier.T1;
    }

    public static double nextThresholdForDamage(double cumulativeDamage) {
        if (cumulativeDamage < EVO_T2_THRESHOLD) return EVO_T2_THRESHOLD;
        if (cumulativeDamage < EVO_T3_THRESHOLD) return EVO_T3_THRESHOLD;
        if (cumulativeDamage < EVO_T4_THRESHOLD) return EVO_T4_THRESHOLD;
        return 0.0;
    }

    public static double currentTierFloor(double cumulativeDamage) {
        if (cumulativeDamage >= EVO_T4_THRESHOLD) return EVO_T4_THRESHOLD;
        if (cumulativeDamage >= EVO_T3_THRESHOLD) return EVO_T3_THRESHOLD;
        if (cumulativeDamage >= EVO_T2_THRESHOLD) return EVO_T2_THRESHOLD;
        return 0.0;
    }

    /** 單部位進化後保留已損缺口並加上階段差額。 */
    public static double evolvedShield(Tier from, Tier to, int slotIdx, double currentShield) {
        return evolvedShield(from.maxForSlot(slotIdx), to.maxForSlot(slotIdx), currentShield);
    }

    private static double evolvedShield(double oldMax, double newMax, double currentShield) {
        if (newMax <= oldMax) return Math.max(0.0, Math.min(newMax, currentShield));
        double damagedGap = Math.max(0.0, oldMax - Math.max(0.0, currentShield));
        return Math.max(0.0, Math.min(newMax, newMax - damagedGap));
    }

    /** [AY-08] 基礎摔落傷害減半倍率（0.5x）。 */
    public static final double FALL_DAMAGE_MULTIPLIER = 0.5;

    /** [AY-08] 計算減半後的對戰摔落傷害。 */
    public static double halveFallDamage(double baseFallDamage) {
        return baseFallDamage > 0.0 ? baseFallDamage * FALL_DAMAGE_MULTIPLIER : 0.0;
    }

    /** 單體攻擊（子彈、近戰、摔落優先扣靴子）計算：只扣 hitSlotIdx，打穿溢傷與 0 護盾 1:1 進 HP。 */
    public static SingleHitResult resolveSingleHit(double[] shields, int hitSlotIdx, double damage) {
        if (damage <= 0) return new SingleHitResult(0, 0, false);
        if (hitSlotIdx < 0 || hitSlotIdx >= 4) return new SingleHitResult(0, damage, false);
        double before = Math.max(0.0, shields[hitSlotIdx]);
        if (before <= 1e-6) {
            shields[hitSlotIdx] = 0.0;
            return new SingleHitResult(0, damage, false);
        }
        double absorbed = Math.min(before, damage);
        double after = before - absorbed;
        if (after <= 1e-6) after = 0.0;
        shields[hitSlotIdx] = after;
        boolean broke = before > 1e-6 && after <= 1e-6;
        return new SingleHitResult(absorbed, damage - absorbed, broke);
    }

    /** 範圍 / 毒圈計算：20% / 40% / 28% / 12% 同時對四部位扣減，不足或已碎者直接轉 HP（不轉嫁他部）。 */
    public static DistributedHitResult resolveDistributedHit(double[] shields, double damage) {
        if (damage <= 0) return new DistributedHitResult(0, 0, 0, 0);
        double totalAbsorbed = 0.0;
        double totalHp = 0.0;
        int brokeMask = 0;
        int hitMask = 0;
        for (int i = 0; i < 4; i++) {
            double share = damage * SLOT_SHARE[i];
            double before = Math.max(0.0, shields[i]);
            if (before <= 1e-6) {
                shields[i] = 0.0;
                totalHp += share;
                continue;
            }
            hitMask |= (1 << i);
            double absorbed = Math.min(before, share);
            double after = before - absorbed;
            if (after <= 1e-6) after = 0.0;
            shields[i] = after;
            totalAbsorbed += absorbed;
            totalHp += (share - absorbed);
            if (after <= 1e-6) brokeMask |= (1 << i);
        }
        return new DistributedHitResult(totalAbsorbed, totalHp, brokeMask, hitMask);
    }

    /** 依嚴格順序 頭 -> 胸 -> 腿 -> 靴 補盾（被動回充與電池共用）；回傳實際消耗/補入的護盾總量。 */
    public static double applyRechargeStrictOrder(double[] shields, double[] maxShields, double budget) {
        if (budget <= 1e-6) return 0.0;
        double remaining = budget;
        double used = 0.0;
        for (int i = 0; i < 4 && remaining > 1e-6; i++) {
            double max = maxShields[i];
            if (max <= 0) continue;
            double cur = Math.max(0.0, shields[i]);
            double gap = max - cur;
            if (gap <= 1e-6) continue;
            double fill = Math.min(gap, remaining);
            double updated = cur + fill;
            if (max - updated <= 1e-6) updated = max;
            shields[i] = updated;
            remaining -= fill;
            used += fill;
        }
        return used;
    }

    // ── ItemStack 護盾存取 ────────────────────────────────────────────────────

    public static double maxShield(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof ArmorItem armor)) return 0.0;
        int idx = slotIndex(armor.getEquipmentSlot());
        if (idx < 0) return 0.0;
        double base = tierForMaterial(armor.getMaterial()).maxForSlot(idx);
        return Math.max(0.0, base * (1.0 + capBonus(stack)) - capLoss(stack, base));
    }

    /** 佔點：死亡累積的護甲耐久上限損耗（NBT，單位＝護盾點數；最多扣到該階一半）。 */
    public static final String CAP_LOSS_TAG = "pg_cap_loss";

    public static double capLoss(ItemStack stack, double base) {
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains(CAP_LOSS_TAG)) return 0.0;
        return Math.max(0.0, Math.min(base / 2.0, tag.getDouble(CAP_LOSS_TAG)));
    }

    public static void setCapLoss(ItemStack stack, double loss) {
        if (stack.isEmpty()) return;
        if (loss <= 1e-6) {
            if (stack.hasTag()) stack.getTag().remove(CAP_LOSS_TAG);
        } else {
            stack.getOrCreateTag().putDouble(CAP_LOSS_TAG, loss);
        }
    }

    /** 護甲修復包：該件護盾上限加成（沒用過 = 0）。 */
    private static double capBonus(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag == null || tag.getInt(com.provinggrounds.special.SpecialUse.DURA_TAG) <= 0) return 0.0;
        try {
            return com.provinggrounds.config.PGConfig.SERVER.special.armorRepairDuraBonus.get();
        } catch (IllegalStateException e) {
            return 0.25; // 設定還沒載入
        }
    }

    /** 強化護甲修復包：打中該部位的子彈傷害要乘上的倍率。 */
    public static double bulletMultiplier(ItemStack piece) {
        CompoundTag tag = piece.getTag();
        if (tag == null || !tag.getBoolean(com.provinggrounds.special.SpecialUse.BULLETPROOF_TAG)) return 1.0;
        try {
            return 1.0 - com.provinggrounds.config.PGConfig.SERVER.special.armorPlusBulletproofBonus.get();
        } catch (IllegalStateException e) {
            return 0.985;
        }
    }

    public static double getShield(ItemStack stack) {
        double max = maxShield(stack);
        if (max <= 0) return 0.0;
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains(TAG_SHIELD)) return max;
        double val = tag.getDouble(TAG_SHIELD);
        if (val <= 1e-6) return 0.0;
        return Math.min(max, val);
    }

    public static void setShield(ItemStack stack, double shield) {
        double max = maxShield(stack);
        if (max <= 0) return;
        double clamped = Math.max(0.0, Math.min(max, shield));
        if (clamped <= 1e-6) clamped = 0.0;
        stack.getOrCreateTag().putDouble(TAG_SHIELD, clamped);
        stack.setDamageValue(0); // 護盾值改由 NBT 管理，絕不讓原版耐久損毀防具
    }

    public static ItemStack initializeArmor(ItemStack stack) {
        double max = maxShield(stack);
        if (max > 0) {
            CompoundTag tag = stack.getOrCreateTag();
            if (!tag.contains(TAG_SHIELD)) tag.putDouble(TAG_SHIELD, max);
            stack.setDamageValue(0);
        }
        return stack;
    }

    /** 給 AI / 換甲判斷分數：未破高階 > 已破高階。 */
    public static double armorScore(ItemStack stack) {
        Tier t = tierOf(stack);
        if (t == Tier.NONE) return 0.0;
        double max = maxShield(stack);
        double cur = getShield(stack);
        double ratio = max > 0 ? cur / max : 0.0;
        if (cur <= 1e-6) {
            // 全碎仍保留階級價值（等待充能），但不如尚有護盾的同階或可用低階
            return t.level * 10.0;
        }
        return t.level * 100.0 + cur + ratio * 10.0;
    }

    /** 玩家是否處於可進行傷害累積進化的大逃殺局內狀態。 */
    public static boolean isEvoModeActive(@Nullable ServerPlayer player) {
        if (player == null) return false;
        BattleRoyaleMode br = BattleRoyaleMode.get();
        return br.isRunning() && br.isAliveParticipant(player.getUUID()) && !br.isDowned(player.getUUID());
    }

    /** 這個 DamageSource 是否應由 APEX 護盾引擎接管（包含子彈、爆炸、燃燒與 [AY-08] 摔落優先扣腳甲；排除虛空與 /kill）。 */
    public static boolean handlesDamage(DamageSource source) {
        if (source == null) return false;
        if (source.is(DamageTypes.FELL_OUT_OF_WORLD) || source.is(DamageTypes.GENERIC_KILL)) return false;
        if (source.is(DamageTypes.OUTSIDE_BORDER)) return false; // 毒圈直接扣真實血量，護盾不擋（防止拉電撐圈）
        return true;
    }

    public static boolean isDistributedDamage(DamageSource source) {
        return source.is(DamageTypes.OUTSIDE_BORDER)
            || source.is(DamageTypeTags.IS_EXPLOSION)
            || source.is(DamageTypes.LAVA)
            || source.is(DamageTypes.IN_FIRE)
            || source.is(DamageTypes.ON_FIRE);
    }

    // ── 戰鬥結算入口（ArmorEvents 呼叫）─────────────────────────────────────

    public static float processHurt(LivingEntity target, DamageSource source, float rawAmount, @Nullable EquipmentSlot hitSlot) {
        if (rawAmount <= 0 || target.level().isClientSide || !(target instanceof ServerPlayer victim)) {
            return rawAmount;
        }
        if (com.provinggrounds.modes.br.BRDowned.isDowned(victim)) return rawAmount; // 倒地中：護盾不擋
        boolean isFall = source.is(DamageTypeTags.IS_FALL);
        double effectiveAmount = isFall ? halveFallDamage(rawAmount) : rawAmount;
        if (effectiveAmount <= 0.0) return 0.0f;

        long now = victim.server.getTickCount();
        PlayerState vs = state(victim.getUUID());
        vs.lastCombatTick = now;

        double[] shields = readWornShields(victim);
        double hpDamage;
        double shieldDealt;
        int brokeMask = 0;
        int hitMask = 0;

        if (!isFall && isDistributedDamage(source)) {
            DistributedHitResult res = resolveDistributedHit(shields, effectiveAmount);
            hpDamage = res.hpDamage();
            shieldDealt = res.absorbed();
            brokeMask = res.brokeMask();
            hitMask = res.hitMask();
        } else {
            int idx = 1; // 全身制：整套護盾存在胸甲上，不分命中部位
            hitMask = (1 << idx);
            SingleHitResult res = resolveSingleHit(shields, idx, effectiveAmount);
            hpDamage = res.hpDamage();
            shieldDealt = res.absorbed();
            if (res.brokeSlot()) brokeMask = (1 << idx);
        }

        writeWornShields(victim, shields);
        if (shieldDealt > 0 && hitMask != 0) {
            vs.hitSlotMask |= hitMask;
            vs.hitFlashUntilTick = now + 5;
            if (!source.is(net.minecraft.world.damagesource.DamageTypes.OUTSIDE_BORDER)) vs.pulse |= 4; // 圈外不亮邊框
        }
        if (brokeMask != 0 && !source.is(net.minecraft.world.damagesource.DamageTypes.OUTSIDE_BORDER)) vs.pulse |= 8; // 8 = 爆甲：整個畫面邊框顯示護甲顏色
        if (isFall && shieldDealt > 0 && brokeMask == 0) {
            playNotify(victim, SoundEvents.SHIELD_BLOCK, 0.45f, 1.35f);
        }

        // 對敵人造成的「有效實質傷害」計入統計與 BR Evo 進化（含打在護盾與尚未溢殺的本體血量）
        double cappedHpDmg = Math.min(hpDamage, victim.getHealth());
        double effectiveDealt = shieldDealt + cappedHpDmg;
        Entity attackerEntity = source.getEntity();
        ServerPlayer attacker = attackerEntity instanceof ServerPlayer sp && sp != victim ? sp : null;
        if (attacker != null && effectiveDealt > 0) {
            onEffectiveEnemyDamage(attacker, victim, shieldDealt, effectiveDealt, now);
        }

        // 四部位碎甲音效（打穿最後一擊且敵人將立刻被擊殺時，不重疊過響）
        boolean lethalSoon = victim.getHealth() - hpDamage <= 0.01f;
        playHitSounds(victim, attacker, source, isFall, shieldDealt, hpDamage, brokeMask != 0 && !lethalSoon);

        syncPlayerArmorState(victim, true);
        if (hpDamage > 1e-4) return (float) hpDamage;
        if (shieldDealt > 0) onFullyAbsorbed(victim, source, (float) shieldDealt);
        return 0.0f;
    }

    /** 傷害全被護盾吃掉時不會有扣血事件：補通知「受傷就要中斷讀條」的系統與 AI。 */
    private static void onFullyAbsorbed(ServerPlayer victim, DamageSource source, float amount) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        if (br.isRunning()) br.interruptOnHit(victim);
        if (victim instanceof AiPlayer ai) com.provinggrounds.modes.br.ai.AiManager.shieldHit(ai, source, amount);
    }

    private static void onEffectiveEnemyDamage(ServerPlayer attacker, ServerPlayer victim, double shieldDealt, double effectiveDealt, long now) {
        if (TeamManager.get().isSameTeam(attacker, victim)) return;
        BattleRoyaleMode br = BattleRoyaleMode.get();
        if (br.isRunning() && br.isAliveParticipant(victim.getUUID()) && br.isParticipant(attacker.getUUID())) {
            br.recordShieldOrTotalDamage(victim, attacker, shieldDealt, effectiveDealt);
            if (isEvoModeActive(attacker)) {
                accumulateEvoDamage(attacker, effectiveDealt);
            }
            return;
        }
        if (com.provinggrounds.modes.arena.ArenaManager.isRunning() && shieldDealt > 0) {
            var mode = com.provinggrounds.modes.arena.ArenaManager.current();
            if (mode != null) mode.recordShieldDamage(victim, attacker, (float) shieldDealt);
        } else if (shieldDealt > 0) {
            com.provinggrounds.events.ModeStatsEvents.addDamage(attacker, victim, (float) shieldDealt); // 迷你死鬥
        }
    }

    /** 擊倒敵人、扶起隊友的進化進度獎勵（0.63.0）。 */
    public static final double KNOCK_REVIVE_PROGRESS = 50.0;

    /** 非傷害來源的進化進度（擊倒、扶人）：只有大逃殺進行中、存活、沒倒地的參賽者才算。 */
    public static void awardProgress(@Nullable ServerPlayer p, double amount) {
        if (p != null && isEvoModeActive(p)) accumulateEvoDamage(p, amount);
    }

    /** 進化核心能不能用：大逃殺進行中、有護甲、身上不是紅甲、進度還沒滿級。 */
    public static boolean coreUsable(ServerPlayer p) {
        return isEvoModeActive(p) && hasAnyArmor(p) && !isMaxEvo(p)
            && tierOf(p.getItemBySlot(EquipmentSlot.CHEST)) != Tier.T4;
    }

    /** 累積攻擊者的 BR 實質傷害，達門檻瞬間升級低階現存護甲並保留已損缺口＋階段差額。 */
    public static void accumulateEvoDamage(ServerPlayer attacker, double dealt) {
        if (dealt <= 0) return;
        PlayerState ps = state(attacker.getUUID());
        Tier beforeTier = targetTierForDamage(ps.evoDamage);
        ps.evoDamage += dealt;
        Tier target = targetTierForDamage(ps.evoDamage);
        if (target.level <= beforeTier.level) return;

        boolean upgradedAny = false;
        for (int i = 0; i < 4; i++) {
            EquipmentSlot slot = SLOTS[i];
            ItemStack cur = attacker.getItemBySlot(slot);
            if (cur.isEmpty() || !(cur.getItem() instanceof ArmorItem)) continue;
            Tier curTier = tierOf(cur);
            if (curTier == Tier.NONE || curTier.level >= target.level) continue;

            Item nextItem = armorItemFor(target, slot);
            if (nextItem == null) continue;
            ItemStack upgraded = new ItemStack(nextItem);
            if (cur.hasTag()) upgraded.setTag(cur.getTag().copy());
            setShield(upgraded, evolvedShield(maxShield(cur), maxShield(upgraded), getShield(cur)));
            attacker.setItemSlot(slot, upgraded);
            upgradedAny = true;
        }

        if (upgradedAny) {
            state(attacker.getUUID()).pulse |= 2;
            if (target == Tier.T4) com.provinggrounds.achieve.AchEvents.add(attacker.getUUID(), com.provinggrounds.achieve.AchMode.BR, com.provinggrounds.achieve.AchCatalog.RED_ARMOR); // 成就：血色鎧甲
            // 柔和的進化音效（上限 0.65f，不與碎甲 / 擊殺爆音）
            playNotify(attacker, com.provinggrounds.special.SpecialRegistry.ARMOR_EVO_UPGRADE.get(), 0.65f, 0.95f + target.level * 0.05f);
            String label = switch (target) {
                case T2 -> "T2 藍甲";
                case T3 -> "T3 紫甲";
                case T4 -> "T4 紅甲（滿階）";
                default -> "";
            };
            attacker.displayClientMessage(
                Component.literal("✦ 進化護甲升級：" + label).withStyle(switch (target) {
                    case T2 -> ChatFormatting.AQUA;
                    case T3 -> ChatFormatting.LIGHT_PURPLE;
                    case T4 -> ChatFormatting.RED;
                    default -> ChatFormatting.WHITE;
                }), true);
        }
        syncPlayerArmorState(attacker, true);
    }

    /** 依部位播放明確有別的碎甲音：頭 1.15 / 胸 0.85 / 腿 0.98 / 靴 1.08，音量 <= 0.80f。 */
    private static void playBreakAudio(ServerPlayer victim, @Nullable ServerPlayer attacker, int brokeMask) {
        // 若同一次多部位破碎（例如大炸彈），優先取最重要部位避免多聲部爆音
        int primary = (brokeMask & 2) != 0 ? 1 : (brokeMask & 1) != 0 ? 0 : (brokeMask & 4) != 0 ? 2 : 3;
        float pitch = switch (primary) {
            case 0 -> 1.15f; // 頭盔：清脆高音
            case 1 -> 0.85f; // 胸甲：沉重主甲破裂
            case 2 -> 0.98f; // 護腿：中音
            default -> 1.08f; // 靴子：短促中高音
        };
        playNotify(victim, com.provinggrounds.special.SpecialRegistry.ARMOR_SHIELD_BREAK.get(), 0.78f, pitch);
        if (attacker != null && attacker != victim && !(attacker instanceof AiPlayer)) {
            playNotify(attacker, com.provinggrounds.special.SpecialRegistry.ARMOR_SHIELD_BREAK.get(), 0.80f, pitch);
        }
    }

    private static final Map<String, Long> HIT_SOUND_TICK = new ConcurrentHashMap<>();

    private static boolean hitSoundFree(UUID id, int kind, long now) {
        String key = id + ":" + kind;
        Long last = HIT_SOUND_TICK.get(key);
        if (last != null && last == now) return false; // 同一 tick 每人每種只播一次（霰彈、爆炸）
        HIT_SOUND_TICK.put(key, now);
        if (HIT_SOUND_TICK.size() > 512) HIT_SOUND_TICK.values().removeIf(v -> v < now - 40);
        return true;
    }

    /** 受擊音效：護甲、爆甲、血肉各一種；自己被打與打中敵人的聲音不同（只有當事人聽到）。 */
    private static void playHitSounds(ServerPlayer victim, @Nullable ServerPlayer attacker, DamageSource source, boolean isFall,
                                      double shieldDealt, double hpDamage, boolean broke) {
        if (isFall || source.is(net.minecraft.world.damagesource.DamageTypes.OUTSIDE_BORDER)) return;
        if (source.is(net.minecraft.tags.DamageTypeTags.IS_FIRE)) return; // 火燒只聽原版燙傷聲，不播護甲／受擊的金屬聲（0.88.37）
        long now = victim.server.getTickCount();
        boolean realAttacker = attacker != null && attacker != victim && !(attacker instanceof AiPlayer);
        Vec3 from = hurtOrigin(victim, source); // 受傷聲放在攻擊來的方向（原本放在自己身上，聽不出方向）
        float pitch = 0.95f + victim.getRandom().nextFloat() * 0.1f;
        if (broke) {
            if (hitSoundFree(victim.getUUID(), 1, now)) { // 爆甲提示疊三層：模組音效兩份（音量疊加）＋原版盾牌破裂，比一般受擊音明顯很多
                // 0.72.10：音檔重做成高頻脆響（RMS 約 0.4、峰值 0.97），疊兩份就夠；0.72.17 拿掉原版盾牌破裂層（偏低頻）
                playLoud(victim, from, com.provinggrounds.special.SpecialRegistry.ARMOR_BREAK_SELF.get(), 1.0f, pitch);
                playLoud(victim, from, com.provinggrounds.special.SpecialRegistry.ARMOR_BREAK_SELF.get(), 1.0f, pitch * 1.05f);
            }
            if (realAttacker && hitSoundFree(attacker.getUUID(), 2, now)) {
                playLoud(attacker, com.provinggrounds.special.SpecialRegistry.ARMOR_SHIELD_BREAK.get(), 1.0f, pitch);
                playLoud(attacker, com.provinggrounds.special.SpecialRegistry.ARMOR_SHIELD_BREAK.get(), 1.0f, pitch * 1.05f);
            }
        } else if (shieldDealt > 0) {
            // 0.72.17：自己受傷只用一種音效（有沒有護甲都一樣），不再有「護甲受擊」那個音；打中敵人護甲的命中音保留
            if (hitSoundFree(victim.getUUID(), 5, now)) playLoud(victim, from, com.provinggrounds.special.SpecialRegistry.BODY_HIT_SELF.get(), 0.9f, pitch);
            if (realAttacker && hitSoundFree(attacker.getUUID(), 4, now)) playLoud(attacker, com.provinggrounds.special.SpecialRegistry.ARMOR_HIT_ENEMY.get(), 0.65f, pitch);
        }
        if (hpDamage > 1e-4) {
            if (hitSoundFree(victim.getUUID(), 5, now)) playLoud(victim, from, com.provinggrounds.special.SpecialRegistry.BODY_HIT_SELF.get(), 0.9f, pitch);
            if (realAttacker && hitSoundFree(attacker.getUUID(), 6, now)) playLoud(attacker, com.provinggrounds.special.SpecialRegistry.BODY_HIT_ENEMY.get(), 0.9f, pitch);
        }
    }

    /** 傷害來源方向上、離受害者 2.5 格的點（水平）；沒有來源位置就回傳 null（聲音放在自己身上）。 */
    @Nullable
    private static Vec3 hurtOrigin(ServerPlayer victim, DamageSource source) {
        Vec3 src = source.getSourcePosition();
        if (src == null && source.getEntity() != null) src = source.getEntity().position();
        if (src == null) return null;
        Vec3 d = new Vec3(src.x - victim.getX(), 0, src.z - victim.getZ());
        if (d.lengthSqr() < 1.0e-4) return null;
        d = d.normalize().scale(2.5);
        return new Vec3(victim.getX() + d.x, victim.getY() + 1.0, victim.getZ() + d.z);
    }

    /** 和 playNotify 相同，但音量上限 1.0（自己爆甲要最響）。 */
    private static void playLoud(ServerPlayer target, net.minecraft.sounds.SoundEvent sound, float vol, float pitch) {
        playLoud(target, null, sound, vol, pitch);
    }

    /** at 不是 null 就把聲音放在那個點（受傷方向提示）。 */
    private static void playLoud(ServerPlayer target, @Nullable Vec3 at, net.minecraft.sounds.SoundEvent sound, float vol, float pitch) {
        if (target == null || target instanceof AiPlayer || target.connection == null) return;
        double x = at == null ? target.getX() : at.x, y = at == null ? target.getY() + 1.0 : at.y, z = at == null ? target.getZ() : at.z;
        target.connection.send(new ClientboundSoundPacket(
            BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound), SoundSource.PLAYERS,
            x, y, z, Math.min(1.0f, vol), pitch, target.getRandom().nextLong()));
    }

    private static void playNotify(ServerPlayer target, net.minecraft.sounds.SoundEvent sound, float vol, float pitch) {
        if (target == null || target instanceof AiPlayer || target.connection == null) return;
        double clampedVol = Math.min(0.80f, Math.max(0.05f, vol));
        target.connection.send(new ClientboundSoundPacket(
            BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound), SoundSource.PLAYERS,
            target.getX(), target.getY(), target.getZ(), (float) clampedVol, pitch, target.getRandom().nextLong()));
    }

    // ── 被動恢復 + 玩家電池讀條狀態 + 雙端同步 ───────────────────────────────

    // ── 大逃殺護甲單格：整套跟著胸甲、不允許單件（計畫書 49 §6）──────────────

    /** 頭盔、護腿、靴子：每 tick 跟胸甲同階；胸甲脫掉就清空。 */
    @SubscribeEvent
    public static void onPlayerTickMatchSet(TickEvent.PlayerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !(e.player instanceof ServerPlayer p) || !p.isAlive()) return;
        if (!com.provinggrounds.modes.br.HotbarRules.activeBr(p)) return;
        net.minecraft.world.entity.player.Inventory inv = p.getInventory();
        ItemStack chest = inv.armor.get(2);
        Tier t = tierOf(chest);
        boolean changed = false;
        for (EquipmentSlot es : new EquipmentSlot[] { EquipmentSlot.HEAD, EquipmentSlot.LEGS, EquipmentSlot.FEET }) {
            int idx = es == EquipmentSlot.FEET ? 0 : es == EquipmentSlot.LEGS ? 1 : 3;
            ItemStack cur = inv.armor.get(idx);
            if (t == Tier.NONE) {
                if (cur.getItem() instanceof ArmorItem) { inv.armor.set(idx, ItemStack.EMPTY); changed = true; }
                continue;
            }
            if (!cur.isEmpty() && !(cur.getItem() instanceof ArmorItem)) continue; // 南瓜等非護甲不動
            if (tierOf(cur) == t) continue;
            Item it = armorItemFor(t, es);
            if (it == null) continue;
            inv.armor.set(idx, initializeArmor(new ItemStack(it)));
            changed = true;
        }
        if (p.tickCount % 10 == 0) purgeLoosePieces(p);
        if (changed) syncPlayerArmorState(p, true);
    }

    private static boolean loose(ItemStack s) {
        return !s.isEmpty() && s.getItem() instanceof ArmorItem a && a.getEquipmentSlot() != EquipmentSlot.CHEST;
    }

    /** 非胸甲的護甲只允許穿在身上三格；背包、副手、游標、打開中的容器格一律清掉（避免脫下後自動補穿造成複製）。 */
    private static void purgeLoosePieces(ServerPlayer p) {
        net.minecraft.world.entity.player.Inventory inv = p.getInventory();
        for (int i = 0; i < inv.items.size(); i++) if (loose(inv.items.get(i))) inv.items.set(i, ItemStack.EMPTY);
        for (int i = 0; i < inv.offhand.size(); i++) if (loose(inv.offhand.get(i))) inv.offhand.set(i, ItemStack.EMPTY);
        if (loose(p.containerMenu.getCarried())) p.containerMenu.setCarried(ItemStack.EMPTY);
        for (net.minecraft.world.inventory.Slot s : p.containerMenu.slots) {
            if (s.container == inv || !s.hasItem()) continue;
            if (loose(s.getItem())) s.set(ItemStack.EMPTY);
        }
    }

    /** 大逃殺不能丟單件護甲。 */
    @SubscribeEvent
    public static void onTossLoosePiece(net.minecraftforge.event.entity.item.ItemTossEvent e) {
        if (e.getPlayer() instanceof ServerPlayer p && com.provinggrounds.modes.br.HotbarRules.activeBr(p) && loose(e.getEntity().getItem())) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = event.getServer();
        long now = server.getTickCount();
        BattleRoyaleMode br = BattleRoyaleMode.get();

        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!p.isAlive() || p.isSpectator()) continue;
            if (br.isRunning() && br.isProtected(p.getUUID())) continue;

            PlayerState ps = state(p.getUUID());
            boolean safeZone = !br.isRunning() || !br.isOutsideZone(p);
            boolean batteryActive = isChargingBattery(p, now);
            if (!batteryActive) com.provinggrounds.item.ArmorBatteryItem.clearSpeedPenalty(p); // 電池用完、切走都要解除減速
            ps.chargingBattery = batteryActive;

            // 護甲不再隨時間自然恢復，只能靠護甲電池、修復包等道具補充

            if (now >= ps.hitFlashUntilTick) ps.hitSlotMask = 0;

            boolean force = (now - ps.lastSyncTick) >= 10 || ps.lastSyncHash != computeSyncHash(p, ps);
            syncPlayerArmorState(p, force);
        }
    }

    /** 用於護甲電池階段 2 注入護盾，回傳實際注入消耗量。 */
    public static double chargeByBattery(ServerPlayer p, double amount) {
        if (p == null || amount <= 0) return 0.0;
        PlayerState ps = state(p.getUUID());
        ps.lastBatteryChargeTick = p.server.getTickCount();
        ps.chargingBattery = true;
        double used = rechargePlayerStrictOrder(p, amount);
        if (used > 0) syncPlayerArmorState(p, true);
        return used;
    }

    /** 這位玩家的護甲是否已經升到最高階（累積升級值已達 T4 門檻）。 */
    public static boolean isMaxEvo(ServerPlayer p) {
        return targetTierForDamage(state(p.getUUID()).evoDamage).level >= Tier.T4.level;
    }

    public static boolean hasAnyArmor(LivingEntity e) {
        for (EquipmentSlot slot : SLOTS) if (maxShield(e.getItemBySlot(slot)) > 0) return true;
        return false;
    }

    public static double totalMissingShield(LivingEntity p) {
        double miss = 0.0;
        for (EquipmentSlot slot : SLOTS) {
            ItemStack st = p.getItemBySlot(slot);
            double max = maxShield(st);
            if (max > 0) miss += Math.max(0.0, max - getShield(st));
        }
        return miss;
    }

    public static void repairAllFull(ServerPlayer p) {
        for (EquipmentSlot slot : SLOTS) {
            ItemStack st = p.getItemBySlot(slot);
            double max = maxShield(st);
            if (max > 0) setShield(st, max);
        }
        syncPlayerArmorState(p, true);
    }

    public static void equipStarterT1(ServerPlayer p) {
        for (EquipmentSlot slot : SLOTS) {
            Item item = armorItemFor(Tier.T1, slot);
            if (item != null) p.setItemSlot(slot, initializeArmor(new ItemStack(item)));
        }
        PlayerState ps = state(p.getUUID());
        ps.evoDamage = 0.0;
        ps.lastCombatTick = p.server.getTickCount();
        syncPlayerArmorState(p, true);
    }

    /** 離線、AI 移除時清掉記憶體裡的狀態（護盾值本身存在護甲上）。 */
    public static void resetPlayer(UUID id) {
        STATES.remove(id);
        com.provinggrounds.item.ArmorBatteryItem.clearPlayerState(id);
    }

    @SubscribeEvent
    public static void onLogout(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        // 對局中斷線可能會重連：進化進度留著（下一場登機時 equipStarterT1 會歸零）
        if (br.isRunning() && br.isParticipant(event.getEntity().getUUID())) return;
        resetPlayer(event.getEntity().getUUID());
    }

    public static boolean isChargingBattery(ServerPlayer p, long now) {
        ItemStack active = p.getUseItem();
        if (!active.isEmpty() && !(active.getItem() instanceof com.provinggrounds.item.MedicalItem) && (active.getItem() instanceof com.provinggrounds.item.ArmorBatteryItem || active.getItem() instanceof com.provinggrounds.item.EvolutionCoreItem)) return true;
        PlayerState ps = STATES.get(p.getUUID());
        return ps != null && (now - ps.lastBatteryChargeTick) <= 2;
    }

    public static double rechargePlayerStrictOrder(ServerPlayer p, double budget) {
        double[] shields = readWornShields(p);
        double[] max = readMaxShields(p);
        double used = applyRechargeStrictOrder(shields, max, budget);
        if (used > 0) writeWornShields(p, shields);
        return used;
    }

    public static double[] readWornShields(LivingEntity e) {
        double[] s = new double[4];
        for (int i = 0; i < 4; i++) s[i] = getShield(e.getItemBySlot(SLOTS[i]));
        return s;
    }

    public static double[] readMaxShields(LivingEntity e) {
        double[] m = new double[4];
        for (int i = 0; i < 4; i++) m[i] = maxShield(e.getItemBySlot(SLOTS[i]));
        return m;
    }

    private static void writeWornShields(LivingEntity e, double[] shields) {
        for (int i = 0; i < 4; i++) {
            ItemStack stack = e.getItemBySlot(SLOTS[i]);
            if (maxShield(stack) > 0) setShield(stack, shields[i]);
        }
    }

    public static int computeBrokenMask(LivingEntity e) {
        int mask = 0;
        for (int i = 0; i < 4; i++) {
            ItemStack st = e.getItemBySlot(SLOTS[i]);
            if (maxShield(st) > 0 && getShield(st) <= 1e-6) return 0b1111; // 全身制：護盾歸零，整套模型一起消失
        }
        return mask;
    }

    private static int computeSyncHash(ServerPlayer p, PlayerState ps) {
        int h = computeBrokenMask(p) | (ps.hitSlotMask << 4) | (ps.chargingBattery ? 256 : 0);
        h = 31 * h + (int) Math.round(ps.evoDamage);
        for (int i = 0; i < 4; i++) {
            ItemStack st = p.getItemBySlot(SLOTS[i]);
            h = 31 * h + tierOf(st).level;
            h = 31 * h + (int) Math.round(getShield(st) * 10.0);
        }
        return h;
    }

    /** 要求本人畫面亮一次護甲色邊框（1 電池／核心完成）。下一次完整同步時送出並清除。 */
    public static void pulse(ServerPlayer p, int kind) {
        state(p.getUUID()).pulse |= kind;
    }

    public static void syncPlayerArmorState(ServerPlayer p, boolean force) {
        PlayerState ps = state(p.getUUID());
        int brokenMask = computeBrokenMask(p);
        long now = p.server.getTickCount();
        if (brokenMask != ps.lastBrokenMask) {
            ps.lastBrokenMask = brokenMask;
            PGNetwork.sendToAll(ArmorShieldSyncPacket.publicMask(p.getId(), brokenMask, ps.chargingBattery));
        } else if (ps.chargingBattery && (now % 4 == 0)) {
            PGNetwork.sendToAll(ArmorShieldSyncPacket.publicMask(p.getId(), brokenMask, true));
        }

        if (!(p instanceof AiPlayer) && force) {
            ps.lastSyncTick = now;
            ps.lastSyncHash = computeSyncHash(p, ps);
            float[] cur = new float[4];
            float[] max = new float[4];
            int[] tiers = new int[4];
            for (int i = 0; i < 4; i++) {
                ItemStack st = p.getItemBySlot(SLOTS[i]);
                tiers[i] = tierOf(st).level;
                cur[i] = (float) getShield(st);
                max[i] = (float) maxShield(st);
            }
            boolean evoActive = isEvoModeActive(p);
            float nextDmg = evoActive ? (float) nextThresholdForDamage(ps.evoDamage) : 0f;
            float curDmg = evoActive ? (float) ps.evoDamage : 0f;
            PGNetwork.sendTo(p, ArmorShieldSyncPacket.ownerFull(
                p.getId(), brokenMask, ps.chargingBattery, tiers, cur, max, ps.hitSlotMask, curDmg, nextDmg, ps.pulse));
            ps.pulse = 0;
        }
    }

    private static PlayerState state(UUID id) {
        return STATES.computeIfAbsent(id, k -> new PlayerState());
    }
}
