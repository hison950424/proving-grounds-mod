package com.provinggrounds.modes.br.ai;

import com.provinggrounds.gun.PgGunOps;
import com.provinggrounds.modes.br.ai.AISoundEventBus.Kind;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: AiHearing.java
 * 目的: 一位 AI 聽到的聲音與對應反應。聲音只有「種類＋大概位置」，不會產生敵人鎖定。
 *   投擲預備聲 → 立刻離開原地拉開距離；補血聲 → 前壓收割；近處槍聲、爆炸、破窗開門、腳步 → 轉向聲源架槍警戒。
 *   遠處（30～64 格）的交火聲交給勸架判斷（AiThirdParty）。
 */
final class AiHearing {

    record Heard(Kind kind, Vec3 pos, long tick) {}

    private static final int KEEP = 200;

    private final AiBrain brain;
    private final AiPlayer self;
    private final List<Heard> sounds = new ArrayList<>();
    // 投擲規避
    @Nullable private Vec3 evadeSpot;
    private long evadeUntil, evadedTick;
    // 目前在處理的聲音
    @Nullable private Heard focus;
    private long focusUntil;
    /** 剛處理過的位置，短時間內同一處的聲音不再理（避免一直停在原地）。 */
    @Nullable private Vec3 handled;
    private long handledUntil;

    AiHearing(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    void add(Kind kind, Vec3 pos) {
        if (brain.status.deaf || brain.status.blind) return; // 耳鳴聽不清
        long now = self.level().getServer().getTickCount();
        sounds.removeIf(h -> now - h.tick() > KEEP);
        if (sounds.size() > 80) sounds.remove(0);
        sounds.add(new Heard(kind, pos, now));
    }

    /** 最近 KEEP tick 內聽到的聲音（舊的在前）。 */
    List<Heard> recent() {
        sounds.removeIf(h -> brain.now - h.tick() > KEEP);
        return sounds;
    }

    int count() { return sounds.size(); }

    /** 有還沒處理的投擲預備聲（緊急中斷）。 */
    boolean newThrow() {
        for (Heard h : sounds) {
            if (h.kind() == Kind.THROW && h.tick() > evadedTick && brain.now - h.tick() <= 1) return true;
        }
        return false;
    }

    // ── 轉角提前開火 ─────────────────────────────────────────────────────────

    @Nullable private Vec3 prefireAt;
    private long prefireUntil, fireUntil, prefireUsed;

    /** 仲裁器用的模組：轉角提前開火。 */
    final IAiTacticalModule prefire = IAiTacticalModule.of(c -> wantsPrefire(c.target()), c -> tickPrefire(c.target()), c -> {
        prefireAt = null;
        fireUntil = 0;
    });

    private boolean wantsPrefire(@Nullable AiSenses.Contact target) {
        if (target != null && target.visible) return false;
        if (prefireAt != null) return true;
        return recent().stream().anyMatch(h -> (h.kind() == Kind.HEAL || h.kind() == Kind.RELOAD) && h.tick() > prefireUsed
            && h.pos().distanceToSqr(brain.self.position()) <= 10 * 10);
    }

    /**
     * 10 格內牆後／門後的敵人正在換彈或打藥：壓上去，繞出轉角、推開門看得到聲源位置的瞬間先開火 0.5 秒。
     */
    boolean tickPrefire(@Nullable AiSenses.Contact target) {
        long now = brain.now;
        if (target != null && target.visible) { // 看到人了：交給正常交戰
            prefireAt = null;
            return false;
        }
        if (prefireAt == null) {
            if (self.getHealth() < self.getMaxHealth() * 0.4f || brain.combat.bestGunSlot(6) < 0) return false;
            for (Heard h : recent()) {
                if ((h.kind() != Kind.HEAL && h.kind() != Kind.RELOAD) || h.tick() <= prefireUsed || now - h.tick() > 20
                    || h.pos().distanceToSqr(self.position()) > 10 * 10) continue;
                if (brain.senses.canSee(self.getEyePosition(), h.pos().add(0, 1.2, 0))) continue; // 沒隔牆不用預射
                prefireAt = h.pos();
                prefireUntil = now + 60;
                fireUntil = 0;
            }
            if (prefireAt == null) return false;
        }
        Vec3 point = prefireAt.add(0, 1.2, 0);
        if (now > prefireUntil || (fireUntil > 0 && now > fireUntil) || (fireUntil == 0 && brain.nav.failed())) {
            prefireAt = null;
            prefireUsed = now + 40;
            return false;
        }
        if (fireUntil == 0) {
            if (brain.senses.canSee(self.getEyePosition(), point)) {
                fireUntil = now + 10;
            } else {
                int gun = brain.combat.bestGunSlot(6);
                if (gun >= 0) brain.select(gun, AiBrain.Prio.COMBAT);
                brain.walkTo(prefireAt, 1.0);
                brain.sprint = false;
                brain.lookAt(point);
                return true;
            }
        }
        brain.combat.fireAtPoint(point);
        return true;
    }

    /** 聽到拉插銷：馬上離開掩體死角、拉開距離。 */
    boolean tickEvade() {
        boolean pending = false;
        for (Heard h : recent()) {
            // AA：GRENADE_DODGE——聽到拉插銷後依難度反應時間才閃；有效期加上最長反應時間，弱 AI 才來得及動作
            if (h.kind() != Kind.THROW || h.tick() <= evadedTick || brain.now - h.tick() > 20 + AiReactionHelper.MAX_DELAY) continue;
            pending = true;
            if (!AiReactionHelper.check(self, AiReactionHelper.Channel.GRENADE_DODGE, true, brain.now)) continue;
            AiReactionHelper.release(self, AiReactionHelper.Channel.GRENADE_DODGE);
            evadedTick = brain.now + 60;
            Vec3 away = new Vec3(self.getX() - h.pos().x, 0, self.getZ() - h.pos().z);
            away = away.lengthSqr() < 0.01 ? new Vec3(1, 0, 0) : away.normalize();
            evadeSpot = brain.zoneClamp(self.position().add(away.scale(9)));
            evadeUntil = brain.now + 50;
            brain.combat.dropCover();
            brain.nav.stop();
        }
        if (!pending) AiReactionHelper.release(self, AiReactionHelper.Channel.GRENADE_DODGE);
        if (evadeSpot == null) return false;
        if (brain.now > evadeUntil || brain.nav.failed() || brain.walkTo(evadeSpot, 1.5)) {
            evadeSpot = null;
            return false;
        }
        return true;
    }

    private static int priority(Kind kind) {
        return switch (kind) {
            case HEAL -> 5;
            case GUNFIRE, EXPLOSION, DOWNED -> 4;
            case BREAK, RELOAD -> 3;
            case SPRINT -> 2;
            case WALK -> 1;
            case THROW -> 0;
        };
    }

    /** 依聽到的聲音行動。回傳狀態名稱（除錯顯示）；沒有要處理的聲音回傳 null。 */
    @Nullable
    String react() {
        long now = brain.now;
        if (focus != null && now > focusUntil) {
            handled = focus.pos();
            handledUntil = now + 100;
            focus = null;
        }
        for (Heard h : recent()) {
            int p = priority(h.kind());
            if (p == 0 || now - h.tick() > 30) continue;
            double dist = h.pos().distanceTo(self.position());
            if (p == 4 && dist >= 30) continue; // 遠處交火：由勸架判斷
            if (focus != null && p <= priority(focus.kind())) {
                // 同一個聲源持續發聲：更新位置
                if (p == priority(focus.kind()) && h.tick() > focus.tick() && h.pos().distanceToSqr(focus.pos()) < 36) focus = h;
                continue;
            }
            if (p < 5 && handled != null && now < handledUntil && handled.distanceToSqr(h.pos()) < 100) continue;
            focus = h;
            focusUntil = now + (h.kind() == Kind.HEAL ? 100 : h.kind() == Kind.WALK ? 40 : 60);
        }
        if (focus == null) return null;
        Vec3 at = focus.pos().add(0, 1.3, 0);
        double dist = focus.pos().distanceTo(self.position());
        int gun = brain.combat.bestGunSlot(dist);
        if (gun < 0) return null;
        brain.select(gun, AiBrain.Prio.COMBAT);
        brain.holdStill();
        if (focus.kind() == Kind.HEAL && self.getHealth() > self.getMaxHealth() * 0.5f) {
            brain.moving();
            boolean arrived = brain.walkTo(focus.pos(), 1.5);
            brain.lookAt(at);
            if (arrived || brain.nav.failed()) focusUntil = now;
            return "聽到補血聲前壓";
        }
        PgGunOps.aim(self, dist > 8);
        brain.lookAt(at);
        // 近處交火聲：架一下槍後，全隊狀態好就摸過去
        if (priority(focus.kind()) >= 3 && focusUntil - now < 25 && self.getHealth() > self.getMaxHealth() * 0.7f
            && brain.mode() != SquadMode.SOLO) {
            brain.walkTo(focus.pos(), 6);
            brain.moving();
            if (!self.level().canSeeSky(self.blockPosition().above())) brain.sprint = false; // 露天照常跑
            brain.lookAt(at);
            return "朝聲源摸點";
        }
        return "聽聲架槍";
    }
}
