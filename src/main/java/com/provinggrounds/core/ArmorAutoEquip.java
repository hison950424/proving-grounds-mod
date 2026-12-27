package com.provinggrounds.core;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.modes.BattleRoyaleMode;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: ArmorAutoEquip.java
 * 目的: 大逃殺中護甲進到物品欄（撿取、取箱、墓碑、附近面板、拖曳、Shift 點擊，不管哪條路）時，
 *   身上該部位是空的就自動穿上。做法是每 2 tick 掃一次物品欄，所以不依賴進來的路徑。
 *   - 已穿著該部位就不替換（更高階是否自動替換由使用者另外決定）。
 *   - 整個物品堆疊原樣搬到裝備欄，進化護盾的盾量、等級等 NBT 完整保留。
 *   - 玩家自己把身上護甲脫到背包：偵測到「上一次還穿著、這次變空」就記為手動脫下，
 *     這個部位不再自動穿，直到玩家自己再穿上任何東西為止（死亡、重生、離線時重設）。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class ArmorAutoEquip {
    private static final EquipmentSlot[] SLOTS = { EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET };
    /** 每位玩家上次掃描時各部位有沒有穿著。 */
    private static final Map<UUID, boolean[]> WORN = new ConcurrentHashMap<>();
    /** 玩家手動脫下、不要自動穿回的部位。 */
    private static final Map<UUID, boolean[]> SUPPRESS = new ConcurrentHashMap<>();

    private ArmorAutoEquip() {}

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || e.getServer().getTickCount() % 2 != 0) return;
        BattleRoyaleMode br = BattleRoyaleMode.get();
        if (!br.isRunning()) { if (!WORN.isEmpty()) { WORN.clear(); SUPPRESS.clear(); } return; }
        for (ServerPlayer p : e.getServer().getPlayerList().getPlayers()) {
            UUID id = p.getUUID();
            if (!p.isAlive() || p.isSpectator() || !br.isAliveParticipant(id) || br.isDowned(id) || br.isAirborne(id)) {
                WORN.remove(id); SUPPRESS.remove(id);
                continue;
            }
            boolean[] was = WORN.computeIfAbsent(id, k -> new boolean[4]);
            boolean[] sup = SUPPRESS.computeIfAbsent(id, k -> new boolean[4]);
            Inventory inv = p.getInventory();
            for (int i = 0; i < 4; i++) {
                boolean worn = !p.getItemBySlot(SLOTS[i]).isEmpty();
                if (worn) sup[i] = false;                 // 玩家自己穿上東西了：之後空了再重新判斷
                else if (was[i]) sup[i] = true;           // 上次還穿著、現在空了＝玩家自己脫下（或被拿走），不自動穿回
                was[i] = worn;
                if (worn || sup[i]) continue;
                for (int s = 0; s < 36; s++) {
                    ItemStack st = inv.getItem(s);
                    if (st.isEmpty() || !(st.getItem() instanceof ArmorItem a) || a.getEquipmentSlot() != SLOTS[i]) continue;
                    p.setItemSlot(SLOTS[i], st);          // 同一個堆疊原樣搬過去，NBT 保留
                    inv.setItem(s, ItemStack.EMPTY);
                    was[i] = true;
                    break;
                }
            }
        }
    }
}
