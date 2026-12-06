package com.provinggrounds.special;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.core.PgServerCompat;
import com.provinggrounds.core.TeamManager;
import com.provinggrounds.events.BulletHitEvents;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.Plan9SyncPacket;
import com.provinggrounds.network.SpecialFxPacket;
import com.provinggrounds.special.entity.SpecialProjectile;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.ARGB;
import net.minecraft.util.Prediction;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import javax.annotation.Nullable;
import java.util.*;

/**
 * 檔案: Plan9Specials.java
 * 目的: 計畫書 9 新增的 17 種特殊道具（伺服器端邏輯與狀態同步）。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class Plan9Specials {

    private static final double RADIUS_20 = 20.0;
    private static final int TICKS_15S = 15 * 20;
    private static final int TICKS_5S = 5 * 20;
    private static final int TICKS_60S = 60 * 20;

    private Plan9Specials() {}

    // ── 強制丟棄標記（「欸幹你手上有蟑螂」繞過 ArenaMode.handleToss） ──
    private static final Set<UUID> FORCED_DROP = new HashSet<>();
    public static boolean isForcedDrop(ServerPlayer p) { return FORCED_DROP.contains(p.getUUID()); }

    /** 這位玩家的特殊道具正被領域展開沒收中。 */
    static boolean holdsSpecial(UUID id) {
        for (Domain d : DOMAINS) {
            SavedGear sg = d.confiscated.get(id);
            if (sg != null && !sg.special.isEmpty()) return true;
        }
        return false;
    }

    // ── 領域展開 ──
    private static final class Domain {
        ServerLevel level;
        Vec3 center;
        double radius;
        int leftTicks;
        final Set<UUID> inside = new HashSet<>();
        /** 沒收的物品：玩家 UUID → 沒收紀錄。 */
        final Map<UUID, SavedGear> confiscated = new HashMap<>();
    }
    private static final class SavedGear {
        final Map<Integer, ItemStack> main = new HashMap<>();
        ItemStack offhand = ItemStack.EMPTY;
        ItemStack special = ItemStack.EMPTY;
    }
    private static final List<Domain> DOMAINS = new ArrayList<>();

    /** 給伺服器端 Entity.collide 碰撞檢查用的領域清單。 */
    public static List<SpecialHooks.DomainBarrier> barriersIn(net.minecraft.world.level.Level level) {
        if (DOMAINS.isEmpty()) return List.of();
        List<SpecialHooks.DomainBarrier> out = new ArrayList<>(DOMAINS.size());
        for (Domain d : DOMAINS) {
            if (d.level == level) out.add(new SpecialHooks.DomainBarrier(d.center.x, d.center.y, d.center.z, d.radius, d.inside));
        }
        return out;
    }

    // ── 123木頭人 ──
    private static final class RedLightGame {
        ServerLevel level;
        @Nullable UUID owner;
        final Set<UUID> targets = new HashSet<>();
        int age;
        final int[] triggerAt; // 兩次隨機開始倒數的 tick
        int checkingRound = -1;
        int checkAtTick = -1;
        final Map<UUID, Vec3> freezePos = new HashMap<>();

        RedLightGame(ServerLevel level, @Nullable UUID owner, Set<UUID> targets, int t1, int t2) {
            this.level = level;
            this.owner = owner;
            this.targets.addAll(targets);
            this.triggerAt = new int[] { t1, t2 };
        }
    }
    private static final List<RedLightGame> RED_LIGHTS = new ArrayList<>();

    // ── 過熱詛咒：記錄每位玩家拿著同一格快捷欄的持續時間 ──
    private static final class HoldTrack { int slot = -1; int ticks = 0; }
    private static final Map<UUID, HoldTrack> OVERHEAT_HOLD = new HashMap<>();

    // ── 擬態：記錄初始位置，移動即解除 ──
    private static final Map<UUID, Vec3> MIMIC_ORIGIN = new HashMap<>();

    // ── 無實體化：追蹤中狀態，結束時避免卡在方塊內 ──
    private static final Set<UUID> ETHEREAL_TRACK = new HashSet<>();

    // ── 同步節流 ──
    private static boolean syncDirty = true;
    private static int lastSyncHash = 0;

    public static void markDirty() { syncDirty = true; }

    private static void msg(ServerPlayer p, String text, ChatFormatting color) {
        p.sendOverlayMessage(Component.literal(text).withStyle(color));
    }

    private static void sendTitle(ServerPlayer p, String title, ChatFormatting tc, String sub, ChatFormatting sc, int stay) {
        p.connection.send(new ClientboundSetTitlesAnimationPacket(2, stay, 5));
        p.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal(sub).withStyle(sc)));
        p.connection.send(new ClientboundSetTitleTextPacket(Component.literal(title).withStyle(tc, ChatFormatting.BOLD)));
    }

    @Nullable
    private static ServerPlayer nearestEnemy(ServerPlayer p, double radius) {
        ServerPlayer best = null;
        double bestDist = radius * radius;
        for (ServerPlayer t : p.level().players()) {
            if (t == p || !t.isAlive() || t.isSpectator()) continue;
            if (TeamManager.get().isSameTeam(p, t)) continue;
            double d = t.distanceToSqr(p);
            if (d <= bestDist) { bestDist = d; best = t; }
        }
        return best;
    }

    // ═════════════════════════════════════════════════════════════════════════
    // 17 種特殊道具入口（SpecialUse 呼叫）
    // ═════════════════════════════════════════════════════════════════════════

    public static boolean use(ServerPlayer p, SpecialType type) {
        return switch (type) {
            case LOOK_UP_ONE -> lookUpOne(p);
            case LOOK_UP_ALL -> lookUpAll(p);
            case COCKROACH -> cockroach(p);
            case DOMAIN_EXPANSION -> domainExpansion(p);
            case FRIEND_OR_FOE -> friendOrFoe(p);
            case PARANOIA -> paranoia(p);
            case RED_LIGHT -> redLight(p);
            case MAGNET_GRENADE -> { SpecialProjectile.throwFrom(p, SpecialType.MAGNET_GRENADE, 1.35f); yield true; }
            case MISFIRE_CURSE -> misfireCurse(p);
            case CRUDE_SWAPPER -> crudeSwapper(p);
            case SPACE_SWAPPER -> spaceSwapper(p);
            case ICE_SKATES -> iceSkates(p, false);
            case ICE_SKATES_ALL -> iceSkates(p, true);
            case HUD_JAMMER -> hudJammer(p);
            case OVERHEAT_CURSE -> overheatCurse(p);
            case ETHEREAL -> ethereal(p);
            case MIMIC -> mimic(p);
            default -> false;
        };
    }

    // 1. 欸你看（計畫書 10：無敵人時也能使用，不提示有沒有人受到效果）
    private static boolean lookUpOne(ServerPlayer p) {
        LivingEntity target = Targets.nearestEnemy(p, RADIUS_20);
        if (target != null) {
            forceLookUp(target);
            Targets.msg(target, "欸你看！", ChatFormatting.YELLOW);
            p.level().playSound(null, target.getX(), target.getY(), target.getZ(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 1f, 1.8f);
        } else {
            p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.6f, 1.8f);
        }
        return true;
    }

    // 2. 欸你們看
    private static boolean lookUpAll(ServerPlayer p) {
        for (LivingEntity t : Targets.around(p.level(), p.position(), RADIUS_20)) {
            forceLookUp(t);
            Targets.msg(t, "欸你們看！", ChatFormatting.YELLOW);
        }
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 1.2f, 1.6f);
        return true;
    }

    private static void forceLookUp(LivingEntity t) {
        t.setXRot(-90f);
        if (t instanceof com.provinggrounds.modes.br.ai.AiPlayer ai) { // AI 沒有客戶端
            ai.forceLookUp();
        } else if (t instanceof ServerPlayer sp) {
            PGNetwork.sendTo(sp, SpecialFxPacket.of(SpecialFxPacket.FORCE_LOOK_UP, 0, 0));
        } else if (t instanceof AbstractVillager v) {
            VillagerEffects.lookUp(v);
        }
    }

    // 3. 欸幹你手上有蟑螂（計畫書 10：無敵人或敵人空手時也可使用，不提示有沒有人受影響）
    private static boolean cockroach(ServerPlayer p) {
        LivingEntity nearest = Targets.nearestEnemy(p, RADIUS_20);
        if (nearest instanceof AbstractVillager v && !v.getMainHandItem().isEmpty()) { // 村民：手上的東西掉在地上
            v.spawnAtLocation((ServerLevel) v.level(), v.getMainHandItem().copy());
            v.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            p.level().playSound(null, v.getX(), v.getY(), v.getZ(), SoundEvents.SILVERFISH_HURT, SoundSource.PLAYERS, 1.2f, 1.5f);
        } else if (nearest instanceof ServerPlayer target && !target.getMainHandItem().isEmpty()) {
            ItemStack copy = target.getMainHandItem().copy();
            target.getInventory().setItem(target.getInventory().getSelectedSlot(), ItemStack.EMPTY);
            FORCED_DROP.add(target.getUUID());
            try {
                ItemEntity dropped = target.drop(copy, true, Prediction.SERVER_ONLY);
                if (dropped != null) dropped.setPickUpDelay(35); // 1.75 秒後才撿得回來
            } finally {
                FORCED_DROP.remove(target.getUUID());
            }
            target.inventoryMenu.broadcastChanges();
            msg(target, "欸幹你手上有蟑螂！！你嚇到把東西丟掉了！", ChatFormatting.RED);
            p.level().playSound(null, target.getX(), target.getY(), target.getZ(), SoundEvents.SILVERFISH_HURT, SoundSource.PLAYERS, 1.2f, 1.5f);
        } else {
            p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.SILVERFISH_HURT, SoundSource.PLAYERS, 0.7f, 1.5f);
        }
        return true;
    }

    // 4. 領域展開:刀戰（計畫書 10：95% 沒抓到訣竅全員沒收除刀外物品，5% 抓到訣竅自己不沒收；使用後銷毀不歸還領域展開本身）
    private static boolean domainExpansion(ServerPlayer p) {
        ServerLevel level = p.level();
        boolean mastered = level.getRandom().nextDouble() < 0.05; // 5% 抓到訣竅
        Domain d = new Domain();
        d.level = level;
        d.center = p.position();
        d.radius = RADIUS_20;
        d.leftTicks = TICKS_15S;
        for (LivingEntity target : Targets.around(level, d.center, d.radius)) {
            d.inside.add(target.getUUID());
            if (!(target instanceof ServerPlayer t)) continue; // 村民關在裡面就好，沒有東西可以沒收
            boolean isCaster = t == p;
            if (mastered && isCaster) {
                sendTitle(t, "領域展開:刀戰", ChatFormatting.GOLD, "你抓到訣竅了！你的物品不會被沒收！", ChatFormatting.YELLOW, 45);
            } else {
                confiscateNonMelee(d, t, isCaster);
                String sub = mastered ? "對方抓到訣竅了！15 秒內你只能用刀" : "但你沒抓到訣竅！15 秒內所有人只能用刀";
                sendTitle(t, "領域展開:刀戰", ChatFormatting.DARK_PURPLE, sub, ChatFormatting.LIGHT_PURPLE, 40);
            }
        }
        DOMAINS.add(d);
        syncDirty = true;
        level.playSound(null, d.center.x, d.center.y, d.center.z, SoundEvents.WITHER_SPAWN, SoundSource.PLAYERS, 1.2f, mastered ? 1.1f : 0.7f);
        return true;
    }

    private static void confiscateNonMelee(Domain d, ServerPlayer p, boolean isCaster) {
        SavedGear sg = new SavedGear();
        Inventory inv = p.getInventory();
        var items = inv.getNonEquipmentItems();
        for (int i = 0; i < items.size(); i++) {
            ItemStack st = items.get(i);
            if (!st.isEmpty() && !st.is(GunCompat.MELEE)) {
                sg.main.put(i, st.copy());
                items.set(i, ItemStack.EMPTY);
            }
        }
        ItemStack off = inv.getItem(Inventory.SLOT_OFFHAND);
        if (!off.isEmpty() && !off.is(GunCompat.MELEE)) {
            sg.offhand = off.copy();
            inv.setItem(Inventory.SLOT_OFFHAND, ItemStack.EMPTY);
        }
        // 施法者特殊道具格裡的「領域展開:刀戰」本身即將消耗銷毀，不能存進歸還清單！
        ItemStack sp = SpecialSlot.get(p);
        if (!isCaster && !sp.isEmpty() && !DomGear.isGearStack(sp)) {
            sg.special = sp.copy();
            SpecialSlot.clear(p);
        }
        d.confiscated.put(p.getUUID(), sg);
        p.getPersistentData().put(SAVED_TAG, toNbt(p.registryAccess(), sg)); // 也存進玩家資料：伺服器當掉、玩家不在線時，下次登入照樣歸還
        p.inventoryMenu.broadcastChanges();
    }

    /** 玩家資料裡的沒收紀錄（存檔用）。 */
    private static final String SAVED_TAG = "pg_domain_saved";

    private static net.minecraft.nbt.CompoundTag toNbt(HolderLookup.Provider reg, SavedGear sg) {
        net.minecraft.nbt.CompoundTag t = new net.minecraft.nbt.CompoundTag();
        net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
        for (Map.Entry<Integer, ItemStack> e : sg.main.entrySet()) {
            net.minecraft.nbt.CompoundTag it = PgServerCompat.saveStack(reg, e.getValue());
            it.putInt("PgSlot", e.getKey());
            list.add(it);
        }
        t.put("main", list);
        if (!sg.offhand.isEmpty()) t.put("off", PgServerCompat.saveStack(reg, sg.offhand));
        if (!sg.special.isEmpty()) t.put("sp", PgServerCompat.saveStack(reg, sg.special));
        return t;
    }

    private static SavedGear fromNbt(HolderLookup.Provider reg, net.minecraft.nbt.CompoundTag t) {
        SavedGear sg = new SavedGear();
        net.minecraft.nbt.ListTag list = t.getListOrEmpty("main");
        for (int i = 0; i < list.size(); i++) {
            net.minecraft.nbt.CompoundTag it = list.getCompoundOrEmpty(i);
            ItemStack s = PgServerCompat.loadStack(reg, it);
            if (!s.isEmpty()) sg.main.put(it.getIntOr("PgSlot", 0), s);
        }
        if (t.contains("off")) sg.offhand = PgServerCompat.loadStack(reg, t.getCompoundOrEmpty("off"));
        if (t.contains("sp")) sg.special = PgServerCompat.loadStack(reg, t.getCompoundOrEmpty("sp"));
        return sg;
    }

    private static void restoreGear(Domain d, UUID id, @Nullable ServerPlayer p) {
        if (p == null) { d.confiscated.remove(id); return; } // 不在線：玩家資料裡還有紀錄，下次登入時歸還
        SavedGear sg = d.confiscated.remove(id);
        if (sg == null) return;
        giveBack(p, sg);
    }

    /** 把沒收的東西還給玩家，並刪掉玩家資料裡的紀錄。 */
    private static void giveBack(ServerPlayer p, SavedGear sg) {
        p.getPersistentData().remove(SAVED_TAG);
        Inventory inv = p.getInventory();
        var items = inv.getNonEquipmentItems();
        for (Map.Entry<Integer, ItemStack> e : sg.main.entrySet()) {
            int slot = e.getKey();
            if (slot >= 0 && slot < items.size() && items.get(slot).isEmpty()) {
                items.set(slot, e.getValue());
            } else if (!inv.add(e.getValue())) {
                PgServerCompat.dropItem(p, e.getValue(), false);
            }
        }
        if (!sg.offhand.isEmpty()) {
            if (inv.getItem(Inventory.SLOT_OFFHAND).isEmpty()) inv.setItem(Inventory.SLOT_OFFHAND, sg.offhand);
            else if (!inv.add(sg.offhand)) PgServerCompat.dropItem(p, sg.offhand, false);
        }
        if (!sg.special.isEmpty()) {
            if (SpecialSlot.get(p).isEmpty()) SpecialSlot.set(p, sg.special);
            else if (!inv.add(sg.special)) PgServerCompat.dropItem(p, sg.special, false);
        }
        p.inventoryMenu.broadcastChanges();
        msg(p, "領域解除，物品已歸還", ChatFormatting.AQUA);
    }

    /** 領域阻擋子彈進出（GunCompat 命中過濾呼叫）。 */
    public static boolean blocksBullet(Entity target, Entity bullet) {
        if (DOMAINS.isEmpty()) return false;
        Entity owner = bullet instanceof Projectile pr ? pr.getOwner() : null;
        for (Domain d : DOMAINS) {
            if (target.level() != d.level) continue;
            boolean targetIn = d.inside.contains(target.getUUID()) || target.position().distanceToSqr(d.center) <= d.radius * d.radius;
            boolean ownerIn = owner != null && (d.inside.contains(owner.getUUID()) || owner.position().distanceToSqr(d.center) <= d.radius * d.radius);
            if (targetIn != ownerIn) return true; // 一內一外：子彈進不去也出不來
        }
        return false;
    }

    // 5. 敵我不分
    private static boolean friendOrFoe(ServerPlayer p) {
        ServerLevel level = p.level();
        for (LivingEntity t : Targets.around(level, p.position(), RADIUS_20)) {
            Engines.effect(t, SpecialRegistry.FRIEND_OR_FOE, TICKS_15S, 0);
            Targets.msg(t, "敵我不分！15 秒內所有人變史蒂夫、隱藏隊友標記、開啟友軍誤傷！", ChatFormatting.LIGHT_PURPLE);
        }
        syncDirty = true;
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ILLUSIONER_MIRROR_MOVE, SoundSource.PLAYERS, 1.2f, 0.9f);
        return true;
    }

    // 6. 被害妄想症
    private static boolean paranoia(ServerPlayer p) {
        ServerLevel level = p.level();
        for (LivingEntity t : Targets.around(level, p.position(), RADIUS_20)) {
            Engines.effect(t, SpecialRegistry.PARANOIA, TICKS_15S, 0);
            Targets.msg(t, "被害妄想症發作！15 秒內出現幻覺受擊與假敵人訊號…", ChatFormatting.DARK_RED);
        }
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.AMBIENT_CAVE.value(), SoundSource.PLAYERS, 1.0f, 0.8f);
        return true;
    }

    // 7. 123木頭人
    private static boolean redLight(ServerPlayer p) {
        ServerLevel level = p.level();
        Set<UUID> targets = new HashSet<>();
        for (LivingEntity t : Targets.around(level, p.position(), RADIUS_20)) {
            targets.add(t.getUUID());
            Targets.msg(t, "123 木頭人開始！15 秒內隨機倒數 3、2、1、0，數到 0 時動就會扣 25 血！", ChatFormatting.GOLD);
        }
        var r = level.getRandom();
        int t1 = 15 + r.nextInt(45);       // 第 1 次倒數在 0.75~3 秒間開始（+3秒到0）
        int t2 = 145 + r.nextInt(55);      // 第 2 次倒數在 7.25~10 秒間開始（+3秒到0，仍在 15 秒內）
        RED_LIGHTS.add(new RedLightGame(level, p.getUUID(), targets, t1, t2));
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.BELL_BLOCK, SoundSource.PLAYERS, 1.2f, 1.0f);
        return true;
    }

    // 8. 磁人手榴彈（由 SpecialProjectile 觸發）
    public static void magnetBurst(ServerLevel level, Vec3 at) {
        double r = 5.0;
        for (LivingEntity t : Targets.around(level, at, r)) {
            BulletHitEvents.allow(t);
            if (t.isPassenger()) t.stopRiding();
            t.teleportTo(at.x, at.y + 0.1, at.z);
            t.setDeltaMovement(Vec3.ZERO);
            t.needsSync = true;
            Targets.msg(t, "被磁人手榴彈吸到中心！", ChatFormatting.AQUA);
        }
        DustParticleOptions dust = new DustParticleOptions(ARGB.colorFromFloat(1f, 0.2f, 0.7f, 1.0f), 1.8f);
        for (int i = 0; i < 40; i++) {
            double a = i * Math.PI * 2 / 40;
        }
        ZoneFx.burst(level, at.add(0, 0.5, 0), r, 0x3AF, 14); // 磁力吸引波
        ZoneFx.ring(level, at, r, 0x3AF, 14);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 1.4f, 1.5f);
    }

    // 9. 走火詛咒
    private static boolean misfireCurse(ServerPlayer p) {
        ServerLevel level = p.level();
        for (LivingEntity t : Targets.around(level, p.position(), RADIUS_20)) {
            Engines.effect(t, SpecialRegistry.MISFIRE, TICKS_15S, 0);
            Targets.msg(t, "中了走火詛咒！15 秒內拿著槍就會強制開火！", ChatFormatting.RED);
        }
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.BLAZE_AMBIENT, SoundSource.PLAYERS, 1.0f, 1.3f);
        return true;
    }

    // 10. 簡陋的空間交換器（計畫書 10：人數不足也可使用，不提示有沒有人）
    private static boolean crudeSwapper(ServerPlayer p) {
        List<LivingEntity> list = Targets.around(p.level(), p.position(), RADIUS_20);
        if (list.size() >= 2) {
            Collections.shuffle(list);
            swapTwo(p.level(), list.get(0), list.get(1));
        } else {
            p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.7f, 1.1f);
        }
        return true;
    }

    private static void swapTwo(ServerLevel level, LivingEntity a, LivingEntity b) {
        Vec3 pa = a.position(), pb = b.position();
        float ya = a.getYRot(), xa = a.getXRot(), yb = b.getYRot(), xb = b.getXRot();
        Targets.teleport(a, pb, yb, xb);
        Targets.teleport(b, pa, ya, xa);
        ZoneFx.burst(level, pa.add(0, 1, 0), 1.2, 0x84F, 12);
        ZoneFx.burst(level, pb.add(0, 1, 0), 1.2, 0x84F, 12);
        level.playSound(null, pb.x, pb.y, pb.z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1f, 1.1f);
        level.playSound(null, pa.x, pa.y, pa.z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1f, 1.1f);
        Targets.msg(a, "空間交換！你和 " + b.getName().getString() + " 互換了位置", ChatFormatting.AQUA);
        Targets.msg(b, "空間交換！你和 " + a.getName().getString() + " 互換了位置", ChatFormatting.AQUA);
    }

    // 11. 空間交換器（計畫書 10：人數不足也可使用，不提示有沒有人）
    private static boolean spaceSwapper(ServerPlayer p) {
        List<LivingEntity> list = Targets.around(p.level(), p.position(), RADIUS_20);
        if (list.size() < 2) {
            p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.7f, 0.9f);
            return true;
        }
        List<Vec3> positions = new ArrayList<>();
        List<float[]> rots = new ArrayList<>();
        for (LivingEntity t : list) {
            positions.add(t.position());
            rots.add(new float[] { t.getYRot(), t.getXRot() });
        }
        // 隨機錯排（保證每個人都換到別人的位置）
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) order.add(i);
        Collections.shuffle(order);
        for (int i = 0; i < list.size(); i++) {
            LivingEntity t = list.get(order.get(i));
            int dst = order.get((i + 1) % list.size());
            Vec3 pos = positions.get(dst);
            float[] rot = rots.get(dst);
            Targets.teleport(t, pos, rot[0], rot[1]);
            ZoneFx.burst(p.level(), pos.add(0, 1, 0), 1.2, 0x84F, 12);
            Targets.msg(t, "全體空間交換！你的位置已隨機調換", ChatFormatting.AQUA);
        }
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1.2f, 0.9f);
        return true;
    }

    // 12 & 13. 溜冰鞋（計畫書 10：滑行線性加速，高速撞牆依速度比例受傷）
    private static final Map<UUID, Long> LAST_SKATE_CRASH = new HashMap<>();

    private static boolean iceSkates(ServerPlayer p, boolean all) {
        ServerLevel level = p.level();
        List<LivingEntity> targets = all ? Targets.around(level, p.position(), RADIUS_20) : List.of(p);
        for (LivingEntity t : targets) {
            Engines.effect(t, SpecialRegistry.ICE_SKATES, TICKS_15S, 0);
            Targets.msg(t, "穿上溜冰鞋！滑行會持續加速，速度太快撞牆會受傷！", ChatFormatting.AQUA);
        }
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.GLASS_STEP, SoundSource.PLAYERS, 1.0f, 1.5f);
        return true;
    }

    /** 溜冰鞋高速撞牆傷害（IceSkateCrashPacket 呼叫）。 */
    public static void onIceSkateCrash(LivingEntity p, float speed) {
        if (!p.isAlive() || p.isSpectator() || !p.hasEffect(SpecialRegistry.ICE_SKATES)
            || !(p.level() instanceof ServerLevel level)) return;
        long now = level.getServer().getTickCount();
        Long last = LAST_SKATE_CRASH.get(p.getUUID());
        if (last != null && now - last < 8) return; // 防單次碰撞連發
        float s = Math.max(0f, Math.min(2.0f, speed));
        if (s < 0.45f) return;
        LAST_SKATE_CRASH.put(p.getUUID(), now);
        float dmg = Math.max(2f, (s - 0.38f) * 38f); // 依撞牆速度線性比例受傷（約 3~45 HP）
        p.hurt(level.damageSources().flyIntoWall(), dmg);
        ZoneFx.burst(level, p.position().add(0, 1, 0), 1.0, ZoneFx.WHITE, 8);
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.PLAYER_BIG_FALL, SoundSource.PLAYERS, 1.0f, 0.85f);
        Targets.msg(p, "滑行過快撞牆！-" + Math.round(dmg) + " HP", ChatFormatting.RED);
    }

    // 14. 顯示干擾器
    private static boolean hudJammer(ServerPlayer p) {
        ServerLevel level = p.level();
        for (LivingEntity t : Targets.around(level, p.position(), RADIUS_20)) {
            Engines.effect(t, SpecialRegistry.HUD_JAM, TICKS_15S, 0);
        }
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 1.0f, 0.5f);
        return true;
    }

    // 15. 過熱詛咒
    private static boolean overheatCurse(ServerPlayer p) {
        ServerLevel level = p.level();
        for (LivingEntity t : Targets.around(level, p.position(), RADIUS_20)) {
            Engines.effect(t, SpecialRegistry.OVERHEAT, TICKS_15S, 0);
            OVERHEAT_HOLD.remove(t.getUUID());
            Targets.msg(t, "中了過熱詛咒！15 秒內持續拿同一格物品超過 3 秒會灼傷並震盪！", ChatFormatting.GOLD);
        }
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.FIRE_AMBIENT, SoundSource.PLAYERS, 1.2f, 0.8f);
        return true;
    }

    // 16. 無實體化
    private static boolean ethereal(ServerPlayer p) {
        Engines.effect(p, SpecialRegistry.ETHEREAL, TICKS_5S, 0);
        ETHEREAL_TRACK.add(p.getUUID());
        syncDirty = true;
        msg(p, "幽靈化！5 秒內無法攻擊也不受傷害，可以穿牆（不限厚度）", ChatFormatting.AQUA);
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.VEX_AMBIENT, SoundSource.PLAYERS, 1.0f, 1.2f);
        return true;
    }

    // 17. 擬態（計畫書 10：自動對準離自己最近的方塊正中心）
    private static boolean mimic(ServerPlayer p) {
        int kind = p.getRandom().nextInt(3); // 0 木箱、1 鐵箱、2 金箱
        double cx = Math.floor(p.getX()) + 0.5;
        double cz = Math.floor(p.getZ()) + 0.5;
        double cy = p.getY();
        if (p.isPassenger()) p.stopRiding();
        PgServerCompat.teleport(p, p.level(), cx, cy, cz, p.getYRot(), p.getXRot());
        p.setDeltaMovement(Vec3.ZERO);
        p.needsSync = true;
        Engines.effect(p, SpecialRegistry.MIMIC, TICKS_60S, kind);
        MIMIC_ORIGIN.put(p.getUUID(), new Vec3(cx, cy, cz));
        syncDirty = true;
        String name = kind == 0 ? "木箱（低階）" : kind == 1 ? "鐵箱（中階）" : "金箱（高階）";
        msg(p, "擬態為 " + name + "！移動或受到傷害會解除（最多 60 秒）", ChatFormatting.GOLD);
        p.level().playSound(null, cx, cy, cz, SoundEvents.WOOD_PLACE, SoundSource.PLAYERS, 1.0f, 1.0f);
        return true;
    }

    // ═════════════════════════════════════════════════════════════════════════
    // 每 tick 更新
    // ═════════════════════════════════════════════════════════════════════════

    public static void tick(MinecraftServer server) {
        tickDomains(server);
        tickRedLights(server);
        tickPlayerStates(server);
        syncClients(server);
    }

    private static void tickDomains(MinecraftServer server) {
        for (Iterator<Domain> it = DOMAINS.iterator(); it.hasNext(); ) {
            Domain d = it.next();
            d.leftTicks--;
            if (d.leftTicks <= 0) {
                for (UUID id : new ArrayList<>(d.confiscated.keySet())) {
                    restoreGear(d, id, server.getPlayerList().getPlayer(id));
                }
                d.level.playSound(null, d.center.x, d.center.y, d.center.z, SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 1.0f, 0.8f);
                it.remove();
                syncDirty = true;
                continue;
            }
            // 備用防穿牆保底（正常移動已由 Entity.collide 像撞到方塊般直接擋停，這裡只在傳送／延遲穿過邊界超過 1 格時修正）
            for (LivingEntity p : Targets.all(d.level)) {
                Vec3 diff = p.position().subtract(d.center);
                double dist = diff.length();
                boolean in = d.inside.contains(p.getUUID());
                if (in && dist > d.radius + 0.6) {
                    Vec3 dir = dist < 1e-4 ? new Vec3(1, 0, 0) : diff.scale(1.0 / dist);
                    Vec3 clamp = d.center.add(dir.scale(d.radius - 0.5));
                    p.teleportTo(clamp.x, clamp.y, clamp.z);
                    p.setDeltaMovement(Vec3.ZERO);
                    p.needsSync = true;
                } else if (!in && dist < d.radius - 0.6) {
                    Vec3 dir = dist < 1e-4 ? new Vec3(1, 0, 0) : diff.scale(1.0 / dist);
                    Vec3 push = d.center.add(dir.scale(d.radius + 0.5));
                    p.teleportTo(push.x, push.y, push.z);
                    p.setDeltaMovement(Vec3.ZERO);
                    p.needsSync = true;
                }
            }
            // 攔截外部射進領域的子彈／投擲物
            AABB box = new AABB(d.center, d.center).inflate(d.radius + 1.0);
            for (Projectile pr : d.level.getEntitiesOfClass(Projectile.class, box)) {
                if (pr instanceof SpecialProjectile) continue;
                Entity owner = pr.getOwner();
                boolean ownerIn = owner != null && d.inside.contains(owner.getUUID());
                boolean projIn = pr.position().distanceToSqr(d.center) <= d.radius * d.radius;
                if (projIn != ownerIn) pr.discard();
            }
        }
    }

    private static void tickRedLights(MinecraftServer server) {
        for (Iterator<RedLightGame> it = RED_LIGHTS.iterator(); it.hasNext(); ) {
            RedLightGame g = it.next();
            g.age++;
            for (int r = 0; r < g.triggerAt.length; r++) {
                int rel = g.age - g.triggerAt[r];
                if (rel == 0 || rel == 20 || rel == 40) {
                    int num = 3 - rel / 20;
                    for (UUID id : g.targets) {
                        ServerPlayer p = server.getPlayerList().getPlayer(id);
                        if (p == null || !p.isAlive() || p.isSpectator()) continue; // 倒數字幕只有玩家看得到
                        sendTitle(p, String.valueOf(num), ChatFormatting.YELLOW, "123 木頭人！數到 0 時不能動", ChatFormatting.WHITE, 18);
                        PgServerCompat.playNotify(p, SoundEvents.NOTE_BLOCK_HAT.value(), SoundSource.MASTER, 1.0f, 1.0f + (3 - num) * 0.25f);
                    }
                } else if (rel == 60) {
                    g.checkingRound = r;
                    g.checkAtTick = g.age + 6; // 6 tick 檢查是否仍在移動
                    g.freezePos.clear();
                    for (UUID id : g.targets) {
                        LivingEntity t = Targets.find(g.level, id);
                        if (t == null || !Targets.valid(t)) continue;
                        g.freezePos.put(id, t.position());
                        if (t instanceof ServerPlayer p) {
                            sendTitle(p, "0！別動！", ChatFormatting.RED, "移動就扣 25 HP", ChatFormatting.GOLD, 16);
                            PgServerCompat.playNotify(p, SoundEvents.NOTE_BLOCK_BELL.value(), SoundSource.MASTER, 1.0f, 0.7f);
                        }
                    }
                }
            }
            if (g.checkAtTick > 0 && g.age == g.checkAtTick) {
                g.checkAtTick = -1;
                ServerPlayer owner = g.owner == null ? null : server.getPlayerList().getPlayer(g.owner);
                for (Map.Entry<UUID, Vec3> e : g.freezePos.entrySet()) {
                    LivingEntity t = Targets.find(g.level, e.getKey());
                    if (t == null || !Targets.valid(t)) continue;
                    if (t.position().distanceToSqr(e.getValue()) > 0.08 * 0.08) {
                        t.hurt(NewSpecials.sourceFor(g.level, owner, t), 25f);
                        if (t instanceof ServerPlayer p) {
                            sendTitle(p, "你動了！-25 HP", ChatFormatting.DARK_RED, "123 木頭人懲罰", ChatFormatting.RED, 25);
                            PgServerCompat.playNotify(p, SoundEvents.ANVIL_LAND, SoundSource.MASTER, 0.8f, 0.8f);
                        }
                    }
                }
                g.freezePos.clear();
            }
            if (g.age >= TICKS_15S + 20) it.remove();
        }
    }

    private static void tickPlayerStates(MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            UUID id = p.getUUID();
            // 過熱詛咒
            if (p.hasEffect(SpecialRegistry.OVERHEAT) && p.isAlive() && !p.isSpectator()) {
                HoldTrack tr = OVERHEAT_HOLD.computeIfAbsent(id, k -> new HoldTrack());
                int sel = p.getInventory().getSelectedSlot();
                ItemStack held = p.getMainHandItem();
                if (sel == tr.slot && !held.isEmpty()) {
                    tr.ticks++;
                    if (tr.ticks >= 60 && (tr.ticks - 60) % 20 == 0) {
                        p.hurt(p.level().damageSources().onFire(), 6f);
                        Engines.concuss(p, 40);
                        ZoneFx.body(p.level(), p, ZoneFx.ORANGE, 14);
                        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.8f, 1.4f);
                        msg(p, "過熱詛咒！手持同一格超過 3 秒，快切換快捷欄！", ChatFormatting.RED);
                    }
                } else {
                    tr.slot = sel;
                    tr.ticks = 0;
                }
            } else {
                OVERHEAT_HOLD.remove(id);
            }

            // 擬態：移動即解除
            if (p.hasEffect(SpecialRegistry.MIMIC)) {
                Vec3 orig = MIMIC_ORIGIN.get(id);
                if (orig != null && p.position().distanceToSqr(orig) > 0.04) {
                    p.removeEffect(SpecialRegistry.MIMIC);
                    MIMIC_ORIGIN.remove(id);
                    syncDirty = true;
                    msg(p, "移動了，擬態已解除", ChatFormatting.GRAY);
                }
            } else if (MIMIC_ORIGIN.remove(id) != null) {
                syncDirty = true;
            }

            // 無實體化結束：若卡在方塊內，推到最近的空位
            if (p.hasEffect(SpecialRegistry.ETHEREAL)) {
                ETHEREAL_TRACK.add(id);
                if (p.tickCount % 4 == 0) {
                    ZoneFx.body(p.level(), p, 0xADF, 6); // 幽靈化的淡藍外殼
                }
            } else if (ETHEREAL_TRACK.remove(id)) {
                syncDirty = true;
                unstuckIfSuffocating(p);
            }
        }
    }

    /** 幽靈化結束時若停在方塊裡：傳送到最近的空曠處（站得下、腳下有方塊）。 */
    private static void unstuckIfSuffocating(ServerPlayer p) {
        ServerLevel lv = p.level();
        if (fits(lv, p.position())) return;
        BlockPos bp = p.blockPosition();
        Vec3 best = null;
        double bestDist = Double.MAX_VALUE;
        for (int r = 1; r <= 48 && (best == null || r * r <= bestDist); r++) { // 由內往外一圈一圈找
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    boolean edge = Math.max(Math.abs(dx), Math.abs(dz)) == r;
                    for (int dy = -4; dy <= 6; dy++) {
                        if (!edge && !(r == 1 && dx == 0 && dz == 0)) continue;
                        BlockPos c = bp.offset(dx, dy, dz);
                        Vec3 at = new Vec3(c.getX() + 0.5, c.getY(), c.getZ() + 0.5);
                        double d = at.distanceToSqr(p.position());
                        if (d >= bestDist || lv.getBlockState(c.below()).getCollisionShape(lv, c.below()).isEmpty() || !fits(lv, at)) continue;
                        best = at;
                        bestDist = d;
                    }
                }
            }
        }
        if (best == null) { // 周圍全是實心：往上找
            for (int up = 1; up < 128 && best == null; up++) if (fits(lv, p.position().add(0, up, 0))) best = p.position().add(0, up, 0);
        }
        if (best != null) {
            p.teleportTo(best.x, best.y, best.z);
            p.fallDistance = 0;
        }
    }

    private static boolean fits(ServerLevel lv, Vec3 at) {
        return lv.noCollision((Entity) null, new AABB(at.x - 0.3, at.y + 0.01, at.z - 0.3, at.x + 0.3, at.y + 1.8, at.z + 0.3));
    }

    private static void syncClients(MinecraftServer server) {
        List<UUID> disguised = new ArrayList<>();
        List<UUID> ethereal = new ArrayList<>();
        Map<UUID, Integer> mimics = new HashMap<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.hasEffect(SpecialRegistry.FRIEND_OR_FOE)) disguised.add(p.getUUID());
            if (p.hasEffect(SpecialRegistry.ETHEREAL)) ethereal.add(p.getUUID());
            MobEffectInstance m = p.getEffect(SpecialRegistry.MIMIC);
            if (m != null) mimics.put(p.getUUID(), m.getAmplifier());
        }
        List<Plan9SyncPacket.DomainInfo> doms = new ArrayList<>();
        for (Domain d : DOMAINS) doms.add(new Plan9SyncPacket.DomainInfo(d.center.x, d.center.y, d.center.z, d.radius, d.leftTicks, new ArrayList<>(d.inside)));
        Map<UUID, Byte> freeDive = NewSpecials.freeSkydiveStates();
        int hash = Objects.hash(disguised, ethereal, mimics, doms.size(), freeDive);
        if (syncDirty || hash != lastSyncHash || (!doms.isEmpty() && server.getTickCount() % 20 == 0)) {
            syncDirty = false;
            lastSyncHash = hash;
            PGNetwork.sendToAll(new Plan9SyncPacket(disguised, ethereal, mimics, doms, freeDive));
        }
    }

    // ═════════════════════════════════════════════════════════════════════════
    // Forge 事件：無實體化無敵、擬態受傷解除、領域無法破壞、斷線／死亡歸還裝備
    // ═════════════════════════════════════════════════════════════════════════

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAttack(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        if (p.hasEffect(SpecialRegistry.ETHEREAL) && !event.getSource().is(DamageTypes.FELL_OUT_OF_WORLD) && !event.getSource().is(DamageTypes.GENERIC_KILL)) {
            event.setCanceled(true); // 無實體化不受傷害
        }
    }

    @SubscribeEvent
    public static void onHurt(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || event.getInflictedDamage() <= 0) return;
        if (p.hasEffect(SpecialRegistry.MIMIC)) {
            p.removeEffect(SpecialRegistry.MIMIC);
            MIMIC_ORIGIN.remove(p.getUUID());
            syncDirty = true;
            msg(p, "受到傷害，擬態已解除！", ChatFormatting.RED);
        }
    }

    @SubscribeEvent
    public static void onBreak(BreakBlockEvent event) {
        if (DOMAINS.isEmpty() || !(event.getLevel() instanceof ServerLevel lv)) return;
        Vec3 pos = Vec3.atCenterOf(event.getPos());
        for (Domain d : DOMAINS) {
            if (d.level == lv && pos.distanceToSqr(d.center) <= (d.radius + 1.5) * (d.radius + 1.5)) {
                event.setCanceled(true);
                return;
            }
        }
    }

    @SubscribeEvent
    public static void onExplosion(ExplosionEvent.Detonate event) {
        if (DOMAINS.isEmpty() || !(event.getLevel() instanceof ServerLevel lv)) return;
        event.getAffectedBlocks().removeIf(bp -> {
            Vec3 pos = Vec3.atCenterOf(bp);
            for (Domain d : DOMAINS) {
                if (d.level == lv && pos.distanceToSqr(d.center) <= (d.radius + 1.5) * (d.radius + 1.5)) return true;
            }
            return false;
        });
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        for (Domain d : DOMAINS) restoreGear(d, p.getUUID(), p);
        MIMIC_ORIGIN.remove(p.getUUID());
        ETHEREAL_TRACK.remove(p.getUUID());
        OVERHEAT_HOLD.remove(p.getUUID());
        syncDirty = true;
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        for (Domain d : DOMAINS) restoreGear(d, p.getUUID(), p);
        MIMIC_ORIGIN.remove(p.getUUID());
        ETHEREAL_TRACK.remove(p.getUUID());
        OVERHEAT_HOLD.remove(p.getUUID());
        syncDirty = true;
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        syncDirty = true;
        // 上次領域沒收的東西還沒還（伺服器當掉、領域結束時不在線）：登入就歸還
        if (event.getEntity() instanceof ServerPlayer p && p.getPersistentData().contains(SAVED_TAG)) {
            for (Domain d : DOMAINS) if (d.confiscated.containsKey(p.getUUID())) return; // 領域還在進行：等它結束再還
            giveBack(p, fromNbt(p.registryAccess(), p.getPersistentData().getCompoundOrEmpty(SAVED_TAG)));
        }
    }

    public static void cleanup(MinecraftServer server) {
        for (Domain d : DOMAINS) {
            for (UUID id : new ArrayList<>(d.confiscated.keySet())) {
                restoreGear(d, id, server.getPlayerList().getPlayer(id));
            }
        }
        DOMAINS.clear();
        RED_LIGHTS.clear();
        OVERHEAT_HOLD.clear();
        MIMIC_ORIGIN.clear();
        ETHEREAL_TRACK.clear();
        FORCED_DROP.clear();
        LAST_SKATE_CRASH.clear();
        syncDirty = true;
        PGNetwork.sendToAll(new Plan9SyncPacket(List.of(), List.of(), Map.of(), List.of(), Map.of()));
    }
}
