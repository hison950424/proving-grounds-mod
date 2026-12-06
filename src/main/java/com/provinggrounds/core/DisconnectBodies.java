package com.provinggrounds.core;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.arena.ArenaManager;
import com.provinggrounds.special.entity.DecoyEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.ItemStackWithSlot;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 檔案: DisconnectBodies.java
 * 目的: 掉線分身（計畫書 7 D）。玩家比賽中掉線時，在原地留下一個不動、可以被擊殺的分身（DecoyEntity 的 body 模式），
 *   避免「掉線躲死」。只在大逃殺與團隊死鬥／佔點／槍王之王的比賽中產生（迷你死鬥、大廳、訓練場、跑庫塔不產生）。
 *   - 掉線瞬間把狀態存進 SavedData（OfflineState）：分身 UUID、位置、血量、額外生命值、背包與裝備（大逃殺分身被殺時建立墓碑用）、
 *     背包欄、特殊物品欄、是否倒地、掉線時間（伺服器遊戲時間）。同一玩家同時只有一個分身。
 *   - 分身被殺：交給各模式（BattleRoyaleMode.onBodyKilled、ArenaMode.handleBodyDeath）照一般死亡處理（擊殺、擊殺紀錄、墓碑）。
 *     這些入口只用 UUID ＋ OfflineState，不為離線玩家造假的 ServerPlayer。
 *   - 回來：分身還活著 → 分身消失、玩家回到分身的位置與血量繼續；分身已被殺 → 依各模式規則（大逃殺旁觀；團隊模式重生倒數）。
 *   - 超時（disconnect_timeout）：各模式移出比賽（大逃殺視為淘汰，物品放進墓碑）。
 *   - 比賽結束、/pg reset、/pg arena stop：GameManager.reset 呼叫 clearAll，分身與狀態全部清掉。
 *   - 測試：/pg debug body spawn|return|kill <玩家>（模擬掉線：玩家變旁觀、模式把他當成離線）。
 */
public final class DisconnectBodies {

    private DisconnectBodies() {}

    /** 一位離線玩家的狀態。 */
    public static final class OfflineState {
        public UUID owner;
        public String name = "";
        public String mode = "";     // "br" 或 "arena"
        public UUID body;
        public Vec3 pos = Vec3.ZERO;
        public float health, absorption;
        public boolean downed;
        public boolean dead;          // 分身已經被殺（物品已經處理，回來時要清背包）
        public long since;            // 掉線時的伺服器遊戲時間
        public ListTag inventory = new ListTag();
        public CompoundTag backpack = new CompoundTag(), special = new CompoundTag();

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            if (owner != null) t.store("Owner", UUIDUtil.CODEC, owner);
            t.putString("Name", name);
            t.putString("Mode", mode);
            if (body != null) t.store("Body", UUIDUtil.CODEC, body);
            t.putDouble("X", pos.x); t.putDouble("Y", pos.y); t.putDouble("Z", pos.z);
            t.putFloat("Health", health);
            t.putFloat("Absorption", absorption);
            t.putBoolean("Downed", downed);
            t.putBoolean("Dead", dead);
            t.putLong("Since", since);
            t.put("Inventory", inventory);
            t.put("Backpack", backpack);
            t.put("Special", special);
            return t;
        }

        static OfflineState load(CompoundTag t) {
            OfflineState s = new OfflineState();
            s.owner = t.read("Owner", UUIDUtil.CODEC).orElse(new UUID(0L, 0L));
            s.name = t.getStringOr("Name", "");
            s.mode = t.getStringOr("Mode", "");
            s.body = t.read("Body", UUIDUtil.CODEC).orElse(null);
            s.pos = new Vec3(t.getDoubleOr("X", 0.0), t.getDoubleOr("Y", 0.0), t.getDoubleOr("Z", 0.0));
            s.health = t.getFloatOr("Health", 20f);
            s.absorption = t.getFloatOr("Absorption", 0f);
            s.downed = t.getBooleanOr("Downed", false);
            s.dead = t.getBooleanOr("Dead", false);
            s.since = t.getLongOr("Since", 0L);
            s.inventory = t.getListOrEmpty("Inventory");
            s.backpack = t.getCompoundOrEmpty("Backpack");
            s.special = t.getCompoundOrEmpty("Special");
            return s;
        }

        /** 背包與裝備（Inventory 的格子編號 → 物品；0～8 快捷欄、9～35 背包、36～39 防具、40 副手）。 */
        public Map<Integer, ItemStack> items() {
            Map<Integer, ItemStack> out = new HashMap<>();
            var srv = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
            if (srv == null) return out;
            var ops = srv.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            for (int i = 0; i < inventory.size(); i++) {
                CompoundTag t = inventory.getCompoundOrEmpty(i);
                ItemStackWithSlot parsed = ItemStackWithSlot.CODEC.parse(ops, t).result().orElse(null);
                if (parsed == null || parsed.stack().isEmpty()) continue;
                int slot = parsed.slot();
                if (slot >= 100 && slot < 104) slot = 36 + (slot - 100);
                else if (slot == 150) slot = 40;
                out.put(slot, parsed.stack());
            }
            return out;
        }
    }

    // ── 存檔 ────────────────────────────────────────────────────────────────

    public static final class Store extends SavedData {
        private static final String NAME = "provinggrounds_offline";
        private static final SavedDataType<Store> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "offline"),
            Store::new,
            CompoundTag.CODEC.xmap(Store::load, s -> s.save(new CompoundTag())),
            null
        );
        final Map<UUID, OfflineState> states = new HashMap<>();

        static Store load(CompoundTag tag) {
            Store s = new Store();
            ListTag list = tag.getListOrEmpty("States");
            for (int i = 0; i < list.size(); i++) {
                OfflineState st = OfflineState.load(list.getCompoundOrEmpty(i));
                s.states.put(st.owner, st);
            }
            return s;
        }

        public CompoundTag save(CompoundTag tag) {
            ListTag list = new ListTag();
            for (OfflineState st : states.values()) list.add(st.save());
            tag.put("States", list);
            return tag;
        }
    }

    @Nullable private static Store cached;

    private static Store store(MinecraftServer server) {
        if (cached == null) cached = server.overworld().getDataStorage().computeIfAbsent(Store.TYPE);
        return cached;
    }

    /** 伺服器關閉時清掉快取（下次開服重新讀檔）。 */
    public static void onServerStopped() { cached = null; SIMULATED.clear(); }

    @Nullable
    public static OfflineState get(MinecraftServer server, UUID owner) { return store(server).states.get(owner); }

    /** 分身實體還是這位玩家目前的分身嗎（分身每 tick 自己檢查，不是就消失）。 */
    public static boolean isActiveBody(UUID owner, UUID bodyId) {
        MinecraftServer server = GameManager.get().getServer();
        if (server == null) return false;
        OfflineState s = store(server).states.get(owner);
        return s != null && !s.dead && bodyId.equals(s.body);
    }

    // ── 模擬掉線（測試指令）─────────────────────────────────────────────────

    private static final Set<UUID> SIMULATED = new HashSet<>();

    /** 測試用「模擬掉線」中（模式要把他當成不在線上）。 */
    public static boolean isSimulated(UUID id) { return SIMULATED.contains(id); }

    public static void setSimulated(UUID id, boolean on) { if (on) SIMULATED.add(id); else SIMULATED.remove(id); }

    // ── 建立、找、移除 ──────────────────────────────────────────────────────

    /** 掉線（或模擬掉線）：在玩家位置建立分身並存下狀態。mode = "br" 或 "arena"。 */
    public static OfflineState spawn(ServerPlayer p, String mode, boolean downed) {
        MinecraftServer server = p.level().getServer();
        remove(server, p.getUUID()); // 同一玩家同時只有一個分身
        ServerLevel level = p.level();
        DecoyEntity body = DecoyEntity.createBody(level, p, downed);
        OfflineState s = new OfflineState();
        s.owner = p.getUUID();
        s.name = p.getGameProfile().name();
        s.mode = mode;
        s.body = body.getUUID();
        s.pos = p.position();
        s.health = p.getHealth();
        s.absorption = p.getAbsorptionAmount();
        s.downed = downed;
        s.since = level.getGameTime();
        TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, p.registryAccess());
        var invList = out.list("Inventory", ItemStackWithSlot.CODEC);
        for (int i = 0; i <= Inventory.SLOT_OFFHAND; i++) {
            ItemStack stack = p.getInventory().getItem(i);
            if (!stack.isEmpty()) invList.add(new ItemStackWithSlot(i, stack.copy()));
        }
        ItemStack bp = com.provinggrounds.modes.br.Backpack.container(p).getItem(0);
        if (!bp.isEmpty()) out.store("Backpack", ItemStack.CODEC, bp);
        ItemStack sp = com.provinggrounds.special.SpecialSlot.get(p);
        if (!sp.isEmpty()) out.store("Special", ItemStack.CODEC, sp);
        CompoundTag encoded = out.buildResult();
        s.inventory = encoded.getListOrEmpty("Inventory");
        s.backpack = encoded.getCompoundOrEmpty("Backpack");
        s.special = encoded.getCompoundOrEmpty("Special");
        Store st = store(server);
        st.states.put(s.owner, s);
        st.setDirty();
        level.addFreshEntity(body);
        ProvingGroundsMod.LOGGER.info("Disconnect body for {} ({}) at {}", s.name, mode, BlockPos.containing(s.pos).toShortString());
        return s;
    }

    /** 分身實體（在已載入的區塊裡才找得到；沒載入時以 OfflineState 為準）。 */
    @Nullable
    public static DecoyEntity bodyOf(MinecraftServer server, UUID owner) {
        OfflineState s = store(server).states.get(owner);
        if (s == null || s.body == null) return null;
        for (ServerLevel l : server.getAllLevels()) {
            Entity e = l.getEntity(s.body);
            if (e instanceof DecoyEntity d && d.isAlive()) return d;
        }
        return null;
    }

    /** 移除分身與狀態（玩家回來、超時、比賽結束）。回傳移除前的狀態。 */
    @Nullable
    public static OfflineState remove(MinecraftServer server, UUID owner) {
        Store st = store(server);
        DecoyEntity body = bodyOf(server, owner);
        OfflineState s = st.states.remove(owner);
        if (s != null) st.setDirty();
        if (body != null) body.discard();
        return s;
    }

    public static void clearInvulnerability(ServerPlayer p, boolean clearSpawnGrace) {
        p.setPermanentlyInvulnerable(false);
        p.setCamera(p);
        if (!p.isCreative() && !p.isSpectator()) {
            if (p.getAbilities().invulnerable) {
                p.getAbilities().invulnerable = false;
                p.onUpdateAbilities();
            }
            p.setInvulnerableTime(0);
            p.removeEffect(com.provinggrounds.special.SpecialRegistry.ETHEREAL);
        }
    }

    /**
     * 玩家回來：分身還活著 → 回到分身的位置與血量（分身消失）；回傳狀態（null = 沒有分身）。
     * 分身已被殺（dead）→ 清掉背包（物品已經進了墓碑或照模式規則處理），回傳狀態讓模式處理。
     */
    @Nullable
    public static OfflineState restore(ServerPlayer p) {
        MinecraftServer server = p.level().getServer();
        OfflineState s = store(server).states.get(p.getUUID());
        if (s == null) return null;
        DecoyEntity body = bodyOf(server, p.getUUID());
        remove(server, p.getUUID());
        if (s.dead) return s;
        Vec3 at = body != null ? body.position() : s.pos;
        float hp = body != null ? body.getHealth() : s.health;
        float abs = body != null ? body.getAbsorptionAmount() : s.absorption;
        PgServerCompat.teleport(p, p.level(), at.x, at.y, at.z, p.getYRot(), p.getXRot());
        p.setHealth(Math.max(1, Math.min(p.getMaxHealth(), hp)));
        p.setAbsorptionAmount(abs);
        p.fallDistance = 0;
        clearInvulnerability(p, true);
        return s;
    }

    /** 分身被殺（DecoyEntity.die 呼叫）。 */
    public static void onKilled(DecoyEntity body, DamageSource source) {
        MinecraftServer server = body.level().getServer();
        UUID owner = body.owner();
        if (server == null || owner == null) return;
        OfflineState s = store(server).states.get(owner);
        if (s == null || s.dead || !body.getUUID().equals(s.body)) return;
        s.dead = true;
        s.pos = body.position();
        store(server).setDirty();
        ServerPlayer killer = source.getEntity() instanceof ServerPlayer k ? k : null;
        if ("br".equals(s.mode)) BattleRoyaleMode.get().onBodyKilled(s, killer, source);
        else ArenaManager.onBodyKilled(s, killer);
    }

    /** 倒地的分身流血到 0：當作被擊倒的人殺死（沒有擊倒者就是自然死亡）。 */
    public static void bleedOut(DecoyEntity body) {
        MinecraftServer server = body.level().getServer();
        if (server == null) return;
        body.hurt(server.overworld().damageSources().genericKill(), Float.MAX_VALUE);
    }

    /** 比賽結束、重置：清掉所有分身與狀態。 */
    public static void clearAll(@Nullable MinecraftServer server) {
        SIMULATED.clear();
        if (server == null) return;
        Store st = store(server);
        for (UUID id : new ArrayList<>(st.states.keySet())) remove(server, id);
        st.states.clear();
        st.setDirty();
    }

    /** 通知同隊（小字）。 */
    public static void notifyTeam(MinecraftServer server, UUID owner, String text) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.getUUID().equals(owner)) continue;
            if (TeamManager.get().isSameTeam(p.getUUID(), owner)) {
                p.sendOverlayMessage(Component.literal(text).withStyle(ChatFormatting.GRAY));
            }
        }
    }

    /** 所有離線狀態（模式檢查超時用）。 */
    public static List<OfflineState> all(MinecraftServer server) {
        return new ArrayList<>(store(server).states.values());
    }
}
