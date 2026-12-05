package com.provinggrounds.modes.br.ai;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.HotbarRules;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * 檔案: AiArbitrator.java
 * 目的: 戰鬥仲裁器。情報層 {@link ThreatContext} 有效時，只從 4 個互斥主狀態挑一個：
 *   撤退打藥 > 掩體對槍／進攻 > 警戒架角。切換後至少鎖定 30～40 tick，只有「單次受擊重創、血量跌破撤退線、
 *   無槍被貼臉」可以插隊。各戰術模組（受創反制、消音迷惘、突襲、進攻戰術、聽聲預瞄、交戰）都只是主狀態的執行者，
 *   不再各自搶控制權。每個主狀態底下再依地形與隊況指派一個變體。
 *   戰鬥的「維持多久、什麼情況可以打斷」只有這一層（見「持續與打斷」一節），AiBrain 不另外計時。
 *   執行模組一律走 {@link IAiTacticalModule}：換模組前先呼叫上一個的 onAbort。
 */
final class AiArbitrator {

    enum State {
        RETREAT("撤退打藥"), COVER("掩體對槍"), PUSH("進攻"), SEARCH("警戒架角");
        final String label;
        State(String label) { this.label = label; }
    }

    private enum Variant {
        NONE(""), FAKE_RETREAT("假撤反殺"), SMOKE_DIVERT("煙霧轉向"), ALT_COVER("交替掩護"),
        REAR_GUARD("交替掩護殿後"), CROSSFIRE("交叉火力"),
        SILENT_BACK("沉默摸背");
        final String label;
        Variant(String label) { this.label = label; }
    }

    private final AiBrain brain;
    private final AiPlayer self;

    @Nullable State state;
    private Variant variant = Variant.NONE;
    /** 這 tick 做的事（監控器顯示在主狀態括號裡）。 */
    private String detail = "";
    private long lockUntil, decidedAt = -1, variantUntil, nextVariant, nextCrossfire, nextBackstab, retreatFailed = -1;
    private boolean interrupted, wasRush;
    // 貼臉豁免：認得的近距敵人（ID → 最後一次在近距內看到的 tick）
    private final java.util.Map<java.util.UUID, Long> knownCqcThreats = new java.util.HashMap<>();
    /** 繞背偵測：目前鎖定目標的夾角基準。 */
    @Nullable private java.util.UUID angleId;
    private double angleRef;
    private long angleTick, closeCooldown, closeUntil = -1;
    private float lastRatio = 1;
    /** 進入撤退狀態的時間（尋點超時保底用）、貼臉反打持續到的時間。 */
    private long retreatSince, counterUntil;
    /** 計畫書 02：進入對槍／進攻／警戒後的最短駐留（遲滯鎖）；只有血量 < 25% 或 4 格內貼臉可以打破。 */
    private long dwellUntil;
    private static final int DWELL_TICKS = 35;
    /** 最後一次由仲裁器接管身體的 tick（微操層只在這時疊加）。 */
    long actedAt = -1;
    @Nullable private Vec3 spot;

    /** 最後一個啟動的執行模組。 */
    @Nullable private IAiTacticalModule active;
    // 仲裁器自己的模組（其他模組就是各個戰術類別）
    private final IAiTacticalModule combatModule, basicRetreat, teamRetreatModule, fakeRetreatModule, smokeDivertModule,
        altCoverModule, rearGuardModule, crossfireModule, backstabModule;

    AiArbitrator(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
        // 交戰：掩體對槍、追擊、壓制射擊、優勢壓上、受擊警戒
        this.combatModule = IAiTacticalModule.of(c -> true, c -> engage(c.target(), state == State.PUSH), c -> brain.combat.abort());
        // 一般撤退（撤向掩體、打藥）：沒有私有狀態
        this.basicRetreat = IAiTacticalModule.of(c -> true, c -> coverRetreat(c.target()), c -> { });
        this.teamRetreatModule = IAiTacticalModule.of(c -> rallyPoint(c.target()) != null, c -> teamRetreat(c.target()),
            c -> brain.nav.stop());
        this.fakeRetreatModule = variantModule(Variant.FAKE_RETREAT, c -> fakeRetreat(c.target()));
        this.smokeDivertModule = variantModule(Variant.SMOKE_DIVERT, c -> smokeDivert());
        this.altCoverModule = variantModule(Variant.ALT_COVER, c -> altCover(threatFrom(c.target())));
        this.rearGuardModule = IAiTacticalModule.of(c -> guarding(), c -> rearGuard(c.target()), c -> brain.nav.stop());
        this.crossfireModule = IAiTacticalModule.of(
            c -> c.target() != null && c.target().visible && (variant == Variant.CROSSFIRE || planCrossfire(c.target())),
            c -> crossfire(c.target()), c -> clearVariant(Variant.CROSSFIRE));
        this.backstabModule = IAiTacticalModule.of(
            c -> (variant == Variant.SILENT_BACK && c.now() < variantUntil) || canBackstab(c.target()),
            c -> backstab(c.target()), c -> clearVariant(Variant.SILENT_BACK));
    }

    private IAiTacticalModule variantModule(Variant mine, java.util.function.Predicate<IAiTacticalModule.Context> tick) {
        return IAiTacticalModule.of(c -> variant == mine, tick, c -> clearVariant(mine));
    }

    /** 中止某個變體：只清自己的資料（新變體已經設好時不能蓋掉它）。 */
    private void clearVariant(Variant mine) {
        brain.nav.stop();
        if (variant != mine) return;
        variant = Variant.NONE;
        variantUntil = 0;
        spot = null;
    }

    // ── 模組切換 ─────────────────────────────────────────────────────────────

    private IAiTacticalModule.Context context(@Nullable AiSenses.Contact target) {
        return new IAiTacticalModule.Context(brain, target, brain.now);
    }

    /** 換到另一個模組：先中止上一個（含微操位移覆蓋、下蹲鎖、這 tick 的移動輸入）。next = null 代表全部停掉。 */
    private void switchTo(@Nullable IAiTacticalModule next, IAiTacticalModule.Context ctx) {
        IAiTacticalModule old = active;
        if (old == next) return;
        active = next;
        if (old == null) return;
        old.onAbort(ctx);
        brain.micro.abort();
        brain.board.unlock(AIBlackboard.Lock.CROUCH);
        brain.move = Vec3.ZERO;
        brain.jump = false;
        brain.wantCrouch = false;
        brain.wantCombatDodgeCrouch = false;
    }

    /** 輪得到就啟動這個模組並做一 tick。 */
    private boolean run(IAiTacticalModule module, IAiTacticalModule.Context ctx) {
        if (!module.canExecute(ctx)) return false;
        switchTo(module, ctx);
        return module.tickExecute(ctx);
    }

    /** 交戰模組裡的其他動作（壓制射擊、優勢壓上、受擊警戒）：只切換模組。 */
    private void useCombat(@Nullable AiSenses.Contact target) {
        switchTo(combatModule, context(target));
    }

    /** 用交戰模組打（追不追出去由呼叫者決定）。 */
    private boolean fight(@Nullable AiSenses.Contact target, boolean pursue) {
        if (target == null) return false;
        useCombat(target);
        return engage(target, pursue);
    }

    // ── 持續與打斷（戰鬥唯一的一層；AiBrain 只來這裡問） ─────────────────────

    /** 三種最高危機：剛被敵人打中、敵人在 6 格內、突襲中或毒圈正要吞掉自己。任何行動鎖定都要讓開。 */
    boolean crisis(@Nullable AiSenses.Contact target) {
        if (brain.now - brain.lastEnemyHit <= 10) return true;
        if (target != null && target.visible && target.pos.distanceToSqr(self.position()) < 36) return true;
        return brain.ambush.active() || brain.zonePressure();
    }

    /** 戰鬥現在很急：可以搶走其他行動。 */
    boolean combatUrgent(@Nullable AiSenses.Contact target) {
        return (target != null && target.visible) || brain.ambush.active() || brain.retaliate.active() || brain.suppression.confused();
    }

    /** 正在做戰鬥行為時要不要繼續（只讓保命與緊急項目插隊）：看主狀態鎖定時間與戰況。 */
    boolean holds(@Nullable AiSenses.Contact target) {
        return state != null && !crisis(target) && (lockRemaining() > 0 || combatUrgent(target));
    }

    /** 隊友快流血死了、輪得到自己：搶拉可以插隊。 */
    boolean rescueUrgent() { return brain.rescue.emergencyPull(); }

    /** 讀條拉人中：掩護煙快散或敵人重新看得到倒地者就中斷。 */
    boolean abortReading(DownedAlertInfo info) { return brain.now % 5 == 0 && brain.rescue.shouldAbortReading(info); }

    /** 打藥讀條中敵人貼臉破門：立刻放下藥反打（2 秒內不回撤退）。回傳 true = 這 tick 觸發了。 */
    boolean checkHealBreach() {
        if (!brain.support.reading()) return false;
        AiSenses.Contact enemy = brain.support.breacher();
        if (enemy == null) return false;
        brain.support.interruptHealing();
        counterUntil = brain.now + 40;
        interrupted = true;
        lockUntil = brain.now;
        brain.board.target = enemy.id;
        brain.board.lock(AIBlackboard.Lock.TARGET, brain.now);
        return true;
    }

    /** 單次受擊重創：解除鎖定，下一 tick 重新挑主狀態。 */
    void interrupt() { interrupted = true; }

    boolean retreating() { return state == State.RETREAT; }

    long lockRemaining() { return Math.max(0, lockUntil - brain.now); }

    String variantLabel() { return variant == Variant.NONE ? (detail.isEmpty() ? "無" : detail) : variant.label; }

    /** 統計用：這 tick 算在哪個狀態。 */
    AiMatchStatsTracker.Mode statsMode() {
        boolean healingRetreat = state == State.RETREAT && brain.support.isHealing();
        if (state == null || (actedAt != brain.now && !healingRetreat)) return AiMatchStatsTracker.Mode.EXPLORE;
        return switch (state) {
            case RETREAT -> AiMatchStatsTracker.Mode.RETREAT_HEAL;
            case COVER -> AiMatchStatsTracker.Mode.SEEK_COVER_ENGAGE;
            case PUSH -> AiMatchStatsTracker.Mode.PUSH_FLANK;
            case SEARCH -> AiMatchStatsTracker.Mode.SEARCH_ALERT;
        };
    }

    /**
     * 每 tick 檢查：近距離（預設 8 格）出現「記憶裡沒有」的看得到的敵人，或鎖定目標瞬間繞到背後（夾角增加超過 90 度），
     * 立刻解除主狀態鎖定；觸發後 0.5 秒內不再觸發。已經認得的敵人輪流變成最近的那位不會再觸發。
     * 換目標要新敵人明顯比目前目標近（預設 2 格）。回傳 true = 這 tick 觸發了。
     */
    boolean checkCloseQuarters() {
        if (!AiConfig.cqcEnabled()) return false;
        long now = brain.now;
        double range = AiConfig.cqcRange();
        knownCqcThreats.values().removeIf(seen -> now - seen > AiConfig.cqcMemoryTicks());
        AiSenses.Contact newcomer = null;
        for (AiSenses.Contact c : brain.senses.contacts.values()) {
            if (!c.visible || c.shared || BattleRoyaleMode.get().isDowned(c.id) || c.pos.distanceToSqr(self.position()) > range * range) continue;
            if (knownCqcThreats.put(c.id, now) == null
                && (newcomer == null || c.pos.distanceToSqr(self.position()) < newcomer.pos.distanceToSqr(self.position()))) newcomer = c;
        }
        AiSenses.Contact held = brain.board.target == null ? null : brain.senses.contacts.get(brain.board.target);
        if (held != null && (!held.visible || BattleRoyaleMode.get().isDowned(held.id))) held = null;
        boolean flanked = false;
        if (held != null && held.pos.distanceToSqr(self.position()) <= range * range) {
            Vec3 to = held.pos.subtract(self.position());
            double angle = Math.abs(net.minecraft.util.Mth.wrapDegrees(
                (float) Math.toDegrees(Math.atan2(to.z, to.x)) - 90f - self.getYRot()));
            flanked = held.id.equals(angleId) && angle - angleRef > AiConfig.cqcFlankAngle();
            if (flanked || !held.id.equals(angleId) || now - angleTick >= 5) { // 比較基準每 0.25 秒更新
                angleId = held.id;
                angleRef = angle;
                angleTick = now;
            }
        } else {
            angleId = null;
        }
        // 撤退中背對敵人是正常的，不打斷撤退
        if ((newcomer == null && !flanked) || now < closeCooldown || state == State.RETREAT) return false;
        closeCooldown = now + AiConfig.cqcCooldown();
        closeUntil = now + AiConfig.cqcCooldown();
        interrupted = true;
        lockUntil = now;
        if (active == crossfireModule || active == backstabModule) switchTo(null, context(held));
        variant = Variant.NONE;
        variantUntil = 0;
        if (newcomer != null && (held == null || newcomer.pos.distanceTo(self.position())
            < held.pos.distanceTo(self.position()) - AiConfig.cqcSwitchMargin())) {
            brain.board.target = newcomer.id;
            brain.board.lock(AIBlackboard.Lock.TARGET, now);
        }
        return true;
    }

    /** 監控器：主狀態（變體）。 */
    String stateLabel() {
        if (state == null || brain.now - actedAt > 10) return "無";
        return state.label + (detail.isEmpty() ? "" : "(" + detail + ")");
    }

    private TeamBlackboard squad() { return TeamBlackboard.of(self.getUUID()); }

    private float ratio() { return self.getHealth() / self.getMaxHealth(); }

    private boolean armed() { return brain.combat.bestGunSlot(20) >= 0; }

    private boolean guarding() {
        return brain.now < squad().guardUntil && self.getUUID().equals(squad().guard);
    }

    // ── 挑主狀態 ─────────────────────────────────────────────────────────────

    /** 每 tick 最多決定一次。 */
    private void decide(@Nullable AiSenses.Contact target) {
        long now = brain.now;
        if (decidedAt == now) return;
        decidedAt = now;
        float hp = ratio();
        boolean crossed = hp < AiConfig.retreatRatio() && lastRatio >= AiConfig.retreatRatio();
        lastRatio = hp;
        boolean cornered = !armed() && target != null && target.visible && target.pos.distanceToSqr(self.position()) <= 4 * 4;
        boolean rush = TeamTactics.advantage(brain);
        boolean urgent = interrupted || crossed || (cornered && state != State.PUSH) || (rush && !wasRush);
        // 遲滯鎖：駐留期間（35 tick）擋住一般切換；血量 < 25% 或有人貼到 4 格內才可以強制打破
        boolean closeFace = target != null && target.visible && target.pos.distanceToSqr(self.position()) < 4 * 4;
        boolean dwelling = state != null && state != State.RETREAT && now < dwellUntil && hp >= 0.25f && !closeFace;
        wasRush = rush;
        interrupted = false;
        // 情報失效、也沒有進行中的戰術：離開戰鬥
        if (!dwelling && !brain.threat.valid() && !rush && !guarding() && squad().play == null && !brain.kite.active() && !brain.ambush.active()
            && !brain.retaliate.active() && !brain.suppression.confused() && now >= variantUntil) {
            switchTo(null, context(target));
            state = null;
            variant = Variant.NONE;
            detail = "";
            return;
        }
        State want = desired(target, cornered);
        if (state == null || (want != state && !dwelling && (urgent || now >= lockUntil))) {
            if (state != null && state != want) AiMatchStatsTracker.stateSwitch();
            if (state != want) switchTo(null, context(target)); // 換主狀態：先中止上一個模組
            State previous = state;
            state = want;
            if (want == State.RETREAT) {
                retreatSince = now;
                if (previous != State.RETREAT) brain.onRetreatStart(target); // 計畫書 AL-03：撤退瞬間封煙／飛撲
            }
            if (want == State.COVER) brain.combat.requestCoverSearch(); // 進入掩體對槍：先找掩體
            variant = Variant.NONE;
            variantUntil = 0;
            detail = "";
            spot = null;
            dwellUntil = now + DWELL_TICKS;
            int base = AiConfig.lockTicks();
            lockUntil = now + base - 5 + self.getRandom().nextInt(11);
        }
    }

    private State desired(@Nullable AiSenses.Contact target, boolean cornered) {
        long now = brain.now;
        boolean seen = target != null && target.visible;
        if (now < counterUntil && seen) { // 貼臉反打：有槍對射，沒槍有刀就衝上去
            if (armed()) return State.COVER;
            if (self.getInventory().getItem(HotbarRules.PISTOL).is(GunCompat.MELEE)) return State.PUSH;
        }
        if (!armed()) {
            if (cornered) return State.PUSH; // 死角：改近戰
            return seen || brain.ambush.active() || brain.kite.active() ? State.RETREAT : State.SEARCH;
        }
        boolean meds = AiItems.countMedical(self) > 0;
        boolean stripped = true;
        for (ItemStack piece : self.getArmorSlots()) if (!piece.isEmpty()) stripped = false;
        boolean exposed = stripped && seen && brain.combat.coverPosition() == null
            && self.serverLevel().canSeeSky(self.blockPosition().above());
        // 救援或掩護中、殘血又沒藥：不盲目逃跑，就近架槍反打
        boolean standGround = standGround();
        // 空地沒掩體又沒煙：不站樁補血、不背對敵人逃跑，直接邊退邊打（2 秒內不重進撤退）
        boolean openField = now - brain.support.openFieldAt < 40 && seen;
        if (!standGround && !openField && ((meds && (ratio() < AiConfig.retreatRatio() || exposed)) || brain.kite.wants(target)
            || brain.retaliate.retreating() || (variant == Variant.FAKE_RETREAT && now < variantUntil))) return State.RETREAT;
        if (guarding() || (seen && now < closeUntil)) return State.COVER; // 貼臉突發：反打
        // 優勢窗口：沒有殘血的人一起壓上
        if (TeamTactics.advantage(brain) && ratio() >= AiConfig.advantageHealth()) return State.PUSH;
        if ((variant == Variant.SILENT_BACK && now < variantUntil) || canBackstab(target) || brain.playbook.wants(target)) return State.PUSH;
        // 計畫書 02／04：中遠距接敵先對槍；只有被指派的側翼、或有理由（敵人殘血／補血換彈／隊友正面牽制）才側翼包抄
        if (flankAllowed(target) && (canPursue(target) || (!seen && brain.retaliate.flanking()) || splitFlank(target))) return State.PUSH;
        if (seen || (target != null && !target.rough && !target.shared && now - target.seenTick < 80)) return State.COVER;
        return State.SEARCH;
    }

    /** 兩人以上交戰同一目標、而且自己被指派側翼（目標看得到、中遠距、血量夠）。 */
    private boolean splitFlank(@Nullable AiSenses.Contact target) {
        if (target == null || !target.visible || ratio() < AiConfig.pushRatio()
            || target.pos.distanceToSqr(self.position()) <= 12 * 12) return false;
        return squad().isFlanker(self.getUUID(), brain.now) && target.id.equals(squad().focusEnemy(brain.now));
    }

    /**
     * 能不能走側翼：兩人以上分工時只有被指派的側翼手可以；其他情況 12 格內自由，
     * 12 格以外要敵人殘血、敵人在補血換彈、或隊友已經正面架槍牽制。
     */
    private boolean flankAllowed(@Nullable AiSenses.Contact target) {
        long now = brain.now;
        if (target == null) return true;
        TeamBlackboard sq = squad();
        if (sq.mustHoldCover(self.getUUID(), target.id, now)) return false;
        if (sq.isFlanker(self.getUUID(), now) && target.id.equals(sq.focusEnemy(now))) return true;
        if (target.pos.distanceToSqr(self.position()) <= 12 * 12) return true;
        if (target.id.equals(sq.priorityFocus(now))) return true; // 殘血、補血或換彈中
        for (AiPlayer m : TeamBlackboard.mates(self)) {
            if (m != self && m.fightingFromCover(target.id)) return true; // 隊友已正面架槍
        }
        return false;
    }

    private boolean standGround() {
        return ratio() < AiConfig.retreatRatio() && AiItems.countMedical(self) == 0 && brain.rescue.involved();
    }

    // ── 執行 ─────────────────────────────────────────────────────────────────

    /** 撤退打藥（戰術清單裡排在打藥與扶人之前）。 */
    boolean tickRetreat(@Nullable AiSenses.Contact target) {
        decide(target);
        if (state != State.RETREAT) return false;
        boolean done = retreat(target);
        if (done) {
            acted();
        } else {
            lockUntil = brain.now; // 做不出任何撤退動作：解除鎖定
            retreatFailed = brain.now;
        }
        return done;
    }

    /** 其他三個主狀態。 */
    boolean tickCombat(@Nullable AiSenses.Contact target) {
        decide(target);
        // 撤退狀態歸 tickRetreat 管；只有它這 tick 確定做不出事，才讓出來開火
        if (state == State.RETREAT && retreatFailed != brain.now) return false;
        if (run(brain.pro.discipline, context(target))) { // 決賽圈忍耐不開火
            detail = "忍耐不開火";
            if (state != null && state != State.SEARCH) AiMatchStatsTracker.stateSwitch();
            state = State.SEARCH;
            acted();
            return true;
        }
        if (state == null) return false;
        boolean done = switch (state) {
            case RETREAT -> false; // 由 tickRetreat 負責
            case COVER -> cover(target);
            case PUSH -> push(target);
            case SEARCH -> search(target);
        };
        if (!done) { // 這個狀態做不出事（含撤退做不到）：解除鎖定，能打就打（只有進攻狀態可以追出去）
            lockUntil = brain.now;
            done = fight(target, state == State.PUSH);
        }
        if (done) acted();
        return done;
    }

    private void acted() {
        actedAt = brain.now;
        brain.loot.interrupt();
    }

    /** 主動追擊搜剿的條件：知道確切位置、已經躲起來超過架槍時間、自己血量健康、人數沒有劣勢。 */
    private boolean canPursue(@Nullable AiSenses.Contact target) {
        if (target == null || target.visible || target.rough) return false;
        long hidden = brain.now - target.seenTick;
        return hidden >= 80 && hidden < 200 && ratio() >= AiConfig.pushRatio() && !brain.restrained();
    }

    /** 交戰的共同限制：獨狼不亂開槍、勸架等時機中不打遠處的人。pursue = 看不到人時可以追出去。 */
    private boolean engage(@Nullable AiSenses.Contact target, boolean pursue) {
        if (target == null) return false;
        // 獨狼：不隨便開槍暴露位置。只打貼臉的、背對自己的，或自己已經被打
        if (brain.mode() == SquadMode.SOLO && brain.senses.hits.isEmpty() && !brain.thirdParty.striking() && !brain.ambush.active()
            && !brain.strong() && !brain.retaliate.active()) {
            double d = target.predicted(brain.now).distanceToSqr(self.position());
            if (d >= 12 * 12 && !(target.visible && target.facingAway && d < 35 * 35)) return false;
        }
        // 勸架等時機中：遠處的敵人先不開槍（被打或敵人靠近就照常交戰）
        if (brain.thirdParty.holding() && brain.senses.hits.isEmpty() && !brain.ambush.active() && !brain.retaliate.active()
            && target.predicted(brain.now).distanceToSqr(self.position()) > 20 * 20) return false;
        brain.nav.priority = 2;
        if (!brain.combat.engage(target, pursue)) return false;
        brain.state = brain.combat.describe(target);
        if (target.visible && !brain.combat.rushingCover()) brain.holdStill(); // 交火架槍中
        return true;
    }

    // ── 撤退打藥 ─────────────────────────────────────────────────────────────

    @Nullable
    private Vec3 threatFrom(@Nullable AiSenses.Contact target) {
        return target != null ? target.predicted(brain.now) : brain.threat.valid() ? brain.threat.pos : null;
    }

    private boolean retreat(@Nullable AiSenses.Contact target) {
        long now = brain.now;
        brain.nav.priority = 2;
        IAiTacticalModule.Context ctx = context(target);
        if (!armed()) { // 落地無槍：搶槍或逃向掩體
            detail = "無槍脫逃";
            return run(brain.ambush, ctx) || (brain.kite.active() && run(brain.kite, ctx));
        }
        Vec3 from = threatFrom(target);
        // 找掩體找太久：目前位置安全就原地蹲下打藥
        if (now - Math.max(retreatSince, brain.support.healEndedAt) > AiConfig.healTimeoutTicks() && brain.support.startHealHere(target)) {
            detail = "超時原地打藥";
            brain.state = "撤退補血";
            return true;
        }
        if (variant != Variant.NONE && now >= variantUntil) variant = Variant.NONE;
        if (variant == Variant.NONE && now >= nextVariant && from != null) pickRetreat(target, from);
        if (variant != Variant.NONE) {
            IAiTacticalModule module = switch (variant) {
                case FAKE_RETREAT -> fakeRetreatModule;
                case SMOKE_DIVERT -> smokeDivertModule;
                case ALT_COVER -> altCoverModule;
                default -> null;
            };
            if (module != null && run(module, ctx)) {
                detail = variant.label;
                return true;
            }
            variant = Variant.NONE;
            variantUntil = 0;
        }
        // 全隊統一撤退：離集結點遠就先往那裡撤（敵人不在臉上時）
        TeamTactics.planRetreat(brain);
        if (run(teamRetreatModule, ctx)) return true;
        if (brain.movementTactics.tryRetreatEscape(now, from, brain.support.coverPos(), chaser(now) != null)) {
            detail = "身法撤退";
            return true;
        }
        detail = "撤向掩體";
        if (run(brain.kite, ctx)) {
            brain.state = brain.kite.describe();
            return true;
        }
        if (brain.retaliate.retreating() && run(brain.retaliate, ctx)) return true;
        return run(basicRetreat, ctx);
    }

    /**
     * 這 tick 要不要往集結點走：離自己的站位超過 6 格就走過去；已經到附近但跟隊友擠在一起，就走到分配的獨立站位。
     * 敵人在臉上、找不到路或集結點過期回傳 null。
     */
    @Nullable
    private Vec3 rallyPoint(@Nullable AiSenses.Contact target) {
        TeamBlackboard team = squad();
        Vec3 anchor = team.retreatAnchorPos;
        if (anchor == null || brain.now >= team.retreatUntil || brain.nav.failed()
            || (target != null && target.visible && target.pos.distanceToSqr(self.position()) <= 14 * 14)) return null;
        Vec3 mine = team.retreatSlots.getOrDefault(self.getUUID(), anchor);
        double d = mine.distanceToSqr(self.position());
        if (d > 6 * 6) return mine;
        if (d <= 0.8 * 0.8 || !team.retreatSlots.containsKey(self.getUUID())) return null;
        for (AiPlayer m : TeamBlackboard.mates(self)) {
            if (m != self && !BattleRoyaleMode.get().isDowned(m.getUUID()) && m.distanceToSqr(self) < 1.5 * 1.5) return mine;
        }
        return null;
    }

    private boolean teamRetreat(@Nullable AiSenses.Contact target) {
        Vec3 to = rallyPoint(target);
        if (to == null) return false;
        brain.travelFlat(to, 0.7);
        brain.acceptRefusal();
        brain.forceRun();
        detail = "統一撤退";
        brain.state = "統一撤退";
        return true;
    }

    /** 打藥或撤向掩體。 */
    private boolean coverRetreat(@Nullable AiSenses.Contact target) {
        Vec3 from = threatFrom(target);
        if (!brain.closeThreat() || ratio() <= 0.5f) {
            if (brain.support.startHealing(target)) {
                brain.state = "撤退補血";
                return true;
            }
        }
        if (from == null) return false;
        // 撤退的前 1.5 秒敵人還看得到：槍口對著敵人邊側身後退邊點射壓制，不把後背丟給敵人
        boolean sideStep = target != null && target.visible && brain.now - retreatSince < 30 && armed();
        if (sideStep) brain.combat.suppress(target);
        if (!brain.support.moveToCover(from) && !brain.support.hasCover()) {
            // 附近找不到掩體：不背對敵人直線逃跑，讓出去改邊退邊打（空地且沒煙時由 openField 擋住再進撤退）
            if (!brain.support.coverPending()) {
                brain.support.openFieldAt = brain.now;
                return false;
            }
        } else if (brain.move.lengthSqr() < 0.01 && !brain.support.coverPending()) { // 已經在掩體後又打不了藥：讓出去對槍或做別的
            return false;
        }
        brain.acceptRefusal();
        brain.state = "撤向掩體";
        return true;
    }

    /** 依地形與隊況挑撤退變體（權重在設定）。 */
    private void pickRetreat(@Nullable AiSenses.Contact target, Vec3 from) {
        long now = brain.now;
        nextVariant = now + 60;
        boolean seen = target != null && target.visible;
        float hp = ratio();
        int fake = 0, smoke = 0, alt = 0;
        if (!seen && hp >= 0.35f && hp <= 0.5f && AiItems.countMedical(self) > 0 && brain.covered() && chaser(now) != null) {
            fake = AiConfig.fakeRetreatWeight();
        }
        if (seen && AiItems.findThrowable(self, AiItems.SMOKE) >= 0 && self.serverLevel().canSeeSky(self.blockPosition().above())
            && from.distanceToSqr(self.position()) > 12 * 12) smoke = AiConfig.smokeDivertWeight();
        AiPlayer mate = healthierMate();
        if (mate != null) alt = AiConfig.altCoverWeight();
        int total = fake + smoke + alt;
        if (total <= 0) return;
        int roll = self.getRandom().nextInt(total);
        if (roll < fake) {
            Vec3 heard = chaser(now);
            if (heard == null) return;
            variant = Variant.FAKE_RETREAT;
            variantUntil = now + 120;
            spot = heard.add(0, 1.3, 0); // 追兵進來的方向（門口、轉角）
            brain.support.startQuickHeal();
        } else if (roll < fake + smoke) {
            Vec3 to = from.subtract(self.position()).multiply(1, 0, 1).normalize();
            Vec3 right = new Vec3(-to.z, 0, to.x);
            Vec3 escape = lowSide(from, right);
            if (escape == null || !brain.combat.throwSmoke(self.position().add(to.scale(3)).subtract(right.scale(6)))) return;
            variant = Variant.SMOKE_DIVERT;
            variantUntil = now + 120;
            spot = escape;
        } else if (mate != null) {
            TeamBlackboard s = squad();
            variant = Variant.ALT_COVER;
            variantUntil = now + 60;
            spot = null;
            s.guard = mate.getUUID();
            s.guardRunner = self.getUUID();
            s.guardAt = from;
            s.guardUntil = now + 80; // 殿後點射 2 秒，再切刀跟上 2 秒
        }
    }

    /** 最近 2 秒聽到 16 格內全速追來的腳步。 */
    @Nullable
    private Vec3 chaser(long now) {
        Vec3 at = null;
        for (AiHearing.Heard h : brain.hearing.recent()) {
            if (h.kind() == AISoundEventBus.Kind.SPRINT && now - h.tick() < 40 && h.pos().distanceToSqr(self.position()) < 16 * 16) at = h.pos();
        }
        return at;
    }

    /** 假撤退反殺：打一個快藥（打藥由治療行為接手），之後蹲著架住追兵進來的方向。 */
    private boolean fakeRetreat(@Nullable AiSenses.Contact target) {
        Vec3 door = spot;
        if (door == null) return false;
        int gun = brain.combat.bestGunSlot(door.distanceTo(self.position()));
        if (gun < 0) return false;
        brain.select(gun, AiBrain.Prio.COMBAT);
        brain.wantCrouch = true;
        brain.holdStill();
        if (target != null && target.visible) {
            brain.combat.suppress(target); // 衝門瞬間反殺
        } else {
            com.provinggrounds.compat.TaczBot.aim(self, true);
            Vec3 heard = chaser(brain.now);
            if (heard != null) spot = heard.add(0, 1.3, 0);
            brain.snapLook(door);
        }
        brain.state = "假撤退反殺";
        return true;
    }

    /** 右側找一個敵人看不到、盡量低（反斜坡）的撤退點。 */
    @Nullable
    private Vec3 lowSide(Vec3 enemy, Vec3 right) {
        Vec3 best = null;
        double bestScore = Double.MAX_VALUE;
        for (int r : new int[] { 8, 12, 16 }) {
            for (double turn : new double[] { 0, 0.5, -0.5, 1.0, -1.0 }) {
                Vec3 q = self.position().add(right.yRot((float) turn).scale(r));
                BlockPos p = AiNavigator.standPos(self.serverLevel(), q.x, self.getY(), q.z);
                if (p == null || Math.abs(p.getY() - self.getY()) > 4 || brain.board.banned(p, brain.now)) continue;
                Vec3 at = Vec3.atBottomCenterOf(p);
                boolean hidden = self.serverLevel().clip(new ClipContext(enemy.add(0, 1.6, 0), at.add(0, 1.2, 0),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, self)).getType() != HitResult.Type.MISS;
                double score = (at.y - self.getY()) * 4 + r * 0.3 + (hidden ? 0 : 20);
                if (score < bestScore && brain.zoneSafe(at)) {
                    bestScore = score;
                    best = at;
                }
            }
        }
        return best;
    }

    private boolean smokeDivert() {
        Vec3 to = spot;
        if (to == null || brain.nav.failed()) return false;
        brain.travelFlat(to, 1.5);
        brain.acceptRefusal();
        if (to.distanceToSqr(self.position()) < 4) variantUntil = brain.now;
        brain.forceRun();
        brain.state = "煙霧轉向撤退";
        return true;
    }

    /** 血量比自己健康（多兩成以上）、20 格內、站著而且有槍的隊友。 */
    @Nullable
    private AiPlayer healthierMate() {
        for (AiPlayer m : TeamBlackboard.mates(self)) {
            if (m != self && !BattleRoyaleMode.get().isDowned(m.getUUID()) && m.distanceToSqr(self) < 20 * 20
                && m.getHealth() / m.getMaxHealth() >= ratio() + 0.2f && m.hasGun()) return m;
        }
        return null;
    }

    private boolean altCover(@Nullable Vec3 from) {
        if (from == null) return false;
        // 到了掩體：改走一般撤退（打藥）。掩體還在分幀搜尋中：先留在這個變體
        if (!brain.support.moveToCover(from) && !brain.support.coverPending()) return false;
        brain.acceptRefusal();
        brain.forceRun();
        brain.state = "交替掩護撤退";
        return true;
    }

    // ── 掩體對槍 ─────────────────────────────────────────────────────────────

    private boolean cover(@Nullable AiSenses.Contact target) {
        long now = brain.now;
        IAiTacticalModule.Context ctx = context(target);
        if (guarding()) return run(rearGuardModule, ctx);
        if (run(brain.pro.downedModule, ctx)) {
            detail = "補殺架屍";
            brain.nav.priority = 2;
            return true;
        }
        // 壓制手：隊友剛中彈、自己沒看到人，朝同一方向開火換血
        TeamBlackboard team = squad();
        Vec3 from = team.mateHitFrom;
        if (TeamTactics.role(self) == TeamTactics.Role.SUPPRESSOR && from != null && now - team.mateHitAt < 20
            && (target == null || !target.visible) && from.distanceToSqr(self.position()) < 45 * 45) {
            useCombat(target);
            if (brain.combat.fireAtPoint(from.add(0, 1.4, 0))) {
                brain.holdStill();
                detail = "壓制換血";
                brain.state = "壓制換血";
                return true;
            }
        }
        if (brain.retaliate.active() && !(brain.retaliate.retreating() && standGround())
            && (target == null || !target.visible) && run(brain.retaliate, ctx)) {
            detail = "架懷疑區域";
            return true;
        }
        if (run(crossfireModule, ctx)) return true;
        if (!fight(target, false)) return run(brain.retaliate, ctx);
        boolean far = target != null && target.pos.distanceTo(self.position()) >= AiConfig.longBurstRange() && brain.combat.holdingLongGun();
        if (brain.combat.coverPosition() == null) detail = "OPEN_FIELD_STRAFE 空地橫移";
        else if (brain.combat.rushingCover()) detail = "移入掩體";
        else detail = far ? "遠距點射" : "換位游擊";
        return true;
    }

    /** 兩名掩體對槍員跟目標的夾角太小：其中一人橫移 10～16 格到側翼。 */
    private boolean crossfire(AiSenses.Contact target) {
        long now = brain.now;
        Vec3 to = spot;
        if (to == null || now >= variantUntil || brain.nav.failed() || to.distanceToSqr(self.position()) < 4) {
            variant = Variant.NONE;
            variantUntil = 0;
            return false;
        }
        brain.combat.suppress(target);
        brain.walkTo(to, 1.0);
        brain.acceptRefusal();
        detail = Variant.CROSSFIRE.label;
        brain.state = "交叉火力轉位";
        return true;
    }

    /** 需要的話挑一個側翼位置並設成交叉火力變體。 */
    private boolean planCrossfire(AiSenses.Contact target) {
        long now = brain.now;
        if (now < nextCrossfire) return false;
        nextCrossfire = now + 40;
        Vec3 mine = self.position().subtract(target.pos).multiply(1, 0, 1).normalize();
        for (AiPlayer m : TeamBlackboard.mates(self)) {
            // 每一對只讓 ID 較大的那位移動
            if (m == self || m.getUUID().compareTo(self.getUUID()) > 0 || !m.fightingFromCover(target.id)) continue;
            Vec3 theirs = m.position().subtract(target.pos).multiply(1, 0, 1).normalize();
            if (mine.dot(theirs) < Math.cos(Math.toRadians(AiConfig.crossfireAngle()))) continue;
            Vec3 side = new Vec3(-mine.z, 0, mine.x);
            if (side.dot(theirs) > 0) side = side.scale(-1); // 往離隊友遠的那一側
            for (int d : new int[] { 13, 16, 10 }) {
                Vec3 q = self.position().add(side.scale(d));
                BlockPos p = AiNavigator.standPos(self.serverLevel(), q.x, self.getY(), q.z);
                if (p == null || Math.abs(p.getY() - self.getY()) > 4 || brain.board.banned(p, now)
                    || !brain.zoneSafe(Vec3.atBottomCenterOf(p))) continue;
                variant = Variant.CROSSFIRE;
                variantUntil = now + 100;
                nextCrossfire = now + 240;
                spot = Vec3.atBottomCenterOf(p);
                brain.combat.dropCover();
                brain.nav.stop();
                return true;
            }
        }
        return false;
    }

    /** 殿後：朝追兵點射 2 秒，再切刀跟上殘血隊友。 */
    private boolean rearGuard(@Nullable AiSenses.Contact target) {
        long now = brain.now;
        TeamBlackboard s = squad();
        Vec3 at = s.guardAt;
        AiPlayer runner = s.guardRunner == null ? null : AiManager.get(s.guardRunner);
        if (at == null || runner == null) {
            s.guardUntil = 0;
            return engage(target, false);
        }
        detail = Variant.REAR_GUARD.label;
        brain.state = "殿後掩護";
        if (s.guardUntil - now > 40) {
            if (target != null && target.visible) {
                brain.combat.suppress(target);
                brain.holdStill();
            } else if (now % 20 < 10 && brain.combat.fireAtPoint(at.add(0, 1.3, 0))) {
                brain.holdStill();
            } else {
                brain.holdStill();
                brain.snapLook(at.add(0, 1.3, 0));
            }
        } else {
            if (target != null && target.visible && target.pos.distanceToSqr(self.position()) < 10 * 10) return engage(target, false);
            if (self.getInventory().getItem(HotbarRules.PISTOL).is(GunCompat.MELEE)) brain.select(HotbarRules.PISTOL, AiBrain.Prio.COMBAT);
            brain.walkTo(runner.position(), 4);
            brain.acceptRefusal();
        }
        return true;
    }

    // ── 進攻 ─────────────────────────────────────────────────────────────────

    private boolean push(@Nullable AiSenses.Contact target) {
        brain.nav.priority = 2;
        IAiTacticalModule.Context ctx = context(target);
        if (!armed()) {
            if (target == null || !target.visible) return false;
            detail = "死角近戰";
            switchTo(brain.ambush, ctx);
            return brain.ambush.fist(target, self.position().distanceTo(target.pos));
        }
        if (run(backstabModule, ctx)) {
            detail = Variant.SILENT_BACK.label;
            return true;
        }
        if (brain.movementTactics.tryDoorwayBreachDive(brain.now, target)) {
            detail = "破門飛撲";
            return true;
        }
        if (run(brain.playbook, ctx)) {
            detail = brain.playbook.label();
            return true;
        }
        if (rush(target)) return true;
        if (brain.retaliate.flanking() && run(brain.retaliate, ctx)) {
            detail = "側翼搜剿";
            return true;
        }
        if (splitFlank(target) && flankRoute(target)) return true;
        if (canPursue(target) && fight(target, true)) {
            detail = "追擊搜剿";
            return true;
        }
        return false;
    }

    /** 側翼手：朝正面壓制手的 70 度側邊繞到離目標約 14 格的位置，途中照樣朝目標壓制射擊。 */
    private boolean flankRoute(AiSenses.Contact target) {
        TeamBlackboard sq = squad();
        int side = sq.flankSide(self.getUUID(), target.id, brain.now);
        if (side == 0) return false;
        Vec3 dir = sq.suppressDir().yRot((float) (side * Math.toRadians(70)));
        Vec3 want = target.pos.add(dir.scale(14));
        BlockPos p = AiNavigator.standPos(self.serverLevel(), want.x, self.getY(), want.z);
        if (p == null || Math.abs(p.getY() - self.getY()) > 4 || !brain.zoneSafe(Vec3.atBottomCenterOf(p))
            || Vec3.atBottomCenterOf(p).distanceToSqr(self.position()) < 4 * 4) return false;
        useCombat(target);
        brain.combat.suppress(target);
        brain.walkTo(Vec3.atBottomCenterOf(p), 2);
        brain.acceptRefusal();
        detail = "側翼包抄";
        brain.state = "側翼包抄";
        return true;
    }

    /** 優勢窗口：看得到就邊打邊逼近，看不到就朝破綻位置壓上。 */
    private boolean rush(@Nullable AiSenses.Contact target) {
        if (!TeamTactics.advantage(brain)) return false;
        TeamBlackboard s = squad();
        Vec3 at = s.advantageAt;
        if (at == null) return false;
        useCombat(target);
        if (target != null && target.visible) {
            if (target.pos.distanceToSqr(self.position()) > 16 * 16) {
                brain.combat.suppress(target);
                brain.walkTo(target.pos, 10);
            } else if (!engage(target, true)) {
                return false;
            }
        } else {
            if (at.distanceToSqr(self.position()) < 4 * 4) {
                s.advantageUntil = 0; // 到了沒人：結束
                return false;
            }
            int gun = brain.combat.bestGunSlot(self.position().distanceTo(at));
            if (gun >= 0) brain.select(gun, AiBrain.Prio.COMBAT);
            brain.walkTo(at, 3);
            brain.lookAt(at.add(0, 1.4, 0));
        }
        detail = "優勢壓上(" + s.advantageWhy + ")";
        brain.state = "優勢壓上";
        return true;
    }

    private boolean canBackstab(@Nullable AiSenses.Contact target) {
        long now = brain.now;
        if (target == null || target.rough || target.shared || now < nextBackstab || now - target.seenTick > 40
            || ratio() < AiConfig.pushRatio() || now - brain.lastEnemyHit < 100
            || target.pos.distanceToSqr(self.position()) > 25 * 25) return false;
        if (target.visible && target.facingAway) return true;
        // 正在跟別隊交火：他身邊有槍聲、而且沒有看著我
        return !target.visible && brain.hearing.recent().stream().anyMatch(h -> h.kind() == AISoundEventBus.Kind.GUNFIRE
            && now - h.tick() < 40 && h.pos().distanceToSqr(target.pos) < 8 * 8);
    }

    /** 沉默摸背：不開遠槍靜步貼近，12 格內全隊倒數同步集火。 */
    private boolean backstab(@Nullable AiSenses.Contact target) {
        long now = brain.now;
        boolean running = variant == Variant.SILENT_BACK && now < variantUntil;
        if (!running) {
            if (!canBackstab(target)) return false;
            variant = Variant.SILENT_BACK;
            variantUntil = now + 200;
        }
        TeamBlackboard s = squad();
        boolean striking = target != null && target.id.equals(s.backstabTarget) && now >= s.backstabAt && now - s.backstabAt < 60;
        // 對方轉過來了、自己挨打、跟丟：放棄摸背
        if (target == null || now - target.seenTick > 60 || now - brain.lastEnemyHit < 20
            || (!striking && target.visible && !target.facingAway)) {
            variant = Variant.NONE;
            variantUntil = 0;
            nextBackstab = now + 200;
            return false;
        }
        if (striking) {
            brain.state = "沉默摸背：集火";
            if (target.visible) {
                brain.combat.suppress(target);
                brain.holdStill();
            } else {
                brain.walkTo(target.pos, 3);
            }
            return true;
        }
        int gun = brain.combat.bestGunSlot(12);
        if (gun >= 0) brain.select(gun, AiBrain.Prio.COMBAT);
        double dist = target.pos.distanceTo(self.position());
        if (dist <= 12 && target.visible) {
            if (!target.id.equals(s.backstabTarget) || now - s.backstabAt >= 60) { // 開始倒數（指揮官或第一個貼近的人）
                s.backstabTarget = target.id;
                s.backstabAt = now + 20;
            }
            brain.holdStill();
            com.provinggrounds.compat.TaczBot.aim(self, true);
            brain.snapLook(target.pos.add(target.aim));
            brain.state = "沉默摸背：倒數";
        } else {
            brain.walkTo(target.predicted(now), 8);
            brain.sprint = false;
            brain.wantStealthCrouch = true;
            brain.lookAt(target.predicted(now).add(0, 1.4, 0));
            brain.state = "沉默摸背：靜步接近";
        }
        return true;
    }

    // ── 警戒架角 ─────────────────────────────────────────────────────────────

    private boolean search(@Nullable AiSenses.Contact target) {
        IAiTacticalModule.Context ctx = context(target);
        if (run(brain.pro.downedModule, ctx)) {
            detail = "補殺架屍";
            brain.nav.priority = 2;
            return true;
        }
        if (target != null && target.visible && fight(target, false)) { // 鎖定時間內看到人照樣開火
            detail = "";
            return true;
        }
        brain.nav.priority = 2;
        if (run(brain.suppression, ctx)) {
            detail = "迷惘掃視";
            return true;
        }
        if (run(brain.ambush, ctx)) {
            detail = "架槍";
            return true;
        }
        if (!brain.pro.holding() && run(brain.hearing.prefire, ctx)) {
            detail = "提前開火";
            brain.state = "提前開火";
            return true;
        }
        if (run(brain.peek.module, ctx)) { // 計畫書 AI：轉角橫向側移拉出（brain.state 由模組自己寫）
            detail = "轉角拉出";
            return true;
        }
        if (brain.movementTactics.tryStartCornerPeekRecon(brain.now, target)) {
            detail = "牆緣窺探";
            return true;
        }
        if (run(brain.pro.corner, ctx)) {
            detail = "聽聲預瞄";
            return true;
        }
        if (!brain.retaliate.flanking() && run(brain.retaliate, ctx)) {
            detail = "掃視懷疑區域";
            return true;
        }
        if (fight(target, false)) { // 只架槍掃視，不追出去
            detail = "架槍掃視";
            return true;
        }
        AiSenses.Alert alert = brain.senses.alert;
        if (alert == null || brain.now - alert.tick() >= 80) return false;
        useCombat(target);
        brain.relax();
        brain.combat.investigateAlert(alert);
        detail = "受擊警戒";
        brain.state = "受擊警戒";
        return true;
    }
}
