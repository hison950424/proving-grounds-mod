package com.provinggrounds.gun;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.compat.TaczBot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: ReloadSprintLock.java
 * 目的: 更換彈匣（TACZ 換彈）期間不能奔跑。
 *   - 換彈狀態由 TACZ 的 getSynReloadState 判斷（客戶端與伺服器各自問，與 SprintLockout 同樣兩端都生效）。
 *   - 換彈期間的 setSprinting(true) 由 LivingSprintLockMixin 改成 false；已經在跑的人由這裡每 tick 停掉。
 *   - 只管真人；AI 沒有奔跑鍵，它的「邊退邊換彈」維持原樣（AI 行為不動）。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class ReloadSprintLock {

    private ReloadSprintLock() {}

    /** 這個實體現在是不是在換彈而且該被禁跑（只算真人玩家）。 */
    public static boolean locked(LivingEntity e) {
        return e instanceof Player && !(e instanceof com.provinggrounds.modes.br.ai.AiPlayer) && TaczBot.isReloading(e);
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Player p = event.player;
        if (p.isSprinting() && locked(p)) p.setSprinting(false);
    }
}
