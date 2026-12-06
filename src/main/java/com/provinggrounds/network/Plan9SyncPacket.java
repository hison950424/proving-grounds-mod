package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.special.SpecialHooks;
import net.minecraft.network.FriendlyByteBuf;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.*;
import java.util.function.Supplier;

/**
 * 檔案: Plan9SyncPacket.java
 * 目的: 伺服器 → 客戶端。同步計畫書 9 新特殊道具的視覺狀態：
 *   - disguised：中了「敵我不分」的玩家 UUID（客戶端顯示史蒂夫、隱藏護甲與名條）
 *   - ethereal：進入「無實體化」的玩家 UUID（半透明幽靈＋穿過 1 格方塊）
 *   - mimics：進入「擬態」的玩家 UUID → 物資箱種類（0 木箱、1 鐵箱、2 金箱）
 *   - domains：正在展開的「領域展開」球體（中心、半徑、剩餘 tick）
 */
public record Plan9SyncPacket(
    List<UUID> disguised,
    List<UUID> ethereal,
    Map<UUID, Integer> mimics,
    List<DomainInfo> domains,
    Map<UUID, Byte> freeSkydive
) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<Plan9SyncPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "plan9_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, Plan9SyncPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), Plan9SyncPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }

    public record DomainInfo(double x, double y, double z, double radius, int leftTicks, List<UUID> inside) {}

    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeVarInt(disguised.size());
        for (UUID id : disguised) buf.writeUUID(id);
        buf.writeVarInt(ethereal.size());
        for (UUID id : ethereal) buf.writeUUID(id);
        buf.writeVarInt(mimics.size());
        for (Map.Entry<UUID, Integer> e : mimics.entrySet()) {
            buf.writeUUID(e.getKey());
            buf.writeVarInt(e.getValue());
        }
        buf.writeVarInt(domains.size());
        for (DomainInfo d : domains) {
            buf.writeDouble(d.x());
            buf.writeDouble(d.y());
            buf.writeDouble(d.z());
            buf.writeDouble(d.radius());
            buf.writeVarInt(d.leftTicks());
            buf.writeVarInt(d.inside().size());
            for (UUID uid : d.inside()) buf.writeUUID(uid);
        }
        buf.writeVarInt(freeSkydive.size());
        for (Map.Entry<UUID, Byte> e : freeSkydive.entrySet()) {
            buf.writeUUID(e.getKey());
            buf.writeByte(e.getValue());
        }
    }

    public static Plan9SyncPacket decode(RegistryFriendlyByteBuf buf) {
        int nd = Math.min(buf.readVarInt(), 256);
        List<UUID> disguised = new ArrayList<>(nd);
        for (int i = 0; i < nd; i++) disguised.add(buf.readUUID());
        int ne = Math.min(buf.readVarInt(), 256);
        List<UUID> ethereal = new ArrayList<>(ne);
        for (int i = 0; i < ne; i++) ethereal.add(buf.readUUID());
        int nm = Math.min(buf.readVarInt(), 256);
        Map<UUID, Integer> mimics = new HashMap<>(nm);
        for (int i = 0; i < nm; i++) mimics.put(buf.readUUID(), buf.readVarInt());
        int ndom = Math.min(buf.readVarInt(), 32);
        List<DomainInfo> domains = new ArrayList<>(ndom);
        for (int i = 0; i < ndom; i++) {
            double x = buf.readDouble(), y = buf.readDouble(), z = buf.readDouble(), r = buf.readDouble();
            int left = buf.readVarInt();
            int ni = Math.min(buf.readVarInt(), 256);
            List<UUID> inside = new ArrayList<>(ni);
            for (int j = 0; j < ni; j++) inside.add(buf.readUUID());
            domains.add(new DomainInfo(x, y, z, r, left, inside));
        }
        int nf = Math.min(buf.readVarInt(), 256);
        Map<UUID, Byte> freeSkydive = new HashMap<>(nf);
        for (int i = 0; i < nf; i++) freeSkydive.put(buf.readUUID(), buf.readByte());
        return new Plan9SyncPacket(disguised, ethereal, mimics, domains, freeSkydive);
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> PgDist.runClient( () -> () -> {
            SpecialHooks.CLIENT_DISGUISED.clear();
            SpecialHooks.CLIENT_DISGUISED.addAll(disguised);
            SpecialHooks.CLIENT_ETHEREAL.clear();
            SpecialHooks.CLIENT_ETHEREAL.addAll(ethereal);
            SpecialHooks.CLIENT_MIMIC.clear();
            SpecialHooks.CLIENT_MIMIC.putAll(mimics);
            SpecialHooks.setClientDomains(domains);
            com.provinggrounds.special.client.ClientPlan9Specials.setDomains(domains);
            com.provinggrounds.special.client.ClientPlan9Specials.setFreeSkydive(freeSkydive);
        }));
}

    public static void handle(Plan9SyncPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
