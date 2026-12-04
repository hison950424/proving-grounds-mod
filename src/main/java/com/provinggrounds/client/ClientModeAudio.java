package com.provinggrounds.client;

import com.provinggrounds.core.TacticalSoundMath;
import com.provinggrounds.network.KillNoticePacket;
import com.provinggrounds.network.TacticalAudioPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 檔案: ClientModeAudio.java
 * 目的: Phase 4 [P4-03] 客戶端擊殺／模式／警報／結算音效統一控制中心：
 *   - 擊殺音量 <= 0.78、普通 Pitch 0.96、爆頭 1.02～1.12，2 ticks (100ms) 同幀防疊加只播最高優先級。
 *   - 縮圈警報在近 3 秒交火期間自動減半 (0.50x)。
 *   - 結算音效觸發瞬間自動停止所有殘留連殺音與倒數警報音。
 */
public final class ClientModeAudio {

    private static volatile long lastCombatMs = 0L;
    private static long lastKillSoundMs = 0L;
    @Nullable private static KillNoticePacket pendingKill;
    private static final List<SoundInstance> ACTIVE_STREAK_AND_ALARM = new ArrayList<>();

    private ClientModeAudio() {}

    public static void markCombatActivity() {
        lastCombatMs = System.currentTimeMillis();
    }

    public static boolean isInRecentCombat() {
        return System.currentTimeMillis() - lastCombatMs <= TacticalSoundMath.COMBAT_WINDOW_MS;
    }

    public static void queueKillAudio(KillNoticePacket p) {
        if (p == null || !p.mine()) return;
        markCombatActivity();
        if (pendingKill == null || priority(p) > priority(pendingKill)) {
            pendingKill = p;
        }
    }

    private static int priority(KillNoticePacket p) {
        if (p.assist()) return 0;
        if (p.knock()) return p.headshot() ? 2 : 1;
        return p.headshot() ? 4 : 3;
    }

    /** 每 client tick 結尾執行：將同一刻（及 100ms 鎖定窗內）的多殺整併為單一最高優先級回饋音。 */
    public static void flushKillAudio(boolean enabled, float userScale) {
        KillNoticePacket p = pendingKill;
        if (p == null) return;
        pendingKill = null;
        if (!enabled || userScale <= 0f) return;

        long now = System.currentTimeMillis();
        if (now - lastKillSoundMs < TacticalSoundMath.KILL_LOCK_MS) return; // 100ms 同幀防疊加鎖
        lastKillSoundMs = now;

        float vol = TacticalSoundMath.killVolume(userScale);
        if (vol <= 0.001f) return;

        if (p.assist()) {
            playTracked(SoundEvents.NOTE_BLOCK_CHIME.value(), 1.02f, Math.min(0.55f, vol * 0.72f), true);
            return;
        }
        if (p.knock()) {
            float knockPitch = p.headshot() ? 1.02f : 0.92f;
            playTracked(SoundEvents.SHIELD_BREAK, knockPitch, Math.min(0.68f, vol * 0.85f), true);
            playTracked(SoundEvents.NOTE_BLOCK_PLING.value(), 0.90f, Math.min(0.72f, vol * 0.92f), true);
            return;
        }

        float pitch = TacticalSoundMath.killPitch(p.headshot(), p.streak());
        // 普通擊殺 0.96 溫潤中頻；爆頭 1.02~1.12 疊加清脆高音但不刺耳，總音量封頂 0.78
        playTracked(SoundEvents.NOTE_BLOCK_BELL.value(), pitch, vol, true);
        playTracked(SoundEvents.EXPERIENCE_ORB_PICKUP, p.headshot() ? pitch : 0.96f, vol * 0.72f, true);
        if (p.headshot()) {
            playTracked(SoundEvents.NOTE_BLOCK_CHIME.value(), pitch, vol * 0.85f, true);
        }
    }

    public static void playServerEvent(byte kind, ResourceLocation soundId, float requestedVol) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getSoundManager() == null) return;
        switch (kind) {
            case TacticalAudioPacket.KIND_UPGRADE -> {
                float vol = TacticalSoundMath.upgradeVolume(requestedVol);
                if (vol <= 0.001f) return;
                playTrackedId(soundId, SoundSource.MASTER, TacticalSoundMath.UPGRADE_PITCH, vol, false);
            }
            case TacticalAudioPacket.KIND_ZONE_ALARM -> {
                float vol = TacticalSoundMath.zoneAlarmVolume(requestedVol, isInRecentCombat());
                if (vol <= 0.001f) return;
                playTrackedId(soundId, SoundSource.MASTER, TacticalSoundMath.ZONE_ALARM_PITCH, vol, true);
            }
            case TacticalAudioPacket.KIND_SETTLEMENT -> {
                stopActiveAlarmsAndStreaks();
                float vol = TacticalSoundMath.settlementVolume(requestedVol);
                if (vol <= 0.001f) return;
                playTrackedId(soundId, SoundSource.MASTER, TacticalSoundMath.SETTLEMENT_PITCH, vol, false);
            }
            default -> {}
        }
    }

    public static void stopActiveAlarmsAndStreaks() {
        Minecraft mc = Minecraft.getInstance();
        var sm = mc.getSoundManager();
        for (SoundInstance si : ACTIVE_STREAK_AND_ALARM) {
            sm.stop(si);
        }
        ACTIVE_STREAK_AND_ALARM.clear();
    }

    private static void playTracked(SoundEvent s, float pitch, float vol, boolean trackForCutoff) {
        Minecraft mc = Minecraft.getInstance();
        SimpleSoundInstance inst = SimpleSoundInstance.forUI(s, pitch, vol);
        mc.getSoundManager().play(inst);
        if (trackForCutoff) track(mc, inst);
    }

    private static void playTrackedId(ResourceLocation id, SoundSource src, float pitch, float vol, boolean trackForCutoff) {
        Minecraft mc = Minecraft.getInstance();
        SimpleSoundInstance inst = new SimpleSoundInstance(
            id, src, vol, pitch, SoundInstance.createUnseededRandom(), false, 0,
            SoundInstance.Attenuation.NONE, 0, 0, 0, true);
        mc.getSoundManager().play(inst);
        if (trackForCutoff) track(mc, inst);
    }

    private static void track(Minecraft mc, SoundInstance inst) {
        var sm = mc.getSoundManager();
        Iterator<SoundInstance> it = ACTIVE_STREAK_AND_ALARM.iterator();
        while (it.hasNext()) {
            if (!sm.isActive(it.next())) it.remove();
        }
        ACTIVE_STREAK_AND_ALARM.add(inst);
    }

    public static void clear() {
        pendingKill = null;
        lastCombatMs = 0L;
        lastKillSoundMs = 0L;
        ACTIVE_STREAK_AND_ALARM.clear();
    }
}
