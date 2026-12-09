package com.provinggrounds.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.ClientBRState;
import com.provinggrounds.client.ClientProneData;
import com.provinggrounds.client.PgClientCompat;
import com.provinggrounds.config.PGConfig;
import com.provinggrounds.core.Footsteps;
import com.provinggrounds.core.MoveInputMath;
import com.provinggrounds.gun.SprintLockout;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.QuietWalkPacket;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;

/**
 * 檔案: ClientMovement.java
 * 目的: 移動方式（只在客戶端）：
 *   - 自動奔跑：按方向鍵往前走就自動奔跑（伺服器設定 auto_sprint）。開槍、瞄準、使用物品、蹲下、靜走、趴下、倒地時不自動奔跑。
 *   - 開槍會立即中斷奔跑，之後 0.75 秒內不能跑（SprintLockout）。
 *   - 靜走：按住「靜走」鍵（預設 Shift）慢慢走（速度 quiet_walk_speed），腳步聲比較小；開始／停止時告訴伺服器。
 *   - 蹲下用原版的「潛行」鍵（預設改成 Ctrl，ClientKeyDefaults 第一次開遊戲時套用）。原版「疾跑」鍵不再需要（不綁定）。
 *   按鍵都可以在 選項 → 控制 → 按鍵設定 修改。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientMovement {

    public static final KeyMapping QUIET_WALK = new KeyMapping("key.provinggrounds.quiet_walk", KeyConflictContext.IN_GAME,
        InputConstants.Type.KEYBOARD, InputConstants.KEY_LSHIFT, PgClientCompat.KEY_CATEGORY);

    private static boolean sentQuiet;
    private static boolean wasSlow;

    private ClientMovement() {}

    private static boolean quietDown(Minecraft mc) {
        return mc.gui.screen() == null ? QUIET_WALK.isDown() : UiWalk.isQuietDown();
    }

    private static boolean isProne(LocalPlayer p) {
        return !p.isInWater() && (ClientProneData.isProne(p.getUUID())
            || ClientBRState.get().crawling().contains(p.getUUID())
            || p.getPose() == net.minecraft.world.entity.Pose.SWIMMING);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null) { Footsteps.localQuiet = false; sentQuiet = false; return; }
        // 趴下／倒地爬行時不能靜走
        boolean quiet = !isProne(p) && quietDown(mc);
        Footsteps.localQuiet = quiet;
        if (quiet != sentQuiet) {
            sentQuiet = quiet;
            PGNetwork.sendToServer(new QuietWalkPacket(quiet));
        }
    }

    /** 在原版算完輸入之後：趴下禁用蹲下／靜走、靜走放慢、自動奔跑。 */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onMovementInput(MovementInputUpdateEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (!(event.getEntity() instanceof LocalPlayer p) || p != mc.player) return;
        var in = event.getInput();
        // 趴下時不可蹲下、不可靜走
        if (isProne(p)) {
            PgClientCompat.withActions(in, in.keyPresses.jump(), false, in.keyPresses.sprint());
            if (p.isShiftKeyDown()) p.setShiftKeyDown(false);
            if (p.isSprinting()) p.setSprinting(false);
            return;
        }
        double quietSpeed = 0.6;
        boolean auto = true;
        try {
            quietSpeed = PGConfig.SERVER.quietWalkSpeed.get();
            auto = PGConfig.SERVER.autoSprint.get();
        } catch (IllegalStateException ignored) {
            // 還沒連上伺服器：用預設值
        }
        Vec2 mv = in.getMoveVector();
        boolean crouching = in.keyPresses.shift() && !p.getAbilities().flying && !p.isPassenger() && !p.isInWater();
        boolean slow = Footsteps.localQuiet || crouching;
        if (!slow) wasSlow = false;
        if (slow) {
            float speed = Footsteps.localQuiet ? (float) quietSpeed : 1.0f;
            float[] eq = MoveInputMath.equalSpeedInput(mv.x, mv.y, speed);
            PgClientCompat.setMoveVector(in, eq[0], eq[1]);
            if (p.isSprinting()) p.setSprinting(false);
            if (!wasSlow && p.onGround()) {
                // 剛切入慢走：立即丟掉先前奔跑的殘留速度
                double sneak = crouching ? p.getAttributeValue(Attributes.SNEAKING_SPEED) : 1.0;
                double limit = MoveInputMath.steadySpeedLimit(speed * sneak, p.getAttributeValue(Attributes.MOVEMENT_SPEED));
                Vec3 v = p.getDeltaMovement();
                double[] h = MoveInputMath.clampHorizontal(v.x, v.z, limit);
                p.setDeltaMovement(h[0], v.y, h[1]);
                wasSlow = true;
            }
            return;
        }
        // 奔跑時開鏡強制切換回走路模式
        if (PgClientGunOps.aiming()) {
            if (p.isSprinting()) p.setSprinting(false);
            return;
        }
        if (!auto || mv.y <= 1.0e-5f || in.keyPresses.shift() || !canAutoSprint(mc, p)) return;
        if (!p.isSprinting()) p.setSprinting(true);
    }

    private static boolean canAutoSprint(Minecraft mc, LocalPlayer p) {
        if (p.isUsingItem() || p.isPassenger() || p.isFallFlying() || p.getAbilities().flying) return false;
        if (mc.options.keyAttack.isDown() || mc.options.keyUse.isDown()) return false; // 開槍、使用物品時不跑
        if (PgClientGunOps.recentlyShot() || PgClientGunOps.aiming()) return false; // 剛開槍或開鏡時不跑
        if (SprintLockout.CLIENT.isLocked(p.getUUID(), p.tickCount)) return false; // 開火後 0.75 秒禁跑
        if (ClientProneData.isProne(p.getUUID())) return false;
        int self = ClientBRState.get().selfState();
        if (self == ClientBRState.SELF_DOWNED) return false;
        return p.getFoodData().getFoodLevel() > 6 || p.getAbilities().mayfly;
    }
}
