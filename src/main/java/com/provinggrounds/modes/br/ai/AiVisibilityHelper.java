package com.provinggrounds.modes.br.ai;

import com.provinggrounds.core.SlimBody;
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
 *   依序採樣 11 個點：偏好部位（依強度機率抽頭或胸口）、另一個、腳踝、腰腹、左右肩臂、手肘、前伸的手、左右膝腿、左右腳踝。
 *   位置與大小讀目標當前的碰撞箱（AABB，巨大化 30 倍、縮小 1/30 倍與趴下都已經反映在裡面），頭部中心沿用 AiSenses.headCenter（含大頭動態頭框）。
 *   射線經 AiSenses.canSee：玻璃看得穿，實心方塊與煙幕擋住。
 *   省射線：頭、胸口、腳踝三個基本點都看不到時，才檢查其餘 8 個點，而且這種「全部被擋」的結果快取 5 tick。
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
        if (self.hasEffect(com.provinggrounds.special.SpecialRegistry.AIMBOT.get())) return true; // 自動鎖頭：不看強度
        Pref p = prefs.get(t.getUUID());
        if (p == null || now - p.last > PREF_KEEP) {
            AiDifficultyResolver.Tier tier = AiDifficultyResolver.getEffectiveTier(self);
            boolean head = AiDifficultyResolver.roll(tier, self.getRandom()) == AiDifficultyResolver.Part.HEAD;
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
        long now = self.server.getTickCount();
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
        // 身體左右邊緣：肩膀與手臂外緣離中線 5 像素 × 縮細倍率（碰撞箱寬 0.6 以外的肢體也要算）
        double body = width / 0.6;                               // 巨大化／縮小化的倍率
        double shoulder = SlimBody.WIDTH * 5.0 / 16.0 * body;
        double legSide = SlimBody.WIDTH * 3.9 / 16.0 * body;     // 腿中心偏離中線 1.9 像素＋半個腿寬 2 像素＝外緣約 0.2 格
        // 前伸的手與手肘：沿目標身體朝向（持槍時雙手在身前）
        double yaw = Math.toRadians(t.yBodyRot);
        Vec3 face = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
        Vec3 sideHand = new Vec3(-face.z, 0, face.x);
        Vec3[] rest = {
            new Vec3(0, height * 0.52, 0),                       // 腰腹
            lat.scale(shoulder).add(0, height * 0.78, 0),        // 左肩臂
            lat.scale(-shoulder).add(0, height * 0.78, 0),       // 右肩臂
            face.scale(0.35 * body).add(sideHand.scale(0.15 * body)).add(0, height * 0.66, 0),  // 手肘
            face.scale(0.65 * body).add(0, height * 0.70, 0),                                   // 前伸的手（持槍）
            lat.scale(legSide).add(0, height * 0.28, 0),         // 左膝腿
            lat.scale(-legSide).add(0, height * 0.28, 0),        // 右膝腿
            lat.scale(legSide).add(0, ankleC.y, 0),              // 左腳踝
            lat.scale(-legSide).add(0, ankleC.y, 0),             // 右腳踝
        };
        for (Vec3 p : rest) {
            if (senses.canSee(eye, base.add(p))) return new Spot(p, false);
        }
        hiddenUntil.put(t.getUUID(), now + HIDDEN_CACHE_TICKS);
        return null;
    }
}
