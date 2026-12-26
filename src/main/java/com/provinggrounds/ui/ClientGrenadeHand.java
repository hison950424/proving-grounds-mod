package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.item.GrenadeItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: ClientGrenadeHand.java（只在客戶端，計畫書 44）
 * 目的: 自製手榴彈的第一人稱雙手動畫（程式動畫，不用骨架）：拿起時手榴彈放大在畫面右下；按住右鍵＝左手托住彈體、右手伸到插銷拉掉再收回，
 *   之後依引信進度越握越抖；放開或引信滿＝右手往前一甩、手榴彈往前飛出視野。
 *   手臂用玩家自己的 PlayerRenderer 畫，位置參數都在這個檔案最上面，方便依實測微調。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientGrenadeHand {
    private static final float THROW_TICKS = 7f;
    private static final float SCALE = 0.9f;

    private static ItemStack lastStack = ItemStack.EMPTY;
    private static boolean wasUsing;
    private static int lastHeld, lastPrepare = 9;
    private static int throwStart = -1000;
    private static int equipStart = -1000;
    private static int cancelStart = -1000, cancelHeld;
    private static boolean wasHolding;

    private ClientGrenadeHand() {}

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) { wasUsing = false; return; }
        boolean holdingNow = p.getMainHandItem().getItem() instanceof GrenadeItem;
        if (holdingNow && !wasHolding) equipStart = p.tickCount; // 剛拿起：播舉起動畫
        wasHolding = holdingNow;
        boolean using = p.isUsingItem() && p.getUseItem().getItem() instanceof GrenadeItem;
        if (using) {
            lastStack = p.getUseItem().copy();
            lastHeld = p.getTicksUsingItem();
            lastPrepare = ((GrenadeItem) lastStack.getItem()).prepareTicks();
        } else if (wasUsing && lastHeld >= lastPrepare) {
            throwStart = p.tickCount; // 放開（或引信滿）＝丟出
        } else if (wasUsing && lastHeld > 0) {
            cancelStart = p.tickCount; cancelHeld = lastHeld; // 插銷沒拔完就放開：倒著播回持握姿勢
        }
        wasUsing = using;
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRenderHand(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null) return;
        float pt = event.getPartialTick();
        float throwAge = p.tickCount - throwStart + pt;
        boolean throwing = throwAge >= 0 && throwAge < THROW_TICKS && !lastStack.isEmpty();
        boolean holding = p.getMainHandItem().getItem() instanceof GrenadeItem;
        if (!holding && !throwing) return;
        event.setCanceled(true);
        if (event.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND) return;
        boolean mainRight = p.getMainArm() == HumanoidArm.RIGHT;
        float s = mainRight ? 1f : -1f;
        boolean using = p.isUsingItem() && p.getUseItem().getItem() instanceof GrenadeItem;
        ItemStack stack = holding && !throwing ? p.getMainHandItem() : lastStack;
        PoseStack ps = event.getPoseStack();
        MultiBufferSource buf = event.getMultiBufferSource();
        int light = event.getPackedLight();

        // 預設：拿在手上（右下，放大）
        float ix = 0.45f, iy = -0.4f, iz = -0.75f, scale = SCALE, rot = 0f;
        float mx = 0.64f, my = -0.6f, mz = -0.72f, mrot = 0f;       // 主手臂位置
        float ox = 0.64f, oy = -1.3f, oz = -0.72f;                    // 副手臂（預設在畫面外）
        float tremble = 0f;
        float equip = Mth.clamp((p.tickCount - equipStart + pt) / 6f, 0f, 1f);
        float raise = (1f - equip) * (1f - equip);   // 舉起：從畫面下方升上來
        iy -= 0.7f * raise; my -= 0.7f * raise;
        float cancelAge = (p.tickCount - cancelStart + pt) / 4f;
        boolean cancelling = !using && !throwing && cancelAge >= 0f && cancelAge < 1f;
        if (using || cancelling) {
            float t = using ? p.getTicksUsingItem() + pt : cancelHeld * (1f - cancelAge);
            float lift = Mth.clamp(t / 5f, 0f, 1f);               // 拿到胸前
            float pin = Mth.clamp((t - 3f) / 2.5f, 0f, 1f);        // 右手伸向插銷
            float pull = Mth.clamp((t - 5.5f) / 3f, 0f, 1f);       // 把插銷拉出來
            float fuse = Mth.clamp(t / 50f, 0f, 1f);
            ix = Mth.lerp(lift, 0.45f, 0.0f); iy = Mth.lerp(lift, -0.4f, -0.3f); iz = Mth.lerp(lift, -0.75f, -0.7f);
            ox = Mth.lerp(lift, 0.64f, 0.5f); oy = Mth.lerp(lift, -1.3f, -0.72f); oz = -0.7f;   // 副手托住彈體
            float reachX = Mth.lerp(pin, 0.64f, ix - 0.1f), reachY = Mth.lerp(pin, -0.6f, iy + 0.2f);   // 手停在彈體頂端的拉環旁
            mx = Mth.lerp(pull, reachX, ix + 0.4f); my = Mth.lerp(pull, reachY, iy - 0.2f);   // 拉出插銷後右手握住握片
            mz = -0.72f - 0.06f * pin * (1f - pull);
            mrot = -20f * pin * (1f - pull);
            tremble = 0.014f + 0.03f * fuse * fuse;   // 掐雷期間持續晃動，越接近爆炸越大
            rot = -8f * lift;
        }
        if (throwing) {
            float a = throwAge / THROW_TICKS;
            iz = -0.7f - a * 1.8f; iy = -0.3f + a * 0.45f; ix = a * 0.1f;
            scale = SCALE * (1f - 0.55f * a);
            mx = 0.45f; my = -0.4f + 0.1f * a; mz = -0.72f - a * 0.45f; mrot = -55f * a;
            ox = Mth.lerp(a, 0.5f, 0.64f); oy = Mth.lerp(a, -0.72f, -1.3f); oz = -0.7f;
        }
        // 多個不同頻率的正弦疊加，看起來像不規則的隨機晃動；手臂與彈體一起晃，避免手和彈體分離
        float tt = p.tickCount + pt;
        float shakeX = tremble == 0 ? 0 : (Mth.sin(tt * 2.3f) * 0.6f + Mth.sin(tt * 5.1f + 1.7f) * 0.3f + Mth.sin(tt * 0.9f + 0.4f) * 0.5f) * tremble;
        float shakeY = tremble == 0 ? 0 : (Mth.cos(tt * 2.9f) * 0.6f + Mth.sin(tt * 4.3f + 0.8f) * 0.3f + Mth.cos(tt * 1.1f + 2.1f) * 0.5f) * tremble;
        float shakeR = tremble == 0 ? 0 : Mth.sin(tt * 3.7f + 0.5f) * tremble * 120f;

        if (using || cancelling || throwing) arm(ps, buf, light, p, !mainRight, -s * ox + shakeX, oy + shakeY, oz, shakeR);
        // 手榴彈本體（丟出動畫期間不畫：真正的投擲物實體會從這裡飛出去，避免兩顆重疊的飄移感）
        if (!throwing) {
        ps.pushPose();
        ps.translate(s * ix + shakeX, iy + shakeY, iz);
        ps.mulPose(Axis.XP.rotationDegrees(rot + shakeR));
        ps.mulPose(Axis.YP.rotationDegrees(-20f * s));
        ps.scale(scale, scale, scale);
        mc.getEntityRenderDispatcher().getItemInHandRenderer().renderItem(p, stack,
            mainRight ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND : ItemDisplayContext.FIRST_PERSON_LEFT_HAND, !mainRight, ps, buf, light);
        ps.popPose();
        }
        arm(ps, buf, light, p, mainRight, mx * s + shakeX, my + shakeY, mz, mrot - shakeR);
    }

    /** 畫一隻手臂：照原版 renderPlayerArm 的變換，x 已含左右方向。 */
    private static void arm(PoseStack ps, MultiBufferSource buf, int light, LocalPlayer p, boolean right, float x, float y, float z, float rotX) {
        float f = right ? 1f : -1f;
        ps.pushPose();
        ps.translate(x, y, z);
        ps.mulPose(Axis.YP.rotationDegrees(f * 45f));
        ps.mulPose(Axis.XP.rotationDegrees(rotX));
        ps.translate(f * -1.0f, 3.6f, 3.5f);
        ps.mulPose(Axis.ZP.rotationDegrees(f * 120f));
        ps.mulPose(Axis.XP.rotationDegrees(200f));
        ps.mulPose(Axis.YP.rotationDegrees(f * -135f));
        ps.translate(f * 5.6f, 0f, 0f);
        PlayerRenderer r = (PlayerRenderer) Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(p);
        if (right) r.renderRightHand(ps, buf, light, p); else r.renderLeftHand(ps, buf, light, p);
        ps.popPose();
    }
}
