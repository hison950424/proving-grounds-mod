package com.provinggrounds.client;

import com.provinggrounds.core.SpatialFootstepMath;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.Identifier;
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

    public static void play(int actorId, Identifier soundId, double x, double y, double z,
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
            pose, actualRel, distance, firstSprintStep, occluded, highFreqMaterial);
        if (!out.audible()) return;

        // AttenuationType.NONE：由我們精準的三段式曲線完全控管音量，同時 relative = false + 世界座標保留 3D 方位感
        mc.getSoundManager().play(new SimpleSoundInstance(
            soundId, SoundSource.PLAYERS, out.volume(), out.pitch(),
            SoundInstance.createUnseededRandom(), false, 0,
            SoundInstance.Attenuation.NONE, x, y, z, false));
    }

    /** 建立開槍者本人第一人稱非空間衰減槍聲實例（Attenuation.NONE ＋ 頭部中心 relative=true，零左右偏移與距離衰減）。 */
    public static SimpleSoundInstance createLocalShooterFireSound(Identifier soundId, float volume, float pitch) {
        return new SimpleSoundInstance(
            soundId, SoundSource.PLAYERS, volume, pitch,
            SoundInstance.createUnseededRandom(), false, 0,
            SoundInstance.Attenuation.NONE, 0.0, 0.0, 0.0, true);
    }

    /** 於開槍者本機播放正中且音量恆定之第一人稱專屬槍聲。 */
    public static void playLocalShooterFireSound(Identifier soundId, float volume, float pitch) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || soundId == null) return;
        mc.getSoundManager().play(createLocalShooterFireSound(soundId, volume, pitch));
    }

    /** 本人武器的動作音效（換彈、拉滑套、開鏡、切槍、近戰…）：跟著頭部、不分左右。 */
    public static void playOwnWeaponSound(net.minecraft.sounds.SoundEvent sound, float volume, float pitch) {
        Identifier id = net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.getKey(sound);
        if (id != null) playLocalShooterFireSound(id, volume, pitch);
    }

    private static boolean isTeammate(Player a, Player b) {
        return a.getTeam() != null && a.getTeam().equals(b.getTeam());
    }
}
