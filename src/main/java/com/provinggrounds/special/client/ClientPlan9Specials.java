package com.provinggrounds.special.client;

import com.mojang.blaze3d.vertex.*;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.PgClientCompat;
import com.provinggrounds.ui.PgClientGunOps;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.network.Plan9SyncPacket;
import com.provinggrounds.special.SpecialHooks;
import com.provinggrounds.special.SpecialRegistry;
import com.provinggrounds.ui.DamageIndicator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.block.BlockModelRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.TriState;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: ClientPlan9Specials.java
 * 目的: 計畫書 9 新增特殊道具的客戶端表現：
 *   - 強制抬頭（欸你看／欸你們看）
 *   - 領域展開（半徑 20 格半透明紫色圓頂結界）
 *   - 敵我不分（隱藏名條；史蒂夫外觀與隱藏護甲在 PlayerSkinMixin／ArmorHideMixin）
 *   - 被害妄想症（隨機假受擊方向指示器＋地圖假紅點）
 *   - 走火詛咒（持槍強制開火）
 *   - 溜冰鞋（放開方向鍵不減速，撞到方塊停下）
 *   - 顯示干擾器（隱藏所有抬頭顯示器）
 *   - 擬態（把玩家畫成物資箱方塊、隱藏名條）
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientPlan9Specials {

    private static volatile List<Plan9SyncPacket.DomainInfo> domains = List.of();
    private static volatile java.util.Map<java.util.UUID, Byte> freeSkydive = java.util.Map.of();

    /** 被害妄想症的假敵人地圖標記。 */
    public record FakeEnemy(double x, double z, float yaw, int age) {}
    private static final List<FakeEnemy> FAKE_ENEMIES = new ArrayList<>();
    private static int paranoiaHitCd = 0;

    /** 溜冰鞋滑行狀態（計畫書 10：未撞牆線性加速，高速撞牆發封包受傷）。 */
    private static double slideDirX = 0, slideDirZ = 0, slideSpeed = 0;
    private static boolean sliding = false;

    private ClientPlan9Specials() {}

    public static void setDomains(List<Plan9SyncPacket.DomainInfo> list) {
        domains = List.copyOf(list);
    }

    public static void setFreeSkydive(java.util.Map<java.util.UUID, Byte> map) {
        freeSkydive = java.util.Map.copyOf(map);
    }

    public static byte freeSkydiveState(java.util.UUID id) {
        Byte b = freeSkydive.get(id);
        return b == null ? 0 : b;
    }

    public static List<FakeEnemy> fakeEnemies() {
        return FAKE_ENEMIES;
    }

    public static void clear() {
        domains = List.of();
        freeSkydive = java.util.Map.of();
        FAKE_ENEMIES.clear();
        slideDirX = slideDirZ = slideSpeed = 0;
        sliding = false;
        SpecialHooks.clearClient();
    }

    public static void forceLookUp() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return;
        p.setXRot(-90f);
        p.xRotO = -90f;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null) { clear(); return; }

        // 走火詛咒：拿著槍就強制開火
        if (p.hasEffect(SpecialRegistry.MISFIRE) && mc.gui.screen() == null && GunCompat.holdsGun(p)) {
            PgClientGunOps.forceShoot(p);
        }

        // 被害妄想症：假受擊方向指示器＋假敵人地圖紅點
        if (p.hasEffect(SpecialRegistry.PARANOIA)) {
            var rnd = p.getRandom();
            if (--paranoiaHitCd <= 0) {
                paranoiaHitCd = 15 + rnd.nextInt(30);
                double ang = rnd.nextDouble() * Math.PI * 2;
                Vec3 fakeFrom = p.position().add(Math.cos(ang) * 15, 0, Math.sin(ang) * 15);
                DamageIndicator.addFakeHit(fakeFrom);
                p.playSound(SoundEvents.PLAYER_HURT, 0.25f, 0.9f + rnd.nextFloat() * 0.2f);
            }
            if (p.tickCount % 12 == 0) {
                if (FAKE_ENEMIES.size() < 4 || rnd.nextInt(3) == 0) {
                    if (FAKE_ENEMIES.size() >= 4) FAKE_ENEMIES.remove(0);
                    double ang = rnd.nextDouble() * Math.PI * 2;
                    double dist = 8 + rnd.nextDouble() * 28;
                    FAKE_ENEMIES.add(new FakeEnemy(p.getX() + Math.cos(ang) * dist, p.getZ() + Math.sin(ang) * dist, rnd.nextFloat() * 360f, 0));
                }
            }
            for (int i = 0; i < FAKE_ENEMIES.size(); i++) {
                FakeEnemy f = FAKE_ENEMIES.get(i);
                FAKE_ENEMIES.set(i, new FakeEnemy(f.x(), f.z(), f.yaw(), f.age() + 1));
            }
            FAKE_ENEMIES.removeIf(f -> f.age() > 60);
        } else {
            FAKE_ENEMIES.clear();
            paranoiaHitCd = 0;
        }

        // 溜冰鞋（計畫書 10）：未撞到牆壁時速度線性上漲，速度過快撞牆會依速度比例受傷
        if (p.hasEffect(SpecialRegistry.ICE_SKATES)) {
            if (p.horizontalCollision) {
                if (sliding && slideSpeed >= 0.45) {
                    com.provinggrounds.network.PGNetwork.sendToServer(new com.provinggrounds.network.IceSkateCrashPacket((float) slideSpeed));
                }
                slideDirX = slideDirZ = slideSpeed = 0;
                sliding = false;
            } else {
                Vec2 mv = p.input.getMoveVector();
                float fwd = mv.y, left = mv.x;
                boolean hasInput = Math.abs(fwd) > 0.01f || Math.abs(left) > 0.01f;
                Vec3 dm = p.getDeltaMovement();
                if (hasInput) {
                    float yawRad = p.getYRot() * ((float) Math.PI / 180f);
                    double fx = -Math.sin(yawRad), fz = Math.cos(yawRad);
                    double ix = fx * fwd + fz * left, iz = fz * fwd - fx * left;
                    double ilen = Math.hypot(ix, iz);
                    if (ilen > 1e-4) {
                        ix /= ilen; iz /= ilen;
                        if (!sliding) {
                            slideDirX = ix; slideDirZ = iz;
                            slideSpeed = Math.max(0.24, Math.hypot(dm.x, dm.z));
                            sliding = true;
                        } else {
                            double dot = slideDirX * ix + slideDirZ * iz;
                            if (dot < -0.3) {
                                // 反向輸入：先平順煞車（不轉向、不反向彈射），停到很慢才改朝新方向起步
                                slideSpeed = Math.max(0.0, slideSpeed - 0.04);
                                if (slideSpeed <= 0.08) { slideDirX = ix; slideDirZ = iz; slideSpeed = 0.08; }
                            } else {
                                // 緩緩轉向＋速度線性上升
                                slideDirX = slideDirX * (1 - 0.18) + ix * 0.18;
                                slideDirZ = slideDirZ * (1 - 0.18) + iz * 0.18;
                                double dl = Math.hypot(slideDirX, slideDirZ);
                                if (dl > 1e-4) { slideDirX /= dl; slideDirZ /= dl; }
                                slideSpeed = Math.min(1.45, slideSpeed + 0.014);
                            }
                        }
                        p.setDeltaMovement(slideDirX * slideSpeed, dm.y, slideDirZ * slideSpeed);
                    }
                } else if (sliding) {
                    slideSpeed = Math.min(1.45, slideSpeed + 0.014);
                    p.setDeltaMovement(slideDirX * slideSpeed, dm.y, slideDirZ * slideSpeed);
                }
            }
        } else {
            slideDirX = slideDirZ = slideSpeed = 0;
            sliding = false;
        }
    }

    /** 顯示干擾器：隱藏準心、血條、彈藥數、快捷欄、小地圖等所有抬頭顯示器。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderOverlay(RenderGuiLayerEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.player.hasEffect(SpecialRegistry.HUD_JAM)) {
            event.setCanceled(true);
        }
    }

    /** 敵我不分與擬態：隱藏頭頂 ID 名條。 */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onNameTag(RenderNameTagEvent.CanRender event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (mc.player.hasEffect(SpecialRegistry.VIEW_SWAP)) { // 視角互換：看不到任何人的 ID
            event.setCanRender(TriState.FALSE);
            return;
        }
        if (SpecialHooks.showAsSteve(mc.player, event.getEntity())) {
            event.setCanRender(TriState.FALSE);
            return;
        }
        if (event.getEntity() instanceof Player p && SpecialHooks.CLIENT_MIMIC.containsKey(p.getUUID())) {
            event.setCanRender(TriState.FALSE);
        }
    }

    /** 擬態：取消繪製玩家模型，改在腳下繪製物資箱方塊。 */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRenderLiving(RenderLivingEvent.Pre<?, ?, ?> event) {
        BlockModelRenderState blockState = event.getRenderState().getRenderData(PgClientCompat.MIMIC_BLOCK_KEY);
        if (blockState == null) return;
        event.setCanceled(true);
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        pose.translate(-0.5, 0.0, -0.5);
        blockState.submit(pose, event.getSubmitNodeCollector(), event.getRenderState().lightCoords,
            OverlayTexture.NO_OVERLAY, event.getRenderState().outlineColor);
        pose.popPose();
    }

    /** 領域展開：在世界裡繪製半徑 20 格半透明紫色封閉球形結界。 */
    @SubscribeEvent
    public static void onRenderLevel(SubmitCustomGeometryEvent event) {
        if (domains.isEmpty()) return;
        Vec3 cam = event.getLevelRenderState().cameraRenderState.pos;
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        event.getSubmitNodeCollector().submitCustomGeometry(pose, RenderTypes.debugQuads(), (p, vc) -> {
            Matrix4f m = p.pose();
            for (Plan9SyncPacket.DomainInfo d : domains) {
                drawDome(vc, m, d.x(), d.y(), d.z(), d.radius());
            }
        });
        pose.popPose();
    }

    private static void drawDome(VertexConsumer buf, Matrix4f m, double cx, double cy, double cz, double r) {
        int latSteps = 14, lonSteps = 28;
        for (int i = 0; i < latSteps; i++) {
            double phi0 = -Math.PI / 2 + Math.PI * i / latSteps;
            double phi1 = -Math.PI / 2 + Math.PI * (i + 1) / latSteps;
            double y0 = cy + Math.sin(phi0) * r, y1 = cy + Math.sin(phi1) * r;
            double r0 = Math.cos(phi0) * r, r1 = Math.cos(phi1) * r;
            int alpha = (i % 2 == 0) ? 55 : 35;
            for (int j = 0; j < lonSteps; j++) {
                double th0 = Math.PI * 2 * j / lonSteps, th1 = Math.PI * 2 * (j + 1) / lonSteps;
                float x00 = (float) (cx + Math.cos(th0) * r0), z00 = (float) (cz + Math.sin(th0) * r0);
                float x10 = (float) (cx + Math.cos(th1) * r0), z10 = (float) (cz + Math.sin(th1) * r0);
                float x11 = (float) (cx + Math.cos(th1) * r1), z11 = (float) (cz + Math.sin(th1) * r1);
                float x01 = (float) (cx + Math.cos(th0) * r1), z01 = (float) (cz + Math.sin(th0) * r1);
                buf.addVertex(m, x00, (float) y0, z00).setColor(120, 40, 200, alpha);
                buf.addVertex(m, x10, (float) y0, z10).setColor(120, 40, 200, alpha);
                buf.addVertex(m, x11, (float) y1, z11).setColor(90, 25, 160, alpha);
                buf.addVertex(m, x01, (float) y1, z01).setColor(90, 25, 160, alpha);
            }
        }
    }
}
