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
        blind = self.hasEffect(MobEffects.BLINDNESS) || has("lrtactical", "blind");
        deaf = has("lrtactical", "deafened");
        stunned = self.hasEffect(MobEffects.CONFUSION) || self.hasEffect(SpecialRegistry.CONCUSSION.get());
        hazard = self.isOnFire() || self.hasEffect(SpecialRegistry.GASSED.get()) || self.hasEffect(MobEffects.POISON)
            || self.hasEffect(MobEffects.WITHER) || has("lrtactical", "burned");
    }

    String labels() {
        return (blind ? " [致盲中]" : "") + (deaf ? " [耳鳴]" : "") + (stunned ? " [震盪受控]" : "") + (hazard ? " [毒火中]" : "");
    }

    /** 手上正在做的事全部中斷。 */
    private void interrupt() {
        BattleRoyaleMode.get().interruptProgress(self);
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
}
