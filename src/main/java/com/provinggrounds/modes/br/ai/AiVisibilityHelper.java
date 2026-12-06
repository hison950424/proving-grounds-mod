package com.provinggrounds.modes.br.ai;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: AiVisibilityHelper.java
 * 目的: 計畫書 AB-02 唯一的多點 Hitbox 可見度查詢。目標身體任何一個部位露出來，AI 就立刻鎖定那個部位：
 *   依序採樣 9 個點——頭部中心、胸口、腰腹、左／右肩臂、左／右膝腿、左／右腳踝（頭優先；頭看得到就一律回頭，
 *   由 AiCombat.tierAim 依強度的爆頭機率決定實際瞄頭或軀幹）。
 *   位置與大小讀目標當前的碰撞箱（AABB，巨大化 30 倍、縮小 1/30 倍與趴下都已經反映在裡面），頭部中心沿用 AiSenses.headCenter（含大頭動態頭框）。
 *   射線經 AiSenses.canSee：可打破的玻璃（BlockLedger.isMeleeBreakable）看得穿，實心方塊與煙幕擋住。
 *   省射線：頭、胸口、腳踝三個基本點都看不到時，才檢查其餘 6 個點，而且這種「全部被擋」的結果快取 5 tick。
 *   只用於大逃殺 AI（專案裡 AI 敵人只存在於大逃殺；其他模式沒有 AI）。
 */
final class AiVisibilityHelper {

    /** 看得到的部位：offset 是相對目標腳底的位移；head＝這是頭部中心。 */
    record Spot(Vec3 offset, boolean head) {}

    private static final int HIDDEN_CACHE_TICKS = 5;

    private final AiSenses senses;
    private final AiPlayer self;
    private final Map<UUID, Long> hiddenUntil = new HashMap<>();

    AiVisibilityHelper(AiSenses senses, AiPlayer self) {
        this.senses = senses;
        this.self = self;
    }

    void clear() { hiddenUntil.clear(); prefs.clear(); }

    /** 本次交戰的偏好部位：惡夢固定頭；其餘依各強度爆頭率抽頭或胸口。交戰期間固定，目標斷線超過 {@link #PREF_KEEP} tick 才重抽。 */
    private record Pref(boolean head, long last) {}

    private static final int PREF_KEEP = 60;
    private final Map<UUID, Pref> prefs = new HashMap<>();

    private boolean preferHead(ServerPlayer t, long now) {
        Pref p = prefs.get(t.getUUID());
        if (p == null || now - p.last > PREF_KEEP) {
            AiDifficultyResolver.Tier tier = AiDifficultyResolver.getEffectiveTier(self);
            boolean head = tier == AiDifficultyResolver.Tier.NIGHTMARE
                || AiDifficultyResolver.roll(tier, self.getRandom()) == AiDifficultyResolver.Part.HEAD;
            p = new Pref(head, now);
        } else {
            p = new Pref(p.head, now);
        }
        prefs.put(t.getUUID(), p);
        return p.head;
    }

    /**
     * 計畫書 AC-01 的唯一入口 resolveBestVisibleHitboxPoint：這個 tick 看得到的最佳部位，全部被擋回傳 null。
     * 順序：偏好部位（頭或胸口）→ 另一個（胸口或頭）→ 腳踝 → 其餘 6 點。每 tick 都從偏好部位重新評估，
     * 偏好部位一探出來，回傳值當 tick 就換成它（呼叫端直接用，不經過任何反應時間倒數）；縮回去就自然退到次優。
     */
    @Nullable
    Spot findFirstVisibleHitboxPoint(ServerPlayer t) {
        long now = self.level().getServer().getTickCount();
        Vec3 eye = self.getEyePosition();
        Vec3 base = t.position();
        AABB box = t.getBoundingBox();
        double height = Math.max(0.1, box.getYsize());
        double width = Math.max(box.getXsize(), box.getZsize());

        Vec3 head = AiSenses.headCenter(t);
        Vec3 chest = new Vec3(0, height * 0.75, 0);
        boolean headFirst = preferHead(t, now);
        Spot first = headFirst ? new Spot(head, true) : new Spot(chest, false);
        Spot second = headFirst ? new Spot(chest, false) : new Spot(head, true);
        if (senses.canSee(eye, base.add(first.offset()))) return first;
        if (senses.canSee(eye, base.add(second.offset()))) return second;
        Vec3 ankleC = new Vec3(0, Math.min(0.3 + height * 0.03, height * 0.2), 0);
        if (senses.canSee(eye, base.add(ankleC))) return new Spot(ankleC, false);

        Long skip = hiddenUntil.get(t.getUUID());
        if (skip != null && now < skip) return null;

        Vec3 flat = new Vec3(base.x - eye.x, 0, base.z - eye.z);
        Vec3 view = flat.lengthSqr() < 1.0e-4 ? new Vec3(0, 0, 1) : flat.normalize();
        Vec3 lat = new Vec3(-view.z, 0, view.x);
        Vec3[] rest = {
            new Vec3(0, height * 0.52, 0),                       // 腰腹
            lat.scale(width * 0.40).add(0, height * 0.78, 0),    // 左肩臂
            lat.scale(-width * 0.40).add(0, height * 0.78, 0),   // 右肩臂
            lat.scale(width * 0.20).add(0, height * 0.28, 0),    // 左膝腿
            lat.scale(-width * 0.20).add(0, height * 0.28, 0),   // 右膝腿
            lat.scale(width * 0.20).add(0, ankleC.y, 0),         // 左腳踝
            lat.scale(-width * 0.20).add(0, ankleC.y, 0),        // 右腳踝
        };
        for (Vec3 p : rest) {
            if (senses.canSee(eye, base.add(p))) return new Spot(p, false);
        }
        hiddenUntil.put(t.getUUID(), now + HIDDEN_CACHE_TICKS);
        return null;
    }
}
