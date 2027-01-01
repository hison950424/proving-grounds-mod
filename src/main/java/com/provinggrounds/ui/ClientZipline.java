package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.core.Zipline;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.ZiplineInputPacket;
import com.provinggrounds.network.ZiplineBoardPacket;
import com.provinggrounds.network.ZiplineStatePacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: ClientZipline.java（第 26 批，只在客戶端）
 * 目的: 滑索的本機端：
 *   - 上索：站在固定架下按互動鍵（ClientInteract 呼叫 {@link #tryBoard}，送 ZiplineBoardPacket）；騎乘中再按互動鍵＝下索（{@link #pressInteract}）；
 *   - 騎乘中位置由本機照 {@link Zipline#feetAt} 算（與伺服器同一條公式、同樣的 SPEED），在每 tick 的玩家 tick 尾端設定，
 *     並清掉速度；開始的前幾 tick 從原位置漸漸拉到線上（避免瞬移）；
 *   - 互動鍵、跳或蹲＝放手、S＝反向（送 ZiplineInputPacket，伺服器確認後才真正結束）；
 *   - 第一人稱不畫手（雙手舉在頭上看不到）。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientZipline {

    private ClientZipline() {}

    private static boolean riding;
    private static Zipline.Line line;
    private static double len;
    private static double t;
    private static int dir;
    private static int age;
    private static Vec3 blendFrom = Vec3.ZERO;
    private static boolean releaseSent;
    private static boolean prevJump, prevShift, prevBack;

    public static void reset() {
        riding = false;
        Zipline.clientRiding = false;
        line = null;
        age = 0;
        releaseSent = false;
    }

    /** 伺服器通知開始或結束騎乘。 */
    public static void onState(ZiplineStatePacket pkt) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return;
        if (pkt.riding()) {
            net.minecraft.core.BlockPos pa = net.minecraft.core.BlockPos.containing(pkt.a());
            net.minecraft.core.BlockPos pb = net.minecraft.core.BlockPos.containing(pkt.b());
            line = new Zipline.Line(pa, pb);
            len = line.length();
            t = pkt.t();
            dir = pkt.dir();
            age = 0;
            blendFrom = p.position();
            releaseSent = false;
            riding = true;
            Zipline.clientRiding = true;
            p.stopUsingItem();
        } else {
            boolean was = riding;
            reset();
            if (was) {
                p.setNoGravity(false);
                p.setDeltaMovement(pkt.releaseVel());
                p.fallDistance = 0.0f;
            }
        }
    }

    public static boolean riding() { return riding; }

    /** 騎乘中按互動鍵：下索（和跳、蹲一樣送放手；上索後至少過幾 tick 才算，避免同一下按鍵立刻放掉）。 */
    public static void pressInteract() {
        if (!riding || age < Zipline.MIN_RIDE_TICKS || releaseSent) return;
        releaseSent = true;
        PGNetwork.sendToServer(new ZiplineInputPacket(0));
    }

    /** 這個位置能不能上索（在固定架下、站在地上、沒被鎖住）；提示與按互動鍵共用。 */
    public static boolean canBoard(LocalPlayer p) {
        if (riding || !p.onGround() || p.isInWater() || p.isPassenger() || p.isSpectator() || p.getAbilities().flying
            || p.hasEffect(com.provinggrounds.special.SpecialRegistry.DOWNED_MARK.get())
            || com.provinggrounds.core.DiveLock.locked(p) || com.provinggrounds.special.ActionLock.piloting(p)) return false;
        return Zipline.boardable(p.level(), p.position()) != null;
    }

    /** 送出上索請求（伺服器會再驗證）。 */
    public static void tryBoard() {
        PGNetwork.sendToServer(new ZiplineBoardPacket());
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (!(event.player instanceof LocalPlayer p) || !p.level().isClientSide()) return;
        Minecraft mc = Minecraft.getInstance();
        if (p != mc.player) return;
        if (event.phase == TickEvent.Phase.START) {
            if (riding) {
                if (!p.isAlive() || p.isSpectator()) { reset(); return; }
                p.setDeltaMovement(Vec3.ZERO);
                p.setNoGravity(true);
                p.fallDistance = 0.0f;
            }
            return;
        }
        // END：騎乘中設定位置；沒騎乘時偵測上索
        boolean noScreen = mc.screen == null && mc.isWindowActive();
        boolean jump = noScreen && mc.options.keyJump.isDown();
        boolean shift = noScreen && mc.options.keyShift.isDown();
        boolean back = noScreen && mc.options.keyDown.isDown();
        if (!riding) {
            p.setNoGravity(false);
        } else {
            age++;
            t = Math.max(0.0, Math.min(len, t + dir * Zipline.SPEED));
            Vec3 target = Zipline.feetAt(line, t);
            double w = Math.min(1.0, age / 6.0);
            Vec3 pos = blendFrom.add(target.subtract(blendFrom).scale(w));
            p.setPos(pos.x, pos.y, pos.z);
            p.setDeltaMovement(Vec3.ZERO);
            p.fallDistance = 0.0f;
            if (age >= Zipline.MIN_RIDE_TICKS) {
                if (((jump && !prevJump) || (shift && !prevShift)) && !releaseSent) {
                    releaseSent = true;
                    PGNetwork.sendToServer(new ZiplineInputPacket(0));
                } else if (back && !prevBack) {
                    dir = -dir;
                    PGNetwork.sendToServer(new ZiplineInputPacket(1));
                }
            }
        }
        prevJump = jump;
        prevShift = shift;
        prevBack = back;
    }

    /** 騎乘中不接受移動輸入（位置由滑索決定）。 */
    @SubscribeEvent
    public static void onInput(MovementInputUpdateEvent event) {
        if (!riding) return;
        var in = event.getInput();
        in.forwardImpulse = 0f;
        in.leftImpulse = 0f;
        in.up = false;
        in.down = false;
        in.left = false;
        in.right = false;
        in.jumping = false;
        in.shiftKeyDown = false;
    }

    /** 第一人稱：雙手舉在頭上，看不到，也不畫手上的東西。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderHand(RenderHandEvent event) {
        if (riding) event.setCanceled(true);
    }
}
