package com.provinggrounds.modes.br.ai;

import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * 檔案: ThreatContext.java
 * 目的: 統一威脅情報層（每位 AI 一份）。視覺、槍聲、消音迷惘、懷疑區域、子彈掠過、受擊、腳步聲
 *   都只在這裡彙整成一筆「目前最重要的威脅」，由它告訴戰鬥仲裁器 {@link AiArbitrator} 有沒有事要處理；
 *   感官本身不決定做什麼。有效情報同步寫進小隊黑板。
 *   反透視：資料一律來自 AiSenses、AiHearing 與各受擊模組給的偏移位置。
 */
final class ThreatContext {

    enum Type {
        EXACT_ENTITY("精準目標"), SUSPECTED_ZONE("懷疑區域");
        final String label;
        Type(String label) { this.label = label; }
    }

    /** 分享給小隊的一筆情報。 */
    record Intel(Type type, Vec3 pos, double radius, int level, long tick, UUID sender) {}

    /** 沒有新情報時，舊情報再保留幾 tick。 */
    private static final int KEEP = 60;

    private final AiBrain brain;
    private final AiPlayer self;

    @Nullable Type type;
    /** 精準目標的玩家 ID（懷疑區域時是 null）。 */
    @Nullable UUID entity;
    Vec3 pos = Vec3.ZERO;
    double radius;
    /** 威脅等級 0～100。 */
    int threatLevel;
    long lastUpdateTick = -1000;

    ThreatContext(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    boolean valid() { return type != null && brain.now - lastUpdateTick <= KEEP; }

    void clear() {
        type = null;
        entity = null;
        threatLevel = 0;
        lastUpdateTick = -1000;
    }

    /** 每 tick 彙整一次（target = 目前挑中的敵人情報）。排在前面的來源比較可靠。 */
    void update(@Nullable AiSenses.Contact target) {
        long now = brain.now;
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        Vec3 here = self.position();
        if (target != null && !target.rough && (target.visible || now - target.seenTick < 100)) {
            double dist = target.pos.distanceTo(here);
            int level = target.visible ? (int) Math.max(40, Math.min(100, 100 - dist * 0.8))
                : (int) Math.max(25, 70 - (now - target.seenTick) / 2);
            set(Type.EXACT_ENTITY, target.id, target.predicted(now), 0, level);
        } else if (squad.threatCenter != null && now < squad.threatUntil) { // 受擊推出的懷疑區域
            set(Type.SUSPECTED_ZONE, null, squad.threatCenter, squad.threatRadius, 70);
        } else if (brain.senses.alert != null && now - brain.senses.alert.tick() < 60) { // 受擊方向、子彈掠過
            set(Type.SUSPECTED_ZONE, null, here.add(brain.senses.alert.dir().scale(18)), 12, 55);
        } else if (brain.suppression.confused()) { // 消音冷槍：不知道方向
            set(Type.SUSPECTED_ZONE, null, brain.suppression.guess(), AiConfig.silencedRadius(), 45);
        } else if (!heard(now)) {
            if (target != null) { // 太舊、太粗略或隊友給的情報
                set(Type.SUSPECTED_ZONE, null, target.predicted(now), 8, 25);
            } else {
                Intel mate = squad.intel; // 自己沒情報：沿用附近隊友剛回報的
                if (mate != null && !mate.sender().equals(self.getUUID()) && now - mate.tick() < 20
                    && mate.level() >= 50 && mate.pos().distanceToSqr(here) < 20 * 20) {
                    set(Type.SUSPECTED_ZONE, null, mate.pos(), Math.max(6, mate.radius()), mate.level() * 6 / 10);
                    return; // 轉述的情報不再回寫
                }
                if (!valid()) clear();
                return;
            }
        }
        if (threatLevel >= 35 && (squad.intel == null || now - squad.intel.tick() > 20 || squad.intel.level() <= threatLevel
            || squad.intel.sender().equals(self.getUUID()))) {
            squad.intel = new Intel(type, pos, radius, threatLevel, now, self.getUUID());
        }
    }

    /** 近處動靜：5 格內腳步聲一律算；有遮蔽時 12 格內腳步、打藥、換彈也算；14 格內槍聲算。 */
    private boolean heard(long now) {
        AiHearing.Heard best = null;
        int bestLevel = 0;
        boolean covered = brain.covered();
        for (AiHearing.Heard h : brain.hearing.recent()) {
            if (now - h.tick() > 20) continue;
            AISoundEventBus.Kind k = h.kind();
            boolean step = k == AISoundEventBus.Kind.WALK || k == AISoundEventBus.Kind.SPRINT || k == AISoundEventBus.Kind.BREAK;
            boolean busy = k == AISoundEventBus.Kind.HEAL || k == AISoundEventBus.Kind.RELOAD;
            double d = h.pos().distanceToSqr(self.position());
            int level = step && d <= 5 * 5 ? 45 : (step || busy) && covered && d <= 12 * 12 ? 35
                : k == AISoundEventBus.Kind.GUNFIRE && d <= 14 * 14 ? 40 : 0;
            if (level > bestLevel) {
                bestLevel = level;
                best = h;
            }
        }
        if (best == null) return false;
        set(Type.SUSPECTED_ZONE, null, best.pos(), 3, bestLevel);
        return true;
    }

    private void set(Type newType, @Nullable UUID id, Vec3 at, double size, int level) {
        type = newType;
        entity = id;
        pos = at;
        radius = size;
        threatLevel = level;
        lastUpdateTick = brain.now;
    }

    /** 監控器文字。 */
    String label() {
        return valid() ? type.label + " " + threatLevel : "無";
    }
}
