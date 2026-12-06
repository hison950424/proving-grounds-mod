package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.client.ClientLobbyData;
import net.minecraft.network.FriendlyByteBuf;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 檔案: LobbyStatePacket.java
 * 目的: 伺服器 → 客戶端。大廳目前狀態（管理員選的設定、分隊方式、隊伍數、強制開始倒數、
 *       每位玩家的隊伍／準備／觀戰）。有變動就廣播給所有人，選單即時更新。
 */
public record LobbyStatePacket(
    boolean inLobby, int mapId, int presetOrdinal, int variantOrdinal,
    int teamModeOrdinal, int teamCount, int countdownSeconds,
    int draftPhase, // 計畫書 10：0 = 一般、1 = 強制選職業、2 = 佔點強制選特殊道具
    boolean special, // 特殊道具模式
    boolean friendlyFire, // 所有模式的友軍誤傷（只影響槍械子彈）
    int blockDamage, // 大逃殺：炸毀方塊（0 關、1 全部、2 只有槍械、3 只有投擲物）
    int matchTime, // 大逃殺：對局時段（0 白天、1 黃昏、2 晚上、3 隨機）
    int weaponModeOrdinal, // 槍械模式（WeaponMode）
    int gameModeOrdinal, // 大廳選的模式（GameManager.GameMode）
    com.provinggrounds.modes.arena.ArenaManager.Settings arena, // 團隊死鬥／佔點／槍王之王設定
    int[] customCircle, // 自訂縮圈：階段數、間隔、速度 × 10、開場等待、最後一圈 %（計畫書 6 D2）
    String arenaMapId, // 團隊模式目前場地 id（ArenaMapRegistry.activeId）
    int rankQueueOrdinal, // 競技模式排位類型（RankSystem.Queue：0 單排、1 雙排、2 三排、3 四排）
    boolean aiEnabled, // AI 敵人總開關
    int aiSquadSize, // 娛樂模式 AI 每隊人數
    List<AiEntry> ais, // 已加入的 AI
    List<Entry> players,
    int aiTier // 計畫書 M：全場 AI 槍法強度（0 弱、1 中、2 強）
) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<LobbyStatePacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "lobby_state"));
    public static final StreamCodec<RegistryFriendlyByteBuf, LobbyStatePacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), LobbyStatePacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    /** 一位 AI；team：0 = 孤狼。 */
    public record AiEntry(UUID id, String name, int team, int tier) {} // tier：-1 跟隨全域，0 弱、1 中、2 強

    /** team：-1 = 未分隊（開局時是孤狼），0 = 孤狼，1… = 隊伍編號。 */
    /** cls：大廳預選的職業（ArenaClass 的順序；團隊死鬥、佔點用）；draftDone：目前強制選擇階段是否已確認。 */
    public record Entry(UUID id, String name, int team, boolean ready, boolean spectator, boolean joinPending, boolean op, int cls, boolean draftDone) {}

    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeBoolean(inLobby);
        buf.writeVarInt(mapId);
        buf.writeVarInt(presetOrdinal);
        buf.writeVarInt(variantOrdinal);
        buf.writeVarInt(teamModeOrdinal);
        buf.writeVarInt(teamCount);
        buf.writeVarInt(countdownSeconds);
        buf.writeVarInt(draftPhase);
        buf.writeBoolean(special);
        buf.writeBoolean(friendlyFire);
        buf.writeVarInt(blockDamage);
        buf.writeVarInt(matchTime);
        buf.writeVarInt(weaponModeOrdinal);
        buf.writeVarInt(gameModeOrdinal);
        buf.writeVarInt(arena.tdmKills());
        buf.writeVarInt(arena.tdmMinutes());
        buf.writeVarInt(arena.domScore());
        buf.writeVarInt(arena.gkMultiplier());
        buf.writeBoolean(arena.downed());
        buf.writeVarIntArray(customCircle);
        buf.writeUtf(arenaMapId, 64);
        buf.writeVarInt(rankQueueOrdinal);
        buf.writeBoolean(aiEnabled);
        buf.writeVarInt(aiSquadSize);
        buf.writeVarInt(ais.size());
        for (AiEntry a : ais) {
            buf.writeUUID(a.id());
            buf.writeUtf(a.name(), 32);

            buf.writeVarInt(a.team());
            buf.writeVarInt(a.tier() + 1);
        }
        buf.writeVarInt(players.size());
        for (Entry e : players) {
            buf.writeUUID(e.id());
            buf.writeUtf(e.name(), 32);
            buf.writeVarInt(e.team());
            byte flags = (byte) ((e.ready() ? 1 : 0) | (e.spectator() ? 2 : 0) | (e.joinPending() ? 4 : 0) | (e.op() ? 8 : 0) | (e.draftDone() ? 16 : 0));
            buf.writeByte(flags);
            buf.writeVarInt(e.cls());
        }
        buf.writeVarInt(aiTier);
    }

    public static LobbyStatePacket decode(RegistryFriendlyByteBuf buf) {
        boolean inLobby = buf.readBoolean();
        int map = buf.readVarInt(), preset = buf.readVarInt(), variant = buf.readVarInt();
        int teamMode = buf.readVarInt(), teamCount = buf.readVarInt(), countdown = buf.readVarInt();
        int draftPhase = buf.readVarInt();
        boolean special = buf.readBoolean();
        boolean friendlyFire = buf.readBoolean();
        int blockDamage = buf.readVarInt();
        int matchTime = buf.readVarInt();
        int weapon = buf.readVarInt();
        int gameMode = buf.readVarInt();
        var arena = new com.provinggrounds.modes.arena.ArenaManager.Settings(buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readBoolean());
        int[] customCircle = buf.readVarIntArray(8);
        String arenaMapId = buf.readUtf(64);
        int rankQueue = buf.readVarInt();
        boolean aiEnabled = buf.readBoolean();
        int aiSquad = buf.readVarInt();
        int aiCount = Math.min(buf.readVarInt(), 1000);
        List<AiEntry> ais = new ArrayList<>(aiCount);
        for (int i = 0; i < aiCount; i++) {
            ais.add(new AiEntry(buf.readUUID(), buf.readUtf(32), buf.readVarInt(), buf.readVarInt() - 1));
        }
        int n = Math.min(buf.readVarInt(), 1000);
        List<Entry> players = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            UUID id = buf.readUUID();
            String name = buf.readUtf(32);
            int team = buf.readVarInt();
            byte f = buf.readByte();
            int cls = buf.readVarInt();
            players.add(new Entry(id, name, team, (f & 1) != 0, (f & 2) != 0, (f & 4) != 0, (f & 8) != 0, cls, (f & 16) != 0));
        }
        int aiTier = buf.readVarInt();
        return new LobbyStatePacket(inLobby, map, preset, variant, teamMode, teamCount, countdown, draftPhase, special, friendlyFire, blockDamage, matchTime, weapon, gameMode, arena, customCircle, arenaMapId, rankQueue, aiEnabled, aiSquad, ais, players, aiTier);
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> ClientLobbyData.set(this));
}

    public static void handle(LobbyStatePacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
