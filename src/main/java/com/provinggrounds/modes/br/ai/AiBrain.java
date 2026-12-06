package com.provinggrounds.modes.br.ai;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.gun.PgGunOps;
import com.provinggrounds.core.ProneManager;
import com.provinggrounds.core.TeamManager;
import com.provinggrounds.modes.br.Backpack;
import com.provinggrounds.network.AiDebugPacket;
import net.minecraft.world.item.ItemStack;
import com.provinggrounds.core.WallClimb;
import net.minecraft.world.entity.Pose;
import com.provinggrounds.data.MapRegistry;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.network.MeleeGlassPacket;
import net.minecraft.world.InteractionHand;
import com.provinggrounds.modes.br.Circle;
import com.provinggrounds.modes.br.HotbarRules;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * 檔案: AiBrain.java
 * 目的: 一位 AI 的行為循環。每 tick 決定要看哪裡、往哪走、做什麼，再轉成跟玩家一樣的「按鍵輸入」。
 *   三層狀態機：戰略（每 10 tick 選宏觀目標）→ 戰術（每 5 tick 或緊急中斷時選手段）→ 執行（每 tick 只跑選中的那一個）。
 *   戰術優先順序：扶人中 → 投擲中 → 爆破後撤 → 強制脫困 → 規避投擲物 → 治療中 → 圈外趕路 → 速發育 → 拉扯／撤離 →
 *             治療 → 救隊友 → 提前開火 → 交戰／追擊 → 受擊警戒 → 爆破脫困／救援 → 戰略目標。
 *   戰略優先順序：進圈（中後期沿圈邊）→ 聽聲反應 → 勸架 → 復活牌與祭壇 → 舔包警戒 → 搜刮 → 支援隊友 →
 *             搶制高點（裝備齊全後）→ 巡邏。
 *   切換手持格、目標、路徑與蹲姿都經過黑板的最短鎖定時間；看門狗保底脫困。
 *   兩人以上站著時有一位指揮官，只發布戰略大方向（SquadIntent）。每位隊員照樣自己做戰略與戰術決定，
 *   大方向只在手邊沒事時讓人往建議地點靠攏（切換有 2 秒遲滯），不打斷任何正在做的事。
 *   敵人的資訊一律來自 {@link AiSenses}（眼睛）與 {@link AiHearing}（耳朵，只有大概位置），反透視。
 */
final class AiBrain {

    final AiPlayer self;
    final AiSenses senses;
    final AiNavigator nav;
    final AiCombat combat;
    final AiSupport support;
    final AiLoot loot;
    final AiHighGround highGround;
    final AiBreach breach;
    final AiHearing hearing;
    final AiKite kite;
    final AiThirdParty thirdParty;
    /** 統一威脅情報層。 */
    final ThreatContext threat;
    final AIBlackboard board = new AIBlackboard();
    // 緊急中斷偵測
    private long lastHit;
    private double lastRatio = 1;
    private boolean wasClose;
    private boolean crouching;
    // 看門狗
    private static final int WATCHDOG_TICKS = 200;
    private boolean stationary;
    private Vec3 dogPos = Vec3.ZERO, escapeDir = Vec3.ZERO;
    private long dogTick, dogSeen, escapeUntil, lastReset = -1000;
    private int resets;
    private double lastRemaining;
    // 翻上屋頂後往內踩實
    private Vec3 settleDir = Vec3.ZERO, settleFrom = Vec3.ZERO;
    private long settleUntil;
    /** 最後一次被敵方實體直接打到（毒圈扣血不算）。 */
    long lastEnemyHit = -1;
    final AiBag bag;
    final AiRescue rescue;
    final AiStatus status;
    // 跟隨大方向的遲滯
    private boolean heeding;
    private long heedSwitch;
    long now;
    /** 目前在做什麼（除錯監控顯示用）。 */
    String state = "待命";
    /** 目前在看的箱子或敵人（除錯監控顯示用；combatFocus = 交戰目標）。 */
    @Nullable Vec3 focus;
    boolean combatFocus;

    // 本 tick 的輸入
    private boolean hasLook;
    private float wantYaw, wantPitch;
    Vec3 move = Vec3.ZERO;
    boolean jump, sprint;
    @Nullable private Vec3 dropVelocity;

    private long jumpAt = -1;
    /** 落地過了（之後祭壇復活的空降直接往下降，不再飛回開局落點）。 */
    private boolean hasLanded;
    /** 第一次落地的時間。 */
    long landedAt;
    private long nextSwing;
    private long glassUntil;
    private long grantedTick = -1;
    private Prio granted = Prio.TRAVEL;
    @Nullable private Vec3 wander;
    private boolean wanderFlat;
    private static final float TURN_RATE = 40f, TRAVEL_TURN_RATE = 18f;
    /** 這 tick 躲在矮掩體後：一定要蹲著（不受姿勢鎖定限制）。 */
    boolean forceCrouch;
    /** 這 tick 正在踩進掩體停靠點最後一小段：微操不可以改移動方向。 */
    boolean precisionStep;
    /** 這 tick 戰術性蹲下（閃子彈、掩體後換彈）。 */
    boolean wantCrouch;
    /** 這 tick 要趴下（救援一格高掩體後的倒地隊友）。 */
    boolean wantProne;
    private long wanderUntil;

    AiBrain(AiPlayer self) {
        this.self = self;
        this.senses = new AiSenses(self);
        this.nav = new AiNavigator(self, board);
        this.combat = new AiCombat(this);
        this.support = new AiSupport(this);
        this.loot = new AiLoot(this);
        this.highGround = new AiHighGround(this);
        this.breach = new AiBreach(this);
        this.hearing = new AiHearing(this);
        this.kite = new AiKite(this);
        this.thirdParty = new AiThirdParty(this);
        this.bag = new AiBag(this);
        this.rescue = new AiRescue(this);
        this.status = new AiStatus(this);
        this.ambush = new AiAmbush(this);
        this.pro = new AiPro(this);
        this.peek = new AiCornerPeek(this);
        this.suppression = new AiSuppression(this);
        this.playbook = new AiPlaybook(this);
        this.retaliate = new AiRetaliate(this);
        this.threat = new ThreatContext(this);
        this.arbitrator = new AiArbitrator(this);
        this.micro = new AiMicro(this);
        this.effects = new AiSpecialEffects(this);
        this.antiSniper = new AiAntiSniper(this);
        this.movementTactics = new AiMovementTacticsEvaluator(this);
        this.nav.bindMovementTactics(this.movementTactics);
    }

    /** 落地後 15 秒內、還沒湊齊槍、防具和藥：專心發育。 */
    boolean rushing() {
        if (!hasLanded || now - landedAt > 300) return false;
        return combat.bestGunSlot(20) < 0 || self.getArmorValue() == 0 || AiItems.countMedical(self) == 0;
    }

    /** 跳傘或翻爬中（移動由這裡接管，不算摔落傷害）。 */
    boolean overridesMovement() { return dropVelocity != null || nav.climbEnd != null; }

    void tick() {
        now = self.level().getServer().getTickCount();
        hasLook = false;
        move = Vec3.ZERO;
        jump = false;
        sprint = false;
        dropVelocity = null;
        wantCrouch = false;
        wantProne = false;
        wantStealthCrouch = false;
        wantCombatDodgeCrouch = false;
        forceCrouch = false;
        precisionStep = false;
        runForced = false;
        stationary = false;
        nav.priority = 1;
        nav.resetOutputs();
        AiMatchStatsTracker.gearTick(self); // AL-04 裝備快照／碎甲
        nav.clearRefusal();
        focus = null;
        combatFocus = false;
        state = "待命";
        BattleRoyaleMode br = BattleRoyaleMode.get();
        if (!br.isInPlay() || !br.isAliveParticipant(self.getUUID()) || self.isSpectator()) {
            senses.clear();
            threat.clear();
            antiSniper.clear();
            movementTactics.reset();
            AiReactionHelper.clear(self); // AA：死亡／重生／對局外一律清空反應通道
            apply();
            return;
        }
        if (effects.lagged()) { // 欸伺服器卡了：暫停所有戰術決策、開火、換彈、打藥
            state = "伺服器延遲中";
            loot.interrupt();
            support.abortHealing();
            PgGunOps.aim(self, false);
            apply(); // 慣性滑行在 effects.afterInput
            return;
        }
        TeamBlackboard own = TeamBlackboard.of(self.getUUID());
        own.refreshMode(self, now);
        own.elect(self, now);
        if (br.isOnPlane(self.getUUID())) {
            state = "飛機上";
            tickPlane(br);
            return;
        }
        if (br.isAirborne(self.getUUID())) {
            state = "跳傘中";
            tickDrop(br);
            return;
        }
        if (br.isDowned(self.getUUID())) {
            loot.interrupt();
            if (WallClimb.isClimbing(self)) WallClimb.cancelServer(self);
            senses.update(now);
            noteSightings(TeamBlackboard.of(self.getUUID()));
            state = "倒地求生";
            support.tickDowned();
            apply();
            return;
        }
        if (!hasLanded) {
            hasLanded = true;
            landedAt = now;
        }
        if (WallClimb.isClimbing(self)) { // 窺探／攀爬／貼牆滑行中雙手騰不出來
            if (WallClimb.isPeeking(self) || WallClimb.isSliding(self)) {
                movementTactics.tickFrame(now, target);
                if (!WallClimb.isClimbing(self)) {
                    apply();
                    return;
                }
            }
            if (tryHighTierWallJumpDiveCombo()) {
                return;
            }
            self.zza = 0;
            self.xxa = 0;
            self.setJumping(false);
            state = (WallClimb.isPeeking(self) ? WallClimb.NAME_LEDGE_PEEK
                : WallClimb.isSliding(self) ? WallClimb.NAME_WALL_SLIDE : WallClimb.NAME_WALL_CLIMB) + "中";
            return;
        }
        if (ProneManager.isMidairDiving(self)) {
            state = WallClimb.NAME_DIVE + "中";
        } else if (WallClimb.isWallJumping(self)) {
            state = WallClimb.NAME_WALL_JUMP + "中";
        }
        nav.watchFall(now);
        status.update();
        status.checkStun();
        senses.setAlerted(suppression.confused() || senses.alert != null
            || now - TeamBlackboard.of(self.getUUID()).lastCombat < 100);
        senses.update(now);
        noteSightings(TeamBlackboard.of(self.getUUID()));
        nav.allowEscape = senses.contacts.values().stream().noneMatch(c -> c.visible);
        if ((now + self.getId()) % 10 == 0) {
            TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
            for (AiSenses.Contact c : senses.contacts.values()) {
                if (!status.jammed && c.visible && !c.shared && !TeamManager.get().isSameTeam(c.id, self.getUUID())) squad.report(self, c);
            }
            if (!status.jammed) squad.receive(self, senses.contacts, now); // 干擾中：收不到也送不出小隊情報
            noteDangers(squad);
        }
        effects.tick(now);
        think(br);
        micro.apply(target);
        antiSniper.apply(target); // Z-01：被遠距狙擊時接管這 tick 的蛇行、跳躍、趴下與封煙
        movementTactics.tickFrame(now, target); // AV-02/AV-03：高樓貼牆滑行、牆緣窺探、二段/三段空中連段
        AiAmmoManager.guaranteeFloor(this); // AF-01：第 2 圈縮圈起，每口徑不足一組就補一組
        if (!effects.brainwashed()) bag.tick(); // 洗腦：不能開物品欄整理
        if (effects.rooted()) holdStill(); // 定身中不算卡住
        watchdog();
        apply();
        AiMatchStatsTracker.tick(self.getUUID(), arbitrator.statsMode(), support.healPhase(), now); // 只記錄，不影響行為
    }

    // ── 三層狀態機 ───────────────────────────────────────────────────────────
    // 戰略層（每 10 tick）：在 goals 裡選一個宏觀目標。
    // 戰術層（每 5 tick，或緊急中斷）：在 tactics 裡由上往下選一個手段；最後一項是「執行目前的戰略目標」。
    // 執行層（每 tick）：只跑目前選中的那一個，再由 apply() 轉成唯一的一組移動、視角、手持格與開槍。

    private static final int TACTIC_EVERY = 5, STRATEGY_EVERY = 10;

    private final List<BooleanSupplier> tactics = List.of(
        this::doBlinded, this::doReviveLock, this::doAltarLock, this::doThrow, this::doBreachRetreat, this::doWatchdogEscape, this::doSettle,
        this::doEvade, this::doHazard, this::doHealing, this::doZoneHealFirst, this::doZoneRun, this::doRush, this::doRetreat, this::doStartHealing, this::doRevive,
        this::doSoloRun, this::doCombat, this::doBreachEscape, this::doBreachRescue, this::doGoal);
    private final List<BooleanSupplier> goals = List.of(
        this::goalZone, this::goalSoloCards, this::goalRegroup, this::goalGuerrilla, this::goalHearing, this::goalThirdParty,
        this::goalCards, this::goalGuard, this::goalMedic, this::goalIntent, this::goalLoot, this::goalSupport,
        this::goalHighGround, this::goalPatrol);
    @Nullable private BooleanSupplier tactic, goal;
    private long tacticTick, goalTick, tacticStart, goalStart;

    /** 非戰鬥行動的最短鎖定時間（2 秒）。戰鬥行為的維持與打斷只由 AiArbitrator 決定。 */
    private static final int COMMIT_TICKS = 40;
    /** tactics 前幾項（致盲～毒火）不受鎖定限制；撤退狀態、扶人與戰鬥狀態在清單中的位置。 */
    private static final int URGENT_TACTICS = 9, RETREAT_INDEX = 13, REVIVE_INDEX = 15, COMBAT_INDEX = 17;
    /** 這 tick 的射線預算。 */
    final AiRayBudget rays = new AiRayBudget();
    /** 特殊道具的強制效果（真人靠客戶端產生的那些）。 */
    final AiSpecialEffects effects;

    private final AiProgress progress = new AiProgress();
    // 以下模組只是戰鬥主狀態的執行者，由 AiArbitrator 呼叫
    final AiAmbush ambush;
    final AiPro pro;
    final AiCornerPeek peek;
    final AiSuppression suppression;
    final AiPlaybook playbook;
    final AiRetaliate retaliate;
    final AiArbitrator arbitrator;
    /** 微操副層。 */
    final AiMicro micro;
    /** Z-01 遠距狙擊應變（群組 D 的隊友倒地應變共用）。 */
    final AiAntiSniper antiSniper;
    /** AV-02／AV-03：AI 分級身法權限與四大戰術決策控制器。 */
    final AiMovementTacticsEvaluator movementTactics;
    /** 非交戰靜步與交戰閃避蹲起分開控制（走路邏輯與對槍邏輯互不干擾）。 */
    boolean wantStealthCrouch;
    boolean wantCombatDodgeCrouch;
    /** 這 tick 在落地逃逸／搶槍：強制不蹲、衝刺。 */
    private boolean runForced;
    private long nextEscapeSmoke;

    void forceRun() { runForced = true; }
    /** 這個行為的移動目標被拒絕（黑名單、圈外、3 秒沒進展）。 */
    private boolean moveRefused;
    /** 這個行為是在進圈或救人：不套用圈外過濾與進展看門狗。 */
    private boolean zoneMove;

    /** 目標被拒絕但行為自己有替代做法（例如原地打藥），不算失敗。 */
    void acceptRefusal() { moveRefused = false; }

    // 這 tick 的情境
    private BattleRoyaleMode br;
    @Nullable private AiSenses.Contact target;

    @Nullable AiSenses.Contact target() { return target; }
    @Nullable private Circle circle;

    /** 自己小隊被偵測器掃到，提高警覺到這個時間（手上保持拿槍）。 */
    long exposedUntil;
    /** 5 格內有敵人動靜：這段時間不開箱、不整理背包、不開始非緊急讀條。 */
    private long closeThreatUntil, lastCloseSound;

    boolean closeThreat() { return now < closeThreatUntil; }

    /** 5 格內出現敵方腳步聲或貼臉的敵人：立刻中斷開箱、整理、讀祭壇與血量還夠時的打藥。 */
    private boolean checkCloseThreat() {
        boolean threat = target != null && target.visible && target.pos.distanceToSqr(self.position()) <= 25;
        for (AiHearing.Heard h : hearing.recent()) {
            if (h.tick() <= lastCloseSound || now - h.tick() > 10 || h.pos().distanceToSqr(self.position()) > 25) continue;
            AISoundEventBus.Kind k = h.kind();
            if (k != AISoundEventBus.Kind.WALK && k != AISoundEventBus.Kind.SPRINT && k != AISoundEventBus.Kind.BREAK) continue;
            lastCloseSound = h.tick();
            threat = true;
        }
        if (!threat) return false;
        boolean fresh = !closeThreat();
        closeThreatUntil = now + 40;
        loot.interrupt();
        if (self.getHealth() > self.getMaxHealth() * 0.5f) support.interruptHealing();
        if (board.altar != null) {
            if (br.isReadingAltar(self.getUUID())) br.interruptProgress(self);
            board.altar = null;
        }
        return fresh;
    }

    /**
     * 計畫書 02：搜刮（開箱、撿東西）時每 5 tick 掃一次 24 格內的敵方腳步聲與槍聲，
     * 一有近身威脅就中斷搜刮、鎖住 2 秒不准再搜（改由聽聲預瞄與交戰接手，進掩體接戰）。
     */
    private boolean checkLootAlert() {
        if (now % 5 != 0 || (loot.target() == null && loot.groundTarget() == null)) return false;
        for (AiHearing.Heard h : hearing.recent()) {
            if (now - h.tick() > 10 || h.pos().distanceToSqr(self.position()) > 24 * 24) continue;
            AISoundEventBus.Kind k = h.kind();
            if (k != AISoundEventBus.Kind.WALK && k != AISoundEventBus.Kind.SPRINT && k != AISoundEventBus.Kind.GUNFIRE) continue;
            loot.interrupt();
            closeThreatUntil = Math.max(closeThreatUntil, now + 40);
            return true;
        }
        return false;
    }

    private void think(BattleRoyaleMode mode) {
        br = mode;
        circle = br.circle();
        // 貼臉突發：解除主狀態鎖定、改盯這個人；打藥中被貼臉：放下藥反打
        boolean ambushedUpClose = arbitrator.checkCloseQuarters() | arbitrator.checkHealBreach();
        target = combat.chooseTarget();
        if (target != null) {
            focus = target.predicted(now).add(target.aim);
            combatFocus = true;
            if (target.visible) TeamBlackboard.of(self.getUUID()).lastCombat = now;
        }
        TeamBlackboard.of(self.getUUID()).coordinate(self, now);
        boolean interrupt = checkEmergency() | checkCloseThreat() | ambushedUpClose;
        if ((now + self.getId()) % 10 == 0) TeamTactics.detectAdvantage(this);
        if ((now + self.getId()) % 5 == 0) TeamTactics.detectFocus(this);
        interrupt |= checkLootAlert();
        if (target != null || senses.alert != null) { // 交戰中：指揮官持續更新大方向、分配角色
            TeamBlackboard squadNow = TeamBlackboard.of(self.getUUID());
            if (isCommander()) {
                if (now % 20 == 0) planIntent(squadNow);
                if (TeamTactics.advantage(this)) {
                    squadNow.intent = SquadIntent.ADVANCE;
                    squadNow.intentPoint = squadNow.advantageAt;
                }
            }
            TeamTactics.assignRoles(this);
        }
        if (ambush.sense(target)) { // 突襲：1 tick 內放下手邊的事、重新決定
            loot.interrupt();
            if (self.isUsingItem() && combat.bestGunSlot(12) >= 0) support.interruptHealing();
            board.raiseEmergency(now);
            goal = null;
            interrupt = true;
        }
        threat.update(target);
        if (!status.blind && !status.hazard && zoneRunUrgent()) { // AL-01：血量撐不到安全區：中斷打藥、最高優先跑圈
            support.interruptHealing();
            if (run(urgentZoneRun)) {
                choose(urgentZoneRun);
                return;
            }
        }
        boolean pending = combat.throwing() || br.reviveTargetOf(self.getUUID()) != null || breach.retreating() || support.isHealing();
        boolean evaluate = tactic == null || interrupt || pending || status.blind || status.hazard || now - tacticTick >= TACTIC_EVERY;
        if (!evaluate && run(tactic)) return;
        BooleanSupplier held = evaluate ? tactic : null; // 剛跑過又失敗的不再重跑
        // 行動鎖定：非戰鬥行動切過去後至少做 2 秒；戰鬥行為不另外計時，由仲裁器決定要不要維持。
        // 維持期間只有保命類戰術、緊急的戰鬥與搶拉能搶走；最高危機時整張清單重新挑
        int at = held == null ? -1 : tactics.indexOf(held);
        boolean keep = at == RETREAT_INDEX || at == COMBAT_INDEX ? arbitrator.holds(target)
            : held != null && now - tacticStart < COMMIT_TICKS && !arbitrator.crisis(target);
        if (held != null && keep) {
            for (BooleanSupplier option : tactics) {
                if (option != held && urgent(option) && run(option)) {
                    choose(option);
                    return;
                }
            }
            if (run(held)) {
                tacticTick = now;
                return;
            }
        }
        for (BooleanSupplier option : tactics) {
            if (run(option)) {
                choose(option);
                return;
            }
        }
        tactic = null;
    }

    private final BooleanSupplier urgentZoneRun = this::doZoneRun;

    private void choose(BooleanSupplier option) {
        if (option != tactic) tacticStart = now;
        tactic = option;
        tacticTick = now;
    }

    /** 執行一個行為；做到一半發現目標在黑名單或圈外就當成沒做成，換下一個。 */
    private boolean run(BooleanSupplier option) {
        moveRefused = false;
        zoneMove = false;
        boolean done = option.getAsBoolean();
        return done && !moveRefused;
    }

    /** 不受行動鎖定限制的戰術（清單前段的保命項目；緊急的戰鬥與搶拉由仲裁器認定）。 */
    private boolean urgent(BooleanSupplier option) {
        int i = tactics.indexOf(option);
        return i >= 0 && (i < URGENT_TACTICS || i == RETREAT_INDEX
            || (i == COMBAT_INDEX && arbitrator.combatUrgent(target))
            || (i == REVIVE_INDEX && arbitrator.rescueUrgent()));
    }

    /** 人在圈外，或毒圈正在收、自己還沒進下一圈。 */
    boolean zonePressure() {
        return outsideZone() || (circle != null && circle.isShrinking() && shouldMoveIn(circle));
    }

    private boolean doRetreat() {
        return arbitrator.tickRetreat(target);
    }

    private boolean doCombat() {
        return arbitrator.tickCombat(target);
    }

    /** 血量健康、手上有槍：獨狼也敢主動出擊。 */
    boolean strong() {
        return self.getHealth() >= self.getMaxHealth() * 0.75f && combat.bestGunSlot(20) >= 0;
    }

    /** 緊急中斷：剛被打、血量剛跌破拉扯門檻、敵人剛貼臉、聽到拉插銷。 */
    private boolean checkEmergency() {
        boolean hit = senses.hits.stream().anyMatch(h -> h.tick() > lastHit);
        if (hit) lastHit = now;
        double ratio = self.getHealth() / self.getMaxHealth(), threshold = AiKite.threshold();
        boolean low = ratio < threshold && lastRatio >= threshold;
        lastRatio = ratio;
        boolean close = target != null && target.visible && target.pos.distanceToSqr(self.position()) < 36;
        boolean newClose = close && !wasClose;
        wasClose = close;
        if (hit || low || newClose) board.raiseEmergency(now);
        return hit || low || newClose || hearing.newThrow();
    }

    /** 離開戰鬥狀態：收起瞄準、清掉監控上的敵人目標。 */
    void relax() {
        focus = null;
        combatFocus = false;
        PgGunOps.aim(self, false);
    }

    /**
     * 計畫書 AL-01：跑圈優先。在圈外（或圈正在收、趕到下一圈＋打藥時間超過收縮倒數）時，
     * 目前血量撐不住「跑進安全區的預計損血＋4 點餘裕」就回傳 true：禁止原地讀條，全速跑圈。
     */
    boolean zoneRunUrgent() {
        if (circle == null || !circle.started()) return false;
        double dps = BattleRoyaleMode.get().zoneDamagePerSecond();
        if (dps <= 0) return false;
        final double speed = 5.0, healSeconds = 4.0; // 格／秒、估計醫療讀條秒數
        double dist;
        if (outsideZone()) {
            dist = circle.distanceOutside(self.getX(), self.getZ()) + 2;
        } else {
            if (!circle.isShrinking() || !shouldMoveIn(circle) || circle.nextRadius() < 0) return false;
            dist = Math.max(0, Math.hypot(self.getX() - circle.nextX(), self.getZ() - circle.nextZ()) - circle.nextRadius()) + 2;
            if (dist / speed + healSeconds <= circle.secondsLeft()) return false;
        }
        return self.getHealth() < dist / speed * dps + 4.0;
    }

    private boolean outsideZone() {
        return circle != null && circle.started() && circle.isOutside(self.getX(), self.getZ());
    }

    // ── 戰術層 ──

    private boolean doReviveLock() {
        if (!support.tickReviveLock()) return false; // 扶人中：原地不動、不轉向、不做別的事
        state = "扶起隊友";
        holdStill();
        return true;
    }

    /** 讀祭壇中：站定、準心鎖死祭壇、不換手持格。只有直接受傷或 20 格內看得到敵人才中斷。 */
    private boolean doAltarLock() {
        BlockPos altar = board.altar;
        if (altar == null) return false;
        boolean hurt = senses.hits.stream().anyMatch(h -> h.tick() > board.altarStart);
        boolean threat = target != null && target.visible && target.pos.distanceToSqr(self.position()) < 20 * 20;
        if (hurt || threat || !br.isReadingAltar(self.getUUID())) {
            if (br.isReadingAltar(self.getUUID())) br.interruptProgress(self);
            board.altar = null;
            return false;
        }
        nav.stop();
        move = Vec3.ZERO;
        jump = false;
        sprint = false;
        wantCrouch = false;
        snapLook(Vec3.atBottomCenterOf(altar).add(0, 0.8, 0));
        holdStill();
        focus = null;
        combatFocus = false;
        state = "祭壇復活中";
        return true;
    }

    /** 剛翻上屋頂：往裡面再走一段踩實。 */
    private boolean doSettle() {
        if (now >= settleUntil) return false;
        Vec3 ahead = self.position().add(settleDir.scale(0.5));
        boolean edge = self.level().noCollision(self, new net.minecraft.world.phys.AABB(ahead.x - 0.05, self.getY() - 1.25, ahead.z - 0.05,
            ahead.x + 0.05, self.getY() + 0.3, ahead.z + 0.05));
        if (edge || self.position().distanceToSqr(settleFrom) >= 1.2 * 1.2) {
            settleUntil = 0;
            return false;
        }
        move = settleDir;
        state = "登上屋頂";
        return true;
    }

    private boolean doBlinded() {
        return status.tickBlind();
    }

    private boolean doHazard() {
        zoneMove = true; // 走出毒火：不過濾
        return status.tickHazard(target) || effects.tickShelter(target);
    }

    private boolean doThrow() {
        if (!combat.tickThrow()) return false;
        state = "投擲中";
        holdStill();
        return true;
    }

    private boolean doBreachRetreat() {
        if (!breach.tickRetreat()) return false;
        state = "炸牆脫困";
        return true;
    }

    /** 看門狗觸發後的強制脫離：朝一個方向衝跳。 */
    private boolean doWatchdogEscape() {
        Vec3 around = detour;
        if (around != null) { // 繞行中：走到或超時、走不到、遇敵就結束
            if (now >= detourUntil || nav.failed() || (target != null && target.visible)
                || around.distanceToSqr(self.position()) < 2.25) {
                detour = null;
            } else {
                zoneMove = true; // 繞路不套用圈外與進展過濾
                walkTo(around, 1.0);
                state = "繞路脫困";
                return true;
            }
        }
        if (now >= escapeUntil) return false;
        state = "強制脫困";
        move = escapeDir;
        jump = true;
        sprint = true;
        return true;
    }

    private boolean doEvade() {
        zoneMove = true; // 躲手榴彈：不過濾
        if (!hearing.tickEvade()) return false;
        loot.interrupt();
        state = "規避投擲物";
        return true;
    }

    private boolean doHealing() {
        if (!support.tickHealing(target)) return false;
        state = outsideZone() ? "毒圈打藥" : "撤退補血";
        if (self.isUsingItem()) holdStill();
        return true;
    }

    /** 圈外血量低於 55%（或拉扯門檻）且有藥：先把一個補品讀完。 */
    private boolean doZoneHealFirst() {
        if (!outsideZone() || AiItems.countMedical(self) == 0
            || self.getHealth() >= self.getMaxHealth() * Math.max(0.55, AiKite.threshold())) return false;
        if (!support.startZonePriorityHeal(target)) return false;
        loot.interrupt();
        nav.priority = 2;
        state = "毒圈打藥";
        return true;
    }

    private boolean doZoneRun() {
        boolean urgentRun = zoneRunUrgent();
        if (!urgentRun && (!outsideZone() || (target != null && target.visible))) return false;
        loot.interrupt();
        nav.priority = 2;
        support.zoneSpecials();
        if (!urgentRun && support.startZoneHealing(circle, target)) {
            state = "毒圈打藥";
        } else if (breach.tickEscape(circle)) {
            state = "炸牆脫困";
        } else {
            state = "切刀跑圈";
            zoneMove = true;
            travelFlat(zoneGoal(circle), 3);
        }
        return true;
    }

    private boolean doRush() {
        if (ambush.active()) return false; // 突襲中：交給戰鬥狀態
        if (!rushing() || (target != null && target.visible
            && (combat.bestGunSlot(20) >= 0 || target.predicted(now).distanceToSqr(self.position()) <= 16))) return false;
        if (!loot.tick(false)) return false;
        state = "速發育";
        return true;
    }


    private boolean doStartHealing() {
        if (closeThreat() && self.getHealth() > self.getMaxHealth() * 0.5f) return false;
        if (!support.startHealing(target)) return false;
        loot.interrupt();
        state = "撤退補血";
        return true;
    }

    private boolean doRevive() {
        if (!rescue.tick(target)) return false;
        loot.interrupt();
        return true;
    }


    private boolean doBreachEscape() {
        if (!breach.tickEscape(circle)) return false;
        relax();
        loot.interrupt();
        state = "炸牆脫困";
        return true;
    }

    private boolean doBreachRescue() {
        if (!breach.tickRescue()) return false;
        relax();
        loot.interrupt();
        state = "爆破救援";
        return true;
    }

    // ── 小隊性格 ──

    SquadMode mode() { return TeamBlackboard.of(self.getUUID()).mode; }

    // ── 指揮官 ──

    /** 目前的指揮官；沒有編制回傳 null。 */
    @Nullable
    AiPlayer commander() {
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        return squad.leader == null ? null : AiManager.get(squad.leader);
    }

    private boolean isCommander() { return self.getUUID().equals(TeamBlackboard.of(self.getUUID()).leader); }

    /** 指揮官：依全隊裝備與血量決定大方向（40% 以下重整；全員 75% 以上才進取）。 */
    private void planIntent(TeamBlackboard squad) {
        if (!squad.intentDue(now)) return;
        boolean geared = true, healthy = true;
        AiPlayer hurt = null;
        for (AiPlayer m : TeamBlackboard.mates(self)) {
            float ratio = m.getHealth() / m.getMaxHealth();
            if (!m.geared()) geared = false;
            if (ratio < 0.75f) healthy = false;
            if (ratio < 0.4f || m.healing()) hurt = m;
        }
        Vec3 here = self.position();
        SquadIntent intent;
        Vec3 point = null;
        if (hurt != null) {
            intent = SquadIntent.REGROUP;
            point = hurt.position();
        } else if (circle != null && shouldMoveIn(circle)) {
            intent = SquadIntent.ADVANCE; // 跑圈是保命，裝備不齊也要建議
            point = zoneGoal(circle);
        } else if (!geared) {
            intent = SquadIntent.DEVELOP;
            point = squad.intent == SquadIntent.DEVELOP && squad.intentPoint != null
                && squad.intentPoint.distanceToSqr(here) < 40 * 40 ? squad.intentPoint : here;
        } else if (!healthy) { // 40～74%：維持原本節奏
            return;
        } else {
            Vec3 drop = openAirdrop();
            if (squad.dangers.inside(here.x, here.z, now)) {
                intent = SquadIntent.LEAVE_DANGER;
                if (circle != null) point = new Vec3(circle.nextX(), here.y, circle.nextZ());
            } else if (drop != null) {
                intent = SquadIntent.AIRDROP;
                point = drop;
            } else if (hearing.recent().stream().anyMatch(h -> h.kind() == AISoundEventBus.Kind.GUNFIRE
                && now - h.tick() < 120 && h.pos().distanceToSqr(here) > 30 * 30)) {
                intent = SquadIntent.WATCH_FIGHT;
            } else {
                intent = SquadIntent.ADVANCE;
                if (circle != null && circle.nextRadius() >= 0) point = zoneGoal(circle);
            }
        }
        squad.intent = intent;
        squad.intentPoint = point;
    }

    /** 安全區裡最近的已落地空投箱。 */
    @Nullable
    private Vec3 openAirdrop() {
        Vec3 best = null;
        for (BlockPos p : com.provinggrounds.data.AirdropLedger.get(self.level().getServer()).entries()) {
            if (!self.level().isLoaded(p) || !self.level().getBlockState(p).is(com.provinggrounds.registry.PGBlocks.CRATE_AIRDROP.get())
                || (circle != null && circle.started() && circle.isOutside(p.getX(), p.getZ()))
                || p.distSqr(self.blockPosition()) > 160 * 160) continue;
            Vec3 at = Vec3.atBottomCenterOf(p);
            if (best == null || at.distanceToSqr(self.position()) < best.distanceToSqr(self.position())) best = at;
        }
        return best;
    }

    /** 可不可以把空投當目標：裝備齊全、血量健康；有指揮官時要他把大方向定為爭奪空投。 */
    boolean wantsAirdrop() {
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        if (squad.leader != null) return squad.intent == SquadIntent.AIRDROP;
        return mode() != SquadMode.SOLO && highGround.geared() && self.getHealth() >= self.getMaxHealth() * 0.75f;
    }

    /** 隊友殘血又沒藥：身上有兩個以上就帶一個過去。 */
    private boolean goalMedic() {
        if (AiItems.countMedical(self) < 2) return false;
        for (AiPlayer m : TeamBlackboard.mates(self)) {
            if (m == self || br.isDowned(m.getUUID()) || m.getHealth() >= m.getMaxHealth() * 0.4f
                || AiItems.countMedical(m) > 0 || m.distanceToSqr(self) > 48 * 48 || !zoneAllows(m.position())) continue;
            for (int i = 0; i < 36; i++) {
                ItemStack s = self.getInventory().getItem(i);
                if (!AiItems.usable(self, i) || !AiItems.isMedical(s)) continue;
                if (m.distanceToSqr(self) <= 4 * 4) {
                    loot.give(m, s, 1);
                } else {
                    travel(m.position(), 3);
                }
                state = "送藥給隊友";
                return true;
            }
        }
        return false;
    }

    /**
     * 手邊沒事時回應指揮官的大方向：離建議地點超過 20 格就自己規劃路線靠過去；
     * 就地重整時健康的人在附近架槍。開始與停止回應之間至少隔 2 秒。
     */
    private boolean goalIntent() {
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        Vec3 point = squad.intentPoint;
        boolean busy = loot.busy() || support.isHealing() || PgGunOps.isReloading(self);
        boolean want = squad.leader != null && point != null && !busy && squad.intent != SquadIntent.DEVELOP
            && self.position().distanceToSqr(point) > (heeding ? 12 * 12 : 20 * 20);
        if (want != heeding && now - heedSwitch >= 40) {
            heeding = want;
            heedSwitch = now;
        }
        if (point == null || busy || !zoneAllows(point)) return false;
        if (heeding) {
            state = "響應意向：" + (squad.intent == null ? "" : squad.intent.label);
            travel(point, 10);
            return true;
        }
        if (squad.intent != SquadIntent.REGROUP || self.getHealth() < self.getMaxHealth() * 0.75f
            || self.position().distanceToSqr(point) > 20 * 20) return false;
        state = "掩護重整";
        holdStill();
        wantCrouch = true;
        Vec3 out = self.position().subtract(point).multiply(1, 0, 1);
        lookAt(self.getEyePosition().add((out.lengthSqr() < 0.01 ? new Vec3(1, 0, 0) : out.normalize()).scale(20)));
        return true;
    }

    /** 指派一名裝備達標、離牌最近的隊員去摸牌復活。 */
    private void assignRevive(TeamBlackboard squad) {
        if (!support.cardsPending()) {
            squad.assignee = null;
            return;
        }
        List<Vec3> cards = br.teamGroundCards(self.getUUID());
        AiPlayer best = null;
        double bestScore = Double.MAX_VALUE;
        for (AiPlayer m : TeamBlackboard.mates(self)) {
            if (br.isDowned(m.getUUID())) continue;
            double score = (cards.isEmpty() ? 0 : m.position().distanceTo(cards.get(0))) - (m.readyForAltar() ? 1000 : 0)
                - (m.getUUID().equals(squad.assignee) ? 20 : 0);
            if (score < bestScore) {
                bestScore = score;
                best = m;
            }
        }
        squad.assignee = best == null ? null : best.getUUID();
    }

    /** 復活牌建議由指派的人處理，避免大家擠同一張；自己就在牌旁邊或手上有牌照樣可以做。 */
    private boolean myCardJob() {
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        return squad.leader == null || squad.assignee == null || self.getUUID().equals(squad.assignee)
            || br.teamGroundCards(self.getUUID()).stream().anyMatch(c -> c.distanceToSqr(self.position()) < 12 * 12);
    }

    // ── 安全區邊界 ──

    /** 圈內保留的緩衝格數。 */
    private static final double ZONE_MARGIN = 3.0;

    private static boolean within(double x, double z, double cx, double cz, double radius) {
        return Math.hypot(x - cx, z - cz) <= Math.max(radius * 0.5, radius - ZONE_MARGIN);
    }

    /**
     * 能不能把這個位置當搜刮、轉點、高點目標：在目前圈內 3 格以上；下一圈快到了（收縮中或 45 秒內）也要在下一圈內。
     */
    boolean zoneAllows(Vec3 p) {
        Circle c = BattleRoyaleMode.get().circle();
        if (c == null) return true;
        if (c.started() && !within(p.x, p.z, c.centerX(), c.centerZ(), c.radius())) return false;
        double r = c.nextRadius();
        if (r < 0 || !(c.isShrinking() || c.secondsLeft() < 45)) return true;
        // 跟 shouldMoveIn 用同一條線，避免挑到「走過去又被進圈邏輯叫回來」的目標
        double edge = c.completedStages() >= 2 ? 0.93 : 0.85;
        return Math.hypot(p.x - c.nextX(), p.z - c.nextZ()) <= Math.min(r * edge, Math.max(r * 0.5, r - ZONE_MARGIN));
    }

    /** 撤退、掩體、包抄點必須在目前圈內 3 格以上；自己已經在邊界外時只接受更靠內的點。 */
    boolean zoneSafe(Vec3 p) {
        Circle c = BattleRoyaleMode.get().circle();
        if (c == null || !c.started()) return true;
        double limit = Math.max(c.radius() * 0.5, c.radius() - ZONE_MARGIN);
        double here = Math.hypot(self.getX() - c.centerX(), self.getZ() - c.centerZ());
        double there = Math.hypot(p.x - c.centerX(), p.z - c.centerZ());
        return there <= limit || (here > limit && there < here - 0.5);
    }

    /** 把圈外的目的地拉回圈內。 */
    Vec3 zoneClamp(Vec3 p) {
        Circle c = BattleRoyaleMode.get().circle();
        if (c == null || !c.started()) return p;
        double limit = Math.max(c.radius() * 0.5, c.radius() - ZONE_MARGIN - 0.5);
        double dx = p.x - c.centerX(), dz = p.z - c.centerZ(), d = Math.hypot(dx, dz);
        return d <= limit || d < 0.01 ? p : new Vec3(c.centerX() + dx / d * limit, p.y, c.centerZ() + dz / d * limit);
    }

    /** 裝備評分（選指揮官與舔包人選）。 */
    double gearScore() {
        double score = self.getArmorValue() + Backpack.level(self) * 3 + AiItems.countMedical(self) * 1.5;
        for (int slot = HotbarRules.LARGE_A; slot <= HotbarRules.LARGE_B; slot++) {
            if (AiItems.hasAmmo(self, self.getInventory().getItem(slot))) score += 8;
        }
        return score;
    }

    /** 雙人模式的另一位站著的 AI 隊友；其他模式回傳 null。 */
    @Nullable
    AiPlayer partner() {
        if (mode() != SquadMode.DUO) return null;
        for (AiPlayer m : TeamBlackboard.mates(self)) {
            if (m != self && !BattleRoyaleMode.get().isDowned(m.getUUID())) return m;
        }
        return null;
    }

    /** 不追擊：獨狼、雙人離隊友超過 14 格、雙人面對三人以上。 */
    boolean restrained() {
        SquadMode m = mode();
        if (m == SquadMode.SOLO) return !(thirdParty.striking() || strong());
        if (m != SquadMode.DUO) return false;
        AiPlayer mate = partner();
        if (mate != null && mate.distanceToSqr(self) > 14 * 14) return true;
        return senses.contacts.values().stream().filter(c -> now - c.seenTick < 100 && !c.rough).count() >= 3;
    }

    /**
     * 靜步摸近：只在室內或實心牆後、知道 10 格內有看不到的敵人、而且自己沒在挨打時短暫蹲走。
     * 露天空地一律正常跑；突襲應急、毒圈逼近、多方夾擊、附近有隊友倒地要救時也不蹲。
     */
    private boolean sneaking() {
        if (ambush.active() || outsideZone() || (target != null && target.visible && !target.facingAway)
            || senses.hits.stream().anyMatch(h -> now - h.tick() < 60)) return false;
        if (circle != null && circle.started() && circle.isShrinking() && shouldMoveIn(circle)) return false;
        if (!covered()) return false;
        for (AiPlayer mate : TeamBlackboard.mates(self)) {
            if (mate != self && br != null && br.isDowned(mate.getUUID()) && mate.distanceToSqr(self) < 30 * 30) return false;
        }
        List<Vec3> near = new ArrayList<>();
        for (AiSenses.Contact c : senses.contacts.values()) {
            if ((!c.visible || c.facingAway) && !c.rough && now - c.seenTick < 200 && c.pos.distanceToSqr(self.position()) < 10 * 10) near.add(c.pos);
        }
        for (AiHearing.Heard h : hearing.recent()) {
            if (now - h.tick() < 120 && h.kind() != AISoundEventBus.Kind.EXPLOSION && h.kind() != AISoundEventBus.Kind.THROW
                && h.pos().distanceToSqr(self.position()) < 10 * 10
                && !senses.canSee(self.getEyePosition(), h.pos().add(0, 1.2, 0))) near.add(h.pos());
        }
        if (near.isEmpty()) return false;
        // 兩邊夾擊（方向差超過 100 度）：不潛行
        Vec3 first = near.get(0).subtract(self.position()).normalize();
        return near.stream().noneMatch(p -> p.subtract(self.position()).normalize().dot(first) < -0.17);
    }

    /** 在室內，或貼著實心牆、轉角（獨狼要兩側都有遮蔽才算）。 */
    boolean covered() {
        return !self.level().canSeeSky(self.blockPosition().above())
            || (mode() == SquadMode.SOLO ? wallSides(2) >= 2 : besideWall());
    }

    /** reach 格內有幾個方向有有效實心掩體（兩格高的完整方塊，假掩體不算）。 */
    private int wallSides(int reach) {
        BlockPos feet = BlockPos.containing(self.getX(), self.getY() + 0.2, self.getZ());
        int sides = 0;
        for (net.minecraft.core.Direction side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            for (int d = 1; d <= reach; d++) {
                if (AiCover.evaluateCoverTier(self.level(), feet.relative(side, d), self.position())
                    == AiCover.CoverTier.TIER_2_FULL) {
                    sides++;
                    break;
                }
            }
        }
        return sides;
    }

    @Nullable private Vec3 soloCover;

    /** 孤狼身在 4 格內沒有任何實心掩體的空地：切刀（有威脅就拿槍蛇行）全速衝向下一棟建築，不在空地停下。 */
    private boolean doSoloRun() {
        if (mode() != SquadMode.SOLO || retaliate.active() || (target != null && target.visible && target.pos.distanceToSqr(self.position()) < 8 * 8)) return false;
        boolean open = self.level().canSeeSky(self.blockPosition().above()) && wallSides(4) == 0;
        if (!open) {
            soloCover = null;
            return false;
        }
        if (soloCover == null || !zoneAllows(soloCover) || board.banned(BlockPos.containing(soloCover), now)
            || soloCover.distanceToSqr(self.position()) < 4) {
            soloCover = null;
            double best = Double.MAX_VALUE;
            Circle c = circle;
            for (LootBuildings.Building b : LootBuildings.all()) {
                if (b.center().distanceToSqr(self.position()) > 120 * 120 || !zoneAllows(b.center())) continue;
                Vec3 door = b.entrance(self.level(), self.position());
                if (door.distanceToSqr(self.position()) < 4 || board.banned(BlockPos.containing(door), now) || !zoneAllows(door)) continue;
                double score = door.distanceTo(self.position());
                if (c != null && c.nextRadius() >= 0) score += Math.hypot(door.x - c.nextX(), door.z - c.nextZ()) * 0.3;
                if (score < best) {
                    best = score;
                    soloCover = door;
                }
            }
            if (soloCover == null) return false;
        }
        loot.interrupt();
        boolean threat = senses.alert != null || (target != null && now - target.seenTick < 60);
        if (threat) {
            walkTo(soloCover, 1.0);
            if (!nav.stairFooting() && move.lengthSqr() > 0.01) { // 蛇行
                Vec3 m = move.normalize();
                move = m.add(new Vec3(-m.z, 0, m.x).scale((now / 6) % 2 == 0 ? 0.45 : -0.45)).normalize();
            }
        } else {
            travel(soloCover, 1.0);
        }
        if (nav.failed()) return false;
        forceRun();
        state = "SPRINT_TO_COVER（孤狼轉點）";
        return true;
    }

    /** 兩格內有有效實心掩體（貼著牆或轉角）。 */
    private boolean besideWall() {
        return wallSides(2) > 0;
    }

    /** 自己親眼看到（或偵測器給的）敵人寫進小隊敵情表。 */
    private void noteSightings(TeamBlackboard squad) {
        for (AiSenses.Contact c : senses.contacts.values()) {
            if (TeamManager.get().isSameTeam(c.id, self.getUUID())) continue; // 認錯的隊友不寫進敵情表
            if (c.visible && !c.shared) {
                if ((now + self.getId()) % 5 == 0) squad.enemies.note(c.id, c.pos, 1, 1, now);
            } else if (c.rough && now - c.seenTick < 2) {
                squad.enemies.note(c.id, c.pos, 8, 0.6, c.seenTick);
            }
        }
    }

    /** 回報熱區裡的敵蹤；劣勢交火剛結束時把那裡記成熱區。 */
    private void noteDangers(TeamBlackboard squad) {
        for (AiSenses.Contact c : senses.contacts.values()) {
            if (c.visible) {
                squad.dangers.activity(c.pos, now);
                squad.lastCombatAt = self.position().lerp(c.pos, 0.5);
            }
        }
        for (AiHearing.Heard h : hearing.recent()) {
            if (h.kind() == AISoundEventBus.Kind.GUNFIRE) squad.dangers.activity(h.pos(), h.tick());
        }
        long since = now - squad.lastCombat;
        if (squad.lastCombat > 0 && since >= 40 && since < 60 && squad.lastCombatAt != null
            && (squad.shortHanded() || self.getHealth() < self.getMaxHealth() * 0.5f)) {
            squad.dangers.add(squad.lastCombatAt, now);
        }
    }

    // ── 戰略層 ──

    /** 獨狼：撿牌復活隊友最優先；裝備不到門檻先找武器。其他模式：有牌可撿但沒裝備也先找武器。 */
    private boolean goalSoloCards() {
        if (!support.cardsPending() || !myCardJob()) return false;
        if (!support.combatReady() && loot.tick(false)) {
            state = "先找武器（要復活隊友）";
            return true;
        }
        if (mode() != SquadMode.SOLO || !support.tickCards()) return false;
        loot.interrupt();
        state = "潛行復活隊友";
        return true;
    }

    /** 雙人模式：分開超過 13 格就靠攏（後面的人跟上，前面的人等）。 */
    private boolean goalRegroup() {
        AiPlayer mate = partner();
        // 房區發育時各自分棟搜刮，不拉近距離
        if (mate == null || !zoneAllows(mate.position()) || TeamBlackboard.of(self.getUUID()).intent == SquadIntent.DEVELOP || loot.busy()
            || mate.distanceToSqr(self) <= 13 * 13) return false;
        loot.interrupt();
        if (!isCommander()) {
            state = "靠攏隊友";
            travel(mate.position(), 8);
            return true;
        }
        if (mate.distanceToSqr(self) <= 15 * 15) return false;
        state = "掩護等隊友";
        holdStill();
        wantCrouch = true;
        lookAt(self.getEyePosition().add(self.position().subtract(mate.position()).multiply(1, 0, 1).normalize().scale(20)));
        return true;
    }


    private boolean doGoal() {
        relax();
        support.idle(target);
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        if (isCommander()) {
            planIntent(squad);
            assignRevive(squad);
        }
        // 目標鎖定 2 秒；之後每 10 tick 重新挑一次
        if (goal != null && (now - goalTick < STRATEGY_EVERY || (now - goalStart < COMMIT_TICKS && !arbitrator.crisis(target))) && run(goal)) return true;
        for (BooleanSupplier option : goals) {
            if (run(option)) {
                if (option != goal) goalStart = now;
                goal = option;
                goalTick = now;
                return true;
            }
        }
        moveRefused = false; // 全部都走不成：doGoal 本身不能再被當成失敗
        goal = null;
        return false;
    }

    private boolean goalZone() {
        if (circle == null || !shouldMoveIn(circle)) return false;
        loot.interrupt();
        state = "切刀跑圈";
        zoneMove = true;
        travelFlat(zoneGoal(circle), 4);
        return true;
    }

    /** 孤狼與雙人殘編的游擊戰術：劣勢拉煙撤離、提早規劃進圈、狀態好就繞側翼收割。 */
    private boolean goalGuerrilla() {
        if (mode() == SquadMode.FULL || rushing()) return false;
        int close = 0;
        AiSenses.Contact nearest = null;
        for (AiSenses.Contact c : senses.contacts.values()) {
            if (now - c.seenTick > 100 || c.pos.distanceToSqr(self.position()) > 40 * 40) continue;
            close++;
            if (nearest == null || c.pos.distanceToSqr(self.position()) < nearest.pos.distanceToSqr(self.position())) nearest = c;
        }
        boolean weak = self.getHealth() < self.getMaxHealth() * 0.5f || close >= (mode() == SquadMode.SOLO ? 2 : 3);
        if (weak && nearest != null) {
            loot.interrupt();
            if (now >= nextEscapeSmoke && combat.throwSmoke(combat.selfScreen(nearest.pos))) nextEscapeSmoke = now + 400;
            Vec3 away = self.position().subtract(nearest.pos).multiply(1, 0, 1);
            away = away.lengthSqr() < 0.01 ? new Vec3(1, 0, 0) : away.normalize();
            travelFlat(zoneClamp(self.position().add(away.scale(30))), 3);
            state = "游擊：撤離轉點";
            return true;
        }
        if (circle != null && circle.nextRadius() >= 0 && circle.secondsLeft() < 90 && !loot.busy()
            && Math.hypot(self.getX() - circle.nextX(), self.getZ() - circle.nextZ()) > circle.nextRadius() * 0.85) {
            loot.interrupt();
            zoneMove = true;
            travelFlat(zoneGoal(circle), 4);
            state = "游擊：提早進圈";
            return true;
        }
        if (!strong()) return false;
        AiHearing.Heard fight = null;
        for (AiHearing.Heard h : hearing.recent()) {
            double d = h.pos().distanceToSqr(self.position());
            if (h.kind() == AISoundEventBus.Kind.GUNFIRE && now - h.tick() < 200 && d > 30 * 30 && d < 64 * 64) fight = h;
        }
        if (fight == null) return false;
        Vec3 to = fight.pos().subtract(self.position()).multiply(1, 0, 1).normalize();
        double turn = (self.getId() & 1) == 0 ? 18 : -18;
        Vec3 flank = fight.pos().add(-to.z * turn, 0, to.x * turn);
        if (!zoneAllows(flank) || flank.distanceToSqr(self.position()) < 6 * 6) return false;
        loot.interrupt();
        travelFlat(flank, 4);
        state = "游擊：繞側翼收割";
        return true;
    }

    private boolean goalHearing() {
        if (rushing()) return false;
        String heard = hearing.react();
        if (heard == null) return false;
        loot.interrupt();
        state = heard;
        return true;
    }

    private boolean goalThirdParty() {
        if (rushing() || !thirdParty.tickFight()) return false;
        loot.interrupt();
        state = "勸架";
        return true;
    }

    private boolean goalCards() {
        if (!myCardJob() || !support.tickCards()) return false;
        loot.interrupt();
        state = "復活隊友";
        return true;
    }

    private boolean goalGuard() {
        if (!thirdParty.tickGuard()) return false;
        return true;
    }

    private boolean goalLoot() {
        if (closeThreat()) return false;
        if (!loot.tick(highGround.geared())) return false;
        if (loot.groundTarget() != null) {
            state = "拾取掉落物";
            focus = loot.groundTarget().position();
        } else if (loot.target() != null) {
            state = "搜刮箱子";
            focus = Vec3.atCenterOf(loot.target());
        } else {
            state = "運送物資";
        }
        return true;
    }

    private boolean goalSupport() {
        Vec3 squadAlert = TeamBlackboard.of(self.getUUID()).alertFor(self, now);
        if (squadAlert == null || !zoneAllows(squadAlert)) return false;
        state = "支援隊友";
        travelFlat(squadAlert, 4);
        return true;
    }

    private boolean goalHighGround() {
        if (!highGround.geared() || !highGround.tick(circle)) return false;
        state = "搶佔制高點";
        return true;
    }

    private boolean goalPatrol() {
        state = "巡邏";
        patrol(br, circle);
        return true;
    }

    // ── 進度看門狗 ───────────────────────────────────────────────────────────

    // 同一點反覆脫困：次數、起點、繞行中繼點
    private int stuckStreak;
    private Vec3 streakPos = Vec3.ZERO;
    @Nullable private Vec3 detour;
    private long detourUntil;
    /** 連續脫困幾次、淨移動不到幾格就改繞路；黑名單多久。 */
    private static final int STREAK_LIMIT = 3, DETOUR_BAN_TICKS = 200;
    private static final double STREAK_RADIUS = 3;

    /**
     * 跑圈、搜刮時在同一點連續脫困：把目前目標與朝它走的那一帶封 10 秒，改走側向 60～120 度的繞行中繼點。
     * 回傳 true = 已經改成繞路。
     */
    private boolean tryDetour(Vec3 here) {
        if (stuckStreak == 0 || Math.hypot(here.x - streakPos.x, here.z - streakPos.z) >= STREAK_RADIUS) {
            stuckStreak = 0;
            streakPos = here;
        }
        stuckStreak++;
        if (stuckStreak < STREAK_LIMIT || (target != null && target.visible)) return false;
        Vec3 goal = nav.goal();
        if (goal == null) goal = circle != null ? new Vec3(circle.nextX(), here.y, circle.nextZ()) : here.add(1, 0, 0);
        Vec3 toward = goal.subtract(here).multiply(1, 0, 1);
        toward = toward.lengthSqr() < 0.01 ? new Vec3(1, 0, 0) : toward.normalize();
        board.ban(BlockPos.containing(goal), now, DETOUR_BAN_TICKS);
        nav.avoid(here.add(toward.scale(4)), now + DETOUR_BAN_TICKS);
        int first = self.getRandom().nextBoolean() ? 1 : -1;
        for (int degrees : new int[] { 90, 60, 120 }) {
            for (int side : new int[] { first, -first }) {
                Vec3 q = here.add(toward.yRot((float) Math.toRadians(side * degrees)).scale(9));
                BlockPos p = AiNavigator.standPos(self.level(), q.x, here.y, q.z);
                if (p == null || Math.abs(p.getY() - here.y) > 4 || board.banned(p, now) || !nav.reachable(Vec3.atBottomCenterOf(p), now)) continue;
                detour = Vec3.atBottomCenterOf(p);
                detourUntil = now + DETOUR_BAN_TICKS;
                stuckStreak = 0;
                return true;
            }
        }
        return false;
    }

    /** 這 tick 是定點架槍、打藥、扶人之類該站著的事，看門狗不計時。 */
    void holdStill() { stationary = true; }

    /** 同一個行為裡改成要移動了（取消 holdStill）。 */
    void moving() { stationary = false; }

    /** 該移動卻連續 10 秒水平位移不到 2 格：清掉路徑與鎖定、站起來，能炸就炸牆，否則往安全區方向強制衝跳。 */
    private void watchdog() {
        Vec3 p = self.position();
        boolean gap = now - dogSeen > 5;
        dogSeen = now;
        if (stationary || gap || Math.hypot(p.x - dogPos.x, p.z - dogPos.z) >= 2 || Math.abs(p.y - dogPos.y) >= 2) {
            dogPos = p;
            dogTick = now;
            return;
        }
        if (now - dogTick < WATCHDOG_TICKS) return;
        boolean again = now - lastReset < 600;
        lastReset = now;
        resets++;
        AiMatchStatsTracker.stuck(self.level(), self.blockPosition(), move.lengthSqr() > 0.01 ? move : self.getLookAngle());
        dogPos = p;
        dogTick = now;
        loot.abandon();
        highGround.abandon();
        wander = null;
        nav.hardReset();
        board.clearLocks();
        progress.clear();
        tactic = null;
        goal = null;
        crouching = false;
        self.setShiftKeyDown(false);
        if (ProneManager.isProne(self.getUUID())) ProneManager.toggle(self);
        if (tryDetour(p)) return;
        if (breach.force(circle)) return;
        // 室內不朝安全區方向直線硬推（只會貼牆磨）：改找出口
        if (nav.enclosed(now)) {
            nav.requestExit(now);
            return;
        }
        Vec3 to = circle != null ? new Vec3(circle.nextX() - p.x, 0, circle.nextZ() - p.z) : new Vec3(1, 0, 0);
        to = to.lengthSqr() < 1 ? new Vec3(1, 0, 0) : to.normalize();
        if (again) to = to.yRot((float) (self.getRandom().nextDouble() * Math.PI * 2)); // 上次沒用：換方向
        // 挑第一個走得出一步的方向
        for (double turn : new double[] { 0, 0.8, -0.8, 1.6, -1.6, 2.4, -2.4, Math.PI }) {
            Vec3 dir = to.yRot((float) turn);
            if (self.level().noCollision(self, self.getBoundingBox().move(dir.x * 0.8, 1.05, dir.z * 0.8))) {
                to = dir;
                break;
            }
        }
        escapeDir = to;
        escapeUntil = now + 30;
    }

    // ── 管理員監控 ───────────────────────────────────────────────────────────

    AiDebugPacket.Entry debugEntry() {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        String team = TeamManager.get().getTeamOrSolo(self.getUUID()).displayName;
        TeamBlackboard own = TeamBlackboard.of(self.getUUID());
        String intentText = own.intent == null ? "未定" : own.intent.label;
        String rank = own.leader == null ? "" : self.getUUID().equals(own.leader) ? "[指揮官 ★ 意向: " + intentText + "] "
            : "[隊員 · 意向: " + intentText + "] ";
        String line1 = rank + own.modeLabel() + " [" + team + " #" + br.teamNumber(self.getUUID()) + "] " + state;
        String line2 = String.format("血量 %.0f/%.0f　護甲 %d", self.getHealth(), self.getMaxHealth(), self.getArmorValue());
        String line3 = "無目標";
        if (focus != null) {
            line3 = String.format("%s　%.0f 格", combatFocus ? "敵人" : loot.groundTarget() != null ? "掉落物" : "箱子",
                focus.distanceTo(self.position()));
        } else if (nav.goal() != null) {
            line3 = String.format("前往 %.0f, %.0f, %.0f（%.0f 格）", nav.goal().x, nav.goal().y, nav.goal().z,
                nav.goal().distanceTo(self.position()));
        }
        DownedAlertInfo alert = br.isDowned(self.getUUID()) ? rescue.own() : null;
        if (alert != null) { // 倒地報點：頭上標方位，紅線指向兇手
            line1 += " [倒地報點 -> " + alert.compass() + "]";
            focus = alert.attackerPos.add(0, 1.0, 0);
            combatFocus = true;
        }
        line1 += status.labels() + senses.label();
        // 第二列固定三段式：主狀態(變體)｜情報｜微操
        line1 += "\n[主狀態: " + arbitrator.stateLabel() + "] | [情報: " + threat.label() + "] | [微操: " + micro.label() + "]";
        String rescueLabel = rescue.label();
        if (!rescueLabel.isEmpty()) line1 += "\n" + rescueLabel;
        boolean stuck = nav.stuckCount() >= 3 || nav.trappedFor(now) > 0;
        AiPlayer lead = commander();
        if (lead != null && lead != self) line2 += AiDebugPacket.LINK + lead.getId(); // 監控畫面畫編隊連線
        return new AiDebugPacket.Entry(self.getId(), self.position(), line1, line2, line3, nav.remainingPath(),
            focus == null ? 0 : combatFocus ? 1 : 2, focus == null ? Vec3.ZERO : focus, stuck);
    }

    /** 分析儀用的即時診斷快照。 */
    List<String> tacticalSnapshot() {
        BattleRoyaleMode mode = BattleRoyaleMode.get();
        now = self.level().getServer().getTickCount();
        List<String> out = new ArrayList<>();
        out.add("§6── AI 診斷：" + self.getGameProfile().name() + " ──");
        out.add(String.format("血量 %.0f/%.0f　護甲 %d%s　目前行為：%s", self.getHealth(), self.getMaxHealth(), self.getArmorValue(),
            mode.isDowned(self.getUUID()) ? "　（倒地）" : "", state));
        out.add("主狀態：" + arbitrator.stateLabel() + "　鎖定剩餘 " + arbitrator.lockRemaining() + " tick　變體：" + arbitrator.variantLabel()
            + "　微操：" + micro.label());
        out.add("異常狀態：" + status.describeEffects());
        out.add("情報：" + threat.label() + (threat.valid() && threat.type == ThreatContext.Type.SUSPECTED_ZONE
            ? "（懷疑區域半徑 " + (int) threat.radius + " 格）" : "") + "　視覺認知槽最高 " + senses.recognition() + "%");
        StringBuilder guns = new StringBuilder("武器：");
        for (int slot : new int[] { HotbarRules.LARGE_A, HotbarRules.LARGE_B, HotbarRules.PISTOL }) {
            ItemStack s = self.getInventory().getItem(slot);
            if (s.isEmpty()) continue;
            guns.append(s.getHoverName().getString());
            if (AiItems.isGun(s)) guns.append(" ").append(PgGunOps.loaded(s)).append("+").append(AiItems.reserve(self, s));
            guns.append("　");
        }
        out.add(guns.toString());
        out.add("醫療品 " + AiItems.countMedical(self) + "　投擲物 " + AiItems.countThrowables(self));
        out.add("最近放棄救援原因：" + AiMatchStatsTracker.lastGiveUp(self.getUUID()) + "　最近放棄掩體原因："
            + AiMatchStatsTracker.lastCoverReason(self.getUUID()));
        return out;
    }

    List<String> debugDetails() {
        AiDebugPacket.Entry e = debugEntry();
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        StringBuilder items = new StringBuilder();
        for (int i = 0; i < 36; i++) {
            ItemStack s = self.getInventory().getItem(i);
            if (!s.isEmpty()) items.append(i + 1).append(':').append(s.getHoverName().getString()).append('×').append(s.getCount()).append("　");
        }
        return List.of(e.line1().replace("\n", "　"), AiDebugPacket.visible(e.line2()), e.line3(),
            "背包整理丟棄：" + bag.discarded() + " 件",
            "路線剩餘節點：" + e.path().size() + "　卡點次數：" + nav.stuckCount() + "　距上次卡點檢查：" + nav.stuckTimer(now) + " tick",
            "受困時間：" + nav.trappedFor(now) + " tick　裝備齊全：" + (highGround.geared() ? "是" : "否"),
            "敵人情報：" + senses.contacts.size() + " 筆　聽到的聲音：" + hearing.count() + " 筆　隊伍共享箱子：" + squad.tips.size()
                + "　代拿／待撿物品：" + loot.sharedItems(),
            "醫療品：" + AiItems.countMedical(self) + "　投擲物：" + AiItems.countThrowables(self)
                + "　背包等級：" + Backpack.level(self),
            "小隊模式：" + squad.modeLabel() + "　交戰熱區：" + squad.dangers.centers(now).size() + " 處　祭壇鎖定："
                + (board.altar == null ? "無" : board.altar.toShortString()),
            "走不到的黑名單：" + board.bannedCount() + "　看門狗重置：" + resets + " 次　緊急中斷中：" + (board.emergency(now) ? "是" : "否"),
            "物品：" + items);
    }

    private boolean circleOutside(BattleRoyaleMode br) {
        Circle c = br.circle();
        return c != null && c.started() && c.isOutside(self.getX(), self.getZ());
    }

    void onHurt(DamageSource source, float amount, float healthAfter) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        if (!br.isInPlay() || !br.isAliveParticipant(self.getUUID())) return;
        long t = self.level().getServer().getTickCount();
        if (br.reviveTargetOf(self.getUUID()) != null) { // 扶人時受傷：中斷救援、先應戰
            br.interruptProgress(self);
            support.delayRevive(t + 40);
        }
        if (amount >= AiConfig.emergencyHit()) arbitrator.interrupt(); // 重創：允許打破主狀態鎖定
        // AL-04：扇區警戒中（最近 1 秒內）、5 秒內沒挨打過，卻被側面／背後（>60°）開第一槍
        if (t - lastSectorTick <= 20 && (lastEnemyHit < 0 || t - lastEnemyHit > 100) && source.getEntity() instanceof net.minecraft.server.level.ServerPlayer from
            && from != self && !TeamManager.get().isSameTeam(from.getUUID(), self.getUUID())) {
            Vec3 to = from.position().subtract(self.position()).multiply(1, 0, 1);
            Vec3 face = Vec3.directionFromRotation(0, self.getYHeadRot());
            if (to.lengthSqr() > 0.01 && to.normalize().dot(face) < 0.5) AiMatchStatsTracker.flankedWithoutAlert();
        }
        // 受擊寫進敵情表：近距離知道位置，遠距離只知道偏移過的大概區域
        if (source.getEntity() instanceof net.minecraft.server.level.ServerPlayer shooter && shooter != self
            && !TeamManager.get().isSameTeam(shooter.getUUID(), self.getUUID())) {
            boolean near = shooter.distanceTo(self) <= 15;
            boolean silenced = GunCompat.isSilenced(shooter.getMainHandItem());
            double error = near ? 0 : silenced ? AiConfig.silencedError() : AiConfig.loudError();
            Vec3 about = shooter.position().add((self.getRandom().nextDouble() * 2 - 1) * error, 0,
                (self.getRandom().nextDouble() * 2 - 1) * error);
            TeamBlackboard.of(self.getUUID()).enemies.note(shooter.getUUID(), about,
                near ? 2 : silenced ? AiConfig.silencedRadius() : AiConfig.loudRadius(), 1, t);
            now = t;
            antiSniper.onFire(shooter, about, t); // Z-01：遠距狙擊應變
            TeamBlackboard.of(self.getUUID()).mateHitAt = t;
            TeamBlackboard.of(self.getUUID()).mateHitFrom = about;
        }
        AiSenses.Alert before = senses.alert;
        // 挨打太多：推出懷疑威脅區域並選反制策略（不寫入攻擊者的真實方向）
        if (source.getEntity() instanceof net.minecraft.server.level.ServerPlayer shooter && shooter != self
            && !br.isDowned(self.getUUID()) && !TeamManager.get().isSameTeam(shooter.getUUID(), self.getUUID())) {
            now = t;
            if (retaliate.onHit(shooter, amount, healthAfter, t)) {
                suppression.clear();
                loot.interrupt();
                lastEnemyHit = t;
                rescue.noteHit();
                board.raiseEmergency(t);
                return;
            }
        }
        // 消音冷槍：不把真實方向寫進記憶與小隊黑板
        if (source.getEntity() instanceof net.minecraft.server.level.ServerPlayer shooter
            && !TeamManager.get().isSameTeam(shooter.getUUID(), self.getUUID())
            && suppression.hit(shooter, GunCompat.isSilenced(shooter.getMainHandItem()))) {
            lastEnemyHit = t;
            loot.interrupt();
            rescue.noteHit();
            return;
        }
        if (source.getEntity() != null && source.getEntity() != self
            && !TeamManager.get().isSameTeam(source.getEntity().getUUID(), self.getUUID())) lastEnemyHit = t;
        senses.onHurt(source, t);
        if (source.getEntity() != null) rescue.noteHit();
        if (senses.alert != null && senses.alert != before) {
            TeamBlackboard.of(self.getUUID()).alert(self, self.position().add(senses.alert.dir().scale(16)), t);
        }
    }

    /** 子彈掠過身邊：放下搜刮、進入戒備。 */
    void onWhiz(net.minecraft.server.level.ServerPlayer shooter, boolean silenced, Vec3 flight) {
        BattleRoyaleMode mode = BattleRoyaleMode.get();
        if (!mode.isInPlay() || !mode.isAliveParticipant(self.getUUID()) || mode.isDowned(self.getUUID())) return;
        now = self.level().getServer().getTickCount();
        if (!TeamManager.get().isSameTeam(shooter.getUUID(), self.getUUID())) { // Z-01：子彈擦身也算遭遇遠距狙擊
            double err = silenced ? AiConfig.silencedError() : AiConfig.loudError();
            antiSniper.onFire(shooter, shooter.position().add((self.getRandom().nextDouble() * 2 - 1) * err, 0,
                (self.getRandom().nextDouble() * 2 - 1) * err), now);
        }
        suppression.whiz(shooter, silenced, flight);
        if (target == null || !target.visible) {
            loot.interrupt();
            board.raiseEmergency(now);
        }
    }

    // ── 移動與視角 ───────────────────────────────────────────────────────────

    /** 這 tick 想看向某個點（有轉身速度限制）。 */
    void lookAt(Vec3 target) {
        Vec3 d = target.subtract(self.getEyePosition());
        double h = Math.sqrt(d.x * d.x + d.z * d.z);
        look((float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90f, (float) -(Mth.atan2(d.y, h) * Mth.RAD_TO_DEG));
    }

    void look(float yaw, float pitch) {
        hasLook = true;
        wantYaw = yaw;
        wantPitch = Mth.clamp(pitch, -89, 89);
    }

    /** 目前準心跟目標點差幾度。 */
    double angleTo(Vec3 target) {
        Vec3 to = target.subtract(self.getEyePosition()).normalize();
        double dot = Mth.clamp(to.dot(Vec3.directionFromRotation(self.getXRot(), self.getYRot())), -1, 1);
        return Math.acos(dot) * Mth.RAD_TO_DEG;
    }

    /** 走向目標（用找路）。回傳 true = 已到。 */
    boolean walkTo(Vec3 goal, double near) {
        return walk(goal, near, false);
    }

    private boolean walk(Vec3 goal, double near, boolean anyHeight) {
        // 非戰鬥移動：黑名單與圈外目標一律不走；3 秒沒進展就列入黑名單 20 秒
        boolean watch = !zoneMove && !outsideZone() && (target == null || !target.visible)
            && !BattleRoyaleMode.get().isDowned(self.getUUID());
        Vec3 spot = anyHeight ? new Vec3(goal.x, self.getY(), goal.z) : goal;
        if (watch) {
            Circle c = BattleRoyaleMode.get().circle();
            boolean outsideGoal = c != null && c.started() && !within(goal.x, goal.z, c.centerX(), c.centerZ(), c.radius());
            if (outsideGoal || board.banned(BlockPos.containing(spot), now)) {
                if (outsideGoal) giveUp(spot);
                return refuseMove();
            }
        }
        // 受毒圈壓力、撤退或長途轉點而人在室內：先找出口，不把遠方座標直接餵給尋路
        double flat = Math.hypot(goal.x - self.getX(), goal.z - self.getZ());
        boolean pressure = zoneMove || outsideZone();
        boolean transfer = target == null || !target.visible || arbitrator.retreating();
        nav.leaveBuilding = !BattleRoyaleMode.get().isDowned(self.getUUID())
            && ((pressure && flat > 12) || (transfer && flat > AiConfig.indoorExitRadius()));
        boolean arrived = nav.moveTo(goal, near, anyHeight, now);
        nav.leaveBuilding = false;
        if (watch && !nav.exiting()) { // 走出口可能要往反方向繞：這段不算「沒進展」
            if (arrived) {
                progress.arrived(spot);
            } else if (!status.stunned && !self.isUsingItem() && spot.distanceTo(self.position()) > near + 2
                && progress.stalled(spot, self.position(), nav.pathLeft(), now)) {
                giveUp(spot);
                return refuseMove();
            }
        }
        move = nav.move;
        jump = nav.jump;
        sprint = true;
        if (sneaking()) {
            sprint = false;
            wantStealthCrouch = true;
        }
        return arrived;
    }

    private boolean refuseMove() {
        nav.refuse();
        move = Vec3.ZERO;
        jump = false;
        sprint = false;
        moveRefused = true;
        return false;
    }

    /** 放棄一個走不到的目標：進黑名單，正在鎖定它的搜刮與巡邏一起清掉。 */
    private void giveUp(Vec3 spot) {
        board.ban(BlockPos.containing(spot), now);
        loot.blocked(spot);
        if (wander != null && Math.hypot(wander.x - spot.x, wander.z - spot.z) < 2) wander = null;
    }

    /** 非交戰的長距離移動：切近戰武器拿移速，接近了再換回槍。目標高度是確定的（會找路到那一層）。 */
    void travel(Vec3 goal, double near) {
        equipForTravel(goal);
        walk(goal, near, false);
    }

    /** 同上，但目標只有水平位置（高度不重要）。 */
    void travelFlat(Vec3 goal, double near) {
        Vec3 flat = new Vec3(goal.x, self.getY(), goal.z);
        equipForTravel(flat);
        walk(flat, near, true);
    }

    private void equipForTravel(Vec3 goal) {
        double dist = goal.distanceTo(self.position());
        boolean calm = senses.alert == null && now >= exposedUntil && senses.contacts.values().stream().noneMatch(c -> now - c.seenTick < 100);
        if (calm && dist > 8 && self.getInventory().getItem(HotbarRules.PISTOL).is(GunCompat.MELEE)) {
            select(HotbarRules.PISTOL, Prio.TRAVEL);
        } else {
            int gun = combat.bestGunSlot(20);
            if (gun >= 0) select(gun, Prio.TRAVEL);
        }
    }

    /** 立刻把準心對到某一點（開槍瞄準用，沒有轉身速度限制）。 */
    void snapLook(Vec3 target) {
        lookAt(target);
        float yaw = wantYaw, pitch = wantPitch;
        if (status.stunned) { // 震盪中轉不快
            yaw = Mth.approachDegrees(self.getYRot(), yaw, TURN_RATE * 0.25f);
            pitch = Mth.approachDegrees(self.getXRot(), pitch, TURN_RATE * 0.25f);
        }
        self.setYRot(yaw);
        self.setXRot(pitch);
        self.setYHeadRot(yaw);
        self.setYBodyRot(yaw);
    }

    /** 下樓梯時貼著斜坡走（上樓時不做，避免被往下拉）。 */
    void stickToStairs(boolean wasOnGround) {
        if (!nav.descending || !wasOnGround || self.onGround() || jump || self.getDeltaMovement().y > 0.01) return;
        if (self.level().noCollision(self, self.getBoundingBox().move(0, -0.62, 0))) return;
        self.move(MoverType.SELF, new Vec3(0, -0.62, 0));
        self.setOnGround(true);
    }

    /** 手持欄位的優先級（後面的比較高）：跑圖 → 打玻璃 → 交戰 → 使用醫療品／投擲物。 */
    enum Prio { TRAVEL, GLASS, COMBAT, USE }

    /**
     * 全部子系統唯一的切換手持格子入口（仲裁器）。切到槍會照玩家流程拔槍。回傳現在手上是不是那一格。
     *   同一 tick 低優先級不能蓋掉高優先級；切換後黑板鎖定約 1 秒，
     *   只有「使用醫療品／投擲物」或「突然要開火但手上不是槍」可以打破冷卻。
     */
    boolean select(int slot, Prio prio) {
        Inventory inv = self.getInventory();
        if (board.altar != null) return inv.getSelectedSlot() == slot; // 讀祭壇中不換手
        if (effects.brainwashed()) return inv.getSelectedSlot() == slot; // 洗腦：不能切換快捷欄
        if (grantedTick != now) {
            grantedTick = now;
            granted = prio;
        } else if (prio.compareTo(granted) < 0) {
            return inv.getSelectedSlot() == slot;
        } else {
            granted = prio;
        }
        if (inv.getSelectedSlot() == slot) return true;
        if (prio.compareTo(Prio.GLASS) < 0 && now < glassUntil) return false; // 打玻璃中
        if (self.isUsingItem() && prio != Prio.USE) return false; // 吃藥、投擲中不能被切走
        boolean urgent = prio == Prio.USE || (prio == Prio.COMBAT
            && (!AiItems.isGun(inv.getSelectedItem()) || PgGunOps.loaded(inv.getSelectedItem()) == 0)); // 打空了可以立刻換副武器
        if (!urgent && board.held(AIBlackboard.Lock.SLOT, now)) return false;
        self.stopUsingItem();
        PgGunOps.aim(self, false);
        inv.setSelectedSlot(slot);
        board.lock(AIBlackboard.Lock.SLOT, now);
        if (AiItems.isGun(inv.getItem(slot))) PgGunOps.draw(self);
        return true;
    }

    /** 拿近戰武器打破擋路的玻璃（跟玩家用刀打玻璃同一個判定）。 */
    void breakGlass(BlockPos pos) {
        // AA：GLASS_BREACH——先過難度反應時間才動手；等待期間原地等（連續呼叫不重置計時）
        if (!AiReactionHelper.check(self, AiReactionHelper.Channel.GLASS_BREACH, true, now)) {
            move = Vec3.ZERO;
            jump = false;
            return;
        }
        glassUntil = now + 10;
        if (self.getInventory().getSelectedSlot() != HotbarRules.PISTOL) {
            if (!select(HotbarRules.PISTOL, Prio.GLASS)) { // 切換冷卻中：先站著等
                move = Vec3.ZERO;
                jump = false;
                return;
            }
            nextSwing = now + 8; // 拔刀時間
        }
        Vec3 d = Vec3.atCenterOf(pos).subtract(self.getEyePosition());
        float yaw = (float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90f;
        float pitch = (float) -(Mth.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)) * Mth.RAD_TO_DEG);
        self.setYRot(yaw);
        self.setXRot(pitch);
        self.setYHeadRot(yaw);
        self.setYBodyRot(yaw);
        hasLook = false;
        move = Vec3.ZERO;
        jump = false;
        if (now >= nextSwing) {
            nextSwing = now + 14;
            self.swing(InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, true);
            MeleeGlassPacket.tryBreakGlassAtAim(self);
        }
    }

    /** AG-04：這 tick 正在看自己的警戒扇區（此時不做原本的左右 45° 擺頭）。 */
    private boolean sectorActive;
    private long lastSectorTick = -1000;
    private float sweepOffset;
    private long nextSweep;

    /**
     * 計畫書 AG-04：同隊至少 2 名 AI 警戒（沒交戰、沒在走、沒有別的模組要看東西）時，依人數均分四面八方扇區，
     * 各自在扇區中心 ±35° 內每 25～45 tick 換一個微調角緩慢掃視；任何隊員看到敵人、被打或收到通報就立即解除。
     */
    private void sectorWatch() {
        sectorActive = false;
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        boolean engaged = (target != null && target.visible) || combatFocus || senses.alert != null
            || squad.alertFor(self, now) != null || senses.contacts.values().stream().anyMatch(c -> c.visible);
        if (engaged) {
            squad.noteEngaged(now);
            return;
        }
        if (hasLook || move.lengthSqr() > 0.01 || !senses.alerted() || self.isUsingItem() || support.isHealing()
            || loot.opening() || combat.throwing() || nav.forceYaw != null) return;
        squad.noteWatching(self, now);
        Float center = squad.sectorYaw(self, now);
        if (center == null) return;
        if (now >= nextSweep) {
            nextSweep = now + 25 + self.getRandom().nextInt(21);
            sweepOffset = (self.getRandom().nextFloat() * 2f - 1f) * 35f;
        }
        look(center + sweepOffset, 0);
        sectorActive = true;
        lastSectorTick = now;
        AiMatchStatsTracker.sectorWatchTick();
    }

    // ── 計畫書 AL-02／AL-03 ──
    private long nextEvasionSmoke, evadeDiveAt = -1000, microCooldown, stillSince = -1;
    private long comboDiveAt = -1000, comboDiveCooldown;
    private Vec3 evadeDir = Vec3.ZERO, stillAt = Vec3.ZERO;

    /** AL-03：首次切進撤退打藥的瞬間：有煙且 80 tick 內沒封煙就封煙，否則敵人 25 格內可見、地形安全時朝遠離方向跳趴飛撲。 */
    void onRetreatStart(@Nullable AiSenses.Contact threat) {
        if (threat == null) return;
        Vec3 from = threat.predicted(now);
        if (now >= nextEvasionSmoke && combat.throwSmoke(combat.selfScreen(from))) {
            nextEvasionSmoke = now + 80;
            return;
        }
        if (!threat.visible || from.distanceToSqr(self.position()) > 25 * 25 || !self.onGround()
            || !com.provinggrounds.core.ProneManager.canProneNow(self)) return;
        AiDifficultyResolver.Tier tier = movementTactics.tier();
        int rollPct = AiMovementTacticsEvaluator.retreatDiveChancePct(tier);
        if (!AiMovementTacticsEvaluator.canUseDive(tier, 1000L, true, false, false)
            || (rollPct < 100 && self.getRandom().nextInt(100) >= rollPct)) return;
        Vec3 away = self.position().subtract(from).multiply(1, 0, 1);
        Vec3 spot = combat.coverPosition();
        if (spot != null && spot.distanceToSqr(self.position()) > 4) away = spot.subtract(self.position()).multiply(1, 0, 1);
        if (away.lengthSqr() < 0.01) return;
        Vec3 d = away.normalize();
        var level = self.level();
        if (!level.noCollision(self, self.getBoundingBox().move(0, 1.0, 0))) return; // 頭頂淨空
        for (double k : new double[] { 1.5, 2.5, 3.5 }) { // 前方立足地（AM-03：檢查到 3.5 格）
            if (!level.noCollision(self, self.getBoundingBox().move(d.x * k, 0.6, d.z * k))) return;
            net.minecraft.core.BlockPos at = net.minecraft.core.BlockPos.containing(self.getX() + d.x * k, self.getY(), self.getZ() + d.z * k);
            boolean floor = false;
            for (int dy = 0; dy <= 2 && !floor; dy++) {
                net.minecraft.core.BlockPos b = at.below(dy + 1);
                floor = level.getBlockState(b).isFaceSturdy(level, b, net.minecraft.core.Direction.UP)
                    && !level.getFluidState(at.below(dy)).is(net.minecraft.tags.FluidTags.LAVA);
            }
            if (!floor) return;
        }
        evadeDir = d;
        evadeDiveAt = now;
        com.provinggrounds.core.ProneManager.setMoveIntent(self, d); // AM-03：撤退方向寫入飛撲採樣
    }

    /** AT-05：[惡夢] 與 [強] 難度 AI 支援「攀爬／窺探 → 蹬牆跳脫離 → 空中接飛撲」連段機動。 */
    private boolean tryHighTierWallJumpDiveCombo() {
        if (WallClimb.isSliding(self) || now < comboDiveCooldown || WallClimb.serverActiveTick(self) < 3) return false;
        AiDifficultyResolver.Tier tier = AiDifficultyResolver.getEffectiveTier(self);
        if (tier != AiDifficultyResolver.Tier.NIGHTMARE && tier != AiDifficultyResolver.Tier.STRONG) return false;
        boolean threatened = self.hurtTime > 0 || (lastEnemyHit >= 0 && now - lastEnemyHit <= 20)
            || senses.contacts.values().stream().anyMatch(c -> c.visible && c.pos.distanceToSqr(self.position()) <= 22.0 * 22.0);
        if (!threatened || !ProneManager.canProneNow(self)) return false;

        float base = self.getYRot();
        float[] candidateOffsets = self.getRandom().nextBoolean() ? new float[] { 65.0f, -65.0f, 180.0f } : new float[] { -65.0f, 65.0f, 180.0f };
        for (float off : candidateOffsets) {
            float lookYaw = Mth.wrapDegrees(base + off);
            Vec3 testDir = Vec3.directionFromRotation(0.0f, lookYaw);
            if (!hasSafeDiveLanding(testDir)) continue;
            Vec3 jumpDir = WallClimb.triggerAiWallJump(self, lookYaw, 0.0f, 1.0f);
            if (jumpDir == null) continue;
            nav.climbEnd = null;
            nav.forceYaw = null;
            comboDiveAt = AiMovementTacticsEvaluator.maxComboSteps(tier) >= 3 ? now : -1000L;
            comboDiveCooldown = now + AiMovementTacticsEvaluator.cooldownTicks(tier);
            movementTactics.recordSkillUsed(now);
            ProneManager.setMoveIntent(self, jumpDir);
            state = WallClimb.NAME_WALL_JUMP + "中";
            return true;
        }
        return false;
    }

    private boolean hasSafeDiveLanding(Vec3 dir) {
        net.minecraft.server.level.ServerLevel level = self.level();
        for (double dist : new double[] { 2.5, 4.0 }) {
            net.minecraft.core.BlockPos at = net.minecraft.core.BlockPos.containing(
                self.getX() + dir.x * dist, self.getY(), self.getZ() + dir.z * dist);
            boolean floor = false;
            for (int dy = 0; dy <= 3 && !floor; dy++) {
                net.minecraft.core.BlockPos b = at.below(dy + 1);
                floor = level.getBlockState(b).isFaceSturdy(level, b, net.minecraft.core.Direction.UP)
                    && !level.getFluidState(at.below(dy)).is(net.minecraft.tags.FluidTags.LAVA);
            }
            if (!floor) return false;
        }
        return true;
    }

    /** AL-03 撤退飛撲／AT-05 蹬牆跳接飛撲進行中：滯空第 1～3 tick 觸發空中趴下（ProneManager 啟動飛撲）。 */
    private void applyEvadeDive() {
        if (now - comboDiveAt >= 1 && now - comboDiveAt <= 4 && WallClimb.isWallJumping(self) && !self.onGround()) {
            wantProne = true;
            return;
        }
        long since = now - evadeDiveAt;
        if (since < 0 || since > 12 || (since > 4 && self.onGround())) return;
        move = evadeDir;
        if (since == 0) jump = true;
        else wantProne = true;
    }

    /** AL-02：移動中連續 10 tick 水平位移不到 0.15 格（排除架點、讀條、使用物品）：小跳＋垂直側移 0.35 格，冷卻 20 tick。 */
    private void microUnstick() {
        if (move.lengthSqr() < 0.04 || stationary || self.isUsingItem() || support.isHealing() || loot.opening() || self.isPassenger()
            || self.getPose() == Pose.SWIMMING || nav.forceYaw != null || overridesMovement()) {
            stillSince = -1;
            return;
        }
        if (stillSince < 0 || Math.hypot(self.getX() - stillAt.x, self.getZ() - stillAt.z) >= 0.15) {
            stillSince = now;
            stillAt = self.position();
            return;
        }
        if (now - stillSince < 10 || now < microCooldown || !self.onGround()) return;
        microCooldown = now + 20;
        stillSince = -1;
        Vec3 side = new Vec3(-move.z, 0, move.x).normalize().scale(self.getRandom().nextBoolean() ? 0.35 : -0.35);
        if (!self.level().noCollision(self, self.getBoundingBox().move(side))) side = side.scale(-1);
        self.move(MoverType.SELF, side);
        jump = true;
    }

    private void apply() {
        sectorWatch();
        if (nav.breaking != null) breakGlass(nav.breaking);
        if (nav.forceYaw != null) { // 翻爬要正對牆壁
            float yaw = nav.forceYaw;
            self.setYRot(yaw);
            self.setYHeadRot(yaw);
            self.setYBodyRot(yaw);
            hasLook = false;
        }
        // 樓梯上不做戰鬥橫移；找路走的方向再過一次邊緣防踩空
        if (move != nav.move && now >= escapeUntil && now >= settleUntil && self.onGround() && nav.stairFooting()) {
            move = Vec3.ZERO;
            jump = false;
        } else {
            move = nav.guardLedge(move, now);
        }
        float rate = TURN_RATE;
        if (nav.forceYaw == null && !hasLook && move.lengthSqr() > 0.01) {
            // 沒有要看的目標時，頭只平穩對齊前方的路徑（不跟著每 tick 的走位修正左右晃）
            double fx = move.x, fz = move.z;
            Vec3 ahead = move == nav.move ? nav.lookAhead() : null;
            if (ahead != null) {
                double ax = ahead.x - self.getX(), az = ahead.z - self.getZ();
                if (ax * ax + az * az > 1) {
                    fx = ax;
                    fz = az;
                }
            }
            float yaw = (float) (Mth.atan2(fz, fx) * Mth.RAD_TO_DEG) - 90f;
            if (Math.abs(Mth.wrapDegrees(yaw - self.getYRot())) < 4) yaw = self.getYRot();
            look(yaw, 0);
            rate = TRAVEL_TURN_RATE;
        }
        if (status.stunned) rate *= 0.25f;
        boolean twitchy = effects.oversensitive(); // 高敏手感好：轉很快而且一直甩過頭
        if (twitchy) rate *= 3;
        if (hasLook) {
            float yaw = Mth.approachDegrees(self.getYRot(), twitchy ? wantYaw + effects.overshoot(now) : wantYaw, rate);
            float pitch = Mth.approachDegrees(self.getXRot(), wantPitch, rate);
            self.setYRot(yaw);
            self.setXRot(pitch);
            self.setYHeadRot(yaw);
            self.setYBodyRot(yaw);
        }
        // 戒備中（交戰或遭冷槍）沒看著敵人時，每 1.5 秒左右擺頭掃側翼
        if (!sectorActive && senses.alerted() && (target == null || !target.visible) && !combatFocus) {
            self.setYHeadRot(self.getYRot() + ((now / 30) % 2 == 0 ? 45f : -45f));
        }
        float[] lock = effects.aimLock(); // 自瞄：鎖頭（移動方向照鎖定後的角度換算）
        if (lock != null) {
            self.setYRot(lock[0]);
            self.setXRot(lock[1]);
            self.setYHeadRot(lock[0]);
            self.setYBodyRot(lock[0]);
            if (!self.isUsingItem()) PgGunOps.aim(self, true);
        }
        float rad = self.getYRot() * Mth.DEG_TO_RAD;
        double sin = Mth.sin(rad), cos = Mth.cos(rad);
        // 戰術性蹲起也要過鎖定時間；通道需要的姿勢不受限
        boolean held = wantCrouch || wantStealthCrouch;
        if (held != crouching && !board.locked(AIBlackboard.Lock.CROUCH, now)) {
            crouching = held;
            board.lock(AIBlackboard.Lock.CROUCH, now);
        }
        // 露天移動中不該蹲的，立刻站起來（不等鎖定時間）；逃逸搶槍時強制站直衝刺
        boolean wanted = wantCrouch || wantStealthCrouch;
        if (crouching && !wanted && (runForced || (move.lengthSqr() > 0.01
            && self.level().canSeeSky(self.blockPosition().above())))) crouching = false;
        if (runForced) {
            crouching = false;
            sprint = true;
        }
        microUnstick();
        applyEvadeDive();
        // 閃避蹲起不受姿勢鎖定限制；逃逸、轉點時一律不蹲
        boolean crouch = (crouching && !runForced) || (wantCombatDodgeCrouch && !runForced) || (forceCrouch && !runForced)
            || combat.lowTossing() || nav.posture == AiPathfinder.Posture.CROUCH || peek.wantsCrouch();
        boolean prone = nav.posture == AiPathfinder.Posture.PRONE || wantProne || peek.wantsProne();
        if (!BattleRoyaleMode.get().isDowned(self.getUUID()) && prone != ProneManager.isProne(self.getUUID())) {
            ProneManager.toggle(self); // 跟玩家同一個趴下鍵（冷卻、頭頂空間檢查照舊）
        }
        boolean crawling = self.getPose() == Pose.SWIMMING;
        if (crawling) crouch = false;
        if (effects.keysInverted()) { // 你的鍵盤進水了：前後左右反過來、跳與蹲互換
            boolean swap = jump;
            jump = crouch;
            crouch = swap;
            move = move.scale(-1);
        }
        if (effects.sleepy()) { // GO TO SLEEP：只能潛行慢走
            jump = false;
            sprint = false;
            crouch = true;
        }
        self.setShiftKeyDown(crouch);
        // 使用物品、蹲下、趴下時跟玩家一樣變慢
        float slow = self.isUsingItem() ? 0.2f : crouch || crawling ? 0.3f : 1f;
        if (status.stunned) slow *= 0.4f;
        self.zza = (float) (move.x * -sin + move.z * cos) * slow;
        self.xxa = (float) (move.x * cos + move.z * sin) * slow;
        self.setSprinting(sprint && self.zza > 0.7f && !self.isUsingItem() && !crouch && !crawling && !nav.onStairs && !nav.walkOnly);
        // 門口、低天花板下一律不跳（會撞頭原地蹦）
        if (jump && nav.forceYaw == null && !nav.holeJumping(now) && nav.jumpForbidden(move)) jump = false;
        self.setJumping(jump);
        effects.afterInput();
    }

    // ── 圈與巡邏 ─────────────────────────────────────────────────────────────

    private boolean shouldMoveIn(Circle c) {
        double r = c.nextRadius();
        if (r < 0) return c.isOutside(self.getX(), self.getZ());
        double dx = self.getX() - c.nextX(), dz = self.getZ() - c.nextZ();
        double edge = c.completedStages() >= 2 ? 0.93 : 0.85;
        boolean outsideNext = dx * dx + dz * dz > (r * edge) * (r * edge);
        return outsideNext && (c.isShrinking() || c.secondsLeft() < 45);
    }

    /** 下一圈裡的目的地：前期往圈內集合（同隊同一側）；中後期貼著自己這一側的圈邊走，不穿過圈中心。 */
    private Vec3 zoneGoal(Circle c) {
        double r = Math.max(0, c.nextRadius());
        double angle = (TeamBlackboard.of(self.getUUID()).hashCode() & 0xFFFF) / 65535.0 * Math.PI * 2;
        double depth = 0.45;
        if (c.completedStages() >= 2 || mode() == SquadMode.SOLO) {
            double dx = self.getX() - c.nextX(), dz = self.getZ() - c.nextZ();
            if (dx * dx + dz * dz > 1) angle = Math.atan2(dz, dx);
            depth = 0.86;
        }
        // 目的地剛好在熱區：沿圈換一個角度
        TeamDangerZoneMap dangers = TeamBlackboard.of(self.getUUID()).dangers;
        for (double turn : new double[] { 0, 0.7, -0.7, 1.4, -1.4 }) {
            double x = c.nextX() + Math.cos(angle + turn) * r * depth, z = c.nextZ() + Math.sin(angle + turn) * r * depth;
            if (!dangers.inside(x, z, now)) return new Vec3(x, self.getY(), z);
        }
        return new Vec3(c.nextX() + Math.cos(angle) * r * depth, self.getY(), c.nextZ() + Math.sin(angle) * r * depth);
    }

    private void patrol(BattleRoyaleMode br, @Nullable Circle circle) {
        MapRegistry.BRMap map = br.getMap();
        if (map == null) return;
        if (wander != null && !zoneAllows(wander)) wander = null; // 縮圈後落到圈外：作廢
        if (wander == null || now > wanderUntil || nav.failed()) {
            List<BlockPos> near = new ArrayList<>();
            TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
            for (LootBuildings.Building b : LootBuildings.all()) { // 往還沒搜過的建築走（只知道建築，不知道箱子）
                BlockPos p = BlockPos.containing(b.center());
                if (squad.searched.contains(b.id) || board.banned(p, now) || !zoneAllows(b.center())) continue;
                double d = p.distSqr(self.blockPosition());
                if (d <= 20 * 20 || d >= 140 * 140) continue;
                BlockPos door = BlockPos.containing(b.entrance(self.level(), self.position()));
                if (!board.banned(door, now) && zoneAllows(Vec3.atBottomCenterOf(door))) near.add(door);
            }
            wander = near.isEmpty()
                ? new Vec3(circle != null ? circle.nextX() : map.centerX, self.getY(), circle != null ? circle.nextZ() : map.centerZ)
                : Vec3.atBottomCenterOf(near.get(self.getRandom().nextInt(near.size())));
            wanderFlat = near.isEmpty();
            if (wanderFlat && (board.banned(BlockPos.containing(wander), now) || !zoneAllows(wander))) {
                // 預設的圈中心走不到：改在自己附近挑一點
                double a = self.getRandom().nextDouble() * Math.PI * 2;
                wander = zoneClamp(self.position().add(Math.cos(a) * 16, 0, Math.sin(a) * 16));
            }
            wanderUntil = now + 600;
            nav.stop();
        }
        Vec3 goal = wander;
        if (wanderFlat) travelFlat(goal, 3);
        else travel(goal, 3);
        if (new Vec3(goal.x, self.getY(), goal.z).distanceToSqr(self.position()) < 16 && Math.abs(goal.y - self.getY()) < 4) wander = null;
    }

    // ── 登機與跳傘 ───────────────────────────────────────────────────────────

    /** 空中的目標落點；還沒選好（被航線尾端送下來）就由指揮官在附近挑一個。 */
    private Vec3 landing(BattleRoyaleMode br) {
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        if (squad.landing != null) return squad.landing;
        if (squad.follower(self.getUUID())) return self.position(); // 落點由指揮官決定
        Vec3 picked = AiLanding.pickAirborne(self);
        if (picked == null) return self.position();
        squad.landing = picked;
        return picked;
    }

    private void tickPlane(BattleRoyaleMode br) {
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        double remaining = br.planeRemaining();
        double speed = lastRemaining > remaining ? lastRemaining - remaining : 1.5; // 飛機每 tick 前進幾格
        lastRemaining = remaining;
        if (squad.landing == null) {
            // 飛到本隊的時段（時間表平均分散在航線上）就由指揮官選落點
            double progress = 1 - remaining / Math.max(1, br.planeLength());
            if (!squad.follower(self.getUUID()) && now >= squad.nextLandingPick
                && (progress >= DropSchedule.progress(TeamManager.get().teamKey(self.getUUID())) - 0.04 || remaining < 200)) {
                squad.nextLandingPick = now + 10;
                squad.landing = AiLanding.pickFromPlane(self);
            }
            return;
        }
        if (squad.dropTick < 0) {
            Vec3 from = br.planePosition(), dir = br.planeDirection();
            double along = (squad.landing.x - from.x) * dir.x + (squad.landing.z - from.z) * dir.z;
            // 飛到航線上離落點最近的位置（正要開始遠離）才跳；各隊之間錯開
            if (along > speed * 1.5 && remaining > 60) return;
            if (!GlobalSquadDropRegistry.mayJump(now, AiConfig.dropSpacing()) && remaining > 60) return;
            squad.dropTick = now;
            GlobalSquadDropRegistry.jumped(now);
        }
        if (jumpAt < 0) jumpAt = squad.dropTick + self.getRandom().nextInt(8); // 隊友前後幾乎同時跳
        if (now >= jumpAt) br.onSkydiveKey(self);
    }

    private void tickDrop(BattleRoyaleMode br) {
        Vec3 aim;
        if (hasLanded) {
            aim = self.position();
        } else {
            List<AiPlayer> mates = TeamBlackboard.mates(self);
            aim = landing(br);
            Vec3 mine = self.getY() - aim.y < 90 ? AiLanding.memberSpot(self) : null; // 低空：各降各的屋頂
            if (mine != null) {
                aim = mine;
            } else {
                double a = Math.max(0, mates.indexOf(self)) * Math.PI / 2;
                aim = aim.add(Math.cos(a) * 9, 0, Math.sin(a) * 9);
            }
        }
        double dx = aim.x - self.getX(), dz = aim.z - self.getZ();
        double h = Math.sqrt(dx * dx + dz * dz);
        boolean chute = br.isChuteOpen(self.getUUID());
        double above = self.getY() - aim.y;
        double dive = AiConfig.dropDiveDistance();
        boolean diving = !hasLanded && h <= dive;
        // 進到落點上方：收傘快速俯衝（跟玩家按空白鍵一樣；跳傘中不吃摔落傷害）
        if (diving && chute && above > 6) br.onSkydiveKey(self);
        // 遠處全速滑翔；近處快速下降
        double speed = h > dive ? (chute ? 0.45 : 1.1) : Math.min(chute ? 0.45 : 1.1, h / 6);
        double vy = chute ? -0.32 : diving ? -1.2 : -0.45;
        if (!hasLanded && h > 3 && above < h * 0.7) vy = Math.max(vy, -0.14); // 高度不夠：放平滑過去，別落在牆外
        float yaw = self.getYRot();
        if (h > 0.3) yaw = Mth.approachDegrees(yaw, (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90f, 15);
        self.setYRot(yaw);
        self.setYHeadRot(yaw);
        self.setYBodyRot(yaw);
        // 遠處照機頭方向滑，接近後直接對準落點
        Vec3 heading = h > 8 ? Vec3.directionFromRotation(0, yaw) : new Vec3(dx / Math.max(h, 0.01), 0, dz / Math.max(h, 0.01));
        dropVelocity = h < 0.2 ? new Vec3(0, vy, 0) : new Vec3(heading.x * speed, vy, heading.z * speed);
        self.zza = h > 0.5 ? 1 : 0; // 持續推進
        self.xxa = 0;
        self.setJumping(false);
    }

    /** 物理跑完後：翻爬照軌跡移動；跳傘中用自己算的速度覆蓋這 tick 的移動。 */
    void afterPhysics(Vec3 before) {
        if (nav.climbEnd != null) {
            Vec3 at = WallClimb.serverClimbPos(self);
            boolean finished = at == null;
            if (finished && self.position().distanceToSqr(nav.climbEnd) < 4
                && !BattleRoyaleMode.get().isDowned(self.getUUID())) at = nav.climbEnd; // 最後一步站上平台
            if (at != null) {
                self.setPos(at.x, at.y, at.z);
                self.setDeltaMovement(Vec3.ZERO);
                self.fallDistance = 0;
            }
            if (finished) {
                self.setOnGround(true);
                nav.climbEnd = null;
                // 翻上去之後往屋內再踩一段，才恢復戰鬥走位
                settleDir = Vec3.directionFromRotation(0, self.getYRot());
                settleFrom = self.position();
                settleUntil = self.level().getServer().getTickCount() + 20;
            }
            return;
        }
        if (dropVelocity == null || !BattleRoyaleMode.get().isAirborne(self.getUUID())) return;
        self.setPos(before.x, before.y, before.z);
        self.move(MoverType.SELF, dropVelocity);
        self.setDeltaMovement(Vec3.ZERO);
        self.fallDistance = 0;
    }
}
