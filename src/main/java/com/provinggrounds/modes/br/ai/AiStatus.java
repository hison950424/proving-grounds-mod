package com.provinggrounds.modes.br.ai;

import com.provinggrounds.compat.TaczBot;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.special.SpecialRegistry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;

/**
 * 檔案: AiStatus.java
 * 目的: AI 身上的負面狀態與應急反應。
 *   致盲（閃光彈、失明）：看不見任何人；縮回 5 格內的掩體蹲下，六成機率朝記得的方向丟煙或手榴彈，並盲射壓制。
 *   耳鳴：聽不到聲音。震盪暈眩／反胃：打斷讀條與開箱、轉身變慢、移動變慢、準心晃。
 *   毒氣、燃燒、著火：把腳下當危險點橫向脫離，邊撤邊還擊。
 */
final class AiStatus {

    private final AiBrain brain;
    private final AiPlayer self;
    boolean blind, deaf, stunned, hazard;
    // 致盲應急
    private boolean panicking;
    @Nullable private Vec3 memory, cover;
    private long nextBlindShot;
    // 脫離危險區
    @Nullable private Vec3 danger, exit;
    private long escapeUntil;

    AiStatus(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    private boolean has(String namespace, String path) {
        MobEffect e = ForgeRegistries.MOB_EFFECTS.getValue(new ResourceLocation(namespace, path));
        return e != null && self.hasEffect(e);
    }

    void update() {
        blind = self.hasEffect(MobEffects.BLINDNESS) || has("lrtactical", "blind") || self.hasEffect(SpecialRegistry.FLASH_BLIND.get());
        deaf = has("lrtactical", "deafened") || self.hasEffect(SpecialRegistry.TINNITUS.get());
        stunned = self.hasEffect(MobEffects.CONFUSION) || self.hasEffect(SpecialRegistry.CONCUSSION.get());
        hazard = self.isOnFire() || self.hasEffect(SpecialRegistry.GASSED.get()) || self.hasEffect(MobEffects.POISON)
            || self.hasEffect(MobEffects.WITHER) || has("lrtactical", "burned")
            || com.provinggrounds.special.AssaultSpecials.inDragonFire(self, 0.5)
            || com.provinggrounds.item.IncendiaryZones.inside(self, 0.5)
            || com.provinggrounds.modes.br.MapHazards.inToxicWater(self); // 焦土廢城的毒水
    }

    String labels() {
        return (blind ? " [致盲中]" : "") + (deaf ? " [耳鳴]" : "") + (stunned ? " [震盪受控]" : "") + (hazard ? " [毒火中]" : "");
    }

    /** 手上正在做的事全部中斷。 */
    private void interrupt() {
        AiMatch.interruptProgress(self);
        brain.support.abortHealing();
        brain.loot.interrupt();
        brain.board.altar = null;
        brain.nav.stop();
    }

    private boolean wasStunned;

    /** 剛被震暈：打斷讀條與開箱。 */
    void checkStun() {
        if (stunned && !wasStunned) interrupt();
        wasStunned = stunned;
    }

    /** 致盲中的驚慌反應。回傳 false = 沒被致盲（或正在丟東西，交給投擲流程）。 */
    boolean tickBlind() {
        if (!blind) {
            panicking = false;
            return false;
        }
        if (!panicking) { // 剛中閃：記住最後的威脅方向
            panicking = true;
            AiSenses.Contact latest = null;
            for (AiSenses.Contact c : brain.senses.contacts.values()) {
                if (brain.now - c.seenTick < 120 && (latest == null || c.seenTick > latest.seenTick)) latest = c;
            }
            memory = latest != null ? latest.pos.add(0, 1.0, 0)
                : brain.senses.alert != null ? self.position().add(brain.senses.alert.dir().scale(14)).add(0, 1.0, 0) : null;
            interrupt();
            cover = null;
            if (memory != null) {
                Vec3 spot = brain.support.findCoverNow(memory);
                if (spot != null && spot.distanceToSqr(self.position()) < 5 * 5) cover = spot;
                if (self.getRandom().nextFloat() < 0.6f && !brain.combat.throwSmoke(self.position())) brain.combat.throwBreach(memory);
            } else if (self.getRandom().nextFloat() < 0.6f) {
                brain.combat.throwSmoke(self.position()); // 方向不明：丟腳下
            }
            for (AiSenses.Contact c : brain.senses.contacts.values()) c.visible = false;
        }
        if (brain.combat.throwing()) return false;
        brain.state = "致盲應急";
        brain.wantCrouch = true;
        if (cover != null && cover.distanceToSqr(self.position()) > 0.8) brain.walkTo(cover, 0.5);
        else brain.holdStill();
        brain.sprint = false;
        if (memory != null && brain.now >= nextBlindShot) { // 盲射：散得很開
            Vec3 point = memory.add((self.getRandom().nextDouble() - 0.5) * 6, (self.getRandom().nextDouble() - 0.5) * 2,
                (self.getRandom().nextDouble() - 0.5) * 6);
            brain.combat.fireAtPoint(point);
            if (self.getRandom().nextInt(6) == 0) nextBlindShot = brain.now + 12;
        }
        if (TaczBot.loaded(self.getMainHandItem()) == 0 && AiItems.isGun(self.getMainHandItem())) TaczBot.reload(self);
        return true;
    }

    /** 站在毒氣或火裡：往旁邊撤出去，看得到敵人就邊撤邊打。 */
    boolean tickHazard(@Nullable AiSenses.Contact target) {
        long now = brain.now;
        if (hazard && danger == null) {
            danger = self.position();
            exit = null;
            escapeUntil = now + 80;
            brain.nav.avoid(danger, now + 200);
        }
        if (danger == null) return false;
        if (now > escapeUntil || (!hazard && self.position().distanceToSqr(danger) > 5 * 5)) {
            danger = null;
            return false;
        }
        if (exit == null || self.position().distanceToSqr(exit) < 1.5 || brain.nav.failed()) {
            Vec3 away = self.position().subtract(danger).multiply(1, 0, 1);
            double base = away.lengthSqr() < 0.04 ? self.getRandom().nextDouble() * Math.PI * 2 : Math.atan2(away.z, away.x);
            for (double turn : new double[] { 0, 0.8, -0.8, 1.6, -1.6, 2.4, -2.4, Math.PI }) {
                Vec3 at = danger.add(Math.cos(base + turn) * 8, 0, Math.sin(base + turn) * 8);
                var p = AiNavigator.standPos(self.serverLevel(), at.x, self.getY(), at.z);
                if (p != null && brain.zoneSafe(Vec3.atBottomCenterOf(p))) {
                    exit = Vec3.atBottomCenterOf(p);
                    break;
                }
            }
            brain.nav.stop();
        }
        if (exit != null) brain.walkTo(exit, 1.0);
        if (target != null && target.visible) {
            brain.combat.suppress(target);
            brain.sprint = false;
        }
        brain.state = "脫離毒火區";
        return true;
    }

    @Nullable private Vec3 liftExit;
    private int trappedTicks;

    /** 電梯平台正往自己頭上降：走出井道。回傳 true = 這 tick 在處理。 */
    boolean tickLift() {
        var level = self.serverLevel();
        var inside = com.provinggrounds.lift.Lifts.enclosing(self);
        if (inside == null) trappedTicks = 0;
        if (inside != null && brain.elevator.active()) {
            liftExit = null; // 正在搭電梯（AiLift 自己處理進出）：不要趕人
            trappedTicks = 0;
        } else if (inside != null && inside.moving()) {
            liftExit = null; // 平台還在動：先照常行動
            trappedTicks = 0;
        } else if (inside != null) { // 人在封閉的井道裡（被擊退、傳送進來）：開門直走出去
            Vec3 out = com.provinggrounds.lift.Lifts.letOut(inside, self);
            if (out == null && ++trappedTicks > 200) { // 平台停在兩層之間（被擋住）又沒有門可開：送到最近一層的門外，不能永遠關在裡面
                Vec3 rescue = com.provinggrounds.lift.Lifts.aiRescue(inside, self);
                trappedTicks = 0;
                if (rescue != null) self.teleportTo(rescue.x, rescue.y, rescue.z);
            }
            if (out != null) {
                trappedTicks = 0;
                Vec3 d = out.subtract(self.position());
                brain.nav.stop();
                brain.move = new Vec3(d.x, 0, d.z).normalize();
                brain.jump = false;
                brain.sprint = false;
                brain.state = "走出電梯";
                return true;
            }
        }
        if (!com.provinggrounds.lift.Lifts.descendingOnto(self)) {
            liftExit = null;
            return false;
        }
        if (liftExit == null || brain.nav.failed()) {
            liftExit = null;
            double best = Double.MAX_VALUE;
            for (int dx = -5; dx <= 5; dx++) for (int dz = -5; dz <= 5; dz++) {
                var p = AiNavigator.standPos(level, self.getX() + dx, self.getY(), self.getZ() + dz);
                if (p == null || Math.abs(p.getY() - self.getY()) > 1.2 || com.provinggrounds.lift.Lifts.inShaft(level, p)) continue;
                Vec3 at = Vec3.atBottomCenterOf(p);
                double d = at.distanceToSqr(self.position());
                if (d < best && level.clip(new net.minecraft.world.level.ClipContext(self.position().add(0, 0.6, 0), at.add(0, 0.6, 0),
                    net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, self)).getType() == net.minecraft.world.phys.HitResult.Type.MISS) {
                    best = d;
                    liftExit = at;
                }
            }
        }
        if (liftExit == null) return false;
        brain.walkTo(liftExit, 0.5);
        brain.state = "讓開電梯";
        return true;
    }

    @Nullable private Vec3 shelter;
    private long nextShelterSearch;

    /**
     * 地圖酸雨或暴風雪的預警期間（還沒開始下）：平靜時先走到屋頂下等。弱的 AI 不理預警，開始下了才找。
     * 躲好的位置沿用 {@link #tickShelter} 的 shelter，所以開始下雨後會接著待在原地。回傳 true = 這 tick 在處理。
     */
    boolean tickForecast() {
        if (!com.provinggrounds.modes.br.MapHazards.weatherIncoming()
            || AiDifficultyResolver.getEffectiveTier(self) == AiDifficultyResolver.Tier.WEAK || !brain.zoneSafe(self.position())) return false;
        boolean open = exposed(self.serverLevel(), self.blockPosition().above(), false, true);
        if (brain.loot.busy()) return false; // 手邊正在開箱：搜完再說
        if (!open) {
            if (shelter == null) return false; // 本來就在屋裡：照常行動，走到外面才會折回來找屋頂
            brain.holdStill();
            brain.state = "等天氣過去";
            return true;
        }
        if (brain.now >= nextShelterSearch && (shelter == null || brain.nav.failed() || self.position().distanceToSqr(shelter) < 1.5)) {
            nextShelterSearch = brain.now + 20;
            shelter = findRoof(false, true);
            brain.nav.stop();
        }
        if (shelter == null) return false; // 附近沒有屋頂：照常行動，邊走邊找
        brain.walkTo(shelter, 0.5);
        brain.state = "提早避雨";
        return true;
    }

    /** 硫酸雨：淋得到雨就找最近的屋頂；躲好之後沒看到敵人就待著。回傳 true = 這 tick 在處理。 */
    boolean tickShelter(@Nullable AiSenses.Contact target) {
        boolean zone = com.provinggrounds.special.AssaultSpecials.inAcidZone(self);
        boolean mapRain = com.provinggrounds.modes.br.MapHazards.harmfulWeather(); // 腐蝕之地的酸雨、極光要塞的暴風雪（整張圖）
        if (!zone && !mapRain) {
            if (!com.provinggrounds.modes.br.MapHazards.weatherIncoming()) shelter = null; // 預警期間先找好的位置留著
            return false;
        }
        // 只有地圖酸雨、人在圈外：先跑圈（圈外傷害比酸雨大，不要躲在雨棚下等死）
        if (!zone && !brain.zoneSafe(self.position())) {
            shelter = null;
            return false;
        }
        boolean seen = target != null && target.visible;
        if (!exposed(self.serverLevel(), self.blockPosition().above(), zone, mapRain)) {
            if (shelter == null || seen || brain.support.isHealing()) return false; // 本來就在屋裡，或要應戰、要打藥：照常行動
            brain.holdStill();
            brain.state = "躲酸雨";
            return true;
        }
        if (brain.now >= nextShelterSearch && (shelter == null || brain.nav.failed() || self.position().distanceToSqr(shelter) < 1.5)) {
            nextShelterSearch = brain.now + 20;
            shelter = findRoof(zone, mapRain);
            brain.nav.stop();
        }
        if (shelter == null) return false;
        brain.walkTo(shelter, 0.5);
        if (seen) brain.combat.suppress(target);
        brain.state = "躲酸雨";
        return true;
    }

    /** 這個位置的頭部會不會淋到酸雨：特殊道具的酸雨看天空光，地圖酸雨看原版降雨的擋雨高度（兩種都要有遮蔽才算躲好）。 */
    private static boolean exposed(net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos head, boolean zone, boolean mapRain) {
        return zone && level.canSeeSky(head)
            || mapRain && com.provinggrounds.modes.br.MapHazards.exposedAt(level, head.getX() + 0.5, head.getY() + 0.5, head.getZ() + 0.5);
    }

    @Nullable
    private Vec3 findRoof(boolean zone, boolean mapRain) {
        var level = self.serverLevel();
        for (int r = 2; r <= 20; r += 2) {
            for (int i = 0; i < 16; i++) {
                double a = i * Math.PI / 8;
                var p = AiNavigator.standPos(level, self.getX() + Math.cos(a) * r, self.getY(), self.getZ() + Math.sin(a) * r);
                if (p != null && !exposed(level, p.above(), zone, mapRain) && brain.zoneSafe(Vec3.atBottomCenterOf(p))) return Vec3.atBottomCenterOf(p);
            }
        }
        return null;
    }
}
