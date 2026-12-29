package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.network.ElevatorPacket;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.registry.PGBlocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: ClientElevator.java
 * 目的: 電梯方塊的客戶端按鍵偵測（計畫書 7 A5，只在客戶端載入）。
 *   站在電梯方塊上、沒開任何畫面時，跳躍鍵或蹲下鍵「從沒按變成按下」的那一下送 ElevatorPacket 給伺服器；
 *   按住不放不會重複觸發，自動跳躍、走上台階也不會觸發（那些不是按鍵）。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientElevator {

    private static boolean jumpWas, sneakWas;

    private ClientElevator() {}

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        boolean jump = mc.options.keyJump.isDown(), sneak = mc.options.keyShift.isDown();
        if (p != null && com.provinggrounds.special.client.ClientPrank.keysInverted(p)) { // 鍵盤進水：上下相反
            boolean t = jump;
            jump = sneak;
            sneak = t;
        }
        boolean jumpPressed = jump && !jumpWas, sneakPressed = sneak && !sneakWas;
        jumpWas = jump;
        sneakWas = sneak;
        if (p == null || mc.screen != null || p.isSpectator() || p.isPassenger()
            || com.provinggrounds.special.ActionLock.piloting(p)) return;
        // 上樓（跳）改在 onInput 處理：要完全停住才觸發，而且不能讓玩家真的跳一下
        if (jumpPressed && com.provinggrounds.special.client.ClientPrank.keysInverted(p) && onElevator(p)) {
            PGNetwork.sendToServer(new ElevatorPacket(true)); // 鍵盤進水：上下相反時維持舊行為
            return;
        }
        if (!sneakPressed) return;
        if (!onElevator(p)) return;
        PGNetwork.sendToServer(new ElevatorPacket(false));
    }

    private static boolean jumpPrev;

    /**
     * 站在電梯方塊上「完全停住」（沒按移動鍵、水平速度幾乎為 0）按下跳躍：送上樓封包並吃掉這次跳躍（玩家不會跳起）；
     * 移動中按跳照常跳、不觸發。停住站在電梯上時按住跳也不會跳（避免傳送前先彈起一下）。
     */
    @SubscribeEvent
    public static void onInput(net.minecraftforge.client.event.MovementInputUpdateEvent event) {
        var in = event.getInput();
        if (!(event.getEntity() instanceof LocalPlayer p) || p != Minecraft.getInstance().player) return;
        boolean jumpKey = in.jumping;
        boolean pressed = jumpKey && !jumpPrev;
        jumpPrev = jumpKey;
        if (!jumpKey) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || p.isSpectator() || p.isPassenger() || !p.onGround() || com.provinggrounds.ui.ClientZipline.riding()
            || com.provinggrounds.special.ActionLock.piloting(p)
            || com.provinggrounds.special.client.ClientPrank.keysInverted(p)) return;
        if (in.forwardImpulse != 0f || in.leftImpulse != 0f) return;
        var v = p.getDeltaMovement();
        if (v.x * v.x + v.z * v.z > 0.0004) return; // 水平速度 > 0.02 格／tick 算移動中
        if (!onElevator(p)) return;
        in.jumping = false;
        if (pressed) PGNetwork.sendToServer(new ElevatorPacket(true));
    }

    /** 腳下（起跳那一下可能已經離地一點點）是電梯方塊。 */
    private static boolean onElevator(LocalPlayer p) {
        for (double dy : new double[] { 0.2, 0.5 }) {
            BlockPos pos = BlockPos.containing(p.getX(), p.getY() - dy, p.getZ());
            if (p.level().getBlockState(pos).is(PGBlocks.ELEVATOR.get()) && p.getY() - (pos.getY() + 1) < 0.6) return true;
        }
        return false;
    }
}
