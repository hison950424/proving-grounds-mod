package com.provinggrounds.client;

import com.provinggrounds.core.SpatialFootstepMath;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 檔案: ClientSpatialAudio.java
 * 目的: 客戶端立體空間腳步聲／落地聲播放器：
 *   - 實作三段式非線性衰減（關閉 OpenAL 內建距離滾降 Attenuation.NONE，保留 3D 左右方位定位）
 *   - 對非本人聲音做方塊視線遮蔽射線檢查，隔牆套用 0.65x 音量與 0.88x 音高
 *   - 不設任何同時播放上限，確保混戰敵方腳步不漏音
 */
public final class ClientSpatialAudio {

    private ClientSpatialAudio() {}

    public static void play(int actorId, ResourceLocation soundId, double x, double y, double z,
                            SpatialFootstepMath.PoseKind pose, SpatialFootstepMath.Relation relation,
                            boolean firstSprintStep, boolean highFreqMaterial) {
        Minecraft mc = Minecraft.getInstance();
        Player listener = mc.player;
        if (listener == null || mc.level == null) return;

        SpatialFootstepMath.Relation actualRel = relation;
        if (actorId == listener.getId()) {
            actualRel = SpatialFootstepMath.Relation.SELF;
        } else if (actualRel == SpatialFootstepMath.Relation.ENEMY) {
            Entity actor = mc.level.getEntity(actorId);
            if (actor instanceof Player other && isTeammate(listener, other)) {
                actualRel = SpatialFootstepMath.Relation.TEAMMATE;
            }
        }

        Vec3 listenerEye = listener.getEyePosition();
        Vec3 emitterPos = new Vec3(x, y + 0.15, z);
        double distance = actualRel == SpatialFootstepMath.Relation.SELF ? 0.0 : listenerEye.distanceTo(emitterPos);
        if (distance >= pose.maxRange) return;

        boolean occluded = false;
        if (actualRel != SpatialFootstepMath.Relation.SELF && distance > 0.75) {
            var hit = mc.level.clip(new ClipContext(listenerEye, emitterPos,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, listener));
            occluded = hit.getType() == HitResult.Type.BLOCK;
        }

        SpatialFootstepMath.AudioOutput out = SpatialFootstepMath.computeOutput(
            pose, actualRel, distance, firstSprintStep, occluded, false); // 不再對高頻材質柔化（0.82.1：改成各材質各有特色）
        if (!out.audible()) return;
        float[] mat = material(soundId);
        double contrast;
        try { contrast = com.provinggrounds.config.PGConfig.SERVER.stepMaterialContrast.get(); } catch (RuntimeException e) { contrast = 1.0; }
        double vol = out.volume() * (1.0 + (mat[0] - 1.0) * contrast);
        if (actualRel != SpatialFootstepMath.Relation.SELF && (pose == SpatialFootstepMath.PoseKind.SPRINT || pose == SpatialFootstepMath.PoseKind.WALK)) {
            try { vol *= com.provinggrounds.config.PGClientConfig.CLIENT.stepOthersBoost.get(); } catch (RuntimeException e) { vol *= 1.5; }
        }
        float pit = (float) Math.max(0.4, out.pitch() * (1.0 + (mat[1] - 1.0) * contrast));
        out = new SpatialFootstepMath.AudioOutput((float) Math.min(1.0, vol), pit);
        double extra = vol - 1.0; // 原版音量上限 1.0，超過的部分疊第二層補上

        // AttenuationType.NONE：由我們精準的三段式曲線完全控管音量，同時 relative = false + 世界座標保留 3D 方位感
        mc.getSoundManager().play(new SimpleSoundInstance(
            soundId, SoundSource.PLAYERS, out.volume(), out.pitch(),
            SoundInstance.createUnseededRandom(), false, 0,
            SoundInstance.Attenuation.NONE, x, y, z, false));
        if (extra > 0.02) mc.getSoundManager().play(new SimpleSoundInstance(
            soundId, SoundSource.PLAYERS, (float) Math.min(1.0, extra), out.pitch(),
            SoundInstance.createUnseededRandom(), false, 0,
            SoundInstance.Attenuation.NONE, x, y, z, false));
    }

    /**
     * 材質特色 { 音量倍率, 音高倍率 }（腳步與落地聲，依聲音 ID 判斷，contrast 設定可整體放大或縮小差異）。
     * 硬而亮的材質（金屬、玻璃、石頭）更大聲、音高微升，聽起來更清脆；軟的（羊毛、雪、草）更小聲；
     * 音高最低只到 0.97，不往低頻推，避免變悶或轟隆。
     */
    static float[] material(ResourceLocation id) {
        String p = id.getPath();
        if (p.contains(".metal") || p.contains(".anvil") || p.contains(".chain") || p.contains(".copper") || p.contains(".netherite") || p.contains(".lantern") || p.contains(".iron")) return new float[] {1.35f, 1.12f};
        if (p.contains(".glass") || p.contains(".amethyst") || p.contains(".calcite")) return new float[] {1.30f, 1.15f};
        if (p.contains(".stone") || p.contains(".deepslate") || p.contains(".basalt") || p.contains(".tuff") || p.contains("brick") || p.contains(".nether_ore") || p.contains(".bone_block")) return new float[] {1.15f, 1.03f};
        if (p.contains(".gravel")) return new float[] {1.20f, 1.0f};
        if (p.contains(".wood") || p.contains(".bamboo") || p.contains("planks")) return new float[] {1.10f, 0.98f};
        if (p.contains(".sand")) return new float[] {1.0f, 1.0f};
        if (p.contains(".grass") || p.contains(".moss") || p.contains(".leaves") || p.contains(".vine") || p.contains(".crop") || p.contains(".roots")) return new float[] {0.85f, 1.0f};
        if (p.contains(".snow")) return new float[] {0.80f, 1.0f};
        if (p.contains(".wool") || p.contains(".carpet") || p.contains(".cloth")) return new float[] {0.70f, 0.97f};
        return new float[] {1.0f, 1.0f};
    }

    private static boolean isTeammate(Player a, Player b) {
        return a.getTeam() != null && a.getTeam().equals(b.getTeam());
    }
}
