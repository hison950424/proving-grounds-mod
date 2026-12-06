package com.provinggrounds.special;

import com.provinggrounds.block.CrateBlockEntity;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.core.EvoShieldSystem;
import com.provinggrounds.core.PgServerCompat;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.SpecialFxPacket;
import com.provinggrounds.registry.PGBlocks;
import com.provinggrounds.special.entity.DecoyEntity;
import com.provinggrounds.special.entity.MineEntity;
import com.provinggrounds.special.entity.SpecialProjectile;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: SpecialUse.java
 * 目的: 按下「使用特殊物品」鍵（預設 Q）時，伺服器端的處理（計畫書 4 的 B2）：
 *   1. 擊退盾穿戴中 → 衝撞；傳送珠飛行中 → 立刻傳送（「再次按使用鍵」）。
 *   2. 否則使用特殊物品欄那一格：驗證持有、動作鎖定（ActionLock）、冷卻，成功後物品銷毀。
 *   每個物品只是把參數交給共用引擎（GlowManager、Engines、SpecialWorld、MineEntity…）。
 *   用不了（例如沒有敵人可以偵測）時不消耗，並提示原因。
 */
public final class SpecialUse {

    private static final Map<UUID, Long> LAST_USE = new HashMap<>();
    private static final Map<UUID, SpecialProjectile> PEARLS = new HashMap<>();

    private SpecialUse() {}

    public static void reset() {
        LAST_USE.clear();
        for (SpecialProjectile e : PEARLS.values()) {
            if (e.getOwner() instanceof ServerPlayer p) PGNetwork.sendTo(p, SpecialFxPacket.of(SpecialFxPacket.PEARL, 0, 0));
        }
        PEARLS.clear();
        SpecialPreviewManager.resetAll(net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer());
    }

    public static void forgetPearl(SpecialProjectile e) {
        PEARLS.values().removeIf(v -> v == e);
        if (e.getOwner() instanceof ServerPlayer p) PGNetwork.sendTo(p, SpecialFxPacket.of(SpecialFxPacket.PEARL, 0, 0)); // 快捷欄提示收起
    }

    private static void msg(ServerPlayer p, String text) {
        p.sendOverlayMessage(Component.literal(text).withStyle(ChatFormatting.RED));
    }

    /** 可以使用的時機：對局外（大廳）隨時可以用，方便測試；對局中只有存活的參賽者能用（觀戰者不行）。 */
    private static boolean canUseNow(ServerPlayer p) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        if (p.isSpectator()) return false;
        if (!br.isInPlay()) return true;
        return br.isAliveParticipant(p.getUUID()) || (p.isCreative() && PgServerCompat.hasOp(p));
    }

    public static void onAction(ServerPlayer p, byte action) {
        if (action == com.provinggrounds.network.SpecialUsePacket.ACTION_CANCEL) {
            SpecialPreviewManager.cancelPreview(p, false);
            return;
        }
        if (action == com.provinggrounds.network.SpecialUsePacket.ACTION_PIN_START) {
            SpecialPreviewManager.setPinPulled(p, true);
            return;
        }
        if (action == com.provinggrounds.network.SpecialUsePacket.ACTION_PIN_CANCEL) {
            SpecialPreviewManager.setPinPulled(p, false);
            return;
        }
        if (action == com.provinggrounds.network.SpecialUsePacket.ACTION_CONFIRM) {
            handleKeyOrConfirm(p, true);
            return;
        }
        handleKeyOrConfirm(p, false);
    }

    public static void onKey(ServerPlayer p) {
        handleKeyOrConfirm(p, false);
    }

    private static void handleKeyOrConfirm(ServerPlayer p, boolean confirmPreview) {
        boolean dom = DomGear.active(p); // 佔點的整場特殊物品（計畫書 8）
        if (!SpecialConfig.enabledSafe() && !dom) { msg(p, "特殊道具模式已關閉"); return; }
        if (!canUseNow(p)) { msg(p, "觀戰中不能使用特殊道具"); return; }
        if (com.provinggrounds.core.DiveLock.locked(p)) { msg(p, "現在不能使用特殊道具"); return; } // 計畫書 AN／AO
        if (PlanGSpecials.detonateDrone(p)) return; // 遙控無人偵察機中：特殊道具鍵 = 引爆
        if (KnockbackShield.active(p)) {
            if (ActionLock.blocksSpecial(p)) { msg(p, "現在不能使用"); return; }
            KnockbackShield.charge(p);
            return;
        }
        SpecialProjectile pearl = PEARLS.get(p.getUUID());
        boolean pearlFlying = pearl != null && !pearl.isRemoved();
        if (pearlFlying) {
            SpecialPreviewManager.cancelPreview(p, false);
            pearl.warpBelow();
            return;
        }
        PEARLS.remove(p.getUUID());

        ItemStack stack = SpecialSlot.get(p);
        SpecialType type = SpecialItem.typeOf(stack);
        if (type == null) {
            SpecialPreviewManager.cancelPreview(p, false);
            msg(p, "特殊道具欄是空的");
            return;
        }
        if (ActionLock.blocksSpecial(p)) { msg(p, ActionLock.cloaked(p) ? "隱形中不能使用任何物品" : "現在不能使用特殊道具"); return; }
        String why = DomGear.blockReason(p, stack);
        if (why != null) { msg(p, why); return; }
        long now = p.level().getServer().getTickCount();
        Long last = LAST_USE.get(p.getUUID());
        int cooldown = SpecialConfig.get().useCooldownTicks.get();
        if (type == SpecialType.DASH) cooldown = Math.max(cooldown, 10); // DASH 防連點
        if (type == SpecialType.BOMB_PACK && Plan15Specials.bombOf(p) != null) cooldown = 3; // 引爆不用等冷卻
        if (last != null && now - last < cooldown) return;

        // [AY-09] Q 鍵拿取／再次按 Q 收起（不施放），改由滑鼠右鍵 (ACTION_CONFIRM) 正式施放
        boolean shieldActive = KnockbackShield.active(p);
        boolean droneActive = p.hasEffect(SpecialRegistry.DRONE_CTRL);
        boolean holdingInSpecial = SpecialPreviewManager.serverPreviewType(p.getUUID()) != null;
        if (!confirmPreview) {
            if (holdingInSpecial) {
                SpecialPreviewManager.cancelPreview(p, true);
                return;
            }
            if (SpecialPreviewSpec.canHoldWithUseKey(type, false, shieldActive, droneActive)) {
                SpecialPreviewManager.startPreview(p, type);
                return;
            }
        }

        keepItem = false;
        consumeAll = false;
        boolean detonating = type == SpecialType.BOMB_PACK && Plan15Specials.bombOf(p) != null; // 要在使用前判斷
        if (!use(p, type)) {
            SpecialPreviewManager.setPinPulled(p, false);
            return;
        }
        LAST_USE.put(p.getUUID(), now);
        int returnSlot = SpecialPreviewManager.completeAndConsumeReturnSlot(p);
        if (SpecialPreviewSpec.isNormalHotbarSlot(returnSlot)) {
            p.getInventory().setSelectedSlot(returnSlot);
            p.connection.send(new ClientboundSetHeldSlotPacket(returnSlot));
        }
        com.provinggrounds.core.PendingWheelSwitchManager.tryExecuteReadyFromClient(p);
        if (DomGear.isGearStack(stack)) { // 佔點：整場的特殊物品用完不刪，依強度進入冷卻（可用 2 次者兩次用完才進冷卻）
            if (!keepItem && !consumeAll && type.maxUses() > 1) {
                int left = usesAfter(type, SpecialItem.usesLeft(stack), detonating);
                if (left > 0) {
                    ItemStack rest = stack.copy();
                    com.provinggrounds.data.helper.PgItemDataHelper.setInt(rest, SpecialItem.USES_TAG, left);
                    SpecialSlot.set(p, rest);
                    DomGear.markPartialUsed(p);
                    p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.5f, 0.92f);
                    return;
                }
            }
            DomGear.afterUse(p, keepItem);
            p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.5f, 0.92f);
            return;
        }
        if (!consumeAll && type.maxUses() > 1) { // 計畫書 7 C11：可以用多次，次數存在物品 NBT
            int left = usesAfter(type, SpecialItem.usesLeft(stack), detonating);
            if (left > 0) {
                ItemStack rest = stack.copy();
                com.provinggrounds.data.helper.PgItemDataHelper.setInt(rest, SpecialItem.USES_TAG, left);
                SpecialSlot.container(p).setItem(0, rest);
                keepItem = true;
            }
        }
        if (!keepItem && (type != SpecialType.FIRST_AID_SHOT || !BattleRoyaleMode.get().isSelfReviving(p.getUUID()))) {
            SpecialSlot.clear(p); // 使用後銷毀（急救針自救要讀條完成才消耗）
        }
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.5f, 0.92f);
    }

    /** 這次使用後物品留著（回溯點第一次使用只記錄位置）。 */
    private static boolean keepItem;
    /** 這次使用把整個物品用掉（鉤索鉤中敵人），不管剩幾次。 */
    private static boolean consumeAll;

    static void consumeWhole() { consumeAll = true; }

    /**
     * 這次用完還剩幾次。炸彈包剩偶數次 = 下一步丟、奇數次 = 下一步引爆；
     * 丟出去的炸彈沒引爆就不見了（超時、回合清理）時，重丟不扣次數，兩顆都保證能引爆。
     */
    private static int usesAfter(SpecialType type, int left, boolean detonating) {
        if (type == SpecialType.BOMB_PACK && detonating != (left % 2 == 1)) return left;
        return left - 1;
    }

    /** 使用一個特殊物品。回傳 false = 沒有用掉（已提示原因）。 */
    private static boolean use(ServerPlayer p, SpecialType type) {
        SpecialConfig s = SpecialConfig.get();
        ServerLevel level = p.level();
        double glow = s.glowSeconds.get();
        switch (type) {
            case BLIND_ORB -> SpecialWorld.addBlindCloud(p);
            case ADRENALINE -> { // 強心劑（計畫書 7 C10）：自己受 10 傷害（至少留 1 血）、加速
                float dmg = (float) Math.min(s.stimSelfDamage.get(), p.getHealth() + p.getAbsorptionAmount() - 1);
                if (dmg > 0) { p.hurt(level.damageSources().magic(), dmg); p.needsSync = false; } // 不會被這次傷害擊退（使用者回饋）
                Engines.effect(p, SpecialRegistry.ADRENALINE, SpecialConfig.ticks(s.adrenalineSeconds), 0);
            }
            case INVIS_CLOAK -> {
                int t = SpecialConfig.ticks(s.cloakSeconds);
                p.stopUsingItem();
                p.closeContainer();
                p.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, t, 0, false, false, true));
                Engines.effect(p, SpecialRegistry.CLOAK, t, 0);
            }
            case SPRING_SHOES -> {
                int usesLeft = SpecialItem.usesLeft(SpecialSlot.get(p));
                double mult = usesLeft >= 2 ? 0.6 : 0.4; // 可用 2 次：第一次 60%、第二次 40%
                Vec3 look = p.getLookAngle();
                double power = s.springPower.get() * mult;
                double lift = 0.3 * mult;
                p.setDeltaMovement(look.x * power, Math.max(lift, look.y * power + lift), look.z * power);
                com.provinggrounds.events.BulletHitEvents.allow(p); // 彈簧鞋：自己的移動
                p.needsSync = true;
                p.fallDistance = 0;
                SpecialWorld.noFallFor(p, 100);
                level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.SLIME_JUMP, SoundSource.PLAYERS, 1f, usesLeft >= 2 ? 1.2f : 1.5f);
            }
            // 敵人偵測器（重製）：不發光，HUD 顯示最近敵人的方位／距離 5 秒；爆破系列全場都看得到
            case ENEMY_SCANNER_BASIC -> { ScannerManager.use(p, 1, false); scanSound(p); }
            case ENEMY_SCANNER -> { ScannerManager.use(p, 2, false); scanSound(p); }
            case ENEMY_SCANNER_PLUS -> { ScannerManager.use(p, 3, false); scanSound(p); }
            case BLAST_SCANNER_BASIC -> { ScannerManager.use(p, 1, true); scanSound(p); }
            case BLAST_SCANNER -> { ScannerManager.use(p, 2, true); scanSound(p); }
            case BLAST_SCANNER_PLUS -> { ScannerManager.use(p, 3, true); scanSound(p); }
            case RADAR_PULSE -> {
                double r = s.radarRange.get();
                for (ServerPlayer t : GlowManager.enemies(p)) {
                    if (t.level() == p.level() && t.distanceTo(p) <= r) {
                        GlowManager.add(t, GlowManager.Audience.ONE, p, true, s.radarSeconds.get(), false); // 敵人不會被通知
                    }
                }
                for (net.minecraft.world.entity.LivingEntity v : Targets.around(level, p.position(), r)) {
                    if (v instanceof net.minecraft.world.entity.npc.villager.AbstractVillager) {
                        v.addEffect(new MobEffectInstance(MobEffects.GLOWING, SpecialConfig.ticks(s.radarSeconds), 0, false, false));
                    }
                }
                PGNetwork.sendTo(p, new SpecialFxPacket(SpecialFxPacket.RADAR, (int) r, 0, p.getX(), p.getY(), p.getZ()));
                level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.8f, 1.6f);
            }
            case SNOW_WALL -> SpecialWorld.addSnowTrail(p);
            case KNOCKBACK_SHIELD -> {
                if (!KnockbackShield.equip(p)) return false;
            }
            case WIND_BOMB -> SpecialProjectile.throwFrom(p, SpecialType.WIND_BOMB, 1.4f);
            case GAS_GRENADE -> SpecialProjectile.throwFrom(p, SpecialType.GAS_GRENADE, 1.2f);
            case WARP_PEARL -> {
                PEARLS.put(p.getUUID(), SpecialProjectile.throwFrom(p, SpecialType.WARP_PEARL, s.pearlSpeed.get().floatValue()));
                PGNetwork.sendTo(p, SpecialFxPacket.of(SpecialFxPacket.PEARL, 1, 0)); // 快捷欄提示「再按一次傳送」
            }
            case FAKE_CRATE_LOW, FAKE_CRATE_MID, FAKE_CRATE_HIGH -> {
                if (!placeFakeCrate(p, type)) { msg(p, "前方沒有可以放箱子的地面"); return false; }
            }
            case RECON_MINE, LAND_MINE, FIRE_MINE, SHOCK_MINE -> {
                if (!p.onGround()) { msg(p, "要站在地上才能放地雷"); return false; }
                if (!Engines.inCombat(p) && !p.isCreative()) { msg(p, "只能在對戰中放地雷"); return false; }
                var arena = com.provinggrounds.modes.arena.ArenaManager.current();
                if (arena != null && arena.nearSpawn(p.position(), 5.0)) { msg(p, "重生點附近不能放地雷"); return false; }
                level.addFreshEntity(MineEntity.create(level, type, p, p.position()));
                level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.STONE_BUTTON_CLICK_ON, SoundSource.PLAYERS, 0.6f, 0.8f);
            }
            case FLARE_GUN -> {
                var airdrops = BattleRoyaleMode.get().airdrops();
                if (airdrops == null || !BattleRoyaleMode.get().isInPlay()) { msg(p, "現在不能召喚空投"); return false; }
                airdrops.flareDrop(p);
                level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.PLAYERS, 2f, 0.8f);
            }
            case SMOKE_BURST -> SpecialWorld.addSmoke(p);
            case TOTEM -> Totem.give(p);
            case SHIELD_BUBBLE -> Engines.effect(p, SpecialRegistry.SHIELD_BUBBLE, SpecialConfig.ticks(s.bubbleSeconds), 0);
            case SILENT_BOOTS -> Engines.effect(p, SpecialRegistry.SILENT, SpecialConfig.ticks(s.silentSeconds), 0);
            case FIRST_AID_SHOT -> {
                BattleRoyaleMode br = BattleRoyaleMode.get();
                if (br.isDowned(p.getUUID())) {
                    if (!br.startSelfRevive(p)) { msg(p, "已經在自救了"); return false; }
                } else if (!br.instantRevive(p)) {
                    // 計畫書 7 C7：沒倒地、也沒在扶隊友 → 立刻回復 25 血
                    p.heal(25f);
                    level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.4f, 1.8f);
                }
            }
            case ARMOR_REPAIR, ARMOR_REPAIR_PLUS -> repairArmor(p, type == SpecialType.ARMOR_REPAIR_PLUS);
            case ZONE_SHELTER -> Engines.effect(p, SpecialRegistry.ZONE_SHELTER, SpecialConfig.ticks(s.shelterSeconds), 0);
            case DECOY -> level.addFreshEntity(DecoyEntity.create(level, p));
            // ── 計畫書 6 E 章（邏輯在 NewSpecials） ──
            case BRAINWASH -> NewSpecials.brainwash(p);
            case ROOT_ORB -> SpecialProjectile.throwFrom(p, SpecialType.ROOT_ORB, 1.3f);
            case FIRE_DRILL -> SpecialProjectile.throwFrom(p, SpecialType.FIRE_DRILL, 1.2f);
            case RECALL, RECALL_PLUS -> {
                int r = NewSpecials.recall(p, type);
                if (r < 0) return false;
                keepItem = r == 0;
            }
            case GAMBLER_ROD -> NewSpecials.gamble(p, false);
            case GAMBLER_ROD_PLUS -> NewSpecials.gamble(p, true);
            case THOR_HAMMER -> NewSpecials.thor(p, false);
            case THOR_HAMMER_PLUS -> NewSpecials.thor(p, true);
            case RESKYDIVE, RESKYDIVE_GROUP, RESKYDIVE_TARGET -> {
                if (!BattleRoyaleMode.get().isInPlay()) { msg(p, "跳傘器只能在大逃殺使用"); return false; } // 非大逃殺模式一律禁用
                if (!NewSpecials.reSkydive(p, type)) return false;
            }
            // ── 計畫書 9：新增 17 種特殊道具 ──
            case LOOK_UP_ONE, LOOK_UP_ALL, COCKROACH, DOMAIN_EXPANSION, FRIEND_OR_FOE, PARANOIA,
                 RED_LIGHT, MAGNET_GRENADE, MISFIRE_CURSE, CRUDE_SWAPPER, SPACE_SWAPPER,
                 ICE_SKATES, ICE_SKATES_ALL, HUD_JAMMER, OVERHEAT_CURSE, ETHEREAL, MIMIC -> {
                if (!Plan9Specials.use(p, type)) return false;
            }
            // ── v0.44.0 第七項：15 種全向特殊道具（邏輯在 Plan15Specials） ──
            case STINK_BOMB, DRAGON_BOMB, SLOW_BALL -> SpecialProjectile.throwFrom(p, type, 1.3f);
            case SONIC_BOMB -> SpecialProjectile.throwFrom(p, type, 1.4f);
            case FLASH_TRIPWIRE, QUAKE_TRIPWIRE, ROOT_TRIPWIRE -> SpecialProjectile.throwFrom(p, type, 1.3f);
            case UPDRAFT, QUICK_CEMENT, SPRING_PAD, FREEZE_BOMB, STATIC_COIL -> SpecialProjectile.throwFrom(p, type, 1.3f);
            case BLACK_HOLE -> SpecialProjectile.throwFrom(p, type, 0.275f); // 每秒約 5.5 格
            // ── 計畫書 G：邏輯在 PlanGSpecials ──
            case BIG_HEAD, KEYBOARD_WET, GO_TO_SLEEP, BLIND_SNIPER, HEAVY_GUN, EMPTY_MAG, FAKE_SOUND,
                 FIRE_WALL, PHASE_TUNNEL, REFLECT_SHIELD, FAKE_CORPSE, XRAY, CHICKEN_STRIKE, FAKE_FLARE,
                 VIEW_SWAP, DRONE -> {
                if (!PlanGSpecials.use(p, type)) return false;
            }
            case HIGH_SENSITIVITY, FLOOR_LOOK, GIANT_FORM, SHRINK_FORM, SNOW_STORM, DASH, BOMB_PACK, GRAPPLE_HOOK,
                 AIMBOT, SHOELACE, ACID_RAIN, SERVER_LAG -> {
                if (!Plan15Specials.use(p, type)) return false;
            }
        }
        return true;
    }

    private static void scanSound(ServerPlayer p) {
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.PLAYERS, 0.8f, 1.8f);
    }

    /** 修復所有護甲：普通版增加耐久上限 +25%（不可疊加）；強化版增加抗彈係數 +1.5%（不可疊加）。 */
    private static void repairArmor(ServerPlayer p, boolean plus) {
        for (EquipmentSlot slot : new EquipmentSlot[] { EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET }) {
            ItemStack a = p.getItemBySlot(slot);
            if (!EvoShieldSystem.isArmorStack(a)) continue;
            if (plus) {
                com.provinggrounds.data.helper.PgItemDataHelper.setBoolean(a, BULLETPROOF_TAG, true);
            } else {
                com.provinggrounds.data.helper.PgItemDataHelper.setInt(a, DURA_TAG, 1);
            }
            a.setDamageValue(0);
        }
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ANVIL_USE, SoundSource.PLAYERS, 0.6f, 1.4f);
        com.provinggrounds.core.EvoShieldSystem.repairAllFull(p);
    }

    /** 護甲修復包耐久上限 +25% 標記（不可疊加，物品 NBT）。 */
    public static final String DURA_TAG = "pg_dura_bonus";
    /** 強化護甲修復包抗彈係數 +1.5% 標記（不可疊加，物品 NBT）。 */
    public static final String BULLETPROOF_TAG = "pg_bp_bonus";

    /** 在面前 1 格的地板放假箱（同階真箱的方塊，外觀完全一樣）。 */
    private static boolean placeFakeCrate(ServerPlayer p, SpecialType type) {
        ServerLevel level = p.level();
        Direction face = p.getDirection();
        BlockPos base = p.blockPosition().relative(face);
        Block block = switch (type) {
            case FAKE_CRATE_MID -> PGBlocks.CRATE_MID.get();
            case FAKE_CRATE_HIGH -> PGBlocks.CRATE_HIGH.get();
            default -> PGBlocks.CRATE_LOW.get();
        };
        for (int dy : new int[] { 0, 1, -1 }) {
            BlockPos pos = base.above(dy);
            BlockState here = level.getBlockState(pos);
            BlockState below = level.getBlockState(pos.below());
            if ((here.isAir() || here.canBeReplaced()) && !below.getCollisionShape(level, pos.below()).isEmpty()) {
                level.setBlockAndUpdate(pos, block.defaultBlockState());
                if (level.getBlockEntity(pos) instanceof CrateBlockEntity c) c.makeFake(p.getUUID());
                SpecialWorld.rememberFakeCrate(level, pos);
                level.playSound(null, pos, SoundEvents.WOOD_PLACE, SoundSource.BLOCKS, 1f, 1f);
                return true;
            }
        }
        return false;
    }

    /** 假箱被打開（CrateBlock.use 呼叫）：受傷、發光、震盪，假箱立刻銷毀。放置者與隊友打開也會觸發。 */
    public static void triggerFakeCrate(ServerLevel level, BlockPos pos, ServerPlayer opener, @Nullable UUID ownerId) {
        if (level.getBlockState(pos).is(PGBlocks.CRATE_AIRDROP.get())) { // 信號彈的假空投：噴臭氣與閃光
            PlanGSpecials.fakeAirdropOpened(level, pos, opener, ownerId);
            return;
        }
        SpecialConfig s = SpecialConfig.get();
        ServerPlayer owner = ownerId == null ? null : level.getServer().getPlayerList().getPlayer(ownerId);
        level.removeBlock(pos, false);
        SpecialWorld.forgetFakeCrate(level, pos);
        Vec3 c = Vec3.atCenterOf(pos);
        ZoneFx.burst(level, c, 1.8, ZoneFx.ORANGE, 10);
        level.playSound(null, pos, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 1f, 1.3f);
        opener.hurt(owner != null && owner != opener ? level.damageSources().playerAttack(owner) : level.damageSources().magic(),
            s.fakeCrateDamage.get().floatValue());
        if (s.fakeCrateGlowSeconds.get() > 0) GlowManager.add(opener, GlowManager.Audience.ALL, null, false, s.fakeCrateGlowSeconds.get());
        int con = SpecialConfig.ticks(s.fakeCrateConcussSeconds);
        if (con > 0) Engines.concuss(opener, con);
    }
}
