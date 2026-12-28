package com.provinggrounds.modes.arena;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.config.PGConfig;
import com.provinggrounds.network.GunLoadoutPacket;
import com.provinggrounds.network.PGNetwork;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: GunLoadouts.java
 * 目的: 伺服器端每位玩家的團隊死鬥配槍（存在玩家資料，重開伺服器、死亡都保留）。登入時送給客戶端。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class GunLoadouts {

    private static final String TAG = "pg_gun_loadout";

    public static final TdmArsenal ARSENAL = new TdmArsenal(GunLoadouts::heavyAllowed);

    private GunLoadouts() {}

    private static boolean heavyAllowed() {
        try { return PGConfig.SERVER.arena.tdmHeavyWeapons.get(); } catch (IllegalStateException e) { return false; }
    }

    public static GunLoadout get(ServerPlayer p) {
        return GunLoadout.fromTag(p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getCompound(TAG)).sanitize(ARSENAL);
    }

    /** 客戶端改了配法：檢查後存檔（內容不合法的部分換回預設）。 */
    public static void set(ServerPlayer p, GunLoadout l) {
        CompoundTag root = p.getPersistentData();
        CompoundTag keep = root.getCompound(Player.PERSISTED_NBT_TAG);
        keep.put(TAG, l.sanitize(ARSENAL).toTag());
        root.put(Player.PERSISTED_NBT_TAG, keep);
    }

    public static void sync(ServerPlayer p) {
        PGNetwork.sendTo(p, new GunLoadoutPacket(get(p).toTag(), heavyAllowed()));
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) sync(p);
    }
}
