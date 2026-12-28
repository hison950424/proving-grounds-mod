package com.provinggrounds.events;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.modes.br.ai.AiPlayer;
import com.provinggrounds.registry.PGBlocks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.player.EntityItemPickupEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: ManualPickup.java
 * 目的: 計劃書 38：真人不再碰到掉落物就自動撿，要對準心指著的掉落物按鍵（右鍵或 F）才撿。
 *   - 自動撿取事件在最高優先度取消；手動撿取時設旗標放行，再呼叫 ItemEntity.playerTouch，讓原本的撿取規則（背包、快捷欄、模式過濾）照舊處理。
 *   - 不影響：AI（照舊靠碰撞撿）、創造與旁觀、復活牌（同隊碰到就吸）。
 *   - 大逃殺進行中掉落物壽命延長到 30 分鐘（原版 5 分鐘）。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class ManualPickup {

    /** 只有這個 UUID 的玩家能撿（「欸幹你手上有蟑螂」被丟出的東西）。 */
    public static final String ONLY_OWNER_TAG = "pg_only_owner";
    private static boolean manual;
    private static final int BR_LIFESPAN = 30 * 60 * 20;

    private ManualPickup() {}

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onPickup(EntityItemPickupEvent event) {
        if (manual) return;
        if (!(event.getEntity() instanceof ServerPlayer p) || p instanceof AiPlayer || p.isCreative() || p.isSpectator()) return;
        if (event.getItem().getItem().is(PGBlocks.REVIVE_CARD.get())) return; // 復活牌：同隊碰到就吸走
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide || !(event.getEntity() instanceof ItemEntity e)) return;
        if (com.provinggrounds.modes.BattleRoyaleMode.get().isRunning() && e.lifespan < BR_LIFESPAN) e.lifespan = BR_LIFESPAN;
    }

    /** 被迫丟出的物品堆疊上帶的限定撿取者標記（客戶端靠它不對別人顯示撿取提示）；撿起時一律拿掉。 */
    public static ItemStack strip(ItemStack s) {
        if (s.hasTag() && s.getTag().contains(ONLY_OWNER_TAG)) {
            s.getTag().remove(ONLY_OWNER_TAG);
            if (s.getTag().isEmpty()) s.setTag(null);
        }
        return s;
    }

    /** 堆疊上的限定撿取者標記不是 me（客戶端與伺服器共用）。 */
    public static boolean lockedStack(ItemStack s, java.util.UUID me) {
        return s.hasTag() && s.getTag().contains(ONLY_OWNER_TAG) && !s.getTag().getString(ONLY_OWNER_TAG).equals(me.toString());
    }

    /** 這個掉落物是被迫丟出、只有別人能撿（對 who 來說撿不了）。 */
    public static boolean lockedToOther(ItemEntity e, net.minecraft.world.entity.player.Player who) {
        var d = e.getPersistentData();
        return d.hasUUID(ONLY_OWNER_TAG) && !d.getUUID(ONLY_OWNER_TAG).equals(who.getUUID());
    }

    /** 伺服器端檢查：距離（可互動距離）、視線、狀態。通過才撿。 */
    public static void tryPickup(ServerPlayer p, int entityId) {
        if (p.isSpectator() || !p.isAlive() || p instanceof AiPlayer) return;
        if (com.provinggrounds.special.ActionLock.brainwashed(p) || com.provinggrounds.special.ActionLock.piloting(p)) return;
        if (com.provinggrounds.modes.br.BRDowned.isDowned(p)) return;
        Entity ent = p.level().getEntity(entityId);
        if (!(ent instanceof ItemEntity item) || !item.isAlive()) return;
        if (item.getItem().hasTag() && item.getItem().getTag().getBoolean("pg_healpack")) return; // 迷你死鬥補血包（碰到才吃，不能撿）
        if (lockedToOther(item, p) || lockedStack(item.getItem(), p.getUUID())) return; // 別人被迫丟出的東西：看得到、撿不了
        double reach = p.getAttributeValue(net.minecraftforge.common.ForgeMod.BLOCK_REACH.get()) + 0.75; // 比客戶端略寬，吸收延遲
        if (p.getEyePosition().distanceToSqr(item.position().add(0, 0.15, 0)) > reach * reach) return;
        if (com.provinggrounds.modes.BattleRoyaleMode.isForeignCard(item.getItem(), p)) return;
        Vec3 from = p.getEyePosition(), to = item.position().add(0, 0.15, 0);
        if (p.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p)).getType() != HitResult.Type.MISS) return;
        ItemStack clean = item.getItem().copy();
        if (clean.hasTag() && clean.getTag().contains(ONLY_OWNER_TAG)) item.setItem(strip(clean)); // 本人撿起：拿掉標記
        manual = true;
        boolean wasSilent = item.isSilent();
        int before = item.getItem().getCount();
        try {
            item.setSilent(true); // 聲音改走 PickupSound（別人也聽得到）
            item.playerTouch(p);
            if (!item.isAlive() || item.getItem().getCount() < before) com.provinggrounds.modes.br.PickupSound.play(p);
        } finally {
            if (item.isAlive()) item.setSilent(wasSilent);
            manual = false;
        }
    }
}
