package com.provinggrounds.client.anim;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.entity.player.PlayerModelType;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 檔案: BedrockGeoRenderer.java
 * 目的: 將 BedrockGeoModel ＋ BedrockKeyframeAnimator ＋ ProceduralBlendLayer 的骨骼姿態，
 *   以標準階層變換（root -> weapon_anchor/gun_body/slide/magazine/muzzle_point 與虎口軸心 right_arm/left_arm）
 *   右手臂（right_arm）在渲染時是槍身矩陣（weapon_anchor）的子節點：先套槍身姿態，再乘右手在槍身局部座標的握姿。
 *   直接透過 MC 26.3 SubmitNodeCollector 渲染，並動態綁定 AbstractClientPlayer.getSkin()（自動適配 Steve 4px／Alex 3px）。
 */
public final class BedrockGeoRenderer {

    private static final float PX_TO_M = 1.0f / 16.0f;

    public record RenderResult(Matrix4f gunBodyMatrix, Matrix4f muzzleMatrix) {}

    private BedrockGeoRenderer() {}

    public static RenderResult renderFirstPersonRig(
            BedrockGeoModel geo,
            Map<String, BedrockKeyframeAnimator.BonePose> bonePoses,
            AbstractClientPlayer player,
            Identifier gunTexture,
            PoseStack poseStack,
            SubmitNodeCollector collector,
            int light,
            float mirrorX,
            @Nullable Runnable onGunBodyPose) {
        return renderFirstPersonRig(geo, bonePoses, player, gunTexture, poseStack, collector, light, mirrorX,
            onGunBodyPose, null);
    }

    /**
     * @param onMagazinePose 走到 magazine 骨骼（已套用換彈動畫的拔匣／插匣位移）時呼叫：彈匣類配件在這裡疊加，
     *                       才會跟著彈匣一起移動，不會殘留在槍身上。
     */
    public static RenderResult renderFirstPersonRig(
            BedrockGeoModel geo,
            Map<String, BedrockKeyframeAnimator.BonePose> bonePoses,
            AbstractClientPlayer player,
            Identifier gunTexture,
            PoseStack poseStack,
            SubmitNodeCollector collector,
            int light,
            float mirrorX,
            @Nullable Runnable onGunBodyPose,
            @Nullable Runnable onMagazinePose) {
        return renderFirstPersonRig(geo, bonePoses, player, gunTexture, poseStack, collector, light, mirrorX,
            Set.of(), onGunBodyPose, onMagazinePose);
    }

    /** @param hiddenBones 不畫的骨骼（連同子骨骼），例如長槍裝了瞄具時豎起的照門 sights_up。 */
    public static RenderResult renderFirstPersonRig(
            BedrockGeoModel geo,
            Map<String, BedrockKeyframeAnimator.BonePose> bonePoses,
            AbstractClientPlayer player,
            Identifier gunTexture,
            PoseStack poseStack,
            SubmitNodeCollector collector,
            int light,
            float mirrorX,
            Set<String> hiddenBones,
            @Nullable Runnable onGunBodyPose,
            @Nullable Runnable onMagazinePose) {

        boolean slim = player.getSkin().model() == PlayerModelType.SLIM;
        Identifier skinTex = player.getSkin().body().texturePath();
        boolean showRightSleeve = player.isModelPartShown(PlayerModelPart.RIGHT_SLEEVE);
        boolean showLeftSleeve = player.isModelPartShown(PlayerModelPart.LEFT_SLEEVE);

        Matrix4f gunBodyMat = new Matrix4f();
        Matrix4f muzzleMat = new Matrix4f();

        BedrockGeoModel.Bone root = geo.getBone("root");
        if (root != null) {
            renderBoneRecursive(
                geo, root, bonePoses, skinTex, gunTexture, slim,
                showRightSleeve, showLeftSleeve,
                poseStack, collector, light, mirrorX,
                gunBodyMat, muzzleMat, onGunBodyPose, onMagazinePose, hiddenBones
            );
        }
        return new RenderResult(gunBodyMat, muzzleMat);
    }

    private static void renderBoneRecursive(
            BedrockGeoModel geo,
            BedrockGeoModel.Bone bone,
            Map<String, BedrockKeyframeAnimator.BonePose> bonePoses,
            Identifier skinTex,
            Identifier gunTexture,
            boolean slim,
            boolean showRightSleeve,
            boolean showLeftSleeve,
            PoseStack ps,
            SubmitNodeCollector collector,
            int light,
            float mirrorX,
            Matrix4f outGunBodyMat,
            Matrix4f outMuzzleMat,
            @Nullable Runnable onGunBodyPose,
            @Nullable Runnable onMagazinePose,
            Set<String> hiddenBones) {

        if (hiddenBones.contains(bone.name())) return;
        // 右手臂是槍身矩陣的子節點：不在 root 底下畫，改在 weapon_anchor 套用完槍身姿態後才畫（見下方）
        if (rendersUnderWeapon(geo, bone)) return;
        ps.pushPose();
        applyBonePose(ps, bone, bonePoses.get(bone.name()), mirrorX);

        String name = bone.name();
        if ("weapon_anchor".equals(name)) {
            BedrockGeoModel.Bone rightArm = geo.getBone(RIGHT_ARM);
            if (rightArm != null && !hiddenBones.contains(RIGHT_ARM)) {
                ps.pushPose();
                // 槍身局部座標（Gun Local Space）中的右手握姿：PoseStack 已是槍身矩陣，再乘這個局部矩陣，
                // 槍身的任何旋轉（換彈側翻、上揚、後座、收槍、空中慣性）都原封不動傳給手掌與前臂
                ps.mulPose(gunLocalArmMatrix(geo, bonePoses, mirrorX));
                renderBoneContents(geo, rightArm, bonePoses, skinTex, gunTexture, slim, showRightSleeve, showLeftSleeve,
                    ps, collector, light, mirrorX, outGunBodyMat, outMuzzleMat, onGunBodyPose, onMagazinePose, hiddenBones);
                ps.popPose();
            }
        }
        renderBoneContents(geo, bone, bonePoses, skinTex, gunTexture, slim, showRightSleeve, showLeftSleeve,
            ps, collector, light, mirrorX, outGunBodyMat, outMuzzleMat, onGunBodyPose, onMagazinePose, hiddenBones);
        ps.popPose();
    }

    public static final String RIGHT_ARM = "right_arm";

    /** 右手臂與槍身同掛 root（標準骨架）時，渲染層把右手臂改掛到 weapon_anchor 底下。 */
    public static boolean rendersUnderWeapon(BedrockGeoModel geo, BedrockGeoModel.Bone bone) {
        if (!RIGHT_ARM.equals(bone.name())) return false;
        BedrockGeoModel.Bone weapon = geo.getBone("weapon_anchor");
        return weapon != null && java.util.Objects.equals(weapon.parent(), bone.parent());
    }

    /**
     * 右手臂在槍身局部座標的矩陣＝（槍身骨骼矩陣）⁻¹ ×（右手臂骨骼矩陣），兩者用與 applyBonePose 完全相同的組合（含鏡像）。
     * 渲染時 PoseStack 已在槍身矩陣上，乘上它就得到右手臂；純數學、可單元測試。
     */
    public static Matrix4f gunLocalArmMatrix(BedrockGeoModel geo, Map<String, BedrockKeyframeAnimator.BonePose> bonePoses,
                                             float mirrorX) {
        PoseStack w = new PoseStack();
        applyBonePose(w, geo.getBone("weapon_anchor"), bonePoses.get("weapon_anchor"), mirrorX);
        PoseStack a = new PoseStack();
        applyBonePose(a, geo.getBone(RIGHT_ARM), bonePoses.get(RIGHT_ARM), mirrorX);
        return new Matrix4f(w.last().pose()).invert().mul(a.last().pose());
    }

    /** 畫一根骨骼的方塊與子骨骼；PoseStack 已套好這根骨骼的姿勢。 */
    private static void renderBoneContents(
            BedrockGeoModel geo,
            BedrockGeoModel.Bone bone,
            Map<String, BedrockKeyframeAnimator.BonePose> bonePoses,
            Identifier skinTex,
            Identifier gunTexture,
            boolean slim,
            boolean showRightSleeve,
            boolean showLeftSleeve,
            PoseStack ps,
            SubmitNodeCollector collector,
            int light,
            float mirrorX,
            Matrix4f outGunBodyMat,
            Matrix4f outMuzzleMat,
            @Nullable Runnable onGunBodyPose,
            @Nullable Runnable onMagazinePose,
            Set<String> hiddenBones) {
        String name = bone.name();
        if ("gun_body".equals(name)) {
            outGunBodyMat.set(ps.last().pose());
            if (onGunBodyPose != null) {
                onGunBodyPose.run();
            }
        } else if ("magazine".equals(name)) {
            if (onMagazinePose != null) {
                onMagazinePose.run();
            }
        } else if ("muzzle_point".equals(name)) {
            Vector3f mp = new Vector3f(bone.pivot()).mul(PX_TO_M);
            outMuzzleMat.set(ps.last().pose()).translate(mp.x * mirrorX, mp.y, mp.z);
        }

        if (!bone.cubes().isEmpty()) {
            boolean armBone = bone.cubes().stream().anyMatch(BedrockGeoModel.Cube::isArmSegment);
            if (armBone) {
                boolean isLeft = name.startsWith("left_");
                boolean showSleeve = isLeft ? showLeftSleeve : showRightSleeve;
                collector.submitCustomGeometry(ps, RenderTypes.entityTranslucent(skinTex), (pose, vc) -> {
                    for (BedrockGeoModel.Cube c : bone.cubes()) {
                        BedrockGeoModel.AdaptedArmCube adapted = BedrockGeoModel.adaptArmCubeForSkin(c, slim);
                        emitArmBox(vc, pose, adapted.origin(), adapted.size(),
                            adapted.texU(), adapted.texV(), adapted.boxW(), adapted.boxH(), adapted.boxD(),
                            64.0f, 64.0f, light, 0.0f);
                        // 袖口外層僅套於前臂（forearm），指掌（hand）保留皮膚拳頭與腕帶細節
                        if (showSleeve && name.endsWith("_forearm")) {
                            emitArmBox(vc, pose, adapted.origin(), adapted.size(),
                                adapted.sleeveU(), adapted.sleeveV(), adapted.boxW(), adapted.boxH(), adapted.boxD(),
                                64.0f, 64.0f, light, adapted.inflate());
                        }
                    }
                });
            } else {
                float texW = Math.max(1.0f, geo.description().textureWidth());
                float texH = Math.max(1.0f, geo.description().textureHeight());
                List<BedrockGeoModel.Cube> cubes = bone.cubes();
                collector.submitCustomGeometry(ps, RenderTypes.entityTranslucent(gunTexture), (pose, vc) -> {
                    PoseStack localStack = new PoseStack();
                    localStack.last().pose().set(pose.pose());
                    localStack.last().normal().set(pose.normal());
                    for (BedrockGeoModel.Cube c : cubes) {
                        localStack.pushPose();
                        if (c.pivot() != null && c.rotationDeg().lengthSquared() > 1e-6f) {
                            Vector3f cp = c.pivot();
                            localStack.translate(cp.x * PX_TO_M * mirrorX, cp.y * PX_TO_M, cp.z * PX_TO_M);
                            if (Math.abs(c.rotationDeg().z) > 1e-4f) localStack.rotate(Axis.ZP.rotationDegrees(c.rotationDeg().z * mirrorX));
                            if (Math.abs(c.rotationDeg().y) > 1e-4f) localStack.rotate(Axis.YP.rotationDegrees(c.rotationDeg().y * mirrorX));
                            if (Math.abs(c.rotationDeg().x) > 1e-4f) localStack.rotate(Axis.XP.rotationDegrees(c.rotationDeg().x));
                            localStack.translate(-cp.x * PX_TO_M * mirrorX, -cp.y * PX_TO_M, -cp.z * PX_TO_M);
                        }
                        emitFaceUvBox(vc, localStack.last(), c, texW, texH, light);
                        localStack.popPose();
                    }
                });
            }
        }

        for (String childName : bone.childrenNames()) {
            BedrockGeoModel.Bone child = geo.getBone(childName);
            if (child != null) {
                renderBoneRecursive(
                    geo, child, bonePoses, skinTex, gunTexture, slim,
                    showRightSleeve, showLeftSleeve,
                    ps, collector, light, mirrorX,
                    outGunBodyMat, outMuzzleMat, onGunBodyPose, onMagazinePose, hiddenBones
                );
            }
        }
    }

    public static void applyBonePose(PoseStack ps, BedrockGeoModel.Bone bone,
                                     @Nullable BedrockKeyframeAnimator.BonePose anim, float mirrorX) {
        if (anim != null) {
            ps.translate(anim.position.x * PX_TO_M * mirrorX, anim.position.y * PX_TO_M, anim.position.z * PX_TO_M);
        }
        float px = bone.pivot().x * PX_TO_M * mirrorX;
        float py = bone.pivot().y * PX_TO_M;
        float pz = bone.pivot().z * PX_TO_M;
        ps.translate(px, py, pz);

        float rx = bone.rotationDeg().x + (anim != null ? anim.rotationDeg.x : 0.0f);
        float ry = (bone.rotationDeg().y + (anim != null ? anim.rotationDeg.y : 0.0f)) * mirrorX;
        float rz = (bone.rotationDeg().z + (anim != null ? anim.rotationDeg.z : 0.0f)) * mirrorX;
        if (Math.abs(rz) > 1e-4f) ps.rotate(Axis.ZP.rotationDegrees(rz));
        if (Math.abs(ry) > 1e-4f) ps.rotate(Axis.YP.rotationDegrees(ry));
        if (Math.abs(rx) > 1e-4f) ps.rotate(Axis.XP.rotationDegrees(rx));

        if (anim != null && (Math.abs(anim.scale.x - 1.0f) > 1e-4f
                || Math.abs(anim.scale.y - 1.0f) > 1e-4f
                || Math.abs(anim.scale.z - 1.0f) > 1e-4f)) {
            ps.scale(anim.scale.x, anim.scale.y, anim.scale.z);
        }
        ps.translate(-px, -py, -pz);
    }

    private static void emitArmBox(VertexConsumer vc, PoseStack.Pose pose,
                                   Vector3f originPx, Vector3f sizePx,
                                   int u, int v, int w, int h, int d,
                                   float texW, float texH, int light, float inflatePx) {
        float x0 = (originPx.x - inflatePx) * PX_TO_M;
        float y0 = (originPx.y - inflatePx) * PX_TO_M;
        float z0 = (originPx.z - inflatePx) * PX_TO_M;
        float x1 = (originPx.x + sizePx.x + inflatePx) * PX_TO_M;
        float y1 = (originPx.y + sizePx.y + inflatePx) * PX_TO_M;
        float z1 = (originPx.z + sizePx.z + inflatePx) * PX_TO_M;

        // 對應 64x64 玩家 Skin 手臂 Box UV 展開（+Z 朝後肩、-Z 朝前拳、+Y 朝上方背脊，嚴格採向外逆時針繞序）
        quad(vc, pose, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, u + d, v + d, u + d + w, v + d + h, texW, texH, light, 0, 1, 0);          // +Y 頂面
        quad(vc, pose, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, u + d + w + d, v + d, u + d + 2 * w + d, v + d + h, texW, texH, light, 0, -1, 0); // -Y 底面
        quad(vc, pose, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, u + d + w, v, u + d + 2 * w, v + d, texW, texH, light, 0, 0, -1);          // -Z 拳端
        quad(vc, pose, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, u + d, v, u + d + w, v + d, texW, texH, light, 0, 0, 1);                  // +Z 腕/肩端
        quad(vc, pose, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, u, v + d, u + d, v + d + h, texW, texH, light, -1, 0, 0);                  // -X 外側
        quad(vc, pose, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, u + d + w, v + d, u + 2 * d + w, v + d + h, texW, texH, light, 1, 0, 0);  // +X 內側
    }

    private static void emitFaceUvBox(VertexConsumer vc, PoseStack.Pose pose, BedrockGeoModel.Cube c,
                                      float texW, float texH, int light) {
        float x0 = (c.origin().x - c.inflate()) * PX_TO_M;
        float y0 = (c.origin().y - c.inflate()) * PX_TO_M;
        float z0 = (c.origin().z - c.inflate()) * PX_TO_M;
        float x1 = (c.origin().x + c.size().x + c.inflate()) * PX_TO_M;
        float y1 = (c.origin().y + c.size().y + c.inflate()) * PX_TO_M;
        float z1 = (c.origin().z + c.size().z + c.inflate()) * PX_TO_M;

        emitFace(vc, pose, c.faceUvs().get("north"), x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, texW, texH, light, 0, 0, -1);
        emitFace(vc, pose, c.faceUvs().get("south"), x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, texW, texH, light, 0, 0, 1);
        emitFace(vc, pose, c.faceUvs().get("west"),  x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, texW, texH, light, -1, 0, 0);
        emitFace(vc, pose, c.faceUvs().get("east"),  x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, texW, texH, light, 1, 0, 0);
        emitFace(vc, pose, c.faceUvs().get("up"),    x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, texW, texH, light, 0, 1, 0);
        emitFace(vc, pose, c.faceUvs().get("down"),  x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, texW, texH, light, 0, -1, 0);
    }

    private static void emitFace(VertexConsumer vc, PoseStack.Pose pose, @Nullable BedrockGeoModel.FaceUv f,
                                 float ax, float ay, float az, float bx, float by, float bz,
                                 float cx, float cy, float cz, float dx, float dy, float dz,
                                 float texW, float texH, int light, float nx, float ny, float nz) {
        if (f == null) return;
        quad(vc, pose, ax, ay, az, bx, by, bz, cx, cy, cz, dx, dy, dz,
            f.u(), f.v(), f.u() + f.uSize(), f.v() + f.vSize(), texW, texH, light, nx, ny, nz);
    }

    private static void quad(VertexConsumer vc, PoseStack.Pose pose,
                             float ax, float ay, float az, float bx, float by, float bz,
                             float cx, float cy, float cz, float dx, float dy, float dz,
                             float u0Px, float v0Px, float u1Px, float v1Px,
                             float texW, float texH, int light, float nx, float ny, float nz) {
        float u0 = u0Px / texW, v0 = v0Px / texH, u1 = u1Px / texW, v1 = v1Px / texH;
        vc.addVertex(pose, ax, ay, az).setColor(255, 255, 255, 255).setUv(u0, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, bx, by, bz).setColor(255, 255, 255, 255).setUv(u1, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, cx, cy, cz).setColor(255, 255, 255, 255).setUv(u1, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, dx, dy, dz).setColor(255, 255, 255, 255).setUv(u0, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
    }
}
