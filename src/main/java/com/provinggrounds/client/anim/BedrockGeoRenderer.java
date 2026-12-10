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
 *   雙臂是「手掌＋小臂＋手肘＋大臂」兩節骨架：小臂／大臂由 FirstPersonArmIk（2-Bone IK）每幀解算，大臂肩膀端錨定 root 的肩窩 locator。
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

    /** 肩窩錨點 locator 名稱（root 骨骼上，root 空間 px）。 */
    public static String shoulderLocator(String armBone) {
        return armBone.startsWith("left_") ? "left_shoulder" : "right_shoulder";
    }

    /**
     * 手臂根骨骼（right_arm／left_arm）底下小臂與大臂的 IK 局部矩陣（公尺、已鏡像，直接乘在手臂骨骼的 PoseStack 上）。
     * 不是手臂根骨骼、geo 沒有大臂骨骼或肩窩 locator（舊模型）時回傳空表，照舊用骨骼姿勢畫。
     */
    public static Map<String, Matrix4f> armIkSegments(BedrockGeoModel geo, BedrockGeoModel.Bone armBone,
                                                      Map<String, BedrockKeyframeAnimator.BonePose> bonePoses, float mirrorX) {
        FirstPersonArmIk.Segments seg = armIkSolve(geo, armBone.name(), bonePoses);
        if (seg == null) return Map.of();
        String side = armBone.name().substring(0, armBone.name().length() - "_arm".length());
        return Map.of(side + "_forearm", toRenderSpace(seg.forearm(), mirrorX),
            side + "_upper_arm", toRenderSpace(seg.upperArm(), mirrorX));
    }

    /** 純數學版（px、未鏡像），供測試與除錯：手臂根骨骼在 root 空間的矩陣＋肩窩錨點 → IK 解。 */
    @Nullable
    public static FirstPersonArmIk.Segments armIkSolve(BedrockGeoModel geo, String armBone,
                                                       Map<String, BedrockKeyframeAnimator.BonePose> bonePoses) {
        if (!"right_arm".equals(armBone) && !"left_arm".equals(armBone)) return null;
        String side = armBone.substring(0, armBone.length() - "_arm".length());
        BedrockGeoModel.Bone bone = geo.getBone(armBone);
        BedrockGeoModel.Bone root = geo.getBone("root");
        if (bone == null || root == null || geo.getBone(side + "_upper_arm") == null
                || geo.getBone(side + "_forearm") == null) return null;
        Vector3f shoulder = root.locators().get(shoulderLocator(armBone));
        if (shoulder == null) return null;
        return FirstPersonArmIk.segments(armRootMatrixPx(bone, bonePoses.get(armBone)), shoulder);
    }

    /** 手臂根骨骼在 root 空間的矩陣（px、未鏡像），與 applyBonePose 同一套組合。 */
    public static Matrix4f armRootMatrixPx(BedrockGeoModel.Bone bone, @Nullable BedrockKeyframeAnimator.BonePose pose) {
        PoseStack a = new PoseStack();
        applyBonePose(a, bone, pose, 1.0f);
        Matrix4f m = new Matrix4f(a.last().pose());
        Vector3f t = m.getTranslation(new Vector3f()).mul(16.0f);
        return m.setTranslation(t);
    }

    /** px、未鏡像的局部矩陣 → 渲染用（公尺；左手持槍時以 X 鏡像共軛）。 */
    static Matrix4f toRenderSpace(Matrix4f px, float mirrorX) {
        Matrix4f m = new Matrix4f(px);
        m.setTranslation(m.getTranslation(new Vector3f()).mul(PX_TO_M));
        if (mirrorX < 0.0f) {
            m = new Matrix4f().scale(-1.0f, 1.0f, 1.0f).mul(m).scale(-1.0f, 1.0f, 1.0f);
        }
        return m;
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
                        emitArmSegment(vc, pose, adapted, false, light);
                        // 袖口外層套於小臂與大臂，指掌（hand）保留皮膚拳頭與腕帶細節
                        if (showSleeve && (name.endsWith("_forearm") || name.endsWith("_upper_arm"))) {
                            emitArmSegment(vc, pose, adapted, true, light);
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

        // 手臂根骨骼（虎口軸心）：小臂與大臂改用 2-Bone IK 解出的局部矩陣（肩膀端錨定肩窩 locator）
        Map<String, Matrix4f> ikSegments = armIkSegments(geo, bone, bonePoses, mirrorX);
        for (String childName : bone.childrenNames()) {
            BedrockGeoModel.Bone child = geo.getBone(childName);
            Matrix4f ik = ikSegments.get(childName);
            if (child != null && ik != null) {
                if (hiddenBones.contains(childName)) continue;
                ps.pushPose();
                ps.mulPose(ik);
                renderBoneContents(geo, child, bonePoses, skinTex, gunTexture, slim, showRightSleeve, showLeftSleeve,
                    ps, collector, light, mirrorX, outGunBodyMat, outMuzzleMat, onGunBodyPose, onMagazinePose, hiddenBones);
                ps.popPose();
            } else if (child != null) {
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

    /**
     * 手臂段：沿局部 +Z（拳 → 肩）的長方體，貼 64x64 玩家皮膚（Classic 4px／Slim 3px）。
     * 展開依原版手臂的相鄰關係：外側(-X) → 正面(+Y) → 內側(+X) → 背面(-Y) 繞一圈，側面的 v 一律沿手臂長度（z1 端＝靠肩的列），
     * 列數取自 rowAtZ0／rowAtZ1：手掌 12..8、小臂 8..4、大臂 4..0 連成同一條皮膚，關節處皮膚列連續、沒有接縫。
     */
    static void emitArmSegment(VertexConsumer vc, PoseStack.Pose pose, BedrockGeoModel.AdaptedArmCube a,
                               boolean sleeve, int light) {
        float inf = a.baseInflate() + (sleeve ? a.inflate() : 0.0f);
        Vector3f o = a.origin(), sz = a.size();
        float x0 = (o.x - inf) * PX_TO_M, y0 = (o.y - inf) * PX_TO_M, z0 = (o.z - inf) * PX_TO_M;
        float x1 = (o.x + sz.x + inf) * PX_TO_M, y1 = (o.y + sz.y + inf) * PX_TO_M, z1 = (o.z + sz.z + inf) * PX_TO_M;
        int u = sleeve ? a.sleeveU() : a.texU();
        int capV = sleeve ? a.sleeveV() : a.texV();
        int w = a.boxW(), d = a.boxD();
        float side0 = capV + d;
        float vz0 = side0 + clampRow(a.rowAtZ0()), vz1 = side0 + clampRow(a.rowAtZ1());
        float t = 64.0f;
        // +Y 正面：x0 鄰外側
        quadUv(vc, pose, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0,
            u + d, vz1, u + d + w, vz1, u + d + w, vz0, u + d, vz0, t, light, 0, 1, 0);
        // -Y 背面：x1 鄰內側
        quadUv(vc, pose, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1,
            u + 2 * d + 2 * w, vz0, u + 2 * d + w, vz0, u + 2 * d + w, vz1, u + 2 * d + 2 * w, vz1, t, light, 0, -1, 0);
        // -X 外側：y1 鄰正面、y0 鄰背面
        quadUv(vc, pose, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0,
            u, vz0, u, vz1, u + d, vz1, u + d, vz0, t, light, -1, 0, 0);
        // +X 內側：y1 鄰正面、y0 鄰背面
        quadUv(vc, pose, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1,
            u + 2 * d + w, vz1, u + 2 * d + w, vz0, u + d + w, vz0, u + d + w, vz1, t, light, 1, 0, 0);
        // -Z 端（拳頭）：外露時用原版拳頭底蓋，否則在關節重疊段內，用該列皮膚封口
        if (a.capFist()) {
            quadUv(vc, pose, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0,
                u + d + 2 * w, capV, u + d + w, capV, u + d + w, capV + d, u + d + 2 * w, capV + d, t, light, 0, 0, -1);
        } else {
            quadUv(vc, pose, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0,
                u + d + w, vz0, u + d, vz0, u + d, vz0, u + d + w, vz0, t, light, 0, 0, -1);
        }
        // +Z 端（肩膀）：外露時用原版肩膀頂蓋
        if (a.capShoulder()) {
            quadUv(vc, pose, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1,
                u + d, capV, u + d + w, capV, u + d + w, capV + d, u + d, capV + d, t, light, 0, 0, 1);
        } else {
            quadUv(vc, pose, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1,
                u + d, vz1, u + d + w, vz1, u + d + w, vz1, u + d, vz1, t, light, 0, 0, 1);
        }
    }

    /** 側面列夾在 0..12 內（關節重疊段的延伸列不會讀到皮膚區塊外）。 */
    private static float clampRow(float r) {
        return Math.max(0.0f, Math.min(12.0f, r));
    }

    private static void quadUv(VertexConsumer vc, PoseStack.Pose pose,
                               float ax, float ay, float az, float bx, float by, float bz,
                               float cx, float cy, float cz, float dx, float dy, float dz,
                               float ua, float va, float ub, float vb, float uc, float vcc, float ud, float vd,
                               float tex, int light, float nx, float ny, float nz) {
        vc.addVertex(pose, ax, ay, az).setColor(255, 255, 255, 255).setUv(ua / tex, va / tex).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, bx, by, bz).setColor(255, 255, 255, 255).setUv(ub / tex, vb / tex).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, cx, cy, cz).setColor(255, 255, 255, 255).setUv(uc / tex, vcc / tex).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, dx, dy, dz).setColor(255, 255, 255, 255).setUv(ud / tex, vd / tex).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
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
