package com.provinggrounds.mixin;

import com.provinggrounds.client.ClientTacticalPoseSync;
import com.provinggrounds.client.PgRenderStateKeys;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.core.Hitbox;
import com.provinggrounds.core.TacticalThirdPersonPose;
import com.provinggrounds.core.TacticalThirdPersonPose.PoseKind;
import com.provinggrounds.core.ThirdPersonFire;
import com.provinggrounds.core.WallClimb;
import com.provinggrounds.gun.GunDataHelper;
import com.provinggrounds.network.ChuteSyncPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemUseAnimation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: HumanoidArmsMixin.java
 * 目的: 玩家四肢動畫覆寫（只在客戶端，priority = 1500 確保在原版與 原生槍械 第三人稱持槍之後執行）：
 *   1. 陸地趴下過渡與爬行動畫（swimAmount > 0 且不在水中）：取代原版在水裡的蛙式划水動作，
 *      直接套用 Hitbox.computeLimbPose() 算出的平滑姿勢（含趴下持槍瞄準、趴下低姿匍匐），
 *      讓畫面上的四肢、第二層皮膚（袖子／褲管）與伺服器／F3+B 的 Hitbox 100% 同步。
 *   2. 降落傘打開時雙手舉高抓住傘繩。
 *   3. 站／蹲持槍、開鏡、開火後座、換彈（角度全由 TacticalThirdPersonPose 算，只影響畫面）。
 */
@Mixin(value = HumanoidModel.class, priority = 1500)
public abstract class HumanoidArmsMixin<T extends HumanoidRenderState> {

    @Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/HumanoidRenderState;)V", at = @At("TAIL"))
    private void provinggrounds$customPose(T state, CallbackInfo ci) {
        if (!(PgRenderStateKeys.resolve(state) instanceof Player p)) return;
        HumanoidModel<?> m = (HumanoidModel<?>) (Object) this;
        boolean chuteOpen = ChuteSyncPacket.isOpen(p.getId()) && !p.onGround() && !p.isInWater();

        // 陸地趴下／站起過渡與爬行，或翻爬前方台階／牆面：直接使用與 Hitbox 相同的算式，徹底消除與 Hitbox 偏差
        float pt = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(true);
        float climb = (!p.isInWater() && !p.isFallFlying() && !p.isSleeping()) ? WallClimb.progress(p, pt) : 0.0f;
        if (!p.isInWater() && !p.isFallFlying() && !p.isSleeping() && (state.swimAmount > 0.0001f || climb > 0.0001f)) {
            boolean stowed = Hitbox.handsStowedForManeuver(p, pt);
            boolean holdsGun = !stowed && GunCompat.holdsGun(p);
            // 開鏡進度用同步來的快照：客戶端直接問 GunCompat 會拿到本機玩家的進度
            float aim = holdsGun ? ClientTacticalPoseSync.resolveForRender(p, pt).aimProgress() : 0.0f;
            ItemUseAnimation mainUse = (!stowed && p.isUsingItem() && p.getUsedItemHand() == InteractionHand.MAIN_HAND)
                ? p.getUseItem().getUseAnimation() : ItemUseAnimation.NONE;
            ItemUseAnimation offUse = (!stowed && p.isUsingItem() && p.getUsedItemHand() == InteractionHand.OFF_HAND)
                ? p.getUseItem().getUseAnimation() : ItemUseAnimation.NONE;

            Hitbox.PoseInput input = new Hitbox.PoseInput(
                state.isCrouching,
                false,
                state.swimAmount,
                state.yRot,
                state.xRot,
                state.walkAnimationPos,
                state.walkAnimationSpeed,
                state.swingAnimation,
                p.getMainArm() == HumanoidArm.RIGHT,
                holdsGun,
                aim,
                !stowed && !p.getMainHandItem().isEmpty(),
                !stowed && !p.getOffhandItem().isEmpty(),
                mainUse,
                offUse,
                chuteOpen,
                climb,
                WallClimb.kind(p),
                Hitbox.isTacticalDiving(p),
                WallClimb.maneuverBlend(p, pt)
            );
            Hitbox.LimbPose pose = Hitbox.computeLimbPose(input);
            if (holdsGun && climb <= 0.0001f) {
                TacticalThirdPersonPose.applyProneGunOverlay(pose, state.swimAmount,
                    ThirdPersonFire.recoil(ClientTacticalPoseSync.lastShot(p.getId()), System.currentTimeMillis()));
            }
            copyToPart(pose.head, m.head);
            copyToPart(pose.body, m.body);
            copyToPart(pose.rightArm, m.rightArm);
            copyToPart(pose.leftArm, m.leftArm);
            copyToPart(pose.rightLeg, m.rightLeg);
            copyToPart(pose.leftLeg, m.leftLeg);
            applyBatteryArmPose(p, m);
            return;
        }

        // 開傘中：雙手舉高抓傘繩（帶輕微風吹晃動）
        if (chuteOpen) {
            float sway = (float) Math.sin(state.ageInTicks * 0.08f) * 0.05f;
            m.rightArm.xRot = (float) Math.PI + 0.15f + sway;
            m.leftArm.xRot = (float) Math.PI + 0.15f - sway;
            m.rightArm.yRot = 0f;
            m.leftArm.yRot = 0f;
            m.rightArm.zRot = 0.35f;
            m.leftArm.zRot = -0.35f;
            return;
        }

        // 站立／蹲下第三人稱戰術姿勢同步（持槍待機／疾跑／開鏡／投擲／治療／近戰揮砍）
        if (!Hitbox.handsStowedForManeuver(p, pt)) {
            var snap = ClientTacticalPoseSync.resolveForRender(p, pt);
            if (snap.kind() != PoseKind.NONE) {
                boolean right = p.getMainArm() == HumanoidArm.RIGHT;
                ModelPart mainArm = right ? m.rightArm : m.leftArm;
                ModelPart offArm = right ? m.leftArm : m.rightArm;

                var angles = TacticalThirdPersonPose.solvePose(
                    snap.kind(), right, m.head.xRot, m.head.yRot,
                    state.walkAnimationPos, state.walkAnimationSpeed,
                    snap.aimProgress(), snap.actionProgress(), state.ageInTicks);

                // 持槍：站／蹲分開的握持、開火舉槍與後座、換彈
                boolean gunKind = snap.kind() == PoseKind.IDLE_HOLD || snap.kind() == PoseKind.ADS
                    || snap.kind() == PoseKind.SPRINT;
                if (gunKind && GunCompat.holdsGun(p)) {
                    // 長槍（非手槍）走雙手持步槍的握姿表
                    var heldDef = GunDataHelper.resolveWeapon(p.getMainHandItem());
                    boolean longGun = heldDef != null && heldDef.category() != com.provinggrounds.gun.WeaponCategory.PISTOL;
                    var shot = ClientTacticalPoseSync.lastShot(p.getId());
                    long now = System.currentTimeMillis();
                    float raise = ThirdPersonFire.raise(shot, now);
                    float recoil = ThirdPersonFire.recoil(shot, now);
                    boolean sprint = snap.kind() == PoseKind.SPRINT;
                    var hold = TacticalThirdPersonPose.solveGunHold(
                        sprint ? PoseKind.IDLE_HOLD : snap.kind(), right, m.head.xRot, m.head.yRot,
                        state.walkAnimationPos, state.walkAnimationSpeed,
                        snap.aimProgress(), state.isCrouching, raise, recoil, longGun);
                    var reach = TacticalThirdPersonPose.offShoulderReach(right, TacticalThirdPersonPose.gunRigPitch(
                        m.head.xRot, state.walkAnimationPos, state.walkAnimationSpeed,
                        snap.aimProgress(), state.isCrouching, raise, recoil), longGun);
                    angles = hold;
                    if (sprint) {
                        // 衝刺：雙手持槍整組左右擺；衝刺中開槍時依舉槍比例過渡到射擊姿勢
                        var run = TacticalThirdPersonPose.solveSprintHold(right, m.head.xRot, m.head.yRot,
                            state.walkAnimationPos, state.walkAnimationSpeed, longGun);
                        angles = TacticalThirdPersonPose.blend(run.angles(), hold, raise);
                        var mainShift = run.mainShoulder().mul(1.0f - raise);
                        mainArm.x += mainShift.x;
                        mainArm.y += mainShift.y;
                        mainArm.z += mainShift.z;
                        reach = run.offShoulder().lerp(reach, raise);
                    }
                    offArm.x += reach.x;
                    offArm.y += reach.y;
                    offArm.z += reach.z;

                    // 動態副手握把錨點：裝垂直／斜握把時副手從護木移到握把（衝刺收槍時不移）
                    var gripWeapon = GunDataHelper.resolveWeapon(p.getMainHandItem());
                    if (gripWeapon != null && !sprint) {
                        var base = gripWeapon.sockets().offHandHold().pos();
                        var target = gripWeapon.resolveOffHandAnchor(
                            GunDataHelper.resolveActiveAttachmentDefs(p.getMainHandItem())).pos();
                        if (base != target) {
                            var shift = TacticalThirdPersonPose.supportGripShiftPx(
                                base.x(), base.y(), base.z(), target.x(), target.y(), target.z(), right,
                                TacticalThirdPersonPose.gunRigPitch(m.head.xRot, state.walkAnimationPos,
                                    state.walkAnimationSpeed, snap.aimProgress(), state.isCrouching, raise, recoil));
                            offArm.x += shift.x;
                            offArm.y += shift.y;
                            offArm.z += shift.z;
                        }
                    }

                    var mainStack = p.getMainHandItem();
                    if (GunDataHelper.isReloading(mainStack)) {
                        int rem = GunDataHelper.getReloadRemainingTicks(mainStack);
                        int total = Math.max(1, GunDataHelper.getReloadTotalTicks(mainStack));
                        angles = TacticalThirdPersonPose.applyReload(angles, right, (total - rem + pt) / (float) total, longGun);
                    }
                    mainArm.z += recoil * TacticalThirdPersonPose.KICK_PUSH_PX;
                    offArm.z += recoil * TacticalThirdPersonPose.KICK_PUSH_PX;
                }

                m.head.xRot = angles.headXRot();
                m.head.yRot = angles.headYRot();
                m.head.zRot = angles.headZRot();
                if (angles.bodyYRot() != 0.0f) {
                    m.body.yRot = angles.bodyYRot();
                }

                mainArm.xRot = angles.mainArmXRot();
                mainArm.yRot = angles.mainArmYRot();
                mainArm.zRot = angles.mainArmZRot();
                offArm.xRot = angles.offArmXRot();
                offArm.yRot = angles.offArmYRot();
                offArm.zRot = angles.offArmZRot();

                // 攀爬起手的快速收槍：雙手帶著槍往下收到身側
                float stow = WallClimb.stowProgress(p, pt);
                if (stow > 0.0f) {
                    mainArm.xRot = net.minecraft.util.Mth.lerp(stow, mainArm.xRot, -0.25f);
                    offArm.xRot = net.minecraft.util.Mth.lerp(stow, offArm.xRot, -0.35f);
                    mainArm.yRot = net.minecraft.util.Mth.lerp(stow, mainArm.yRot, 0.0f);
                    offArm.yRot = net.minecraft.util.Mth.lerp(stow, offArm.yRot, 0.0f);
                }
                return;
            }
        }
        applyBatteryArmPose(p, m);
    }

    private static void applyBatteryArmPose(Player p, HumanoidModel<?> m) {
        if (!p.isUsingItem() || !(p.getUseItem().getItem() instanceof com.provinggrounds.item.ArmorBatteryItem)) return;
        int elapsed = p.getUseItem().getUseDuration(p) - p.getUseItemRemainingTicks();
        float lift = Math.min(1.0f, Math.max(0.0f, elapsed / 10.0f));
        boolean right = (p.getUsedItemHand() == InteractionHand.MAIN_HAND)
            == (p.getMainArm() == HumanoidArm.RIGHT);
        ModelPart arm = right ? m.rightArm : m.leftArm;
        float wobble = elapsed >= 15 ? (float) Math.sin(elapsed * 0.6f) * 0.045f : 0f;
        float targetX = -1.92f + wobble;
        float targetY = m.head.yRot + (right ? -0.35f : 0.35f);
        float targetZ = right ? -0.52f : 0.52f;
        arm.xRot = arm.xRot + (targetX - arm.xRot) * lift;
        arm.yRot = arm.yRot + (targetY - arm.yRot) * lift;
        arm.zRot = arm.zRot + (targetZ - arm.zRot) * lift;
    }

    private static void copyToPart(Hitbox.PartTransform src, ModelPart dst) {
        dst.x = src.x;
        dst.y = src.y;
        dst.z = src.z;
        dst.xRot = src.xRot;
        dst.yRot = src.yRot;
        dst.zRot = src.zRot;
    }
}
