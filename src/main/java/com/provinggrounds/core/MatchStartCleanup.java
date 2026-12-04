package com.provinggrounds.core;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: MatchStartCleanup.java
 * 目的: 計畫書 AP-01：所有模式正式開局時清場。清掉所有維度裡的地板掉落物、飛行中的投射物、
 *       效果雲、點燃的 TNT、lrtactical 的投擲物／煙霧實體與爆炸小村民。
 *       特殊道具本身的場地效果與玩家身上的特殊效果由 SpecialWorld.cleanup 處理（開局流程先呼叫它）。
 *       開局當下沒載入的區塊清不到：用局號標記，比賽中從存檔載入、局號不符的掉落物一律不放進世界。
 * 執行者：伺服器。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class MatchStartCleanup {

    private static final String TAG = "pg_match";
    /** 本局局號；0 = 伺服器啟動後還沒開過局。 */
    private static long matchId;

    private MatchStartCleanup() {}

    public static void run(MinecraftServer server) {
        matchId = System.currentTimeMillis();
        int n = 0;
        for (ServerLevel level : server.getAllLevels()) {
            List<Entity> remove = new ArrayList<>();
            for (Entity e : level.getAllEntities()) if (leftover(e)) remove.add(e);
            remove.forEach(Entity::discard);
            n += remove.size();
        }
        ProvingGroundsMod.LOGGER.info("Match start cleanup: removed {} entities.", n);
    }

    private static boolean leftover(Entity e) {
        if (e == null || e instanceof Player) return false;
        if (e instanceof ItemEntity || e instanceof Projectile || e instanceof AreaEffectCloud || e instanceof PrimedTnt) return true;
        if (e instanceof com.provinggrounds.special.entity.BoomMelonEntity) return true;
        ResourceLocation id = ForgeRegistries.ENTITY_TYPES.getKey(e.getType());
        return id != null && id.getNamespace().equals("lrtactical");
    }

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || matchId == 0 || !(event.getEntity() instanceof ItemEntity item)) return;
        if (!GameManager.get().isInGame()) return;
        if (event.loadedFromDisk()) {
            if (item.getPersistentData().getLong(TAG) != matchId) event.setCanceled(true); // 開局前就躺在地上的舊掉落物
        } else {
            item.getPersistentData().putLong(TAG, matchId);
        }
    }
}
