package com.provinggrounds.modes.br.ai;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.compat.TaczBot;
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

/**
 * 檔案: AiBrain.java
 * 目的: 一位 AI 的行為循環。每 tick 決定要看哪裡、往哪走、做什麼，再轉成跟玩家一樣的「按鍵輸入」。
 *   優先順序：跳傘 → 倒地 → 聽到投擲聲規避 → 治療中 → 圈外趕路 → 開局速發育 → 拉扯／撤離 → 治療 → 救隊友 →
 *             交戰／追擊 → 受擊警戒 → 爆破脫困／救援 → 進圈（中後期沿圈邊）→ 聽聲反應 → 勸架 → 復活牌與祭壇 →
 *             舔包警戒 → 搜刮 → 搶制高點（裝備齊全後）→ 巡邏。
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
    private long nextLandingCheck;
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
    private long lastSwitch = -SWITCH_COOLDOWN, grantedTick = -1;
    private Prio granted = Prio.TRAVEL;
    @Nullable private Vec3 wander;
    private boolean wanderFlat;
    private static final float TURN_RATE = 40f, TRAVEL_TURN_RATE = 18f;
    /** 這 tick 戰術性蹲下（閃子彈、掩體後換彈）。 */
    boolean wantCrouch;
    private long wanderUntil;

    AiBrain(AiPlayer self) {
        this.self = self;
        this.senses = new AiSenses(self);
        this.nav = new AiNavigator(self);
        this.combat = new AiCombat(this);
        this.support = new AiSupport(this);
        this.loot = new AiLoot(this);
        this.highGround = new AiHighGround(this);
        this.breach = new AiBreach(this);
        this.hearing = new AiHearing(this);
        this.kite = new AiKite(this);
        this.thirdParty = new AiThirdParty(this);
    }

    /** 落地後 15 秒內、還沒湊齊槍、防具和藥：專心發育。 */
    boolean rushing() {
        if (!hasLanded || now - landedAt > 300) return false;
        return combat.bestGunSlot(20) < 0 || self.getArmorValue() == 0 || AiItems.countMedical(self) == 0;
    }

    /** 跳傘或翻爬中（移動由這裡接管，不算摔落傷害）。 */
    boolean overridesMovement() { return dropVelocity != null || nav.climbEnd != null; }

    void tick() {
        now = self.server.getTickCount();
        hasLook = false;
        move = Vec3.ZERO;
        jump = false;
        sprint = false;
        dropVelocity = null;
        wantCrouch = false;
        nav.resetOutputs();
        focus = null;
        combatFocus = false;
        state = "待命";
        BattleRoyaleMode br = BattleRoyaleMode.get();
        if (!br.isInPlay() || !br.isAliveParticipant(self.getUUID()) || self.isSpectator()) {
            senses.clear();
            apply();
            return;
        }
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
            state = "倒地求生";
            support.tickDowned();
            apply();
            return;
        }
        if (!hasLanded) {
            hasLanded = true;
            landedAt = now;
        }
        if (WallClimb.isClimbing(self)) { // 翻爬中雙手騰不出來
            self.zza = 0;
            self.xxa = 0;
            self.setJumping(false);
            state = "翻爬中";
            return;
        }
        nav.watchFall(now);
        senses.update(now);
        nav.allowEscape = senses.contacts.values().stream().noneMatch(c -> c.visible);
        if ((now + self.getId()) % 10 == 0) {
            AiSquad squad = AiSquad.of(self.getUUID());
            for (AiSenses.Contact c : senses.contacts.values()) if (c.visible && !c.shared) squad.report(self, c);
            squad.receive(self, senses.contacts, now);
        }
        think(br);
        apply();
    }

    private void think(BattleRoyaleMode br) {
        if (support.tickReviveLock()) { state = "扶起隊友"; return; } // 扶人中：原地不動、不轉向、不做別的事
        if (combat.tickThrow()) { state = "投擲中"; return; }
        if (breach.tickRetreat()) { state = "炸牆脫困"; return; }
        if (hearing.tickEvade()) { loot.interrupt(); state = "規避投擲物"; return; }
        AiSenses.Contact target = combat.chooseTarget();
        if (target != null) {
            focus = target.predicted(now).add(target.aim);
            combatFocus = true;
            if (target.visible) AiSquad.of(self.getUUID()).lastCombat = now;
        }
        if (support.tickHealing(target)) {
            state = circleOutside(br) ? "毒圈打藥" : "撤退補血";
            return;
        }

        Circle circle = br.circle();
        boolean outside = circle != null && circle.started() && circle.isOutside(self.getX(), self.getZ());
        if (outside && (target == null || !target.visible)) {
            loot.interrupt();
            support.zoneSpecials();
            if (support.startZoneHealing(circle, target)) { state = "毒圈打藥"; return; }
            if (breach.tickEscape(circle)) { state = "炸牆脫困"; return; }
            state = "切刀跑圈";
            travelFlat(zoneGoal(circle), 3);
            return;
        }
        boolean rushing = rushing();
        if (rushing && (target == null || !target.visible
            || (combat.bestGunSlot(20) < 0 && target.predicted(now).distanceToSqr(self.position()) > 16))) {
            if (loot.tick(false)) { state = "速發育"; return; }
        }
        if (kite.tick(target)) { loot.interrupt(); state = kite.describe(); return; }
        if (support.startHealing(target)) { loot.interrupt(); state = "撤退補血"; return; }
        if (support.tickRevive(target)) { loot.interrupt(); state = "扶起隊友"; return; }
        // 勸架等時機中：遠處的敵人先不開槍（被打或敵人靠近就照常交戰）
        boolean waiting = target != null && thirdParty.holding() && senses.hits.isEmpty()
            && target.predicted(now).distanceToSqr(self.position()) > 20 * 20;
        if (target != null && !waiting && combat.engage(target)) { loot.interrupt(); state = combat.describe(target); return; }
        focus = null;
        combatFocus = false;
        TaczBot.aim(self, false);
        if (senses.alert != null && now - senses.alert.tick() < 80) {
            loot.interrupt();
            combat.investigateAlert(senses.alert);
            state = "受擊警戒";
            return;
        }
        if (breach.tickEscape(circle)) { loot.interrupt(); state = "炸牆脫困"; return; }
        if (breach.tickRescue()) { loot.interrupt(); state = "爆破救援"; return; }
        if (circle != null && shouldMoveIn(circle)) {
            loot.interrupt();
            state = "切刀跑圈";
            travelFlat(zoneGoal(circle), 4);
            return;
        }
        if (!rushing) {
            String heard = hearing.react();
            if (heard != null) { loot.interrupt(); state = heard; return; }
            if (thirdParty.tickFight()) { loot.interrupt(); state = "勸架"; return; }
        }
        if (support.tickCards()) { loot.interrupt(); state = "復活隊友"; return; }
        support.idle(target);
        if (thirdParty.tickGuard()) { state = "舔包警戒"; return; }
        boolean geared = highGround.geared();
        if (loot.tick(geared)) {
            if (loot.groundTarget() != null) {
                state = "拾取掉落物";
                focus = loot.groundTarget().position();
            } else if (loot.target() != null) {
                state = "搜刮箱子";
                focus = Vec3.atCenterOf(loot.target());
            } else {
                state = "運送物資";
            }
            return;
        }
        Vec3 squadAlert = AiSquad.of(self.getUUID()).alertFor(self, now);
        if (squadAlert != null) {
            state = "支援隊友";
            travelFlat(squadAlert, 4);
            return;
        }
        if (geared && highGround.tick(circle)) { state = "搶佔制高點"; return; }
        state = "巡邏";
        patrol(br, circle);
    }

    // ── 管理員監控 ───────────────────────────────────────────────────────────

    AiDebugPacket.Entry debugEntry() {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        String team = TeamManager.get().getTeamOrSolo(self.getUUID()).displayName;
        String line1 = "[" + team + " #" + br.teamNumber(self.getUUID()) + "] " + state;
        String line2 = String.format("血量 %.0f/%.0f　護甲 %d", self.getHealth(), self.getMaxHealth(), self.getArmorValue());
        String line3 = "無目標";
        if (focus != null) {
            line3 = String.format("%s　%.0f 格", combatFocus ? "敵人" : loot.groundTarget() != null ? "掉落物" : "箱子",
                focus.distanceTo(self.position()));
        } else if (nav.goal() != null) {
            line3 = String.format("前往 %.0f, %.0f, %.0f（%.0f 格）", nav.goal().x, nav.goal().y, nav.goal().z,
                nav.goal().distanceTo(self.position()));
        }
        boolean stuck = nav.stuckCount() >= 3 || nav.trappedFor(now) > 0;
        return new AiDebugPacket.Entry(self.getId(), self.position(), line1, line2, line3, nav.remainingPath(),
            focus == null ? 0 : combatFocus ? 1 : 2, focus == null ? Vec3.ZERO : focus, stuck);
    }

    List<String> debugDetails() {
        AiDebugPacket.Entry e = debugEntry();
        AiSquad squad = AiSquad.of(self.getUUID());
        StringBuilder bag = new StringBuilder();
        for (int i = 0; i < 36; i++) {
            ItemStack s = self.getInventory().getItem(i);
            if (!s.isEmpty()) bag.append(i + 1).append(':').append(s.getHoverName().getString()).append('×').append(s.getCount()).append("　");
        }
        return List.of(e.line1(), e.line2(), e.line3(),
            "路線剩餘節點：" + e.path().size() + "　卡點次數：" + nav.stuckCount() + "　距上次卡點檢查：" + nav.stuckTimer(now) + " tick",
            "受困時間：" + nav.trappedFor(now) + " tick　裝備齊全：" + (highGround.geared() ? "是" : "否"),
            "敵人情報：" + senses.contacts.size() + " 筆　聽到的聲音：" + hearing.count() + " 筆　隊伍共享箱子：" + squad.tips.size()
                + "　代拿／待撿物品：" + loot.sharedItems(),
            "醫療品：" + AiItems.countMedical(self) + "　投擲物：" + AiItems.countThrowables(self)
                + "　背包等級：" + Backpack.level(self),
            "物品：" + bag);
    }

    private boolean circleOutside(BattleRoyaleMode br) {
        Circle c = br.circle();
        return c != null && c.started() && c.isOutside(self.getX(), self.getZ());
    }

    void onHurt(DamageSource source) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        if (!br.isInPlay() || !br.isAliveParticipant(self.getUUID())) return;
        long t = self.server.getTickCount();
        if (br.reviveTargetOf(self.getUUID()) != null) { // 扶人時受傷：中斷救援、先應戰
            br.interruptProgress(self);
            support.delayRevive(t + 40);
        }
        AiSenses.Alert before = senses.alert;
        senses.onHurt(source, t);
        if (senses.alert != null && senses.alert != before) {
            AiSquad.of(self.getUUID()).alert(self, self.position().add(senses.alert.dir().scale(16)), t);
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
        boolean arrived = nav.moveTo(goal, near, anyHeight, now);
        move = nav.move;
        jump = nav.jump;
        sprint = true;
        return arrived;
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
        boolean calm = senses.alert == null && senses.contacts.values().stream().noneMatch(c -> now - c.seenTick < 100);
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
        self.setYRot(wantYaw);
        self.setXRot(wantPitch);
        self.setYHeadRot(wantYaw);
        self.setYBodyRot(wantYaw);
    }

    /** 下樓梯時貼著斜坡走（上樓時不做，避免被往下拉）。 */
    void stickToStairs(boolean wasOnGround) {
        if (!nav.descending || !wasOnGround || self.onGround() || jump || self.getDeltaMovement().y > 0.01) return;
        if (self.serverLevel().noCollision(self, self.getBoundingBox().move(0, -0.62, 0))) return;
        self.move(MoverType.SELF, new Vec3(0, -0.62, 0));
        self.setOnGround(true);
    }

    /** 手持欄位的優先級（後面的比較高）：跑圖 → 打玻璃 → 交戰 → 使用醫療品／投擲物。 */
    enum Prio { TRAVEL, GLASS, COMBAT, USE }

    /** 一般情況兩次切換之間至少隔 1 秒。 */
    private static final int SWITCH_COOLDOWN = 20;

    /**
     * 全部子系統唯一的切換手持格子入口（仲裁器）。切到槍會照玩家流程拔槍。回傳現在手上是不是那一格。
     *   同一 tick 低優先級不能蓋掉高優先級；切換後 1 秒內不再切換，
     *   只有「使用醫療品／投擲物」或「突然要開火但手上不是槍」可以打破冷卻。
     */
    boolean select(int slot, Prio prio) {
        Inventory inv = self.getInventory();
        if (grantedTick != now) {
            grantedTick = now;
            granted = prio;
        } else if (prio.compareTo(granted) < 0) {
            return inv.selected == slot;
        } else {
            granted = prio;
        }
        if (inv.selected == slot) return true;
        if (prio.compareTo(Prio.GLASS) < 0 && now < glassUntil) return false; // 打玻璃中
        if (self.isUsingItem() && prio != Prio.USE) return false; // 吃藥、投擲中不能被切走
        boolean urgent = prio == Prio.USE || (prio == Prio.COMBAT && !AiItems.isGun(inv.getSelected()));
        if (!urgent && now - lastSwitch < SWITCH_COOLDOWN) return false;
        self.stopUsingItem();
        TaczBot.aim(self, false);
        inv.selected = slot;
        lastSwitch = now;
        if (AiItems.isGun(inv.getItem(slot))) TaczBot.draw(self);
        return true;
    }

    /** 拿近戰武器打破擋路的玻璃（跟玩家用刀打玻璃同一個判定）。 */
    private void breakGlass(BlockPos pos) {
        glassUntil = now + 10;
        if (self.getInventory().selected != HotbarRules.PISTOL) {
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
            self.swing(InteractionHand.MAIN_HAND, true);
            MeleeGlassPacket.tryBreakGlassAtAim(self);
        }
    }

    private void apply() {
        if (nav.breaking != null) breakGlass(nav.breaking);
        if (nav.forceYaw != null) { // 翻爬要正對牆壁
            float yaw = nav.forceYaw;
            self.setYRot(yaw);
            self.setYHeadRot(yaw);
            self.setYBodyRot(yaw);
            hasLook = false;
        }
        // 樓梯上不做戰鬥橫移；找路走的方向再過一次邊緣防踩空
        if (move != nav.move && self.onGround() && nav.stairFooting()) {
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
        if (hasLook) {
            float yaw = Mth.approachDegrees(self.getYRot(), wantYaw, rate);
            float pitch = Mth.approachDegrees(self.getXRot(), wantPitch, rate);
            self.setYRot(yaw);
            self.setXRot(pitch);
            self.setYHeadRot(yaw);
            self.setYBodyRot(yaw);
        }
        float rad = self.getYRot() * Mth.DEG_TO_RAD;
        double sin = Mth.sin(rad), cos = Mth.cos(rad);
        boolean crouch = wantCrouch || nav.posture == AiPathfinder.Posture.CROUCH;
        boolean prone = nav.posture == AiPathfinder.Posture.PRONE;
        if (!BattleRoyaleMode.get().isDowned(self.getUUID()) && prone != ProneManager.isProne(self.getUUID())) {
            ProneManager.toggle(self); // 跟玩家同一個趴下鍵（冷卻、頭頂空間檢查照舊）
        }
        boolean crawling = self.getPose() == Pose.SWIMMING;
        if (crawling) crouch = false;
        self.setShiftKeyDown(crouch);
        // 使用物品、蹲下、趴下時跟玩家一樣變慢
        float slow = self.isUsingItem() ? 0.2f : crouch || crawling ? 0.3f : 1f;
        self.zza = (float) (move.x * -sin + move.z * cos) * slow;
        self.xxa = (float) (move.x * cos + move.z * sin) * slow;
        self.setSprinting(sprint && self.zza > 0.7f && !self.isUsingItem() && !crouch && !crawling && !nav.onStairs && !nav.walkOnly);
        // 門口、低天花板下一律不跳（會撞頭原地蹦）
        if (jump && nav.forceYaw == null && nav.jumpForbidden(move)) jump = false;
        self.setJumping(jump);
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
        double angle = (AiSquad.of(self.getUUID()).hashCode() & 0xFFFF) / 65535.0 * Math.PI * 2;
        double depth = 0.45;
        if (c.completedStages() >= 2) {
            double dx = self.getX() - c.nextX(), dz = self.getZ() - c.nextZ();
            if (dx * dx + dz * dz > 1) angle = Math.atan2(dz, dx);
            depth = 0.86;
        }
        return new Vec3(c.nextX() + Math.cos(angle) * r * depth, self.getY(), c.nextZ() + Math.sin(angle) * r * depth);
    }

    private void patrol(BattleRoyaleMode br, @Nullable Circle circle) {
        MapRegistry.BRMap map = br.getMap();
        if (map == null) return;
        if (wander == null || now > wanderUntil || nav.failed()) {
            List<BlockPos> near = new ArrayList<>();
            for (BlockPos p : map.lootPoints) {
                if (circle != null && circle.isOutside(p.getX(), p.getZ())) continue;
                double d = p.distSqr(self.blockPosition());
                if (d > 20 * 20 && d < 140 * 140) near.add(p);
            }
            wander = near.isEmpty()
                ? new Vec3(circle != null ? circle.nextX() : map.centerX, self.getY(), circle != null ? circle.nextZ() : map.centerZ)
                : Vec3.atBottomCenterOf(near.get(self.getRandom().nextInt(near.size())));
            wanderFlat = near.isEmpty();
            wanderUntil = now + 600;
            nav.stop();
        }
        Vec3 goal = wander;
        if (wanderFlat) travelFlat(goal, 3);
        else travel(goal, 3);
        if (new Vec3(goal.x, self.getY(), goal.z).distanceToSqr(self.position()) < 16 && Math.abs(goal.y - self.getY()) < 4) wander = null;
    }

    // ── 登機與跳傘 ───────────────────────────────────────────────────────────

    private Vec3 landing(BattleRoyaleMode br) {
        AiSquad squad = AiSquad.of(self.getUUID());
        if (squad.landing != null) return squad.landing;
        Vec3 picked = AiLanding.pick(self);
        if (picked == null) return self.position();
        squad.landing = picked;
        return picked;
    }

    /** 原定落點上空出現兩隊以上的降落傘：換一個（隊上第一位負責看）。 */
    private void avoidCrowd(Vec3 target) {
        if (now < nextLandingCheck || AiSquad.mates(self).indexOf(self) != 0) return;
        nextLandingCheck = now + 20;
        if (AiLanding.enemyTeams(self, target) < 2) return;
        Vec3 other = AiLanding.pick(self);
        if (other != null && AiLanding.enemyTeams(self, other) < 2) AiSquad.of(self.getUUID()).landing = other;
    }

    private void tickPlane(BattleRoyaleMode br) {
        Vec3 target = landing(br);
        avoidCrowd(target);
        Vec3 from = br.planePosition(), dir = br.planeDirection();
        double along = (target.x - from.x) * dir.x + (target.z - from.z) * dir.z;
        if (along > 25 && br.planeRemaining() > 15) {
            jumpAt = -1;
            return;
        }
        if (jumpAt < 0) jumpAt = now + self.getRandom().nextInt(10); // 隊友前後幾乎同時跳
        if (now >= jumpAt) br.onSkydiveKey(self);
    }

    private void tickDrop(BattleRoyaleMode br) {
        Vec3 target = hasLanded ? self.position() : landing(br);
        List<AiPlayer> mates = AiSquad.mates(self);
        double a = Math.max(0, mates.indexOf(self)) * Math.PI / 2;
        double spread = hasLanded ? 0 : 3; // 同隊落點稍微散開
        double dx = target.x + Math.cos(a) * spread - self.getX(), dz = target.z + Math.sin(a) * spread - self.getZ();
        double h = Math.sqrt(dx * dx + dz * dz);
        boolean chute = br.isChuteOpen(self.getUUID());
        if (!hasLanded && !chute && h > 30) avoidCrowd(target);
        double speed = Math.min(chute ? 0.35 : 1.1, h / (chute ? 10 : 6));
        double vy = chute ? -0.32 : (h < 25 ? -1.0 : -0.45);
        dropVelocity = h < 0.2 ? new Vec3(0, vy, 0) : new Vec3(dx / h * speed, vy, dz / h * speed);
        float yaw = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90f;
        self.setYRot(yaw);
        self.setYHeadRot(yaw);
        self.setYBodyRot(yaw);
        self.zza = 0;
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
