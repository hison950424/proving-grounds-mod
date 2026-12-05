package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.ClientDiveData;
import com.provinggrounds.network.ProneTogglePacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: ClientDive.java
 * 目的: 計畫書 AM（只在客戶端）：
 *   - 按趴下鍵時回報「實際移動方向」（水平速度，沒有速度就用方向鍵輸入；起跳時有移動也算），伺服器據此決定飛撲或原地跳趴。
 *   - 收到伺服器的空中趴下狀態後逐 tick 套用：飛撲＝沿鎖定方向 3.0x（可自由轉頭）；原地跳趴＝空中操控 2.0x；兩者多加 -0.08 重力。
 *     落地／入水／攀爬／上載具／飛行／死亡／觀戰的當 tick 立即停止。
 *   - 計畫書 AN：進入飛撲當下收鏡、取消換彈；滯空中擋掉左鍵攻擊與非投擲道具的右鍵（開火／開鏡另由 mixin 擋）。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientDive {

    private static ClientDiveData.State state;
    private static LocalPlayer owner;
    private static Vec3 takeoffDir = Vec3.ZERO;
    private static double takeoffSpeed;
    private static boolean takeoffMoving;

    private ClientDive() {}

    /** 方向鍵輸入換成世界水平向量（跟原版 moveRelative 同一個旋轉）。 */
    private static Vec3 inputWorld(LocalPlayer p) {
        float side = p.input.leftImpulse, fwd = p.input.forwardImpulse;
        double sin = Math.sin(Math.toRadians(p.getYRot())), cos = Math.cos(Math.toRadians(p.getYRot()));
        return new Vec3(side * cos - fwd * sin, 0, fwd * cos + side * sin);
    }

    /** 趴下鍵要送出的封包（附目前／起跳時的實際移動方向）。 */
    public static ProneTogglePacket togglePacket(LocalPlayer p) {
        Vec3 v = p.getDeltaMovement();
        double speed = Math.hypot(v.x, v.z);
        Vec3 in = inputWorld(p);
        if (speed > 0.05) return new ProneTogglePacket(false, true, v.x / speed, v.z / speed, speed);
        if (in.lengthSqr() > 1.0e-4) {
            Vec3 d = in.normalize();
            return new ProneTogglePacket(false, true, d.x, d.z, speed);
        }
        if (!p.onGround() && takeoffMoving) return new ProneTogglePacket(false, true, takeoffDir.x, takeoffDir.z, takeoffSpeed);
        return new ProneTogglePacket(false, false, 0, 0, 0);
    }

    /** 計畫書 AN-01：飛撲滯空中左鍵（近戰／挖掘）與非投擲道具的右鍵在客戶端就擋掉。 */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.HIGHEST)
    public static void onInteract(net.minecraftforge.client.event.InputEvent.InteractionKeyMappingTriggered event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return;
        var held = p.getItemInHand(event.getHand());
        boolean attack = event.isAttack() && com.provinggrounds.core.DiveLock.fireLocked(p);
        boolean use = event.isUseItem() && !held.isEmpty()
            && ((com.provinggrounds.core.DiveLock.locked(p) && !com.provinggrounds.core.DiveLock.allows(p, held))
                || (com.provinggrounds.core.MeleeReach.holdingMelee(p) && com.provinggrounds.core.DiveLock.fireLocked(p)));
        if (attack || use) {
            event.setCanceled(true);
            event.setSwingHand(false);
        }
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.isPaused()) {
            if (p == null) {
                state = null;
                ClientDiveData.ended();
                com.provinggrounds.core.DiveLock.clearClient();
                com.provinggrounds.client.ClientSpawnShield.set(false);
            }
            return;
        }
        if (p.onGround()) { // 記住起跳那一刻有沒有在移動
            Vec3 v = p.getDeltaMovement();
            double speed = Math.hypot(v.x, v.z);
            Vec3 in = inputWorld(p);
            takeoffMoving = speed > 0.05 || in.lengthSqr() > 1.0e-4;
            takeoffDir = speed > 0.05 ? new Vec3(v.x / speed, 0, v.z / speed) : in.lengthSqr() > 1.0e-4 ? in.normalize() : Vec3.ZERO;
            takeoffSpeed = speed;
        }
        if (owner != null && p != owner) { // 重生或換世界：舊身體的冷卻不帶過來
            com.provinggrounds.core.DiveLock.clearClient();
            owner = null;
            state = null;
        }
        if (ClientDiveData.takeStop()) state = null;
        ClientDiveData.State next = ClientDiveData.takePending();
        if (next != null) {
            state = next;
            owner = p;
            if (next.dive()) com.provinggrounds.compat.ClientGunAim.cancelForClimb(p); // AN-01：收鏡、取消換彈
        }
        if (state == null) return;
        if (p != owner || !p.isAlive() || p.isSpectator() || p.onGround() || p.isInWater() || p.onClimbable() || p.isPassenger()
            || p.isFallFlying() || p.getAbilities().flying) {
            boolean landed = state.dive() && p == owner && p.isAlive() && p.onGround();
            state = null;
            ClientDiveData.ended();
            if (landed) com.provinggrounds.core.DiveLock.startLandCooldown(p); // AP-09
            return;
        }
        Vec3 v = p.getDeltaMovement();
        double y = v.y - com.provinggrounds.core.WallMovementMath.TACTICAL_EXTRA_GRAVITY; // AT-05：1.5x 重力（-0.12 blocks/tick²）
        if (state.dive()) {
            double s = com.provinggrounds.core.WallMovementMath.DIVE_HORIZ_SPEED; // AT-05：平地最大水平距離精準校準 3.5 格，全程鎖向
            p.setDeltaMovement(com.provinggrounds.core.DiveLock.capHorizontal(new Vec3(state.dx() * s, y, state.dz() * s)));
        } else {
            Vec3 extra = inputWorld(p).scale(0.02); // 再給一份原版空中加速度＝2.0x
            p.setDeltaMovement(v.x + extra.x, y, v.z + extra.z);
        }
    }
}
