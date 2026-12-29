package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.block.AirdropCrateBlock;
import com.provinggrounds.block.PortBlocks.Part;
import com.provinggrounds.client.ClientCargoShip;
import com.provinggrounds.data.HarborPort;
import com.provinggrounds.data.HarborWorks;
import com.provinggrounds.modes.br.CargoShip;
import com.provinggrounds.network.CargoShipPacket;
import com.provinggrounds.registry.PGBlocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 檔案: CargoShipRenderer.java（第 29 批，只在客戶端）
 * 目的: 畫航行中的貨輪（方塊清單與伺服器放的真方塊同一份 {@link HarborWorks}）與龍門吊的活動部分（橫樑、滑車、鋼索、吊著的貨櫃）。
 *   只畫看得到的面；位置由 {@link ClientCargoShip} 依伺服器階段推算。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class CargoShipRenderer {

    private CargoShipRenderer() {}

    /** 一個方形面：相對船中心（停靠時）的方塊中心座標與朝向。 */
    private record Face(float x, float y, float z, Direction dir, Part part) {}

    private static List<Face> faces = List.of();
    private static int builtTurn = -1, builtSide, builtBoxes;

    private static final int DAY = LightTexture.pack(0, 15);

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END || mc.level == null || mc.isPaused()) return;
        ClientCargoShip.tick();
        CargoShipPacket p = ClientCargoShip.get();
        if (p == null || p.phase() != CargoShip.Phase.SAIL_IN && p.phase() != CargoShip.Phase.SAIL_OUT) return;
        HarborPort.Pose pose = ClientCargoShip.pose(0);
        if (pose == null) return;
        // 船頭兩側的水花
        for (int i = 0; i < 6; i++) {
            double f = 17 - mc.level.random.nextDouble() * 8, b = (mc.level.random.nextBoolean() ? 1 : -1) * 4.4;
            Vec3 at = world(p.site(), pose.u() + pose.hu() * f - pose.hv() * b, HarborPort.SHIP_V + pose.v() + pose.hv() * f + pose.hu() * b);
            mc.level.addParticle(ParticleTypes.SPLASH, true, at.x, p.site().waterY() + 1.0, at.z, 0, 0.15, 0);
        }
    }

    private static Vec3 world(HarborPort.Site s, double u, double v) {
        return new Vec3(s.ox() + 0.5 + HarborPort.dx(s.turn(), u, v), s.waterY(), s.oz() + 0.5 + HarborPort.dz(s.turn(), u, v));
    }

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) return;
        CargoShipPacket p = ClientCargoShip.get();
        Minecraft mc = Minecraft.getInstance();
        if (p == null || mc.level == null || mc.level.dimension() != net.minecraft.world.level.Level.OVERWORLD) return;
        float partial = mc.isPaused() ? 1f : event.getPartialTick();
        MultiBufferSource.BufferSource buf = mc.renderBuffers().bufferSource();
        PoseStack ps = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        boolean any = ship(event, mc, p, ps, buf, cam, partial);
        any |= crane(event, mc, p, ps, buf, cam, partial);
        if (any) buf.endBatch();
    }

    private static boolean ship(RenderLevelStageEvent event, Minecraft mc, CargoShipPacket p, PoseStack ps, MultiBufferSource buf, Vec3 cam, float partial) {
        HarborPort.Pose pose = ClientCargoShip.pose(partial);
        if (pose == null) return false;
        HarborPort.Site s = p.site();
        Vec3 c = world(s, pose.u(), HarborPort.SHIP_V + pose.v());
        if (!event.getFrustum().isVisible(new AABB(c, c).inflate(22, 14, 22))) return false;
        build(s, ClientCargoShip.loaded() ? p.containers() : 0);
        double rest = Math.atan2(HarborPort.dz(s.turn(), -s.side(), 0.0), HarborPort.dx(s.turn(), -s.side(), 0.0));
        double now = Math.atan2(HarborPort.dz(s.turn(), pose.hu(), pose.hv()), HarborPort.dx(s.turn(), pose.hu(), pose.hv()));
        ps.pushPose();
        ps.translate(c.x - cam.x, c.y - cam.y, c.z - cam.z);
        ps.mulPose(Axis.YP.rotation((float) (rest - now)));
        VertexConsumer vc = buf.getBuffer(Sheets.cutoutBlockSheet());
        TextureAtlasSprite[] tex = sprites(mc);
        for (Face f : faces) {
            face(ps, vc, tex[f.part.ordinal()], f.dir, f.x - 0.5f, f.y, f.z - 0.5f, f.x + 0.5f, f.y + 1, f.z + 0.5f,
                f.part == Part.LAMP ? LightTexture.FULL_BRIGHT : DAY);
        }
        ps.popPose();
        return true;
    }

    private static TextureAtlasSprite[] sprites(Minecraft mc) {
        Part[] all = Part.values();
        TextureAtlasSprite[] out = new TextureAtlasSprite[all.length];
        for (Part q : all) out[q.ordinal()] = sprite(mc, q);
        return out;
    }

    static TextureAtlasSprite sprite(Minecraft mc, Part p) { return mc.getBlockRenderer().getBlockModelShaper().getParticleIcon(p.state()); }

    /** 依方位與載貨數建立要畫的面（鄰格也是船就不畫），同樣條件只算一次。 */
    private static void build(HarborPort.Site s, int boxes) {
        if (builtTurn == s.turn() && builtSide == s.side() && builtBoxes == boxes) return;
        List<HarborWorks.Cell> cells = new ArrayList<>(HarborWorks.ship(s.side()));
        for (int i = 0; i < boxes; i++) cells.addAll(HarborWorks.supply(s.side(), i));
        Set<Long> solid = new HashSet<>();
        for (HarborWorks.Cell c : cells) solid.add(key(HarborPort.dx(s.turn(), c.u(), c.v() - HarborPort.SHIP_V), c.y(), HarborPort.dz(s.turn(), c.u(), c.v() - HarborPort.SHIP_V)));
        List<Face> out = new ArrayList<>();
        for (HarborWorks.Cell c : cells) {
            int x = HarborPort.dx(s.turn(), c.u(), c.v() - HarborPort.SHIP_V), z = HarborPort.dz(s.turn(), c.u(), c.v() - HarborPort.SHIP_V);
            for (Direction d : Direction.values()) {
                if (!solid.contains(key(x + d.getStepX(), c.y() + d.getStepY(), z + d.getStepZ()))) out.add(new Face(x, c.y(), z, d, c.part()));
            }
        }
        faces = out;
        builtTurn = s.turn();
        builtSide = s.side();
        builtBoxes = boxes;
    }

    private static long key(int x, int y, int z) { return ((long) (x + 100) << 20) | ((z + 100) << 10) | (y + 100); }

    // ── 吊臂 ────────────────────────────────────────────────────────────────

    private static boolean crane(RenderLevelStageEvent event, Minecraft mc, CargoShipPacket p, PoseStack ps, MultiBufferSource buf, Vec3 cam, float partial) {
        HarborPort.Site s = p.site();
        // 碼頭還沒蓋好（準備階段）時區塊裡沒有軌道，不畫浮空的吊臂
        if (!mc.level.getBlockState(s.at(0, s.waterY() + HarborWorks.BEAM_Y - 1, 1)).is(Part.STEEL.state().getBlock())) return false;
        Vec3 mid = world(s, 0, 8).add(0, 8, 0);
        if (!event.getFrustum().isVisible(new AABB(mid, mid).inflate(20, 9, 20))) return false;
        HarborWorks.Crane c = p.phase() == CargoShip.Phase.UNLOADING ? HarborWorks.crane(s.side(), p.containers(), ClientCargoShip.age(partial))
            : p.phase() == CargoShip.Phase.STAYING ? HarborWorks.crane(s.side(), p.containers(), p.containers() * HarborWorks.CYCLE + ClientCargoShip.age(partial))
            : HarborWorks.IDLE;
        VertexConsumer vc = buf.getBuffer(Sheets.cutoutBlockSheet());
        TextureAtlasSprite steel = sprite(mc, Part.STEEL), dark = sprite(mc, Part.HULL_DARK);
        ps.pushPose();
        ps.translate(s.ox() + 0.5 - cam.x, s.waterY() - cam.y, s.oz() + 0.5 - cam.z);
        int t = s.turn();
        for (int v = 0; v <= HarborPort.SHIP_V + 2; v++) part(ps, vc, steel, t, c.u() - 0.5, c.u() + 0.5, HarborWorks.BEAM_Y, HarborWorks.BEAM_Y + 1, v - 0.5, v + 0.5);
        part(ps, vc, dark, t, c.u() - 0.8, c.u() + 0.8, HarborWorks.BEAM_Y - 0.5, HarborWorks.BEAM_Y, c.v() - 0.8, c.v() + 0.8);
        double top = c.y() + 2; // 吊著的貨櫃頂面（中心格底 y、高 3 格）
        for (int a = -1; a <= 1; a += 2) for (int b = -1; b <= 1; b += 2) {
            part(ps, vc, dark, t, c.u() + a * 0.6 - 0.05, c.u() + a * 0.6 + 0.05, top + 0.25, HarborWorks.BEAM_Y - 0.5, c.v() + b * 0.6 - 0.05, c.v() + b * 0.6 + 0.05);
        }
        part(ps, vc, steel, t, c.u() - 1.2, c.u() + 1.2, top, top + 0.25, c.v() - 1.2, c.v() + 1.2);
        if (c.box()) {
            ps.pushPose();
            ps.translate(HarborPort.dx(t, c.u(), c.v()) - 0.5, c.y(), HarborPort.dz(t, c.u(), c.v()) - 0.5);
            mc.getBlockRenderer().getModelRenderer().renderModel(ps.last(), vc, null,
                mc.getBlockRenderer().getBlockModel(PGBlocks.CRATE_AIRDROP.get().defaultBlockState().setValue(AirdropCrateBlock.CARGO, true)),
                1f, 1f, 1f, DAY, OverlayTexture.NO_OVERLAY);
            ps.popPose();
        }
        ps.popPose();
        return true;
    }

    /** 碼頭座標的長方體。 */
    private static void part(PoseStack ps, VertexConsumer vc, TextureAtlasSprite tex, int turn, double u0, double u1, double y0, double y1, double v0, double v1) {
        double xa = HarborPort.dx(turn, u0, v0), xb = HarborPort.dx(turn, u1, v1), za = HarborPort.dz(turn, u0, v0), zb = HarborPort.dz(turn, u1, v1);
        cuboid(ps, vc, tex, (float) Math.min(xa, xb), (float) y0, (float) Math.min(za, zb), (float) Math.max(xa, xb), (float) y1, (float) Math.max(za, zb), DAY);
    }

    static void cuboid(PoseStack ps, VertexConsumer vc, TextureAtlasSprite tex, float x0, float y0, float z0, float x1, float y1, float z1, int light) {
        for (Direction d : Direction.values()) face(ps, vc, tex, d, x0, y0, z0, x1, y1, z1, light);
    }

    /** 長方體的一面（從外面看逆時針）；貼圖每格 16 像素，不滿一格的面只取對應的部分。 */
    private static void face(PoseStack ps, VertexConsumer vc, TextureAtlasSprite tex, Direction d, float x0, float y0, float z0, float x1, float y1, float z1, int light) {
        float w = Math.min(16, 16 * (d.getAxis() == Direction.Axis.X ? z1 - z0 : x1 - x0)), h = Math.min(16, 16 * (d.getAxis() == Direction.Axis.Y ? z1 - z0 : y1 - y0));
        float ua = tex.getU(0), ub = tex.getU(w), va = tex.getV(0), vb = tex.getV(h);
        switch (d) { // 依序：左上、左下、右下、右上
            case UP -> quad(ps, vc, d, light, ua, ub, va, vb, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0);
            case DOWN -> quad(ps, vc, d, light, ua, ub, va, vb, x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1);
            case NORTH -> quad(ps, vc, d, light, ua, ub, va, vb, x1, y1, z0, x1, y0, z0, x0, y0, z0, x0, y1, z0);
            case SOUTH -> quad(ps, vc, d, light, ua, ub, va, vb, x0, y1, z1, x0, y0, z1, x1, y0, z1, x1, y1, z1);
            case WEST -> quad(ps, vc, d, light, ua, ub, va, vb, x0, y1, z0, x0, y0, z0, x0, y0, z1, x0, y1, z1);
            case EAST -> quad(ps, vc, d, light, ua, ub, va, vb, x1, y1, z1, x1, y0, z1, x1, y0, z0, x1, y1, z0);
        }
    }

    private static void quad(PoseStack ps, VertexConsumer vc, Direction d, int light, float ua, float ub, float va, float vb, float... p) {
        for (int i = 0; i < 4; i++) {
            vc.vertex(ps.last().pose(), p[i * 3], p[i * 3 + 1], p[i * 3 + 2]).color(255, 255, 255, 255).uv(i < 2 ? ua : ub, i == 0 || i == 3 ? va : vb)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(ps.last().normal(), d.getStepX(), d.getStepY(), d.getStepZ()).endVertex();
        }
    }
}
