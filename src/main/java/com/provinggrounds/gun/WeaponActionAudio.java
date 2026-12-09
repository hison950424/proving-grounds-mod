package com.provinggrounds.gun;

import com.provinggrounds.modes.br.ai.AiPlayer;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.S2CLocalGunshotAudioPacket;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

/**
 * 檔案: WeaponActionAudio.java
 * 目的: 武器自身動作音效（換彈、退彈、拉滑套、空擊、快慢機、配件）的伺服器端出口：
 *   本人收到「頭中定位」版本（跟著第一人稱視角，移動、轉身、跳躍都不會左右飄），其他人照舊聽到有方位的聲音。
 */
public final class WeaponActionAudio {

    private WeaponActionAudio() {}

    public static void play(ServerPlayer owner, SoundEvent sound, float volume, float pitch) {
        play(owner, sound, volume, pitch, true);
    }

    /** @param ownerHears false＝本人客戶端自己依動畫關鍵幀播逐段音效（M416 換彈），這裡只播給旁人。 */
    public static void play(ServerPlayer owner, SoundEvent sound, float volume, float pitch, boolean ownerHears) {
        // 第一個參數＝不要送給這個玩家
        owner.level().playSound(owner, owner.getX(), owner.getEyeY(), owner.getZ(), sound, SoundSource.PLAYERS, volume, pitch);
        if (owner instanceof AiPlayer || !ownerHears) return;
        Identifier id = BuiltInRegistries.SOUND_EVENT.getKey(sound);
        if (id != null) PGNetwork.sendTo(owner, new S2CLocalGunshotAudioPacket(id, volume, pitch));
    }
}
