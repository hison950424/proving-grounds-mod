package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.modes.br.HotbarRules;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.Optional;

/**
 * 檔案: ClientGroundItems.java
 * 目的: 計劃書 38 的客戶端部分：找出準心指著的掉落物（有效距離＝方塊互動距離）、判斷右鍵能不能撿、
 *   準心指到時在物品上方顯示名稱與「按 [使用鍵] 撿取」。撿取請求由 ClientInteract（F）與使用鍵事件送出。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientGroundItems {

    private ClientGroundItems() {}

    /** 別隊的復活牌（客戶端判斷：死者名字不是自己或隊友）。 */
    public static boolean foreignCard(ItemStack st) {
        if (st.isEmpty() || !st.is(com.provinggrounds.registry.PGBlocks.REVIVE_CARD.get())) return false;
        var tag = st.getTag();
        Minecraft mc = Minecraft.getInstance();
        if (tag == null || !tag.hasUUID(com.provinggrounds.modes.BattleRoyaleMode.CARD_TAG) || mc.getConnection() == null) return false;
        var info = mc.getConnection().getPlayerInfo(tag.getUUID(com.provinggrounds.modes.BattleRoyaleMode.CARD_TAG));
        if (info == null) return true;
        return !com.provinggrounds.ui.ClientTeamColors.isMate(info.getProfile().getName());
    }

    /** 迷你死鬥補血包：只能走過去碰到才吃，不顯示撿取提示、F／右鍵也不送撿取請求。 */
    public static boolean isHealPack(ItemStack st) {
        return !st.isEmpty() && st.hasTag() && st.getTag().getBoolean("pg_healpack");
    }

    /** 準心指著的掉落物（沒有或被方塊／實體擋住回傳 null）。 */
    @Nullable
    public static ItemEntity target(Minecraft mc, LocalPlayer p) {
        if (mc.level == null || p.isSpectator() || p.isCreative()) return null;
        double reach = p.getAttributeValue(net.minecraftforge.common.ForgeMod.BLOCK_REACH.get());
        Vec3 eye = p.getEyePosition(), look = p.getViewVector(1.0f), end = eye.add(look.scale(reach));
        ItemEntity best = null;
        double bestD = Double.MAX_VALUE;
        for (ItemEntity e : mc.level.getEntitiesOfClass(ItemEntity.class, new AABB(eye, end).inflate(1.0), e0 -> e0.isAlive() && !isHealPack(e0.getItem()) && !foreignCard(e0.getItem()) &&!com.provinggrounds.events.ManualPickup.lockedStack(e0.getItem(), p.getUUID()))) {
            AABB box = e.getBoundingBox().inflate(0.45, 0.35, 0.45); // 準心看到物品任何地方都算（0.70.10）
            Optional<Vec3> hit = box.contains(eye) ? Optional.of(eye) : box.clip(eye, end);
            if (hit.isEmpty()) continue;
            double d = hit.get().distanceToSqr(eye);
            if (d < bestD) { bestD = d; best = e; }
        }
        if (best == null) return null;
        // 前面有方塊或實體擋著就不算
        HitResult other = com.provinggrounds.special.client.ClientPrank.ownHit(mc);
        if (other != null && other.getType() != HitResult.Type.MISS && other.getLocation().distanceToSqr(eye) < bestD - 0.01) return null;
        Vec3 to = best.position().add(0, 0.15, 0);
        if (mc.level.clip(new net.minecraft.world.level.ClipContext(eye, to, net.minecraft.world.level.ClipContext.Block.COLLIDER,
            net.minecraft.world.level.ClipContext.Fluid.NONE, p)).getType() != HitResult.Type.MISS) return null;
        return best;
    }

    /** 手上拿的東西右鍵有自己的動作（槍、盾牌、醫療用品、投擲物、特殊道具、近戰）時，右鍵不撿，只能按 F。 */
    public static boolean rightClickPicks(LocalPlayer p) {
        ItemStack s = p.getMainHandItem();
        if (s.isEmpty()) return true;
        if (GunCompat.holdsGun(p) || com.provinggrounds.events.InteractEvents.isShield(s) || com.provinggrounds.events.InteractEvents.isShield(p.getOffhandItem())) return false;
        if (s.getItem() instanceof com.provinggrounds.item.RopeLadderItem) return false;
        HotbarRules.Kind k = HotbarRules.kind(s);
        return k != HotbarRules.Kind.LARGE && k != HotbarRules.Kind.PISTOL && k != HotbarRules.Kind.MELEE && k != HotbarRules.Kind.HEALING
            && k != HotbarRules.Kind.THROWABLE && k != HotbarRules.Kind.SPECIAL && k != HotbarRules.Kind.SHIELD;
    }

    /** 準心指到的掉落物上方顯示名稱與按鍵提示。 */
    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || mc.options.hideGui || mc.screen != null) return;
        ItemEntity e = target(mc, p);
        if (e == null) return;
        ItemStack st = e.getItem();
        Camera cam = event.getCamera();
        Vec3 pos = e.position().add(0, 0.55, 0).subtract(cam.getPosition());
        PoseStack ps = event.getPoseStack();
        ps.pushPose();
        ps.translate(pos.x, pos.y, pos.z);
        ps.mulPose(cam.rotation());
        float scale = 0.025f;
        ps.scale(-scale, -scale, scale);
        Font font = mc.font;
        String key = ClientInteract.keyText(p);
        Component name = st.getHoverName().copy().append(st.getCount() > 1 ? " x" + st.getCount() : "");
        Component tip = Component.literal("按 [" + key + "] 撿取").withStyle(net.minecraft.ChatFormatting.YELLOW);
        var buf = mc.renderBuffers().bufferSource();
        float nx = -font.width(name) / 2f, tx = -font.width(tip) / 2f;
        font.drawInBatch(name, nx, -10, 0xFFFFFFFF, false, ps.last().pose(), buf, Font.DisplayMode.SEE_THROUGH, 0x66000000, 0xF000F0);
        font.drawInBatch(tip, tx, 1, 0xFFFFFF55, false, ps.last().pose(), buf, Font.DisplayMode.SEE_THROUGH, 0x66000000, 0xF000F0);
        buf.endBatch();
        ps.popPose();
    }
}
