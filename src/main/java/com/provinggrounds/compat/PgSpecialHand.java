package com.provinggrounds.compat;

import com.mojang.blaze3d.vertex.PoseStack;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.core.EquipLock;
import com.tacz.guns.api.client.animation.statemachine.AnimationStateMachine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.HashMap;
import java.util.Map;

/**
 * 檔案: PgSpecialHand.java（只在客戶端，0.88.29）
 * 目的: 特殊道具丟出類拿在手上時，第一人稱交給 TaCZ 動畫引擎（和自製手榴彈同一套取出、拔銷、高低拋握持、丟出、收起動畫與狀態機）。
 *   特殊道具不在主手，TaCZ 自己的 FirstPersonRenderEvent 看不到它，所以這裡照它的做法自己初始化並呼叫渲染器。
 *   模型是原創的方塊彈體（tools/make_special_throw_assets.py），六面貼該道具的圖示。TaCZ 升版出問題時要重新相容；任何失敗都回 false，
 *   由 SpecialPreviewClient 退回原本的程式動畫。
 */
public final class PgSpecialHand {
    private static PgGrenadeRenderer renderer;
    private static boolean broken;
    private static int failures;
    private static AnimationStateMachine<?> lastMachine;
    private static boolean using;
    private static int usingTick;
    private static final Map<ResourceLocation, ResourceLocation> TEX = new HashMap<>();

    private PgSpecialHand() {}

    /** 準備時間（tick）：特殊道具沒有插銷，按下就能丟（0.88.31）。 */
    public static final int PREPARE = 0;

    public static void setUsing(boolean u, int tick) { using = u; usingTick = tick; }

    /** 取出動畫＋拿起鎖定的時間（毫秒），與手榴彈相同。 */
    public static long drawMs() { return EquipLock.GRENADE_DRAW * 50L; }
    public static long putAwayMs() { return EquipLock.GRENADE_PUT * 50L; }

    private static ResourceLocation texture(ItemStack stack) {
        ResourceLocation id = ForgeRegistries.ITEMS.getKey(stack.getItem());
        if (id == null) return new ResourceLocation(ProvingGroundsMod.MOD_ID, "textures/item/frag_grenade.png");
        return TEX.computeIfAbsent(id, k -> {
            ResourceLocation t = new ResourceLocation(k.getNamespace(), "textures/item/" + k.getPath() + ".png");
            return Minecraft.getInstance().getResourceManager().getResource(t).isPresent() ? t
                : new ResourceLocation(ProvingGroundsMod.MOD_ID, "textures/item/frag_grenade.png");
        });
    }

    private static final class Renderer extends PgGrenadeRenderer {
        Renderer() {
            super(new ResourceLocation(ProvingGroundsMod.MOD_ID, "throwable/special_throw_geo"),
                new ResourceLocation(ProvingGroundsMod.MOD_ID, "textures/item/frag_grenade.png"),
                new ResourceLocation(ProvingGroundsMod.MOD_ID, "throwable/frag_grenade"),
                new ResourceLocation(ProvingGroundsMod.MOD_ID, "special_throw_state_machine"),
                PgSpecialHand::texture, putAwayMs());
        }

        @Override
        public void updateContext(PgGrenadeContext ctx, ItemStack stack, Player player, float pt) {
            ctx.set(using, using ? usingTick : 0, PREPARE, 1, com.provinggrounds.ui.ClientGrenadeMode.low());
            ctx.setProgress(0f);
            ctx.setSprinting(player.isSprinting());
            ctx.setMotion(player, pt);
            ctx.setPartialTicks(pt);
        }
    }

    private static PgGrenadeRenderer renderer() {
        if (broken || !ModList.get().isLoaded("tacz")) return null;
        try {
            if (renderer == null) renderer = new Renderer();
            return renderer.ensureBuilt() ? renderer : null;
        } catch (Throwable t) {
            broken = true;
            return null;
        }
    }

    /** 這一幀畫手上的特殊道具。回 true＝已由 TaCZ 引擎畫好；false＝請用備用的程式動畫。 */
    public static boolean render(LocalPlayer p, ItemStack stack, boolean rightHand, PoseStack ps, MultiBufferSource buf, int light, float pt) {
        PgGrenadeRenderer r = renderer();
        if (r == null) return false;
        try {
            var machine = r.getStateMachine(stack);
            if (machine != lastMachine) {
                if (lastMachine != null && lastMachine.isInitialized()) lastMachine.exit();
                lastMachine = machine;
            }
            if (r.needReInit(stack)) r.tryInit(stack, p, pt);
            r.renderFirstPerson(p, stack, rightHand ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND : ItemDisplayContext.FIRST_PERSON_LEFT_HAND, ps, buf, light, pt);
            return true;
        } catch (Throwable t) {
            ProvingGroundsMod.LOGGER.warn("特殊道具 TaCZ 動畫失敗：{}", t.toString());
            if (++failures >= 3) broken = true; // 連續失敗 3 次才放棄，改用程式動畫
            return false;
        }
    }

    /** 收起：播收起動畫（時間與伺服器的手榴彈收起鎖定一致）。 */
    public static void exit(ItemStack stack) {
        PgGrenadeRenderer r = renderer();
        if (r == null) return;
        try { r.tryExit(stack, putAwayMs()); } catch (Throwable t) { broken = true; }
        using = false;
    }

    /**
     * 拿起特殊道具時，主手本來拿的是 TaCZ 動畫物品（手榴彈、電池、核心、拋繩梯）：先讓它播完收起動畫。
     * 特殊道具不是靠換主手，TaCZ 不知道要收起原本的物品，所以這裡替它呼叫 tryExit。
     * 回傳收起要花的毫秒數（0＝主手不是這類物品，直接拿起）；這段時間內 SpecialPreviewClient 不接管畫面，交給 TaCZ 畫收起。
     * 收起完 TaCZ 的狀態機已退出，特殊道具收起後主手物品會重新播取出。
     */
    public static long swapOut(ItemStack held) {
        if (held.isEmpty() || !EquipLock.tacz(held)) return 0;
        try {
            var custom = net.minecraftforge.client.extensions.common.IClientItemExtensions.of(held).getCustomRenderer();
            if (custom instanceof com.tacz.guns.client.renderer.item.AnimateGeoItemRenderer<?, ?> r) {
                long ms = r.getPutAwayTime(held);
                r.tryExit(held, ms);
                return ms;
            }
        } catch (Throwable t) {
            ProvingGroundsMod.LOGGER.warn("收起主手物品動畫失敗：{}", t.toString());
        }
        return 0;
    }

    /** 整段結束後把狀態機收乾淨（下次拿起重新播取出）。 */
    public static void reset(ItemStack stack) {
        using = false; usingTick = 0;
        PgGrenadeRenderer r = renderer;
        if (r == null || broken) return;
        try {
            var m = r.getStateMachine(stack);
            if (m != null && m.isInitialized()) m.exit();
        } catch (Throwable ignored) { }
    }

    public static boolean available() { return renderer() != null; }
}
