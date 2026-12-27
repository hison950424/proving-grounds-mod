package com.provinggrounds.special;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.modes.BattleRoyaleMode;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.EnumMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: SpecialCast.java
 * 目的: 影響大的特殊道具「按一下 → 讀條 → 才施放」。玩家與 AI 都走 SpecialUse.useNow，由它在這裡攔截。
 *   讀條中：特殊道具欄換成別的或清空、倒地、死亡、觀戰、離開對局就取消且不消耗；再按一次使用鍵也取消。
 *   鳳凰修復包另外：被傷害打中就中斷、讀條時移動變慢。進度條畫在動作列（不加封包）。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class SpecialCast {
    private record Cast(SpecialType type, long start, int total) {}

    private static final Map<SpecialType, Integer> TICKS = new EnumMap<>(SpecialType.class);
    private static final Map<UUID, Cast> CASTS = new ConcurrentHashMap<>();
    /** 讀條完成後呼叫 useNow 時略過再次讀條。 */
    private static boolean completing;

    static {
        for (SpecialType t : new SpecialType[] {
            SpecialType.DOMAIN_EXPANSION, SpecialType.GIANT_FORM, SpecialType.THOR_HAMMER, SpecialType.THOR_HAMMER_PLUS,
            SpecialType.CRUDE_SWAPPER, SpecialType.SPACE_SWAPPER, SpecialType.RESKYDIVE, SpecialType.RESKYDIVE_GROUP,
            SpecialType.RESKYDIVE_TARGET, SpecialType.BRAINWASH, SpecialType.MISFIRE_CURSE, SpecialType.FRIEND_OR_FOE,
            SpecialType.PARANOIA, SpecialType.RED_LIGHT, SpecialType.HUD_JAMMER, SpecialType.OVERHEAT_CURSE,
            SpecialType.ICE_SKATES_ALL, SpecialType.LOOK_UP_ALL }) TICKS.put(t, 20);
        TICKS.put(SpecialType.ARMOR_REPAIR, 120);
        TICKS.put(SpecialType.ARMOR_REPAIR_PLUS, 160);
    }

    private static boolean phoenix(SpecialType t) { return t == SpecialType.ARMOR_REPAIR || t == SpecialType.ARMOR_REPAIR_PLUS; }

    private SpecialCast() {}

    public static boolean needsCast(SpecialType t) { return !completing && TICKS.containsKey(t); }

    public static boolean casting(ServerPlayer p) { return CASTS.containsKey(p.getUUID()); }

    /** 開始讀條（已在讀條就取消）。回傳 true＝已受理（不是施放成功）。 */
    static boolean begin(ServerPlayer p, SpecialType t) {
        if (CASTS.remove(p.getUUID()) != null) { end(p, "已取消"); return true; }
        CASTS.put(p.getUUID(), new Cast(t, p.server.getTickCount(), TICKS.get(t)));
        if (phoenix(t)) p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, TICKS.get(t) + 5, 1, false, false, false));
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.NOTE_BLOCK_HAT.value(), SoundSource.PLAYERS, 0.8f, 1.2f);
        return true;
    }

    static void cancel(ServerPlayer p, String why) {
        if (CASTS.remove(p.getUUID()) != null) end(p, why);
    }

    private static void end(ServerPlayer p, String msg) {
        p.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
        p.displayClientMessage(Component.literal(msg).withStyle(ChatFormatting.GRAY), true);
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || CASTS.isEmpty()) return;
        long now = e.getServer().getTickCount();
        for (Iterator<Map.Entry<UUID, Cast>> it = CASTS.entrySet().iterator(); it.hasNext(); ) {
            var en = it.next();
            ServerPlayer p = e.getServer().getPlayerList().getPlayer(en.getKey());
            Cast c = en.getValue();
            if (p == null) { it.remove(); continue; }
            if (phoenix(en.getValue().type()) && !p.hasEffect(MobEffects.MOVEMENT_SLOWDOWN)) p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 10, 1, false, false, false));
            BattleRoyaleMode br = BattleRoyaleMode.get();
            boolean bad = !p.isAlive() || p.isSpectator() || SpecialItem.typeOf(SpecialSlot.get(p)) != c.type
                || (br.isRunning() && (br.isDowned(p.getUUID()) || !br.isAliveParticipant(p.getUUID())));
            if (bad) { it.remove(); end(p, "施放取消"); continue; }
            int elapsed = (int) (now - c.start);
            if (elapsed >= c.total) {
                it.remove();
                p.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
                completing = true;
                try { SpecialUse.useNow(p); } finally { completing = false; }
                continue;
            }
            if (elapsed % 2 == 0) {
                int filled = Math.round(10f * elapsed / c.total);
                String bar = "▮".repeat(filled) + "▯".repeat(10 - filled);
                p.displayClientMessage(Component.literal(c.type.zh + "  " + bar + String.format("  %.1fs", (c.total - elapsed) / 20f))
                    .withStyle(ChatFormatting.AQUA), true);
            }
        }
    }

    @SubscribeEvent
    public static void onHurt(LivingDamageEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || e.getAmount() <= 0) return;
        Cast c = CASTS.get(p.getUUID());
        if (c != null && phoenix(c.type())) cancel(p, "被打中，讀條中斷");
    }
}
