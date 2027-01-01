package com.provinggrounds.special;

import com.provinggrounds.block.CrateBlockEntity;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.SpecialFxPacket;
import com.provinggrounds.network.SpecialUsePacket;
import com.provinggrounds.registry.PGBlocks;
import com.provinggrounds.special.entity.DecoyEntity;
import com.provinggrounds.special.entity.MineEntity;
import com.provinggrounds.special.entity.SpecialProjectile;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ArmorItem;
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
 * 目的: 特殊道具操作的伺服器端處理（計畫書 4 的 B2、AY-09）。玩家按 Q 拿到手上、右鍵施放（SpecialPreviewManager），AI 直接 useNow：
 *   1. 擊退盾穿戴中 → 衝撞；傳送珠飛行中 → 立刻傳送；炸彈包已丟出或正在遙控無人機 → 引爆（「再次按使用鍵」）。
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
        SpecialPreviewManager.resetAll(net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer());
    }

    public static void forgetPearl(SpecialProjectile e) {
        PEARLS.values().removeIf(v -> v == e);
        if (e.getOwner() instanceof ServerPlayer p) PGNetwork.sendTo(p, SpecialFxPacket.of(SpecialFxPacket.PEARL, 0, 0)); // 快捷欄提示收起
    }

    private static void msg(ServerPlayer p, String text) {
        p.displayClientMessage(Component.literal(text).withStyle(ChatFormatting.RED), true);
    }

    /** 可以使用的時機：對局外（大廳）隨時可以用，方便測試；對局中只有存活的參賽者能用（觀戰者不行）。 */
    private static boolean canUseNow(ServerPlayer p) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        if (p.isSpectator()) return false;
        if (!br.isInPlay()) return true;
        return br.isAliveParticipant(p.getUUID()) || (p.isCreative() && p.hasPermissions(2));
    }

    /** 玩家的操作（SpecialUsePacket）。讀條（扶人、祭壇）只有真的使用時才中斷，拿起與收起不影響：扶人時要能掏出急救針。 */
    public static void onAction(ServerPlayer p, byte action) {
        switch (action) {
            case SpecialUsePacket.CANCEL -> SpecialPreviewManager.end(p, false);
            case SpecialUsePacket.CONFIRM -> {
                if (!SpecialPreviewManager.isPreviewing(p)) { SpecialPreviewManager.reject(p); return; }
                BattleRoyaleMode.get().interruptProgress(p);
                if (useNow(p)) SpecialPreviewManager.end(p, true); // 沒用成（例如附近沒有牆）就繼續拿著
            }
            case SpecialUsePacket.KEY, SpecialUsePacket.HOLD -> {
                boolean hold = action == SpecialUsePacket.HOLD;
                if (ReconSpecials.piloting(p)) { // 遙控無人機中：引爆
                    if (hold) SpecialPreviewManager.reject(p);
                    ReconSpecials.detonateDrone(p);
                    return;
                }
                if (KnockbackShield.active(p) || pearlFlying(p) || bombReady(p)) { // 跟進動作：衝撞、傳送、引爆
                    if (hold) SpecialPreviewManager.reject(p);
                    BattleRoyaleMode.get().interruptProgress(p);
                    useNow(p);
                    return;
                }
                String why = blockReason(p);
                SpecialType held = SpecialItem.typeOf(SpecialSlot.get(p));
                if (why != null) {
                    msg(p, why);
                    if (hold) SpecialPreviewManager.reject(p);
                } else if (hold) {
                    if (SpecialPreviewSpec.needsAim(held)) SpecialPreviewManager.start(p, held);
                    else SpecialPreviewManager.reject(p); // 不需要瞄準的道具不走拿起流程
                } else if (held != null && !SpecialPreviewSpec.needsAim(held)) { // 直接使用
                    BattleRoyaleMode.get().interruptProgress(p);
                    com.provinggrounds.compat.GunCompat.cancelGunAction(p);
                    p.stopUsingItem();
                    useNow(p);
                }
            }
            default -> {}
        }
    }

    /** 地雷放置點：面向（水平）前方一格的地面；那格有牆或沒有地面（懸崖）就回 null，高低差 1 格內會貼著地面。 */
    @javax.annotation.Nullable
    public static Vec3 mineSpot(net.minecraft.world.entity.player.Player p) {
        Vec3 dir = Vec3.directionFromRotation(0, p.getYRot());
        Vec3 at = p.position().add(dir.x, 0, dir.z);
        var level = p.level();
        for (int dy : new int[]{0, 1, -1}) {
            BlockPos feet = BlockPos.containing(at.x, p.getY() + dy + 0.01, at.z);
            if (!level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()) continue;           // 站的那格要是空的
            if (!level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty()) continue;
            BlockPos below = feet.below();
            var shape = level.getBlockState(below).getCollisionShape(level, below);
            if (shape.isEmpty()) continue;                                                                // 下面要有地面
            double top = below.getY() + shape.max(net.minecraft.core.Direction.Axis.Y);
            return new Vec3(at.x, top, at.z);
        }
        return null;
    }

    /** 炸彈包已經丟出去：再按一次特殊道具鍵直接引爆，不用拿到手上。 */
    private static boolean bombReady(ServerPlayer p) {
        return AssaultSpecials.bombOf(p) != null && SpecialItem.typeOf(SpecialSlot.get(p)) == SpecialType.BOMB_PACK;
    }

    private static boolean pearlFlying(ServerPlayer p) {
        SpecialProjectile pearl = PEARLS.get(p.getUUID());
        return pearl != null && !pearl.isRemoved();
    }

    /** 槍王之王：這位玩家的隊伍正在特殊道具階段（此階段不看大廳的特殊道具開關）。 */
    private static boolean gkSpecialStage(ServerPlayer p) {
        return com.provinggrounds.modes.arena.ArenaManager.current() instanceof com.provinggrounds.modes.arena.GkMode gk
            && !gk.isEnding() && gk.inSpecialStage(p.getUUID());
    }

    /** 整個特殊道具系統現在能不能用（跟拿哪一種無關）；null = 可以。 */
    @Nullable
    private static String modeBlock(ServerPlayer p) {
        if (!SpecialConfig.enabledSafe() && !DomGear.active(p) && !gkSpecialStage(p)) return "特殊道具模式已關閉"; // 佔點的整場特殊物品、槍王之王的特殊道具階段不受開關影響（計畫書 8）
        return canUseNow(p) ? null : "觀戰中不能使用特殊道具";
    }

    /** 為什麼現在不能拿起或施放特殊道具欄裡的東西（不看冷卻）；null = 可以。 */
    @Nullable
    static String blockReason(ServerPlayer p) {
        String mode = modeBlock(p);
        if (mode != null) return mode;
        ItemStack stack = SpecialSlot.get(p);
        if (SpecialItem.typeOf(stack) == null) return "特殊道具欄是空的";
        if (ActionLock.blocksSpecial(p)) return ActionLock.cloaked(p) ? "隱形中不能使用任何物品" : "現在不能使用特殊道具";
        String why = DomGear.blockReason(p, stack);
        if (why != null) return why;
        return com.provinggrounds.core.DiveLock.locked(p) ? "現在不能使用特殊道具" : null; // 飛撲與窺探中不能使用特殊道具
    }

    /** 立刻使用（玩家右鍵施放、跟進動作；AI 直接呼叫，不用先拿起）。回傳 false = 沒有用掉。 */
    public static boolean useNow(ServerPlayer p) {
        String mode = modeBlock(p);
        if (mode != null) { msg(p, mode); return false; }
        if (KnockbackShield.active(p)) {
            if (ActionLock.blocksSpecial(p)) { msg(p, "現在不能使用"); return false; }
            KnockbackShield.charge(p);
            return true;
        }
        if (pearlFlying(p)) { PEARLS.get(p.getUUID()).warpBelow(); return true; }
        PEARLS.remove(p.getUUID());

        String why = blockReason(p);
        if (why != null) { msg(p, why); return false; }
        ItemStack stack = SpecialSlot.get(p);
        SpecialType type = SpecialItem.typeOf(stack);
        if (SpecialCast.needsCast(type)) return SpecialCast.begin(p, type); // 影響大的道具：先讀條
        long now = p.server.getTickCount();
        Long last = LAST_USE.get(p.getUUID());
        int cooldown = SpecialConfig.get().useCooldownTicks.get();
        if (type == SpecialType.DASH) cooldown = Math.max(cooldown, 10); // 上一次還沒衝完，不要連按把兩次都用掉
        boolean detonating = bombReady(p);
        if (detonating) cooldown = 3; // 丟出去之後要能馬上引爆
        if (last != null && now - last < cooldown) return false;
        keepItem = false;
        consumeAll = false;
        if (!use(p, type)) return false;
        LAST_USE.put(p.getUUID(), now);
        if (DomGear.isGearStack(stack)) { // 佔點：整場的特殊物品用完不刪，依強度進入冷卻（可用多次者全部用完才進冷卻）
            if (!keepItem && !consumeAll && type.maxUses() > 1) {
                int left = usesAfter(type, SpecialItem.usesLeft(stack), detonating);
                if (left > 0) {
                    ItemStack rest = stack.copy();
                    rest.getOrCreateTag().putInt(SpecialItem.USES_TAG, left);
                    SpecialSlot.set(p, rest);
                    DomGear.markPartialUsed(p);
                    p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.5f, 1.6f);
                    return true;
                }
            }
            DomGear.afterUse(p, keepItem);
            p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.5f, 1.6f);
            return true;
        }
        if (!consumeAll && type.maxUses() > 1) { // 計畫書 7 C11：可以用多次，次數存在物品 NBT
            int left = usesAfter(type, SpecialItem.usesLeft(stack), detonating);
            if (left > 0) {
                ItemStack rest = stack.copy();
                rest.getOrCreateTag().putInt(SpecialItem.USES_TAG, left);
                SpecialSlot.container(p).setItem(0, rest);
                keepItem = true;
            }
        }
        if (!keepItem && (type != SpecialType.FIRST_AID_SHOT || !BattleRoyaleMode.get().isSelfReviving(p.getUUID()))) {
            SpecialSlot.clear(p); // 使用後銷毀（急救針自救要讀條完成才消耗）
        }
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.5f, 1.6f);
        return true;
    }

    /** 使用後剩幾次。炸彈包剩偶數次 = 下一步是丟、奇數次 = 下一步是引爆；丟出去的炸彈沒引爆就消失時，重丟不扣次數。 */
    static int usesAfter(SpecialType type, int left, boolean detonating) {
        return type == SpecialType.BOMB_PACK && detonating != (left % 2 == 1) ? left : left - 1;
    }

    /** 這次使用後物品留著（回溯點第一次使用只記錄位置）。 */
    private static boolean keepItem;

    /** 這次使用後整個用掉，不看剩餘次數（鉤索鉤中人）。 */
    private static boolean consumeAll;

    static void consumeWhole() { consumeAll = true; }

    /** 使用一個特殊物品。回傳 false = 沒有用掉（已提示原因）。 */
    private static boolean use(ServerPlayer p, SpecialType type) {
        SpecialConfig s = SpecialConfig.get();
        ServerLevel level = p.serverLevel();
        double glow = s.glowSeconds.get();
        switch (type) {
            case BLIND_ORB -> SpecialWorld.addBlindCloud(p);
            case ADRENALINE -> { // 強心劑（計畫書 7 C10）：自己受 10 傷害（至少留 1 血）、加速
                float dmg = (float) Math.min(s.stimSelfDamage.get(), p.getHealth() + p.getAbsorptionAmount() - 1);
                if (dmg > 0) { p.hurt(level.damageSources().magic(), dmg); p.hurtMarked = false; } // 不會被這次傷害擊退（使用者回饋）
                Engines.effect(p, SpecialRegistry.ADRENALINE.get(), SpecialConfig.ticks(s.adrenalineSeconds), 0);
            }
            case INVIS_CLOAK -> {
                int t = SpecialConfig.ticks(s.cloakSeconds);
                p.stopUsingItem();
                p.closeContainer();
                p.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, t, 0, false, false, true));
                Engines.effect(p, SpecialRegistry.CLOAK.get(), t, 0);
            }
            case SPRING_SHOES -> {
                int usesLeft = SpecialItem.usesLeft(SpecialSlot.get(p));
                double mult = usesLeft >= 2 ? 0.6 : 0.4; // 可用 2 次：第一次 60%、第二次 40%
                Vec3 look = p.getLookAngle();
                double power = s.springPower.get() * mult;
                double lift = 0.3 * mult;
                p.setDeltaMovement(look.x * power, Math.max(lift, look.y * power + lift), look.z * power);
                com.provinggrounds.events.BulletHitEvents.allow(p); // 彈簧鞋：自己的移動
                p.hurtMarked = true;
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
                PGNetwork.sendTo(p, new SpecialFxPacket(SpecialFxPacket.RADAR, (int) r, 0, p.getX(), p.getY(), p.getZ()));
                level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.8f, 1.6f);
            }
            case SNOW_WALL -> SpecialWorld.addSnowTrail(p);
            case KNOCKBACK_SHIELD -> {
                if (!KnockbackShield.equip(p)) return false;
            }
            case WIND_BOMB, GAS_GRENADE, ROOT_ORB, FIRE_DRILL, UPDRAFT, SPRING_PAD ->
                SpecialProjectile.throwFrom(p, type, SpecialPreviewSpec.throwSpeed(type));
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
                Vec3 spot = mineSpot(p); // 0.88.28：放在玩家面前一格
                if (spot == null) { msg(p, "面前一格沒有可以放地雷的地面"); return false; }
                if (arena != null && arena.nearSpawn(spot, 5.0)) { msg(p, "重生點附近不能放地雷"); return false; }
                level.addFreshEntity(MineEntity.create(level, type, p, spot));
                level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.STONE_BUTTON_CLICK_ON, SoundSource.PLAYERS, 0.6f, 0.8f);
            }
            case FLARE_GUN, FAKE_FLARE -> { // 假信號槍：空投看起來完全一樣，落地的是假箱
                var airdrops = BattleRoyaleMode.get().airdrops();
                if (airdrops == null || !BattleRoyaleMode.get().isInPlay()) { msg(p, "現在不能召喚空投"); return false; }
                airdrops.flareDrop(p, type == SpecialType.FAKE_FLARE);
                level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.PLAYERS, 2f, 0.8f);
            }
            case SMOKE_BURST -> SpecialWorld.addSmoke(p);
            case TOTEM -> Totem.give(p);
            case SHIELD_BUBBLE -> Engines.effect(p, SpecialRegistry.SHIELD_BUBBLE.get(), SpecialConfig.ticks(s.bubbleSeconds), 0);
            case SILENT_BOOTS -> Engines.effect(p, SpecialRegistry.SILENT.get(), SpecialConfig.ticks(s.silentSeconds), 0);
            case FIRST_AID_SHOT -> {
                BattleRoyaleMode br = BattleRoyaleMode.get();
                if (br.isDowned(p.getUUID())) {
                    if (!br.startSelfRevive(p)) { msg(p, "已經在自救了"); return false; }
                } else if (!br.instantRevive(p)) {
                    // 計畫書 7 C7：沒倒地、也沒在扶隊友 → 立刻回復 25 血
                    if (p.getHealth() >= p.getMaxHealth()) { msg(p, "血量已經是滿的"); return false; }
                    p.heal(25f);
                    level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.4f, 1.8f);
                }
            }
            case ARMOR_REPAIR, ARMOR_REPAIR_PLUS -> repairArmor(p, type == SpecialType.ARMOR_REPAIR_PLUS);
            case ZONE_SHELTER -> Engines.effect(p, SpecialRegistry.ZONE_SHELTER.get(), SpecialConfig.ticks(s.shelterSeconds), 0);
            case DECOY -> level.addFreshEntity(DecoyEntity.create(level, p));
            // ── 計畫書 6 E 章（邏輯在 NewSpecials） ──
            case BRAINWASH -> NewSpecials.brainwash(p);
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
                if (!NewSpecials.reSkydive(p, type)) return false;
            }
            // ── 批 9：機動、變身類（邏輯在 Plan15Specials、PlanGSpecials） ──
            case PHASE_TUNNEL -> { if (!PlanGSpecials.use(p, type)) return false; }
            case GIANT_FORM, SHRINK_FORM, DASH, GRAPPLE_HOOK -> { if (!Plan15Specials.use(p, type)) return false; }
            // ── 批 14：攻擊、控場類（邏輯在 AssaultSpecials、Tripwires；線圈與絆線節點是 MineEntity） ──
            case STATIC_COIL, FLASH_TRIPWIRE, QUAKE_TRIPWIRE, ROOT_TRIPWIRE -> {
                if (!Engines.inCombat(p) && !p.isCreative()) { msg(p, "只能在對戰中使用"); return false; } // 跟地雷相同
                SpecialProjectile.throwFrom(p, type, SpecialPreviewSpec.throwSpeed(type));
            }
            case STINK_BOMB, DRAGON_BOMB, SLOW_BALL, SONIC_BOMB, QUICK_CEMENT, FREEZE_BOMB, BLACK_HOLE, STRUCTURAL_FOAM, BLAST_BUNKER, ILLEGAL_SHACK, GROUND_PILLAR, ROADWORKS, HOGWARTS_STAIRS, HEDGE_MAZE ->
                SpecialProjectile.throwFrom(p, type, SpecialPreviewSpec.throwSpeed(type));
            case FIRE_WALL, CHICKEN_STRIKE, SNOW_STORM, ACID_RAIN, BOMB_PACK -> { if (!AssaultSpecials.use(p, type)) return false; }
            case FOLD_COVER, SKY_BRIDGE, QUICK_TOWER -> { if (!StructureSpecials.use(p, type)) return false; }
            // ── 批 15：偵測、欺敵、防護類 ──
            case DRONE, XRAY, FAKE_CORPSE, FAKE_SOUND, REFLECT_SHIELD, AIMBOT -> { if (!ReconSpecials.use(p, type)) return false; }
            // ── 批 16：干擾類 ──
            case BIG_HEAD, KEYBOARD_WET, GO_TO_SLEEP, BLIND_SNIPER, HEAVY_GUN, EMPTY_MAG, HIGH_SENSITIVITY, FLOOR_LOOK, SERVER_LAG,
                 SHOELACE, VIEW_SWAP -> { if (!PrankSpecials.use(p, type)) return false; }
            // ── 計畫書 9：新增 17 種特殊道具 ──
            case LOOK_UP_ONE, LOOK_UP_ALL, COCKROACH, DOMAIN_EXPANSION, FRIEND_OR_FOE, PARANOIA,
                 RED_LIGHT, MAGNET_GRENADE, MISFIRE_CURSE, CRUDE_SWAPPER, SPACE_SWAPPER,
                 ICE_SKATES, ICE_SKATES_ALL, HUD_JAMMER, OVERHEAT_CURSE, ETHEREAL, MIMIC -> {
                if (!Plan9Specials.use(p, type)) return false;
            }
        }
        return true;
    }

    private static void scanSound(ServerPlayer p) {
        p.serverLevel().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.PLAYERS, 0.8f, 1.8f);
    }

    /** 修復所有護甲：護盾補滿；普通版護盾上限 +25%（不可疊加）；強化版多擋 1.5% 子彈傷害（不可疊加）。 */
    /** 鳳凰修復包：讀條完成後自己（團隊版再加 3 格內隊友）血量與護盾全滿；沒有永久加成。 */
    private static void repairArmor(ServerPlayer p, boolean plus) {
        phoenixFull(p);
        if (plus) {
            var tm = com.provinggrounds.core.TeamManager.get();
            for (ServerPlayer o : p.serverLevel().players()) {
                if (o == p || !o.isAlive() || o.isSpectator() || o.distanceTo(p) > 3.0) continue;
                if (tm.teamKey(o.getUUID()).equals(tm.teamKey(p.getUUID()))) phoenixFull(o);
            }
        }
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.7f, 1.3f);
    }

    private static void phoenixFull(ServerPlayer o) {
        o.setHealth(o.getMaxHealth());
        com.provinggrounds.core.EvoShieldSystem.repairAllFull(o);
    }

    /** 護甲修復包護盾上限 +25% 標記（不可疊加，物品 NBT）。 */
    public static final String DURA_TAG = "pg_dura_bonus";
    /** 強化護甲修復包抗彈係數 +1.5% 標記（不可疊加，物品 NBT）。 */
    public static final String BULLETPROOF_TAG = "pg_bp_bonus";

    /** 在面前 1 格的地板放假箱（同階真箱的方塊，外觀完全一樣）。 */
    private static boolean placeFakeCrate(ServerPlayer p, SpecialType type) {
        ServerLevel level = p.serverLevel();
        BlockPos pos = fakeCratePos(p);
        if (pos == null) return false;
        Block block = switch (type) {
            case FAKE_CRATE_MID -> PGBlocks.CRATE_MID.get();
            case FAKE_CRATE_HIGH -> PGBlocks.CRATE_HIGH.get();
            default -> PGBlocks.CRATE_LOW.get();
        };
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        if (level.getBlockEntity(pos) instanceof CrateBlockEntity c) c.makeFake(p.getUUID());
        SpecialWorld.rememberFakeCrate(level, pos);
        level.playSound(null, pos, SoundEvents.WOOD_PLACE, SoundSource.BLOCKS, 1f, 1f);
        return true;
    }

    /** 假箱會放在哪一格（面前 1 格，高低差 1 格內）；沒有位置回傳 null。客戶端預覽也用。 */
    @Nullable
    public static BlockPos fakeCratePos(net.minecraft.world.entity.player.Player p) {
        var level = p.level();
        BlockPos base = p.blockPosition().relative(p.getDirection());
        for (int dy : new int[] { 0, 1, -1 }) {
            BlockPos pos = base.above(dy);
            BlockState here = level.getBlockState(pos);
            BlockState below = level.getBlockState(pos.below());
            if ((here.isAir() || here.canBeReplaced()) && !below.getCollisionShape(level, pos.below()).isEmpty()) return pos;
        }
        return null;
    }

    /** 假箱被打開（CrateBlock.use 呼叫）：受傷、發光、震盪，假箱立刻銷毀。放置者與隊友打開也會觸發。 */
    public static void triggerFakeCrate(ServerLevel level, BlockPos pos, ServerPlayer opener, @Nullable UUID ownerId) {
        SpecialConfig s = SpecialConfig.get();
        ServerPlayer owner = ownerId == null ? null : level.getServer().getPlayerList().getPlayer(ownerId);
        var crateBlock = level.getBlockState(pos).getBlock(); // 移除前先看是哪一階的假箱（擊殺圖示用）
        SpecialType crateType = crateBlock == PGBlocks.CRATE_HIGH.get() ? SpecialType.FAKE_CRATE_HIGH
            : crateBlock == PGBlocks.CRATE_MID.get() ? SpecialType.FAKE_CRATE_MID : SpecialType.FAKE_CRATE_LOW;
        level.removeBlock(pos, false);
        SpecialWorld.forgetFakeCrate(level, pos);
        Vec3 c = Vec3.atCenterOf(pos);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.EXPLOSION, c.x, c.y, c.z, 2, 0.3, 0.3, 0.3, 0);
        level.playSound(null, pos, SoundEvents.GENERIC_EXPLODE, SoundSource.BLOCKS, 1f, 1.3f);
        opener.hurt(com.provinggrounds.achieve.AttackDamage.of(owner != null && owner != opener ? level.damageSources().playerAttack(owner) : level.damageSources().magic(), owner, crateType),
            s.fakeCrateDamage.get().floatValue());
        if (s.fakeCrateGlowSeconds.get() > 0) GlowManager.add(opener, GlowManager.Audience.ALL, null, false, s.fakeCrateGlowSeconds.get());
        int con = SpecialConfig.ticks(s.fakeCrateConcussSeconds);
        if (con > 0) Engines.concuss(opener, con);
    }
}
