package com.provinggrounds.modes.br.ai;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.compat.LrBot;
import com.provinggrounds.compat.TaczBot;
import com.provinggrounds.core.TeamManager;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.Circle;
import com.provinggrounds.modes.br.HotbarRules;
import com.provinggrounds.special.SpecialType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 檔案: AiCombat.java
 * 目的: AI 的交戰。
 *   槍法：準心瞬間鎖定頭部正中心，依子彈速度、阻力與下墜算提前量；超過 8 格一定開鏡。
 *   走位：邊打邊撤向 4～16 格內的掩體，到了之後側移探頭持續開火，直到看不到人、血量過低或打空彈匣；
 *         打空的瞬間一邊換彈一邊退回掩體，換好再探出去。沒有掩體就左右橫移加間歇蹲起、全程持續開火。
 *   戰術：丟投擲物、炸掩體、小隊分工包抄、卡出口、用燃燒瓶與地雷等封退路。
 */
final class AiCombat {

    private enum Stance { APPROACH, HIDE, PEEK }

    private final AiBrain brain;
    private final SideSwitch swPeek = new SideSwitch(6), swAlert = new SideSwitch(8), swThrow = new SideSwitch(10);
    private final AiPlayer self;

    private long holdFireUntil;

    /** 接下來 ticks 內不開槍（死屍偽裝隱身時）。 */
    void holdFire(int ticks) { holdFireUntil = Math.max(holdFireUntil, brain.now + ticks); }
    private boolean wasReloading;
    // 敵人剛縮回時的補射
    private long nextSuppress;
    /** 同一側掩體打多久要換位（每次找到掩體時抽）。 */
    private int swapTicks = 70;
    /** 下一次投擲走高拋（越過矮牆、反斜坡）。 */
    private boolean highToss;
    // 橫移閃避
    private double strafe = 1;
    private long strafeUntil;
    private long nextCrouchToggle;
    private boolean dodgeDown;
    /** 這 tick 附近正在蹲射閃避（監控器顯示）。 */
    private long dodgedAt;
    // 提前量的慣性：目標突然變向時，沿用舊速度幾 tick
    @Nullable private UUID leadTarget;
    private Vec3 leadVel = Vec3.ZERO;
    private long velChangedAt = -1;
    private int velLag;
    private Vec3 jitter = Vec3.ZERO;
    private long nextJitter;
    // 首發反應時間：這次發現的目標、發現時間、抽到幾 tick
    @Nullable private UUID delayTarget;
    private long delaySince = -1, delayLastSeen = -1000;
    private int delayTicks;
    private long lastShotTick = -100;
    // 掩體探頭複合行動
    private long burstUntil;
    private float peekHealth;
    private int peekArmor;
    private long nextMelee;
    // 掩體
    @Nullable private Vec3 coverPos, peekPos;
    @Nullable private UUID coverTarget;
    private Stance stance = Stance.APPROACH;
    private long stanceUntil;
    private long nextCoverSearch;
    // 出口分析
    private List<Vec3> exits = List.of();
    private long nextExitScan;
    // 投擲
    private long nextThrow;
    private boolean lowToss;
    /** 剛出手的投擲物要飛去哪、是不是低拋。 */
    record Toss(Vec3 to, boolean low, boolean high) {}
    @Nullable private Toss pendingToss;
    private long pendingTossUntil;
    /** 同一側掩體對同一個目標打多久了。 */
    private long peekSince;
    private long longHoldStart = -1, longStrafeUntil, lineSideUntil, lineSideAt;
    private int longHoldLimit = 20;
    private int lineSide = 1;
    @Nullable private Vec3 lastPeek;
    private int peekRepeats;
    private boolean swapNow;
    private long rushedAt = -10, nextFarSearch;
    /** 空地對槍時慢慢靠過去的較遠掩體；掃到第幾個候選點（-1 = 沒在掃）。 */
    @Nullable private Vec3 farCover;
    private int farNext = -1;
    /** 目標躲起來後槍口鎖在消失點多久（4 秒）。 */
    private static final int PRE_AIM_TICKS = 80;
    /** 沒有遮蔽（露天）時架槍最多原地多久（1.5 秒）。 */
    private static final int OPEN_HOLD_TICKS = 30;
    /** 露天目標躲起來後，蹲低找掩體或橫移的總時間（涵蓋仲裁器掩體狀態的 80 tick）。 */
    private static final int OPEN_HIDE_TICKS = 80;
    /** 躲超過多久用投擲物逼出來（3 秒）。 */
    private static final int FLUSH_TICKS = 60;
    private double avoidAngle;
    private long avoidUntil;
    private int throwTicks = -1;
    @Nullable private Vec3 throwAt;

    AiCombat(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    /** 挑要處理的敵人：看得到的優先、再看新舊與距離；太久以前的情報放棄。 */
    @Nullable
    AiSenses.Contact chooseTarget() {
        AiSenses.Contact best = null;
        double bestScore = Double.MAX_VALUE;
        int keep = AiTuning.MEMORY_TICKS + 80;
        TeamBlackboard own = TeamBlackboard.of(self.getUUID());
        UUID squadFocus = brain.now < own.releaseUntil && own.releaseFocus != null ? own.releaseFocus : own.focusEnemy(brain.now);
        UUID priority = own.priorityFocus(brain.now);
        for (AiSenses.Contact c : brain.senses.contacts.values()) {
            long age = brain.now - c.seenTick;
            if (c.visible && age > 4) c.visible = false;
            if (!c.visible && age > keep) continue;
            double score = c.predicted(brain.now).distanceTo(self.position()) + (c.visible ? 0 : 100 + age * 0.5);
            if (c.shared) score += 20;
            if (AiMatch.isDowned(c.id)) score += 60; // 站著的敵人優先
            if (c.id.equals(squadFocus)) score -= 12; // 小隊集火目標
            if (c.visible && brain.now - brain.senses.lastHitBy(c.id) <= 40) score -= AiTuning.HIT_ME_SCORE; // 剛打中我的人（看得到時優先回擊）
            if (c.visible && c.id.equals(priority) && c.pos.distanceToSqr(self.position()) <= 25 * 25) score -= 70; // 殘血、補血或換彈中：優先收掉
            if (score < bestScore) {
                bestScore = score;
                best = c;
            }
        }
        // 目標鎖定：鎖定時間內不亂換，除非另一個敵人貼臉
        AIBlackboard board = brain.board;
        AiSenses.Contact held = board.target == null ? null : brain.senses.contacts.get(board.target);
        // 目標遲滯：近距離內兩個都看得到，另一位要明顯更近（預設 2 格）才換，不再左右搖擺
        if (held != null && best != null && held != best && held.visible && best.visible && !AiMatch.isDowned(held.id)) {
            double range = AiConfig.cqcRange();
            double mine = held.pos.distanceTo(self.position()), other = best.pos.distanceTo(self.position());
            if (mine <= range && other <= range && other >= mine - AiConfig.cqcSwitchMargin()) return held;
        }
        if (held != null && held != best && board.held(AIBlackboard.Lock.TARGET, brain.now)
            && (held.visible || brain.now - held.seenTick < 30)
            && !(best != null && best.visible && best.pos.distanceToSqr(self.position()) < 36)) return held;
        if (best != null && !best.id.equals(board.target)) {
            // 原本有目標、現在要換人：先過反應時間。第一次索敵不套用（由首發開火處理）
            // 舊目標看不到、新目標看得到：只需短的瞄準反應（首發延遲的一半），不走完整換目標延遲
            boolean quick = held != null && !held.visible && best.visible;
            if (quick) {
                if (!AiReactionHelper.check(self, AiReactionHelper.Channel.AIM_SWITCH, true, brain.now)) return held;
                AiReactionHelper.release(self, AiReactionHelper.Channel.AIM_SWITCH);
                quickFor = best.id;
            } else if (held != null && !AiReactionHelper.check(self, AiReactionHelper.Channel.TARGET_SWITCH, true, brain.now)) return held;
            AiReactionHelper.release(self, AiReactionHelper.Channel.TARGET_SWITCH);
            board.target = best.id;
            board.lock(AIBlackboard.Lock.TARGET, brain.now);
        } else {
            AiReactionHelper.release(self, AiReactionHelper.Channel.TARGET_SWITCH);
        }
        return best;
    }

    /** 剛因為舊目標消失而快速換上的新目標：首發只需短反應。 */
    @Nullable private UUID quickFor;

    boolean throwing() { return throwTicks >= 0; }

    @Nullable
    Vec3 coverSpot() { return coverPos; }

    /** 提前開火：朝聲音的位置打（還沒看到人）。回傳 false = 沒有可用的槍。 */
    boolean fireAtPoint(Vec3 point) {
        int slot = bestGunSlot(self.position().distanceTo(point));
        if (slot < 0) return false;
        brain.select(slot, AiBrain.Prio.COMBAT);
        ItemStack gun = self.getMainHandItem();
        if (!AiItems.isGun(gun) || TaczBot.loaded(gun) == 0) return false;
        brain.snapLook(point);
        if (!teammateInLine(point)) fire(point);
        brain.sprint = false;
        return true;
    }

    /** 依距離挑第 1、2 格裡有子彈的槍；都沒有回傳 -1。爆破武器只留給掩體。 */
    int bestGunSlot(double dist) {
        int best = -1;
        double bestScore = Double.MAX_VALUE;
        for (int slot = HotbarRules.LARGE_A; slot <= HotbarRules.LARGE_B; slot++) {
            ItemStack gun = self.getInventory().getItem(slot);
            if (!AiItems.hasAmmo(self, gun)) continue;
            String type = AiItems.gunType(gun);
            if (type.equals("rpg") && dist < 10) continue; // 太近用爆破武器會炸到自己
            double score = rangeScore(gun, type, dist);
            // 依距離切槍：同時帶遠程與近距武器時，遠的用遠程點射、近的用高射速
            if (dist > AiConfig.longGunRange() && (type.equals("sniper") || type.equals("dmr")
                || (type.equals("rifle") && AiItems.scoped(gun)))) score -= 20;
            if (dist <= AiConfig.shortGunRange() && (type.equals("smg") || (type.equals("rifle") && !AiItems.scoped(gun))
                || (type.equals("shotgun") && dist < 10))) score -= 20;
            if (TaczBot.loaded(gun) == 0) score += 15;
            if (type.equals("rpg")) score += 60;
            if (self.getInventory().selected == slot) score -= 5; // 避免一直切來切去
            if (score < bestScore) {
                bestScore = score;
                best = slot;
            }
        }
        return best;
    }

    /** 這把槍在這個距離合不合用（越低越好）：15 格內偏衝鋒槍、霰彈、步槍；35 格外偏狙擊與裝倍鏡的步槍。 */
    private static double rangeScore(ItemStack gun, String type, double dist) {
        if (dist < 15) {
            return switch (type) {
                case "smg" -> 0;
                case "shotgun" -> dist < 10 ? 2 : 8;
                case "rifle" -> AiItems.scoped(gun) ? 18 : 5;
                case "dmr" -> 22;
                case "mg" -> 10;
                case "pistol" -> 12;
                case "sniper" -> 40;
                default -> 25;
            };
        }
        if (dist > 35) {
            return switch (type) {
                case "sniper" -> 0;
                case "dmr" -> 2;
                case "rifle" -> AiItems.scoped(gun) ? 3 : 12;
                case "mg" -> 16;
                case "smg" -> 30;
                case "pistol" -> 36;
                case "shotgun" -> 60;
                default -> 25;
            };
        }
        return Math.abs(AiItems.preferredRange(type) - dist);
    }

    /** 手上是步槍、射手步槍或狙擊槍。 */
    boolean holdingLongGun() {
        ItemStack gun = self.getMainHandItem();
        if (!AiItems.isGun(gun)) return false;
        String type = AiItems.gunType(gun);
        return type.equals("rifle") || type.equals("sniper") || type.equals("dmr");
    }

    /** 目前可用的掩體位置（沒有回傳 null）。 */
    @Nullable
    Vec3 coverPosition() { return coverPos; }

    /** 對目標採取行動。pursuit = 看不到人時可以追出去。回傳 false = 這 tick 不管他（讓出給其他行為）。 */
    boolean engage(AiSenses.Contact c, boolean pursuit) {
        if (c.visible) return fight(c);
        if (brain.breach.wallBang(c)) return true; // 躲在薄牆後：丟雷炸開
        long hidden = brain.now - c.seenTick;
        double gap = self.position().distanceTo(c.pos);
        if (hidden <= (brain.covered() ? PRE_AIM_TICKS : OPEN_HOLD_TICKS) && !c.shared && !c.rough && gap > 2.5 && gap < 40 && bestGunSlot(gap) >= 0) return holdAngle(c, gap);
        // 剛縮回掩體看不到人：繼續掩體循環；探出去超過 1 秒都看不到（失去視線）才放棄掩體去追
        if (coverPos != null && stance == Stance.PEEK && brain.now - c.seenTick > 20) coverPos = null;
        if (coverPos != null && c.id.equals(coverTarget) && brain.now - c.seenTick < 80 && bestGunSlot(20) >= 0) {
            Vec3 pos = c.predicted(brain.now);
            brain.snapLook(pos.add(c.aim));
            if (cycleCover(pos)) {
                tryGrenades(c, pos, self.position().distanceTo(pos));
                return true;
            }
        }
        return pursuit ? pursue(c) : watchHidden(c);
    }

    /** 看不到人又不追擊：在原地朝最後位置架槍掃視。太舊、太遠的情報或毒圈逼近時回傳 false。 */
    private boolean watchHidden(AiSenses.Contact c) {
        boolean open = !brain.covered();
        if (open && brain.now - c.seenTick > OPEN_HOLD_TICKS && brain.now - c.seenTick <= OPEN_HIDE_TICKS && !brain.zonePressure()
            && !c.shared && !c.rough && bestGunSlot(self.position().distanceTo(c.predicted(brain.now))) >= 0) {
            return openHide(c); // 露天目標躲起來：先進掩體再架，沒掩體就蹲低橫移，不放給搜刮或巡邏
        }
        if (brain.now - c.seenTick > (open ? OPEN_HOLD_TICKS : 160) || brain.zonePressure()) return false; // 露天最多原地架 30 tick（之後走 openHide）
        Vec3 at = c.predicted(brain.now);
        if (at.distanceToSqr(self.position()) > 60 * 60) return false;
        int slot = bestGunSlot(self.position().distanceTo(at));
        if (slot < 0) return false;
        brain.select(slot, AiBrain.Prio.COMBAT);
        TaczBot.aim(self, true);
        double swing = Math.sin(brain.now * 0.12) * 3;
        Vec3 to = at.subtract(self.position()).multiply(1, 0, 1).normalize();
        brain.lookAt(at.add(-to.z * swing, 1.4, to.x * swing));
        brain.move = Vec3.ZERO;
        brain.sprint = false;
        brain.holdStill();
        return true;
    }

    /** 露天架槍超時後的處理：有掩體走進去架槍；找不到掩體時蹲低並橫移（OPEN_HIDE_TICKS 內不放給 doGoal）。 */
    private boolean openHide(AiSenses.Contact c) {
        Vec3 at = c.predicted(brain.now);
        int slot = bestGunSlot(self.position().distanceTo(at));
        if (slot < 0) return false;
        brain.select(slot, AiBrain.Prio.COMBAT);
        if (brain.now - openHideLast > 5) openHideSince = brain.now; // 新的一段露天躲藏
        openHideLast = brain.now;
        if (brain.support.moveToCover(at)) { // 走向掩體中
            brain.sprint = false;
            return true;
        }
        TaczBot.aim(self, true);
        brain.sprint = false;
        brain.wantCrouch = true;
        brain.lookAt(at.add(0, 1.4, 0));
        if (brain.support.hasCover()) { // 已在掩體後：定點架槍
            brain.move = Vec3.ZERO;
            brain.holdStill();
            return true;
        }
        // 掩體還在找、或根本沒有：蹲低橫移，不蹲在空地不動（0.73.0，計畫書 43 C）；搜尋最多等 20 tick，超過就往敵人反方向退
        Vec3 to = at.subtract(self.position()).multiply(1, 0, 1);
        if (to.lengthSqr() > 0.01) {
            to = to.normalize();
            boolean waitedLong = brain.now - openHideSince > 20;
            Vec3 side = new Vec3(-to.z, 0, to.x).scale(swPeek.sign(brain.now, self.getRandom()));
            Vec3 back = to.scale(-1);
            if (waitedLong && brain.zoneSafe(self.position().add(back.scale(1.5))) && brain.movement.safeStep(back)) { brain.move = back; noFire("露天躲藏：後退找掩體"); }
            else if (brain.zoneSafe(self.position().add(side.scale(1.5))) && brain.movement.safeStep(side)) brain.move = side;
            else brain.holdStill();
        }
        return true;
    }

    /** 正在衝向掩體、還沒到（這段時間不開槍）。 */
    boolean rushingCover() { return rushedAt >= brain.now - 1; }

    /** 掩體循環中的躲藏或探頭相位（微操不可以改移動方向）。 */
    boolean coverHolding() { return coverPos != null && (stance == Stance.HIDE || stance == Stance.PEEK); }

    /** 下一次交戰立刻重新找掩體。 */
    void requestCoverSearch() { nextCoverSearch = brain.now; }

    /** 預瞄架槍：槍口鎖在敵人消失的探頭點，繼續掩體循環或退掩體換彈；一露頭由 fight() 在反應時間內開火。 */
    private boolean holdAngle(AiSenses.Contact c, double dist) {
        if (!TaczBot.isReloading(self) || !AiItems.isGun(self.getMainHandItem())) {
            int close = closeSidearm(c, dist);
            if (close >= 0) brain.micro.note("秒切副武");
            brain.select(close >= 0 ? close : bestGunSlot(dist), AiBrain.Prio.COMBAT);
        }
        ItemStack gun = self.getMainHandItem();
        if (AiItems.isGun(gun) && AiItems.needsReload(gun) && AiItems.reserve(self, gun) > 0 && !TaczBot.isReloading(self) && !swapInsteadOfReload(dist)) {
            TaczBot.reload(self);
        }
        boolean hiding = TaczBot.isReloading(self);
        boolean covering = brain.arbitrator.state == AiArbitrator.State.COVER;
        if ((hiding || covering) && coverPos == null && (combatScan.running || brain.now >= nextCoverSearch)) {
            nextCoverSearch = brain.now + 20;
            coverTarget = c.id;
            findCombatCover(c.pos);
        }
        if (!c.id.equals(coverTarget) || !cycleCover(c.pos)) brain.move = Vec3.ZERO;
        brain.snapLook(c.pos.add(c.aim));
        TaczBot.aim(self, !hiding && dist > 8);
        brain.sprint = false;
        brain.holdStill();
        if (!hiding && !suppressLeftover(c, dist)) tryGrenades(c, c.pos, dist);
        return true;
    }

    /** 中遠距：敵人剛縮回去，朝掩體邊緣再補 2～3 發。這 tick 有在壓制回傳 true。 */
    private boolean suppressLeftover(AiSenses.Contact c, double dist) {
        long hidden = brain.now - c.seenTick;
        if (dist < AiConfig.longBurstRange() || hidden < 2 || hidden > 30 || c.seenTick - lastShotTick > 20) return false; // 剛才還沒來得及開火就不補射
        ItemStack gun = self.getMainHandItem();
        if (!AiItems.isGun(gun) || TaczBot.loaded(gun) == 0) return false;
        String type = AiItems.gunType(gun);
        if (type.equals("rpg") || type.equals("shotgun")) return false;
        Vec3 aim = c.pos.add(c.aim).add(0, drop(gun, c.pos), 0);
        brain.snapLook(aim);
        if (brain.now >= holdFireUntil && brain.now >= nextSuppress && !teammateInLine(aim)) {
            nextSuppress = brain.now + 5;
            fire(aim);
        }
        return true;
    }

    /**
     * 手上的槍打空或正在換彈，而且敵人貼臉（6 格內）或在近距離正對著自己（預設 15 格）：
     * 回傳另一把有子彈的手槍／衝鋒槍等的欄位；不需要換回傳 -1。
     */
    private int closeSidearm(AiSenses.Contact c, double dist) {
        boolean crit = critical();
        if (!crit && dist > swapRange(c)) return -1; // 非常危險時不看距離：換彈要好幾秒，先切到另一把有子彈的
        ItemStack held = self.getMainHandItem();
        if (AiItems.isGun(held) && TaczBot.loaded(held) > 0 && !TaczBot.isReloading(self)) return -1;
        if (crit) return alternativeLoaded(dist);
        int best = -1;
        int bestRank = Integer.MAX_VALUE;
        for (int slot : new int[] { HotbarRules.PISTOL, HotbarRules.LARGE_A, HotbarRules.LARGE_B }) {
            ItemStack gun = self.getInventory().getItem(slot);
            if (slot == self.getInventory().selected || !AiItems.isGun(gun) || TaczBot.loaded(gun) == 0) continue;
            String type = AiItems.gunType(gun);
            if (type.equals("rpg") || type.equals("sniper")) continue;
            int rank = type.equals("smg") ? 0 : type.equals("pistol") ? 1 : 2;
            if (rank < bestRank) {
                bestRank = rank;
                best = slot;
            }
        }
        return best;
    }

    /**
     * 非常危險（第 11 批）：血量低於撤退線，或最近被打中而且血量低於進攻線。
     * 這時手上的槍打空，切到另一把有子彈的槍的優先序高於換彈（換彈要好幾秒，等於當靶）。
     */
    boolean critical() {
        float ratio = self.getHealth() / self.getMaxHealth();
        return ratio < AiConfig.retreatRatio() || (brain.lastEnemyHit >= 0 && brain.now - brain.lastEnemyHit < 60 && ratio < AiConfig.pushRatio());
    }

    /** 除了手上這把，第 1、2 格與手槍格裡有子彈的槍（爆破武器不算）；依距離挑最合用的，沒有回傳 -1。 */
    private int alternativeLoaded(double dist) {
        int best = -1;
        double bestScore = Double.MAX_VALUE;
        for (int slot : new int[] { HotbarRules.PISTOL, HotbarRules.LARGE_A, HotbarRules.LARGE_B }) {
            ItemStack gun = self.getInventory().getItem(slot);
            if (slot == self.getInventory().selected || !AiItems.isGun(gun) || TaczBot.loaded(gun) == 0) continue;
            String type = AiItems.gunType(gun);
            if (type.equals("rpg")) continue;
            double score = rangeScore(gun, type, dist);
            if (score < bestScore) {
                bestScore = score;
                best = slot;
            }
        }
        return best;
    }

    /** 非常危險、手上的槍打空而且另一把有子彈：改切槍，呼叫端不要換彈。回傳 true＝已切（或這 tick 正在切）。 */
    private boolean swapInsteadOfReload(double dist) {
        if (!critical()) return false;
        ItemStack held = self.getMainHandItem();
        if (!AiItems.isGun(held) || TaczBot.loaded(held) > 0) return false;
        int alt = alternativeLoaded(dist);
        if (alt < 0) return false;
        brain.micro.note("危急切槍");
        brain.select(alt, AiBrain.Prio.COMBAT);
        return true;
    }

    /** 打空時多近要改用副武器。 */
    private static double swapRange(AiSenses.Contact c) {
        return c.visible && !c.facingAway ? AiConfig.reloadSwapRange() : 6;
    }

    /** 交戰中目前的做法（除錯監控顯示用）。 */
    String describe(AiSenses.Contact c) {
        if (brain.now - dodgedAt <= 2) return "[閃避: 蹲射中]";
        if (coverPos != null) return "[複合行動: 掩體探頭]";
        if (TaczBot.isReloading(self)) return "邊退邊換彈";
        if (!c.visible) return "追擊搜索";
        return coverPos != null ? "掩體交火" : "交火";
    }

    // ── 看得到敵人 ───────────────────────────────────────────────────────────

    /** 最後一次沒開槍的原因（ai_debug 詳細資料與閒置日誌用，計畫書 43 第 0 步）。 */
    private String noFireWhy = "";
    private long noFireWhyAt = -1;
    private long idleSince = -1;
    private Vec3 idleAt = Vec3.ZERO;
    private long openHideSince = -1, openHideLast = -1;

    void noFire(String why) { noFireWhy = why; noFireWhyAt = brain.now; }

    String noFireSummary() { return noFireWhyAt < 0 ? "（還沒有紀錄）" : noFireWhy + "（" + (brain.now - noFireWhyAt) + " tick 前）"; }

    /** 有敵情卻 40 tick 沒開槍也沒移動：寫一行日誌（設定開關，預設關）。 */
    private void idleWatch(boolean fired) {
        long now = brain.now;
        if (fired || self.position().distanceToSqr(idleAt) > 0.04) { idleSince = now; idleAt = self.position(); return; }
        if (idleSince < 0) { idleSince = now; idleAt = self.position(); return; }
        if (now - idleSince >= 40 && now % 40 == 0 && AiConfig.logIdle()) {
            com.provinggrounds.ProvingGroundsMod.LOGGER.info("[AI 閒置] {} 有敵情但 {} tick 沒開槍也沒移動；最後沒開槍原因：{}；主狀態 {}",
                self.getGameProfile().getName(), now - idleSince, noFireSummary(), brain.arbitrator.state);
        }
    }

    private boolean fight(AiSenses.Contact c) {
        long now = brain.now;
        Vec3 pos = c.predicted(now);
        double dist = self.position().distanceTo(pos);
        int slot = bestGunSlot(dist);
        int sidearm = closeSidearm(c, dist);
        // 貼臉時沿用已經切出來的副武器，不切回打空的主武器
        ItemStack held = self.getMainHandItem();
        boolean keepHeld = AiItems.isGun(held) && TaczBot.loaded(held) > 0 && !TaczBot.isReloading(self)
            && (dist <= 6 || (dist <= swapRange(c) && slot >= 0 && TaczBot.loaded(self.getInventory().getItem(slot)) == 0));
        if (slot < 0 && sidearm < 0 && !keepHeld) return meleeOrFlee(c, dist);
        // 打空又沒有副武器、敵人就在臉上：直接改用近戰，不當面換彈
        if (sidearm < 0 && !keepHeld && dist < 4 && c.visible && !c.facingAway
            && self.getInventory().getItem(HotbarRules.PISTOL).is(GunCompat.MELEE)
            && (!AiItems.isGun(held) || TaczBot.loaded(held) == 0)) {
            brain.micro.note("秒切副武");
            return meleeOrFlee(c, dist);
        }
        if (sidearm >= 0) brain.micro.note("秒切副武");
        if (sidearm >= 0) brain.select(sidearm, AiBrain.Prio.COMBAT);
        // 其他情況彈匣打空時不急著換另一把：同一把一邊換彈一邊撤
        else if (!keepHeld && (!TaczBot.isReloading(self) || !AiItems.isGun(held))) brain.select(slot, AiBrain.Prio.COMBAT);
        ItemStack gun = self.getMainHandItem();
        if (!AiItems.isGun(gun)) { noFire("手上不是槍"); idleWatch(false); return true; }
        String type = AiItems.gunType(gun);
        boolean reloading = TaczBot.isReloading(self);
        if (wasReloading && !reloading) nextCoverSearch = 0; // 換好了：馬上重新找掩體、探頭
        wasReloading = reloading;
        if (TaczBot.loaded(gun) == 0 && !reloading && AiItems.reserve(self, gun) > 0 && !swapInsteadOfReload(dist)) {
            TaczBot.reload(self); // 打空的瞬間就換彈，同時往掩體撤（非常危險且另一把有子彈時改切槍）
            stance = Stance.APPROACH;
            if (coverPos == null) nextCoverSearch = 0;
        }

        // 先決定走位，再瞄準開槍（兩件事同時進行）
        moveInFight(c, pos, dist, AiItems.preferredRange(type));
        // 掩體對槍：找到掩體就先全速進去，到了才開槍（貼臉時例外，照打）
        if (brain.arbitrator.state == AiArbitrator.State.COVER && coverPos != null && stance == Stance.APPROACH
            && horizontalSqr(coverPos) > 1.5 * 1.5 && dist > AiConfig.cqcRange() && brain.move == brain.nav.move) {
            rushedAt = now;
            TaczBot.aim(self, false);
            brain.forceRun();
            return true;
        }
        brain.sprint = false;
        // 遠距離開火時停止左右橫移（移動中散布大）；走向掩體的路線照走
        // 但最多停 15～25 tick，之後橫移約 10 tick 再停，不站著當靶
        if (dist >= LONG_RANGE && now >= holdFireUntil && TaczBot.loaded(gun) > 0 && brain.move != brain.nav.move) {
            if (now < longStrafeUntil) {
                // 橫移中：沿用走位
            } else if (longHoldStart < 0 || now - longHoldStart > 60) {
                longHoldStart = now;
                longHoldLimit = 15 + self.getRandom().nextInt(11);
                brain.move = Vec3.ZERO;
                brain.wantCrouch = true;
            } else if (now - longHoldStart >= longHoldLimit) {
                longStrafeUntil = now + 10;
                longHoldStart = -1;
            } else {
                brain.move = Vec3.ZERO;
                brain.wantCrouch = true;
            }
        }

        Vec3 aim = leadPoint(c, gun);
        brain.snapLook(aim);
        TaczBot.aim(self, dist > 8);
        long shotBefore = lastShotTick;
        if (TaczBot.loaded(gun) == 0) noFire(reloading ? "換彈中" : "彈匣空了");
        else if (now < holdFireUntil) noFire("停火等待中（拔槍／故障）");
        else if (!(c.shared || now - c.since >= (brain.pro.preAiming() ? 2 : firstShotDelay(c)))) noFire("反應延遲中");
        else if (!(dist <= 8 || GunCompat.aimProgress(self) > 0.9f || now - c.since > 12 || brain.pro.preAiming())) noFire("鏡頭還沒舉好");
        else if (teammateInLine(aim)) noFire("隊友擋線");
        if (TaczBot.loaded(gun) > 0 && now >= holdFireUntil && (c.shared || now - c.since >= (brain.pro.preAiming() ? 2 : firstShotDelay(c)))
            // 遠距離等鏡頭舉好再打（最多等半秒多）
            && (dist <= 8 || GunCompat.aimProgress(self) > 0.9f || now - c.since > 12 || brain.pro.preAiming())
            && !teammateInLine(aim)) {
            fire(aim);
        } else if (TaczBot.loaded(gun) > 0 && now >= holdFireUntil && teammateInLine(aim)) {
            sidestepForLine(aim); // 隊友擋在射線上：側移 1～2 格找射線
        }
        idleWatch(lastShotTick != shotBefore);
        if (brain.combo.tryFlash(c, dist)) return true; // 團隊模式：閃後拉出
        if (!conserving(dist)) brain.support.combatSpecials(c, dist);
        return true;
    }

    /** 隊友擋住射線時橫移一小段（約 8 tick）；走不安全就換邊。 */
    private void sidestepForLine(Vec3 aim) {
        long now = brain.now;
        if (now >= lineSideUntil && now - lineSideAt > 20) {
            lineSideAt = now;
            lineSideUntil = now + 8;
            lineSide = self.getRandom().nextBoolean() ? 1 : -1;
        }
        if (now >= lineSideUntil) return;
        Vec3 to = aim.subtract(self.getEyePosition()).multiply(1, 0, 1);
        if (to.lengthSqr() < 0.01) return;
        to = to.normalize();
        for (int i = 0; i < 2; i++) {
            Vec3 side = new Vec3(-to.z, 0, to.x).scale(lineSide);
            if (brain.zoneSafe(self.position().add(side.scale(1.5))) && brain.movement.safeStep(side)) {
                brain.move = side;
                return;
            }
            lineSide = -lineSide;
        }
    }

    /** 超過這個距離站定點射。 */
    private static final double LONG_RANGE = 30;

    /**
     * 瞄準點：目標位置＋依子彈實際飛行時間的提前量（變向有慣性延遲）＋這把槍的重力下墜補償＋隨距離放大的小偏移。
     * 不分距離都瞄抽到的部位，不往下移。
     */
    private Vec3 leadPoint(AiSenses.Contact c, ItemStack gun) {
        Vec3 eye = self.getEyePosition();
        Vec3 point = (c.visible ? c.pos : c.predicted(brain.now)).add(c.aim);
        double dist = point.distanceTo(eye);
        boolean locked = c.visible && self.hasEffect(com.provinggrounds.special.SpecialRegistry.AIMBOT.get()); // 自動鎖頭：只對親眼看得到的目標有效
        Vec3 vel = laggedVelocity(c);
        double[] b = TaczBot.ballistics(gun);
        if (b != null && AiConfig.velocityLead()) {
            double left = Math.hypot(point.x - eye.x, point.z - eye.z), v = b[0], t = 0;
            while (left > 0 && v > 0.05 && t < 20) { // 逐 tick 算飛行時間（含阻力）
                t += Math.min(1, left / v);
                left -= v;
                v *= Math.max(0, 1 - b[2]);
            }
            // 垂直方向只在明顯升降（滑翔、墜落）時補
            point = point.add(vel.x * t, Math.abs(vel.y) > 0.15 ? vel.y * t : 0, vel.z * t);
        }
        point = point.add(0, drop(gun, point), 0);
        if (locked) return point;
        if (brain.now >= nextJitter) {
            nextJitter = brain.now + 4;
            var random = self.getRandom();
            jitter = new Vec3(random.nextDouble() * 2 - 1, (random.nextDouble() * 2 - 1) * 0.5, random.nextDouble() * 2 - 1);
        }
        return point.add(jitter.scale(AiConfig.jitter() * AiDifficultyResolver.getEffectiveTier(self).jitterMul * Math.min(3, dist / LONG_RANGE)));
    }

    /** 首發反應時間依強度，每次重新發現（c.since 改變）抽一次；持續交火不重抽。 */
    private int firstShotDelay(AiSenses.Contact c) {
        long now = brain.now;
        if (!c.id.equals(delayTarget) || c.since != delaySince) {
            boolean recent = c.id.equals(delayTarget) && now - delayLastSeen <= 60;
            delayTarget = c.id;
            delaySince = c.since;
            // 同一個人 60 tick 內重新出現、或舊目標消失後換上的新目標：只要首發延遲的一半
            delayTicks = recent || c.id.equals(quickFor) ? Math.max(1, AiReactionHelper.firstShotDelay(self) / 2) : AiReactionHelper.firstShotDelay(self);
        }
        delayLastSeen = now;
        return delayTicks;
    }

    /** 目標速度：急停或反向時，4～6 tick 之後才跟上。 */
    private Vec3 laggedVelocity(AiSenses.Contact c) {
        if (!c.id.equals(leadTarget)) {
            leadTarget = c.id;
            leadVel = c.vel;
            velChangedAt = -1;
        } else if (c.vel.distanceToSqr(leadVel) > 0.08 * 0.08) {
            if (velChangedAt < 0) {
                velChangedAt = brain.now;
                velLag = Math.max(1, AiDifficultyResolver.getEffectiveTier(self).leadLag - 1 + self.getRandom().nextInt(3));
            }
            if (brain.now - velChangedAt >= velLag) {
                leadVel = c.vel;
                velChangedAt = -1;
            }
        } else {
            leadVel = c.vel;
            velChangedAt = -1;
        }
        return leadVel;
    }

    /** 子彈飛到 target 會掉多少格（照實際初速、重力、阻力逐 tick 模擬）；最多補距離的 6%（爆破武器 15%）。 */
    private double drop(ItemStack gun, Vec3 target) {
        double[] b = TaczBot.ballistics(gun);
        if (b == null || b[1] <= 1.0e-5) return 0;
        Vec3 eye = self.getEyePosition();
        double left = Math.hypot(target.x - eye.x, target.z - eye.z), v = b[0], vy = 0, fallen = 0;
        for (int t = 0; t < 80 && left > 0 && v > 0.05; t++) {
            double part = Math.min(1, left / v); // 最後一個 tick 只飛一部分
            fallen += -vy * part;
            left -= v;
            double keep = Math.max(0, 1 - b[2]);
            v *= keep;
            vy = vy * keep - b[1];
        }
        double limit = target.distanceTo(eye) * (AiItems.gunType(gun).equals("rpg") ? 0.15 : 0.06);
        return Math.min(fallen, limit);
    }

    /** 開一槍；沒有點放停頓，只受槍本身射速限制。 */
    private void fire(Vec3 aim) {
        long now = brain.now;
        if (self.pranks.lookingUp()) { noFire("抬頭中（欸你看）"); return; }
        if (brain.status.stunned) { // 準心晃動
            aim = aim.add((self.getRandom().nextDouble() - 0.5) * 2.4, (self.getRandom().nextDouble() - 0.5) * 1.6,
                (self.getRandom().nextDouble() - 0.5) * 2.4);
        }
        // 從子彈實際出膛的高度算角度
        double[] b = TaczBot.ballistics(self.getMainHandItem());
        Vec3 delta = aim.subtract(self.getEyePosition().add(0, b == null ? 0 : b[3], 0));
        double h = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
        float yaw = (float) (Mth.atan2(delta.z, delta.x) * Mth.RAD_TO_DEG) - 90f;
        float pitch = (float) -(Mth.atan2(delta.y, h) * Mth.RAD_TO_DEG);
        // 還沒轉到對準目標就不開槍（轉角受強度限制，弱 AI 背對時要先轉身）
        if (!AiTuning.aimedEnough(Mth.wrapDegrees(yaw - self.getYRot()), pitch - self.getXRot(), aim.distanceTo(self.getEyePosition()))) { noFire("角度還沒對準"); return; }
        yaw += self.pranks.aimError() + self.pranks.aimDrift(now);
        pitch = Mth.clamp(pitch + self.pranks.aimError() * 0.5f + self.pranks.aimDrift(now + 9) * 0.4f, -90f, 90f);
        self.setSprinting(false);
        brain.sprint = false;
        switch (TaczBot.shoot(self, pitch, yaw)) {
            case NEED_DRAW -> {
                TaczBot.draw(self);
                holdFireUntil = now + 5;
            }
            case NEED_BOLT -> TaczBot.bolt(self);
            case NO_AMMO -> TaczBot.reload(self);
            case FAILED -> { holdFireUntil = now + 10; noFire("TaczBot.shoot 失敗"); }
            case FIRED -> lastShotTick = now; // 不設發數上限：連射由彈匣、換彈與後座力自然決定
            default -> {}
        }
    }

    /** 射線上有隊友就先不開槍。 */
    private boolean teammateInLine(Vec3 aim) {
        if (self.pranks.confusedSides()) return false; // 敵我不分：分不出擋在前面的是誰
        Vec3 eye = self.getEyePosition();
        for (ServerPlayer p : self.serverLevel().players()) {
            if (p == self || p.isSpectator() || !TeamManager.get().isSameTeam(p.getUUID(), self.getUUID())) continue;
            if (p.getBoundingBox().inflate(0.3).clip(eye, aim).isPresent()) return true;
        }
        return false;
    }

    // ── 掩體與走位 ───────────────────────────────────────────────────────────

    private void moveInFight(AiSenses.Contact c, Vec3 enemy, double dist, double preferred) {
        if (!c.id.equals(coverTarget)) {
            coverTarget = c.id;
            coverPos = null;
            nextCoverSearch = 0;
        }
        if (coverPos == null && (combatScan.running || brain.now >= nextCoverSearch)) {
            nextCoverSearch = brain.now + 30;
            findCombatCover(enemy);
        }
        if (coverPos == null || !cycleCover(enemy)) {
            Vec3 flank = flankPoint(enemy, dist);
            if (flank != null && horizontalSqr(flank) > 9 && !brain.nav.failed()) brain.walkTo(flank, 1.5); // 邊打邊繞側翼
            else dodge(enemy, dist, preferred);
        }
        if (coverPos == null && brain.arbitrator.state == AiArbitrator.State.COVER) driftToCover(enemy);
    }

    /** 空地橫移時邊打邊往較遠處（16～24 格）的掩體靠。 */
    private void driftToCover(Vec3 enemy) {
        if (farNext >= 0 || brain.now >= nextFarSearch) searchFarCover(enemy);
        Vec3 far = farCover;
        if (far == null || brain.move == brain.nav.move) return;
        Vec3 toward = far.subtract(self.position()).multiply(1, 0, 1).normalize();
        Vec3 mixed = brain.move.add(toward.scale(0.7));
        if (mixed.lengthSqr() > 0.01 && brain.zoneSafe(self.position().add(mixed.normalize().scale(1.5)))) brain.move = mixed.normalize();
    }

    /** 遠處掩體：分幀掃 16～24 格那三圈。 */
    private void searchFarCover(Vec3 enemy) {
        if (farNext < 0) {
            farNext = 0;
            farCover = null;
        }
        nextFarSearch = brain.now + 60;
        Vec3 eye = enemy.add(0, 1.6, 0);
        int[] radii = { 17, 20, 24 };
        while (farNext < radii.length * 12) {
            if (!brain.rays.available(brain.now)) return; // 射線用完：下一 tick 繼續
            int n = farNext++;
            int radius = radii[n / 12];
            double a = (n % 12) * Math.PI / 6;
            BlockPos p = AiNavigator.standPos(self.serverLevel(), self.getX() + Math.cos(a) * radius, self.getY(),
                self.getZ() + Math.sin(a) * radius);
            if (p == null || Math.abs(p.getY() - self.getY()) > 4 || brain.board.banned(p, brain.now)) continue;
            Vec3 at = Vec3.atBottomCenterOf(p);
            if (!brain.zoneSafe(at) || !AiCover.has(self.serverLevel(), at, eye, 2.0, AiCover.CoverTier.TIER_1_CROUCH)) continue;
            brain.rays.spend(brain.now, 1);
            if (!blocked(eye, at.add(0, 0.9, 0))) continue;
            farCover = at;
            break;
        }
        farNext = -1;
    }

    /** 交叉火力：側翼手要站的方向（敵人 → 自己）；自己是正面壓制手或沒有分工回傳 null。 */
    @Nullable
    private Vec3 flankDir() {
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        int side = squad.flankSide(self.getUUID(), coverTarget, brain.now);
        return side == 0 ? null : squad.suppressDir().yRot((float) (side * Math.toRadians(70)));
    }

    @Nullable
    private Vec3 flankPoint(Vec3 enemy, double dist) {
        Vec3 dir = flankDir();
        if (dir == null || dist < 10) return null;
        Vec3 at = enemy.add(dir.scale(Math.min(25, dist)));
        BlockPos p = AiNavigator.standPos(self.serverLevel(), at.x, self.getY(), at.z);
        return p == null || !brain.zoneSafe(Vec3.atBottomCenterOf(p)) ? null : Vec3.atBottomCenterOf(p);
    }

    /** 掩體循環。掩體失效時回傳 false。 */
    private boolean cycleCover(Vec3 enemy) {
        Vec3 cover = coverPos, peek = peekPos;
        if (cover == null || peek == null) return false;
        long now = brain.now;
        // 敵人繞過來了、掩體太遠或走不過去：換一個
        boolean covering = blocked(enemy.add(0, 1.6, 0), cover.add(0, 0.9, 0))
            && AiCover.has(self.serverLevel(), cover, enemy.add(0, 1.6, 0), 2.0, AiCover.CoverTier.TIER_1_CROUCH);
        if (!covering || self.position().distanceToSqr(cover) > 22 * 22 || brain.nav.failed()
            || brain.board.banned(BlockPos.containing(cover), now) || brain.board.banned(BlockPos.containing(peek), now)) {
            AiMatchStatsTracker.coverDropped(self.getUUID(), !covering ? "掩體對這個敵人已經沒用"
                : self.position().distanceToSqr(cover) > 22 * 22 ? "離掩體太遠" : "掩體走不到");
            coverPos = null;
            brain.nav.stop();
            return false;
        }
        ItemStack gun = self.getMainHandItem();
        boolean empty = AiItems.isGun(gun) && TaczBot.loaded(gun) == 0;
        boolean reloading = TaczBot.isReloading(self);
        // 探頭中被重擊或破甲：立刻縮回（同一個複合行動內部，不受行動鎖定限制）
        int armor = 0;
        for (ItemStack piece : self.getArmorSlots()) if (!piece.isEmpty()) armor++;
        // 探頭時中彈代表這一側被架住了：下一輪換位（兩次換位至少隔 2 秒）
        if (stance == Stance.PEEK && peekHealth - self.getHealth() > 0.5f && now - peekSince > 40) swapNow = true;
        if (stance == Stance.PEEK && (peekHealth - self.getHealth() > self.getMaxHealth() * AiConfig.peekDamageRatio() || armor < peekArmor)) {
            stance = Stance.APPROACH;
            burstUntil = 0;
            brain.nav.stop();
        }
        peekHealth = self.getHealth();
        peekArmor = armor;
        // 同一側對槍超過 3.5～4 秒還沒解決、被打中或被丟雷：換到掩體另一側探頭，另一側不能用就換掩體
        boolean forced = swapNow;
        swapNow = false;
        if (!forced && now - peekSince > swapTicks + 20) peekSince = now; // 中斷過循環：重新計時
        else if (forced || now - peekSince > swapTicks) {
            peekSince = now;
            swapTicks = AiConfig.peekSwapTicks() + self.getRandom().nextInt(11);
            Vec3 other = new Vec3(cover.x * 2 - peek.x, peek.y, cover.z * 2 - peek.z);
            BlockPos stand = AiNavigator.standPos(self.serverLevel(), other.x, peek.y, other.z);
            Vec3 at = stand == null ? null : Vec3.atBottomCenterOf(stand);
            if (at != null && at.distanceToSqr(peek) > 0.1 && Math.abs(at.y - peek.y) < 0.5 && brain.zoneSafe(at) && !blocked(enemy.add(0, 1.6, 0), at.add(0, 1.5, 0))) {
                peekPos = at;
                stance = Stance.APPROACH;
                brain.nav.stop();
            } else {
                avoidBearing(Math.atan2(self.getZ() - enemy.z, self.getX() - enemy.x), now + 100);
                AiMatchStatsTracker.coverDropped(self.getUUID(), "換側探頭失敗，換掩體");
                coverPos = null;
                brain.nav.stop();
                return false;
            }
        }
        switch (stance) {
            case APPROACH -> {
                if (horizontalSqr(cover) < 0.5) {
                    stance = Stance.HIDE;
                    stanceUntil = now + 6;
                } else {
                    brain.walkTo(cover, 0.5);
                }
            }
            case HIDE -> {
                brain.wantCrouch = true;
                if (horizontalSqr(cover) > 0.5) brain.walkTo(cover, 0.4);
                if (AiItems.isGun(gun) && AiItems.needsReload(gun) && AiItems.reserve(self, gun) > 0 && !TaczBot.isReloading(self) && !swapInsteadOfReload(15)) {
                    TaczBot.reload(self);
                }
                if (now >= stanceUntil && !TaczBot.isReloading(self) && !empty) {
                    stance = Stance.PEEK;
                    burstUntil = 0;
                    // 同一個探頭點連續探出超過 2 次、又有槍線記憶：下一輪換邊
                    if (peekPos != null && lastPeek != null && peekPos.distanceToSqr(lastPeek) < 0.1) peekRepeats++;
                    else peekRepeats = 1;
                    lastPeek = peekPos;
                    if (peekRepeats > 2 && brain.threat.lanes.count(now) > 0) {
                        swapNow = true;
                        peekRepeats = 0;
                    }
                }
            }
            case PEEK -> {
                if (horizontalSqr(peek) > 0.35) {
                    brain.walkTo(peek, 0.4);
                } else { // 定點連射，探出去後小幅左右晃
                    // 一次探頭連射 1.2～1.6 秒：夠完成一次擊殺，被反打時也來得及縮回
                    if (burstUntil == 0) burstUntil = now + AiConfig.peekBurstTicks() + self.getRandom().nextInt(9);
                    Vec3 to = new Vec3(enemy.x - self.getX(), 0, enemy.z - self.getZ()).normalize();
                    brain.move = new Vec3(-to.z, 0, to.x).scale(0.35 * swPeek.sign(now, self.getRandom()));
                }
                if (empty || reloading || (burstUntil > 0 && now >= burstUntil)) { // 打空或換彈就縮回掩體（血量過低由治療流程接手、看不到人由 engage 處理）
                    stance = Stance.APPROACH;
                    brain.nav.stop();
                }
            }
        }
        brain.sprint = false;
        return true;
    }

    private static final int[] COMBAT_RINGS = { 4, 6, 8, 11, 14, 16 };

    /** 對槍掩體的分幀搜尋進度。 */
    private static final class CombatScan {
        boolean running;
        int next;
        long lastStep;
        Vec3 origin = Vec3.ZERO, enemy = Vec3.ZERO;
        double bestScore;
        @Nullable Vec3 cover, peek;
    }

    private final CombatScan combatScan = new CombatScan();

    /**
     * 找一個敵人打不到、而且旁邊一步就能探頭開火的位置。射線超過這 tick 的預算就把剩下的候選點留到下一 tick，
     * 掃完才更新掩體。
     */
    private void findCombatCover(Vec3 enemy) {
        CombatScan s = combatScan;
        if (!s.running || brain.now - s.lastStep > 10 || s.origin.distanceToSqr(self.position()) > 6 * 6
            || s.enemy.distanceToSqr(enemy) > 4 * 4) {
            s.running = true;
            s.next = 0;
            s.origin = self.position();
            s.enemy = enemy;
            s.bestScore = Double.MAX_VALUE;
            s.cover = null;
            s.peek = null;
        }
        s.lastStep = brain.now;
        enemy = s.enemy;
        Vec3 eye = enemy.add(0, 1.6, 0);
        Vec3 want = flankDir(); // 側翼手：跟正面壓制手拉開角度
        boolean flank = want != null;
        Vec3 front = flank ? TeamBlackboard.of(self.getUUID()).suppressDir() : Vec3.ZERO;
        while (s.next < COMBAT_RINGS.length * 12) {
            if (s.next % 12 == 0 && s.cover != null && !flank) break; // 最近的一圈就夠了
            if (!brain.rays.available(brain.now)) return; // 射線用完：下一 tick 繼續
            int n = s.next++;
            int radius = COMBAT_RINGS[n / 12];
            double a = (n % 12) * Math.PI / 6;
            BlockPos p = AiNavigator.standPos(self.serverLevel(), s.origin.x + Math.cos(a) * radius, s.origin.y,
                s.origin.z + Math.sin(a) * radius);
            if (p == null || Math.abs(p.getY() - s.origin.y) > 3 || brain.board.banned(p, brain.now)) continue;
            Vec3 at = Vec3.atBottomCenterOf(p);
            double score = s.origin.distanceTo(at);
            if (flank) {
                Vec3 dir = new Vec3(at.x - enemy.x, 0, at.z - enemy.z).normalize();
                score += (1 - dir.dot(want)) * 12;
                if (dir.dot(front) > 0.7) score += 25; // 跟壓制手夾角不到 45 度
            }
            for (AiPlayer mate : TeamBlackboard.mates(self)) { // 不擠同一個掩體
                Vec3 theirs = mate == self ? null : mate.coverSpot();
                if (theirs != null && theirs.distanceToSqr(at) < 3.5 * 3.5) score += 30;
            }
            if (brain.now < avoidUntil) { // 剛從這個角度退下來：換一邊
                double angle = Math.atan2(at.z - enemy.z, at.x - enemy.x);
                if (Math.abs(Mth.wrapDegrees((float) Math.toDegrees(angle - avoidAngle))) < 40) score += 20;
            }
            if (score >= s.bestScore || !brain.zoneSafe(at)) continue;
            AiCover.CoverTier tier = AiCover.tierAt(self.serverLevel(), at, eye, 2.0, AiConfig.coverCrouchHeight());
            if (tier.ordinal() < AiCover.CoverTier.TIER_1_CROUCH.ordinal()) continue; // 假掩體不算（不花射線的先篩）
            double total = score + (tier == AiCover.CoverTier.TIER_2_FULL ? 0 : 6); // 全身掩體優先
            if (total >= s.bestScore) continue;
            brain.rays.spend(brain.now, 1);
            if (!blocked(eye, at.add(0, 0.9, 0))) continue;
            Vec3 to = new Vec3(enemy.x - at.x, 0, enemy.z - at.z).normalize();
            Vec3 side = new Vec3(-to.z, 0, to.x);
            // 矮掩體可以原地站起來開火
            double[] offsets = tier == AiCover.CoverTier.TIER_1_CROUCH ? new double[] { 0, 1.0, -1.0, 1.8, -1.8 }
                : new double[] { 1.0, -1.0, 1.8, -1.8 };
            for (double off : offsets) {
                Vec3 q = at.add(side.scale(off));
                BlockPos qp = AiNavigator.standPos(self.serverLevel(), q.x, at.y, q.z);
                if (qp == null || qp.getY() != p.getY()) continue;
                Vec3 peek = Vec3.atBottomCenterOf(qp);
                if (!brain.zoneSafe(peek)) continue;
                brain.rays.spend(brain.now, 1);
                if (!blocked(eye, peek.add(0, 1.5, 0))) {
                    s.bestScore = total;
                    s.cover = at;
                    s.peek = peek;
                    break;
                }
            }
        }
        s.running = false;
        if (s.cover == null) AiMatchStatsTracker.coverDropped(self.getUUID(), "附近沒有有效實心掩體");
        coverPos = s.cover;
        peekPos = s.peek;
        peekSince = brain.now;
        stance = Stance.APPROACH;
        if (coverPos != null) brain.nav.stop();
    }

    /** 空曠處：不規則左右橫移＋間歇蹲起，並維持適合這把槍的距離。 */
    private void dodge(Vec3 enemy, double dist, double preferred) {
        long now = brain.now;
        Vec3 to = new Vec3(enemy.x - self.getX(), 0, enemy.z - self.getZ()).normalize();
        if (now >= strafeUntil) { // 不規則橫移
            if (self.getRandom().nextInt(4) != 0) strafe = -strafe;
            strafeUntil = now + 4 + self.getRandom().nextInt(10);
        }
        if (AiConfig.crouchSpam()) { // 每 10～16 tick 蹲起一次（0.88.19：原 4～7 tick 看起來像瘋狂連按蹲下）
            if (now >= nextCrouchToggle) {
                dodgeDown = !dodgeDown;
                nextCrouchToggle = now + 10 + self.getRandom().nextInt(7);
            }
            brain.wantCombatDodgeCrouch = dodgeDown;
            dodgedAt = now;
        }
        double forward = dist > preferred + 5 ? 0.7 : dist < preferred - 5 ? -0.6 : 0;
        Vec3 m = to.scale(forward).add(new Vec3(-to.z, 0, to.x).scale(strafe)).normalize();
        if (!brain.zoneSafe(self.position().add(m.scale(1.5)))) { // 不往圈外閃
            strafe = -strafe;
            m = m.scale(-1);
            if (!brain.zoneSafe(self.position().add(m.scale(1.5)))) m = Vec3.ZERO;
        }
        // 不要走下高處：前方一步下面 3 格都是空的就反向
        BlockPos ahead = BlockPos.containing(self.getX() + m.x, self.getY() - 0.5, self.getZ() + m.z);
        if (self.onGround() && self.serverLevel().getBlockState(ahead).isAir() && self.serverLevel().getBlockState(ahead.below()).isAir()
            && self.serverLevel().getBlockState(ahead.below(2)).isAir()) {
            strafe = -strafe;
            m = m.scale(-1);
        }
        brain.move = m;
        if (self.horizontalCollision) {
            strafe = -strafe;
            if (self.onGround()) brain.jump = true;
        }
    }

    private boolean blocked(Vec3 from, Vec3 to) {
        return self.serverLevel().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, self))
            .getType() != HitResult.Type.MISS;
    }

    private double horizontalSqr(Vec3 p) {
        double dx = p.x - self.getX(), dz = p.z - self.getZ();
        return dx * dx + dz * dz;
    }

    private boolean meleeOrFlee(AiSenses.Contact c, double dist) {
        boolean hasMelee = self.getInventory().getItem(HotbarRules.PISTOL).is(GunCompat.MELEE);
        Vec3 pos = c.predicted(brain.now);
        if (hasMelee && dist < 4) { // 不拿刀跟遠處拿槍的人對拼
            brain.select(HotbarRules.PISTOL, AiBrain.Prio.COMBAT);
            brain.walkTo(pos, 1.2);
            brain.snapLook(pos.add(c.aim));
            if (dist < 2.4 && brain.now >= nextMelee && c.visible) {
                Player target = self.serverLevel().getPlayerByUUID(c.id); // 正看著的敵人
                if (target != null) LrBot.swing(self, target);
                nextMelee = brain.now + 14;
            }
            return true;
        }
        if (dist < 22) { // 沒子彈：拉開距離
            Vec3 away = brain.zoneClamp(self.position().add(self.position().subtract(pos).normalize().scale(14)));
            brain.travelFlat(away, 2);
            return true;
        }
        return false;
    }

    // ── 脫離視線 ─────────────────────────────────────────────────────────────

    /**
     * 敵人躲起來時用爆破武器打掩體；躲超過 3 秒、距離 8～28 格，把投擲物灌進最後看到的位置逼他走位。
     * 有丟（或開始射擊掩體）回傳 true。
     */
    private boolean tryGrenades(AiSenses.Contact c, Vec3 estimate, double dist) {
        long age = brain.now - c.seenTick;
        if (c.rough || age >= AiTuning.MEMORY_TICKS + 80 || dist <= 7 || dist >= 34 || conserving(dist)) return false;
        if (age > 15 && age < AiTuning.MEMORY_TICKS) {
            BlockPos cover = breakableCover(estimate.add(0, 1, 0));
            if (cover != null && shootRpg(Vec3.atCenterOf(cover))) return true;
        }
        if (age < (AiMatch.arena() ? FLUSH_TICKS / 2 : FLUSH_TICKS) || c.shared || dist < 8 || dist > 28) return false;
        // 屋內目標：照低平彈道穿門洞貼地進去；露天躲在矮牆、反斜坡後：高拋越過障礙
        boolean outdoors = self.serverLevel().canSeeSky(BlockPos.containing(c.pos).above());
        if (startThrow(AiItems.EXPLOSIVES, c.pos) || startThrow(AiItems.FLASH, c.pos)) {
            highToss = outdoors;
            return true;
        }
        // 沒雷也沒閃光：燃燒瓶優先丟倒地敵人身邊（他的隊友會去扶），再來封退路
        Vec3 block = exits.isEmpty() ? c.pos : exits.get(0);
        for (AiSenses.Contact other : brain.senses.contacts.values()) {
            if (AiMatch.isDowned(other.id) && brain.now - other.seenTick < 100
                && other.pos.distanceToSqr(c.pos) < 15 * 15) block = other.pos;
        }
        return startThrow(AiItems.FIRE, block);
    }

    private boolean pursue(AiSenses.Contact c) {
        if (brain.restrained()) return false; // 雙人落單、人數劣勢、獨狼：不追出去
        long now = brain.now;
        long age = now - c.seenTick;
        TaczBot.aim(self, false);
        // 只靠最後位置＋移動向量推算
        Vec3 estimate = c.predicted(now);
        double dist = self.position().distanceTo(estimate);
        if (dist < 2.5 && age > 20) { // 到了沒看到人：放棄這筆情報
            brain.senses.contacts.remove(c.id);
            return false;
        }
        if (bestGunSlot(dist) < 0) return false;

        Vec3 escape = null;
        if (!c.rough && dist < 48) {
            escape = AiTactics.escapeDir(c.pos, c.vel, self.position(), AiMatch.circle());
            if (now >= nextExitScan) {
                nextExitScan = now + 40;
                exits = AiTactics.exits(self.serverLevel(), c.pos, escape);
            }
        }
        if (tryGrenades(c, estimate, dist)) return true;

        if (!c.rough && !conserving(dist)) brain.support.pursuitSpecials(c, escape != null && !exits.isEmpty() ? exits.get(0) : estimate, dist);

        int slot = bestGunSlot(Math.min(dist, 15));
        if (slot >= 0) brain.select(slot, AiBrain.Prio.COMBAT);
        ItemStack gun = self.getMainHandItem();
        if (AiItems.isGun(gun) && AiItems.needsReload(gun) && AiItems.reserve(self, gun) > 0 && !TaczBot.isReloading(self) && !swapInsteadOfReload(dist)) {
            TaczBot.reload(self);
        }
        Vec3 goal = estimate;
        if (escape != null) {
            // 分工：第 1 位正面壓上；其他人卡出口／撤退路線與側翼，形成交叉火力
            int mates = TeamBlackboard.mates(self).size();
            int role = TeamBlackboard.mates(self).indexOf(self) % 3;
            Vec3 side = new Vec3(-escape.z, 0, escape.x);
            if (role == 1) {
                goal = !exits.isEmpty() ? exits.get(0).add(escape.scale(3)) : estimate.add(escape.scale(14)).add(side.scale(8));
            } else if (role == 2) {
                goal = exits.size() > 1 ? exits.get(1) : estimate.add(side.scale(-14));
            } else if (mates == 1) {
                goal = !exits.isEmpty() && dist > 10 ? exits.get(0) : estimate.add(escape.scale(Math.min(10, dist * 0.4)));
            }
            // 到了卡位點就埋地雷、守著
            if (role != 0 && horizontalSqr(goal) < 9) {
                brain.support.useSpecial(Set.of(SpecialType.LAND_MINE, SpecialType.FIRE_MINE, SpecialType.SHOCK_MINE), null);
                brain.snapLook(estimate.add(0, 1.4, 0));
                return true;
            }
        }
        brain.walkTo(goal, 1.5);
        if (brain.nav.failed()) brain.walkTo(estimate, 1.5);
        if (dist < 28) brain.lookAt(estimate.add(0, 1.4, 0));
        return true;
    }

    /** 自己跟目標點之間第一個擋住的方塊如果是可破壞掩體（木、玻璃、雪）就回傳它。 */
    @Nullable
    private BlockPos breakableCover(Vec3 target) {
        BlockHitResult hit = self.serverLevel().clip(new ClipContext(self.getEyePosition(), target,
            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, self));
        if (hit.getType() != HitResult.Type.BLOCK || hit.getLocation().distanceTo(target) > 6) return null;
        BlockState s = self.serverLevel().getBlockState(hit.getBlockPos());
        boolean breakable = s.is(BlockTags.PLANKS) || s.is(BlockTags.LOGS) || s.is(BlockTags.WOODEN_STAIRS) || s.is(BlockTags.WOODEN_SLABS)
            || s.is(BlockTags.WOODEN_DOORS) || s.is(BlockTags.WOODEN_FENCES) || s.is(Blocks.SNOW_BLOCK)
            || s.getSoundType() == SoundType.GLASS;
        return breakable ? hit.getBlockPos() : null;
    }

    private boolean shootRpg(Vec3 target) {
        for (int slot = HotbarRules.LARGE_A; slot <= HotbarRules.LARGE_B; slot++) {
            ItemStack gun = self.getInventory().getItem(slot);
            if (!AiItems.hasAmmo(self, gun) || !AiItems.gunType(gun).equals("rpg") || target.distanceTo(self.position()) < 9) continue;
            brain.select(slot, AiBrain.Prio.COMBAT);
            if (self.getInventory().selected != slot) continue;
            Vec3 aim = target.add(0, drop(gun, target), 0);
            brain.snapLook(aim);
            if (TaczBot.loaded(gun) == 0) {
                if (!TaczBot.isReloading(self)) TaczBot.reload(self);
            } else if (brain.now >= holdFireUntil) {
                fire(aim);
            }
            return true;
        }
        return false;
    }

    /** 受擊但沒看到人：轉向來源方向警戒、往那邊搜索。 */
    void investigateAlert(AiSenses.Alert alert) {
        // 依強度的反應時間到了才轉身（連續受擊不重新計時）
        if (!AiReactionHelper.check(self, AiReactionHelper.Channel.HIT_TURN, true, brain.now)) return;
        int slot = bestGunSlot(20);
        if (slot >= 0) brain.select(slot, AiBrain.Prio.COMBAT);
        Vec3 point = self.position().add(alert.dir().scale(18));
        if (brain.support.moveToCover(self.position().add(alert.dir().scale(24)))) {
            brain.snapLook(point.add(0, 1.4, 0));
            return;
        }
        if (brain.now - alert.tick() > 20) {
            brain.walkTo(point, 3);
        } else { // 剛被打：橫移，不站著挨打
            brain.move = new Vec3(-alert.dir().z, 0, alert.dir().x).scale(swAlert.sign(brain.now, self.getRandom()));
        }
        brain.snapLook(point.add(0, 1.4, 0));
    }

    // ── 投擲物 ───────────────────────────────────────────────────────────────

    /** 拿指定種類的投擲物朝 target 丟（照玩家流程：換到第 5 格、按住、放開）。 */
    boolean startThrow(Set<String> ids, Vec3 target) {
        if (brain.now < nextThrow || self.position().distanceTo(target) < 6 || teammateNear(target, 6)) return false;
        if (ids == AiItems.FLASH && !brain.combo.flashSafe(target, false)) return false; // 閃光不閃到自己人
        return throwNow(ids, target);
    }

    /** 閃後拉出用的閃光：丟點至少 10 格外、8 格內沒有同隊（隊友是否被閃由 AiCombo.flashSafe 另外檢查）。 */
    boolean throwFlashCombo(Vec3 target) {
        if (brain.now < nextThrow || self.position().distanceTo(target) < 10 || teammateNear(target, 8)) return false;
        return throwNow(AiItems.FLASH, target);
    }

    /** orderedThrow 的回傳值：還在丟上一顆，等一下再試（不算失敗）。 */
    static final String THROW_BUSY = "busy";

    /**
     * 指揮官下令「投擲物丟這裡」（第 14 批，AiOrders 呼叫）：照身上有的投擲物，依 破片／瞬爆 → 燃燒 → 閃光 → 煙霧 的順序挑第一種能丟的，
     * 不看投擲冷卻。成功開始投擲回傳 null（之後由投擲戰術完成動作）；做不到回傳原因（給指揮官看的文字）。
     */
    @Nullable
    String orderedThrow(Vec3 target) {
        if (throwTicks >= 0) return THROW_BUSY;
        if (brain.status.stunned || self.pranks.brainwashed()) return "現在無法行動";
        double dist = self.position().distanceTo(target);
        if (AiItems.countThrowables(self) == 0) return "沒有投擲物";
        if (dist > 45) return "太遠了，丟不到";
        if (dist < 5) return "太近了，會炸到自己";
        boolean ally = teammateNear(target, 6);
        boolean flashUnsafe = false;
        for (Set<String> kind : List.of(AiItems.EXPLOSIVES, AiItems.FIRE, AiItems.FLASH, AiItems.SMOKE)) {
            if (AiItems.findThrowable(self, kind) < 0) continue;
            if (kind != AiItems.SMOKE && ally) continue; // 煙霧不傷人；其他落點附近有隊友就不丟
            if (kind == AiItems.FLASH && !brain.combo.flashSafe(target, false)) { flashUnsafe = true; continue; }
            if (!throwNow(kind, target)) continue;
            highToss = self.serverLevel().canSeeSky(BlockPos.containing(target).above());
            return null;
        }
        return ally ? "落點附近有隊友，不敢丟" : flashUnsafe ? "閃光會閃到自己人，不敢丟" : "現在丟不出去";
    }

    /** 落點附近有同隊隊友（投雷前檢查，避免誤傷）。 */
    boolean teammateNear(Vec3 at, double radius) {
        for (ServerPlayer p : self.serverLevel().players()) {
            if (p != self && !p.isSpectator() && TeamManager.get().isSameTeam(p.getUUID(), self.getUUID())
                && p.position().distanceToSqr(at) <= radius * radius) return true;
        }
        return false;
    }

    /** 煙幕一律蹲下低拋到 target（自己或倒地隊友身邊）：不受投擲冷卻與距離限制。 */
    boolean throwSmoke(Vec3 target) {
        if (!throwNow(AiItems.SMOKE, target)) return false;
        lowToss = true;
        return true;
    }

    /** 自保封煙點：朝威脅方向前推 1.2 格；方向不明或被多方打時就丟腳下。 */
    Vec3 selfScreen(@Nullable Vec3 threat) {
        var hits = brain.senses.hits;
        boolean crossfire = hits.size() > 1 && hits.stream().anyMatch(h -> h.dir().dot(hits.get(0).dir()) < 0.5);
        if (threat == null || crossfire) return self.position();
        Vec3 dir = new Vec3(threat.x - self.getX(), 0, threat.z - self.getZ());
        return dir.lengthSqr() < 1 ? self.position() : self.position().add(dir.normalize().scale(1.2));
    }

    boolean lowTossing() { return throwTicks >= 0 && lowToss; }

    /** 剛出手的投擲物要飛去哪（給生成事件解算彈道）；取過一次就清掉。 */
    @Nullable
    Toss takeToss() {
        Toss t = brain.self.server.getTickCount() <= pendingTossUntil ? pendingToss : null;
        pendingToss = null;
        return t;
    }

    /** 放開投擲物。 */
    private void release(boolean low) {
        pendingToss = new Toss(throwAt, low, highToss && !low);
        pendingTossUntil = brain.now + 5;
        self.releaseUsingItem();
        endThrow();
    }

    private void endThrow() {
        throwTicks = -1;
        throwAt = null;
        cookHold = -1;
    }

    // 掐雷：可以掐的定時手雷 { 預備 tick, 引信 tick, 出手初速, 重力 }，數值同各手雷的資料檔
    private static final Map<String, double[]> COOK = Map.of(
        "provinggrounds:frag_grenade", new double[] { 8, 60, 2.0, 0.07 }, // 高拋初速 2.0（GrenadeItem.HIGH_THROW_SPEED）
        "lrtactical:m67", new double[] { 5, 50, 1.1, 0.07 },
        "suffuse:m24", new double[] { 5, 55, 0.9, 0.07 },
        "suffuse:m24_cluster", new double[] { 5, 55, 0.7, 0.09 });
    /** 落地後還留幾 tick 才爆（避免半空中先炸）。 */
    static final int COOK_BUFFER = 4;
    /** 沒對準時最多多握到第幾 tick；對準的容許角度。 */
    private static final int AIM_HOLD = 10;
    private static final float AIM_TOLERANCE = 8;
    private String throwId = "";
    /** 這次不掐（炸牆之類，丟完自己還要退開）。 */
    private boolean noCook;
    /** 這次總共要握幾 tick、預估飛幾 tick（-1 = 還沒算）。 */
    private int cookHold = -1, cookFlight;

    /** 掐雷要握住的總 tick：預備時間＋（引信－飛行－緩衝）。flight < 0 = 打不到，不掐。 */
    static int cookHoldTicks(int prepare, int fuse, int flight) {
        return prepare + (flight < 0 ? 0 : Math.max(0, fuse - flight - COOK_BUFFER));
    }

    /** 這 tick 可不可以放手。不能掐的投擲物照舊握 24 tick。 */
    private boolean releaseReady(float yaw, float pitch) {
        double[] spec = noCook ? null : COOK.get(throwId);
        if (spec == null) return throwTicks >= 24;
        if (!self.isUsingItem()) return true; // 握著的雷被打斷了：結束這次投擲
        if (cookHold < 0) {
            cookFlight = AiBallistics.flightTicks(self.serverLevel(), self, self.getEyePosition(), throwAt, spec[2], spec[3], highToss);
            cookHold = cookHoldTicks((int) spec[0], (int) spec[1], cookFlight);
        }
        int held = self.getTicksUsingItem(); // 引信照實際握住的時間燒
        if (held < cookHold) return false;
        boolean aimed = Math.abs(Mth.wrapDegrees(self.getYRot() - yaw)) <= AIM_TOLERANCE
            && Math.abs(self.getXRot() - pitch) <= AIM_TOLERANCE;
        // 還沒轉過去就多等一下，但不能等到會在半空中爆
        return aimed || held >= AIM_HOLD || (cookFlight >= 0 && held + 1 - spec[0] + cookFlight + COOK_BUFFER > spec[1]);
    }

    /** 倒地或被震暈：握著的投擲物鬆手掉在腳邊，照剩餘引信爆炸。 */
    void dropThrow() {
        if (throwTicks < 0) return;
        throwAt = self.position();
        release(true);
    }

    // ── 給拉扯、規避、決賽圈用 ───────────────────────────────────────────────

    /** 邊移動邊壓制：鎖定頭部持續開火，打空就換彈。移動方向由呼叫者決定。 */
    void suppress(AiSenses.Contact c) {
        double dist = self.position().distanceTo(c.predicted(brain.now));
        int slot = bestGunSlot(dist);
        if (slot < 0) return;
        if (!TaczBot.isReloading(self) || !AiItems.isGun(self.getMainHandItem())) brain.select(slot, AiBrain.Prio.COMBAT);
        ItemStack gun = self.getMainHandItem();
        if (!AiItems.isGun(gun)) return;
        if (TaczBot.loaded(gun) == 0 && !TaczBot.isReloading(self) && AiItems.reserve(self, gun) > 0 && !swapInsteadOfReload(dist)) TaczBot.reload(self);
        // 看不到人時不可以往推算出來的精準位置打：只能朝「最後看到的位置」補幾發（躲進掩體後 1.5 秒內，間隔 5 tick），
        // 隊友分享或大概位置的情報完全不開槍（修正：躲在掩體後仍被精準射擊）
        if (!c.visible) {
            Vec3 last = c.pos.add(c.aim).add(0, drop(gun, c.pos), 0);
            brain.snapLook(last);
            TaczBot.aim(self, dist > 8);
            brain.sprint = false;
            if (!c.shared && !c.rough && brain.now - c.seenTick <= 30 && TaczBot.loaded(gun) > 0 && brain.now >= holdFireUntil
                && brain.now >= nextSuppress && !teammateInLine(last)) {
                nextSuppress = brain.now + 5;
                fire(last);
            }
            return;
        }
        Vec3 aim = leadPoint(c, gun);
        brain.snapLook(aim);
        TaczBot.aim(self, dist > 8);
        if (TaczBot.loaded(gun) > 0 && brain.now >= holdFireUntil && !teammateInLine(aim)) fire(aim);
        brain.sprint = false;
    }

    /** 這一側被鎖定了（投擲物落在附近）：下一輪換位。 */
    void requestSwap() {
        if (coverPos != null && brain.now - peekSince > 40) swapNow = true;
    }

    /** 放棄目前的掩體。 */
    void dropCover() {
        coverPos = null;
        peekPos = null;
        stance = Stance.APPROACH;
        nextCoverSearch = brain.now + 40;
        combatScan.running = false;
    }

    /** 一段時間內找掩體時避開這個方位（換角度反打）。 */
    void avoidBearing(double angle, long until) {
        avoidAngle = angle;
        avoidUntil = until;
        nextCoverSearch = brain.now;
        combatScan.running = false;
    }

    /** 決賽圈守高點時先把投擲物留著（等毒圈收縮逼人移動）。 */
    private boolean conserving(double dist) {
        Circle circle = AiMatch.circle();
        return dist > 12 && circle != null && !circle.isShrinking() && AiHighGround.finale(circle) && brain.highGround.holding();
    }

    /** 爆破脫困用：丟爆破手榴彈，不受交戰的冷卻與距離限制。 */
    boolean throwBreach(Vec3 target) {
        if (!throwNow(AiItems.EXPLOSIVES, target)) return false;
        noCook = true; // 離爆點近，要留時間退開
        return true;
    }

    private boolean throwNow(Set<String> ids, Vec3 target) {
        if (throwTicks >= 0 || brain.status.stunned || self.pranks.brainwashed()) return false; // 洗腦：切不到投擲物
        int from = AiItems.findThrowable(self, ids);
        if (from < 0) return false;
        brain.select(HotbarRules.THROW, AiBrain.Prio.USE);
        HotbarRules.wheelSelect(self, HotbarRules.THROW, from);
        ItemStack stack = self.getInventory().getItem(HotbarRules.THROW);
        if (!ids.contains(AiItems.throwableId(stack))) return false;
        self.gameMode.useItem(self, self.serverLevel(), stack, InteractionHand.MAIN_HAND);
        throwTicks = 0;
        throwAt = target;
        throwId = AiItems.throwableId(stack);
        noCook = false;
        cookHold = -1;
        lowToss = false;
        highToss = false;
        nextThrow = brain.now + (AiMatch.arena() ? 40 : brain.mode() == SquadMode.FULL ? 60 : 90); // 團隊模式沒有裝備壓力，投擲更勤
        return true;
    }

    /** 投擲進行中回傳 true（這 tick 只做投擲）。 */
    boolean tickThrow() {
        if (throwTicks < 0 || throwAt == null) return false;
        if (brain.status.stunned) {
            dropThrow();
            return false;
        }
        double dx = throwAt.x - self.getX(), dz = throwAt.z - self.getZ(), dy = throwAt.y - self.getEyeY();
        double h = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90f;
        if (lowToss) { // 蹲下、看向近處地面、輕輕拋出
            brain.wantCrouch = true;
            brain.move = Vec3.ZERO;
            brain.look(h < 0.4 ? self.getYRot() : yaw, h < 0.4 ? 80f : (float) -(Mth.atan2(dy, h) * Mth.RAD_TO_DEG));
            self.setShiftKeyDown(true);
            if (++throwTicks >= 10) release(true);
            return true;
        }
        float pitch = (float) (-(Mth.atan2(dy, h) * Mth.RAD_TO_DEG) - Math.min(30, h * 0.8)); // 拋物線抬高
        brain.look(yaw, pitch);
        // 預備投擲時也左右移動
        brain.move = new Vec3(-dz, 0, dx).normalize().scale(0.6 * swThrow.sign(brain.now, self.getRandom()));
        throwTicks++;
        if (releaseReady(yaw, pitch)) release(false);
        return true;
    }
}
