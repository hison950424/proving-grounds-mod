package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.item.GrenadeItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: ClientGrenadeHand.java（只在客戶端，計畫書 44）
 * 目的: 自製手榴彈的第一人稱雙手動畫（程式動畫，不用骨架）：拿起時手榴彈放大在畫面右下；按住右鍵＝左手托住彈體、右手伸到插銷拉掉再收回，
 *   之後依引信進度越握越抖；放開或引信滿＝右手往前一甩、手榴彈往前飛出視野。
 *   手臂用玩家自己的 PlayerRenderer 畫，位置參數都在這個檔案最上面，方便依實測微調。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientGrenadeHand {
    private static final float THROW_TICKS = 7f;   // 甩出 0.1 秒（2 tick）＋收手 0.25 秒（5 tick）；之後若還有下一顆，接 10 tick 的取雷（equipStart）
    private static final float SCALE = 0.9f;
    /** 取出手榴彈 0.5 秒（與 EquipLock.GRENADE_DRAW 一致）。 */
    private static final float EQUIP_TICKS = com.provinggrounds.core.EquipLock.GRENADE_DRAW;

    private static ItemStack lastStack = ItemStack.EMPTY;
    private static boolean wasUsing;
    private static int lastHeld, lastPrepare = 16;
    private static int throwStart = -1000;

    /** 距離上次丟出過了幾 tick（給 ClientGrenadeBusy 用）。 */
    public static int sinceThrow(LocalPlayer p) { return p.tickCount - throwStart; }

    private static int equipStart = -1000;
    private static int useSlot = -1;
    private static int cancelStart = -1000, cancelHeld;

    private ClientGrenadeHand() {}

    /** 重生（新的 LocalPlayer，tickCount 從 0）時清掉狀態：舊的丟出／舉起時間是上一世的 tick。 */
    public static void reset() {
        lastStack = ItemStack.EMPTY; wasUsing = false; lastHeld = 0; lastPrepare = 16;
        throwStart = -1000; equipStart = -1000; useSlot = -1; cancelStart = -1000; cancelHeld = 0;
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) { wasUsing = false; return; }
        float target = ClientGrenadeMode.low() ? 1f : 0f;   // 高拋↔低拋姿勢約 0.2 秒過渡
        lowAmtO = lowAmt;
        lowAmt += Mth.clamp(target - lowAmt, -0.2f, 0.2f);   // 約 5 tick 過渡；畫面上用 partialTick 內插，不會一格一格跳
        swayO = sway;
        boolean idleNow = !(p.isUsingItem() && p.getUseItem().getItem() instanceof GrenadeItem) && p.tickCount - throwStart > THROW_TICKS;
        sway += Mth.clamp((idleNow ? 1f : 0f) - sway, -0.25f, 0.25f);
        boolean holdingNow = p.getMainHandItem().getItem() instanceof GrenadeItem;
        if (holdingNow) lastStack = p.getMainHandItem().copy();
        boolean using = p.isUsingItem() && p.getUseItem().getItem() instanceof GrenadeItem;
        if (using) {
            lastStack = p.getUseItem().copy();
            lastHeld = p.getTicksUsingItem();
            useSlot = p.getInventory().selected;
            lastPrepare = ((GrenadeItem) lastStack.getItem()).prepareTicks();
        } else if (wasUsing && lastHeld >= lastPrepare && holdingNow && p.getInventory().selected == useSlot) {
            throwStart = p.tickCount; // 放開（或引信滿）＝丟出
            equipStart = p.tickCount + (int) THROW_TICKS; // 丟完後若還有下一顆，再從下方舉起
        } else if (wasUsing && lastHeld > 0 && holdingNow) {
            cancelStart = p.tickCount; cancelHeld = lastHeld; // 插銷沒拔完就放開：倒著播回持握姿勢
        }
        wasUsing = using;
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRenderHand(RenderHandEvent event) {
        if (com.provinggrounds.compat.PgGrenadeClient.active()) return;   // 計畫書 50：TaCZ 動畫引擎接手時，舊畫法不畫
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null) return;
        float pt = event.getPartialTick();
        float lowT = Mth.lerp(pt, lowAmtO, lowAmt);
        lowShow = lowT * lowT * (3f - 2f * lowT);   // 高拋↔低拋姿勢：逐幀內插＋緩動
        float throwAge = p.tickCount - throwStart + pt;
        boolean throwing = throwAge >= 0 && throwAge < THROW_TICKS && !lastStack.isEmpty();
        boolean holding = p.getMainHandItem().getItem() instanceof GrenadeItem;
        float holsterAge = ClientEquipAnim.holsterProgress(p, pt);   // 收起流程（和伺服器同一套：先強制收完，再取出當下選的那格）
        boolean holstering = !throwing && holsterAge >= 0f && ClientEquipAnim.shown().getItem() instanceof GrenadeItem;
        if (!holding && !throwing && !holstering) return;
        event.setCanceled(true);
        if (event.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND) return;
        boolean mainRight = p.getMainArm() == HumanoidArm.RIGHT;
        float s = mainRight ? 1f : -1f;
        boolean using = holding && !holstering && p.isUsingItem() && p.getUseItem().getItem() instanceof GrenadeItem;
        ItemStack stack = holstering ? ClientEquipAnim.shown() : holding && !throwing ? p.getMainHandItem() : lastStack;
        PoseStack ps = event.getPoseStack();
        MultiBufferSource buf = event.getMultiBufferSource();
        int light = event.getPackedLight();

        // ===== 動畫：主手（右）拿雷，副手（左）拔插銷；高拋與低拋各一套關鍵位置（右手為主手的座標，左撇子由 s 鏡射） =====
        // 待機 D＝預備拔插銷（雙手都看得到）→ C＝兩手靠攏拔銷 → R＝投擲預備；丟出：F＝甩出終點。格式 {x, y, z, 傾角}
        final float[] DH = {0.36f, -0.36f, -0.74f, 0f},   DL = {0.36f, -0.55f, -0.74f, 22f};
        final float[] CH = {-0.235f, -0.341f, -0.012f, -4f}, CL = {-0.235f, -0.471f, -0.012f, 20f};   // 手掌目標（0.05,-0.42,-0.45）／低拋（0.05,-0.55,-0.45）：左手掌夠得到的距離內（臂長 0.625）
        final float[] RH = {0.42f, 0.10f, -1.00f, -12f},  RL = {0.62f, -0.85f, -0.50f, 32f};
        final float[] FH = {-0.65f, -0.10f, -2.80f, 25f}, FL = {-0.55f, 0.00f, -2.40f, -35f};   // 甩出終點：肩固定、整隻手臂往前偏左甩
        float[] D = mix(DH, DL), C = mix(CH, CL), R = mix(RH, RL), F = mix(FH, FL);
        float ix = D[0], iy = D[1], iz = D[2], scale = SCALE, rot = D[3];
        float mrot = 0f, lroll = 0f, lz = -0.72f;
        float lx = -(D[0] + 0.19f), ly = D[1] - 0.2f;            // 副手待機：和右手左右對稱，放在畫面左下（不擋中央）
        float tremble = 0f, readyAmt = 0f;
        final float lx0 = lx, ly0 = ly;
        // 取雷 0.5 秒：丟完接下一顆看 equipStart；切換快捷欄看 ClientEquipAnim（先等收舊物品，再舉起，結束＝冷卻結束）；創造模式沒有
        float equip = p.isCreative() ? 1f : Math.min(Mth.clamp((p.tickCount - equipStart + pt) / EQUIP_TICKS, 0f, 1f), ClientEquipAnim.raised(p, pt));
        float eq1 = 1f - equip;
        float raise = throwAge >= 0f && throwAge < THROW_TICKS ? 0f : eq1 * eq1 * (3f - 2f * eq1);   // 掏出：從畫面下方升上來（起點完全看不到手）
        if (holstering) raise = holsterAge * holsterAge * (3f - 2f * holsterAge);   // 收彈：雙手合併往胸口收、往下離開畫面（終點看不到手）
        float cancelAge = (p.tickCount - cancelStart + pt) / 4f;
        boolean cancelling = !using && !throwing && cancelAge >= 0f && cancelAge < 1f;
        boolean idle = !using && !cancelling && !throwing;
        float pinW = 0f, pinPull = 0f;   // 拔銷：左手掌對準插銷的權重與外拉量（用手臂實際變換算位置）
        if (using || cancelling) {
            float t = using ? p.getTicksUsingItem() + pt : cancelHeld * (1f - cancelAge);
            float prep = Math.max(1, using ? ((GrenadeItem) p.getUseItem().getItem()).prepareTicks() : lastPrepare);
            float u = Mth.clamp(t / prep, 0f, 1f);
            float a1 = Mth.clamp(u / 0.3f, 0f, 1f);                 // 靠攏
            float a2 = Mth.clamp((u - 0.3f) / 0.4f, 0f, 1f);       // 指尖碰到插銷、往外拉
            float a3 = Mth.clamp((u - 0.7f) / 0.3f, 0f, 1f);        // 副手離開、主手舉起
            float e1 = a1 * a1 * (3f - 2f * a1), e3 = a3 * a3 * (3f - 2f * a3);
            ix = Mth.lerp(e3, Mth.lerp(e1, D[0], C[0]), R[0]); iy = Mth.lerp(e3, Mth.lerp(e1, D[1], C[1]), R[1]); iz = Mth.lerp(e3, Mth.lerp(e1, D[2], C[2]), R[2]);
            rot = Mth.lerp(e3, Mth.lerp(e1, D[3], C[3]), R[3]);
            float tx = C[0] + 0.07f, ty = C[1] + 0.10f;              // 副手移到彈體頂端的插銷上（兩手在胸前中間碰頭）
            float pull = Mth.clamp((a2 - 0.55f) / 0.45f, 0f, 1f);   // 後段把插銷往外抽
            pinW = e1 * (1f - e3); pinPull = pull;
            lx = Mth.lerp(e1, lx, tx) - 0.5f * pull * pull;          // 手臂繞肩橫向往外拉
            ly = Mth.lerp(e1, ly, ty) + 0.05f * pull;
            lx = Mth.lerp(e3, lx, -0.95f); ly = Mth.lerp(e3, ly, -1.5f);
            readyAmt = e3;
            if (using && u >= 1f) tremble = 0.01f;   // 掐雷：只有上下抖動，固定頻率（每秒 3 下），不隨時間加快
        }
        float handX = 0f, handY = 0f, handZ = 0f;   // 主手額外位移（丟出後的收手用）
        if (throwing) {
            // 甩出 0.1 秒（2 tick）→ 收手 0.2 秒（4 tick）：收手時彈體不畫，兩手回到待機位置並垂到畫面下方等下一顆
            float swing = Mth.clamp(throwAge / 2f, 0f, 1f);
            float a = 1f - (1f - swing) * (1f - swing);
            ix = Mth.lerp(a, R[0], F[0]); iy = Mth.lerp(a, R[1], F[1]); iz = Mth.lerp(a, R[2], F[2]);
            rot = Mth.lerp(a, R[3], F[3]);
            scale = SCALE * (1f - 0.5f * a);
            mrot = 0f; // 甩的動作由手臂指向 R→F 的轉動完成（繞肩），不再額外旋轉
            float rec = Mth.clamp((throwAge - 2f) / (THROW_TICKS - 2f), 0f, 1f);   // 收手：兩手往下移出畫面
            if (rec > 0f) {
                float e = rec * rec * (3f - 2f * rec);
                handX = (D[0] - ix) * e; handY = (D[1] - 1.1f - iy) * e; handZ = (D[2] - iz) * e;
                lx = Mth.lerp(e, -0.95f, lx0); ly = Mth.lerp(e, -1.5f, ly0 - 1.0f);
            } else { lx = -0.95f; ly = -1.5f; }
        }
        float conv = Mth.clamp(raise / 0.4f, 0f, 1f);
        conv = conv * conv * (3f - 2f * conv);                   // 掏出／收起時雙手一起握著雷在中間，快到定位才交給右手
        ix = Mth.lerp(conv, ix, -0.235f); iy = Mth.lerp(conv, iy, -0.341f); iz = Mth.lerp(conv, iz, -0.012f);   // 握雷位置＝胸前中下方，左手掌也構得到
        rot += 55f * raise; // 取雷：帶著新雷從下方轉腕升上來
        // 走路擺手：只抵銷「手上那份」原版晃動，再加左右手前後交叉擺動（拔銷、預備、丟出時不擺）
        float swayFade = idle ? Mth.lerp(pt, swayO, sway) : 0f;
        float swayAmp = 0f, swayPhase = 0f;
        if (swayFade > 0.01f) {
            swayAmp = Mth.clamp(Mth.lerp(pt, p.oBob, p.bob) / 0.1f, 0f, 1f) * (p.isSprinting() ? 1.6f : 1f) * swayFade;
            float f = p.walkDist - p.walkDistO;
            swayPhase = -(p.walkDist + f * pt) * (float) Math.PI;
        }
        float rSwayZ = swayAmp * 0.05f * Mth.sin(swayPhase), rSwayY = swayAmp * 0.02f * Mth.abs(Mth.cos(swayPhase));
        float lSwayZ = -rSwayZ, lSwayY = swayAmp * 0.02f * Mth.abs(Mth.sin(swayPhase));
        ix += 0f; iy += rSwayY; iz += rSwayZ;
        ly += lSwayY; lz += lSwayZ;
        // 主手握在彈體右下方，一路跟著彈體走
        float ready = throwing ? 1f : readyAmt;   // 預備姿勢時雷握在手的前端：手往鏡頭方向收、在彈體後下方
        float mx = ix + 0.19f + 0.05f * ready + handX, my = iy - 0.2f - 0.12f * ready + handY, mz = iz - 0.02f + 0.3f * ready + handZ;
        float ox = -lx, oy = ly, oz = lz;
        float tt = p.tickCount + pt;
        float shakeX = 0f, shakeR = 0f;
        float shakeY = tremble == 0 ? 0 : Mth.sin(tt * 0.471f) * tremble;   // 每秒 1.5 個來回（20 tick/秒），幅度 0.01

        ps.pushPose();
        // 掏出／收彈：整個肩膀（兩隻手和雷）一起從畫面下方升起／沉下去。手臂繞肩轉動時手最低只到肩下 0.75 格，單靠旋轉看不到從下方出現，所以這裡整體位移
        ps.translate(0f, -0.8f * raise, 0f);
        if (swayFade > 0.01f && mc.options.bobView().get() && !com.provinggrounds.special.ActionLock.lagged(p)) {
            ShoulderArm.cancelBob(ps, p, pt); // 只影響這裡畫的手，畫面晃動不動
        }
        // 肩點畫法（計畫書 48）：手臂繞固定肩點旋轉、長度不變；手榴彈掛在右手掌上，隨手走
        org.joml.Vector3f hand = ShoulderArm.palm(mainRight, mx * s + shakeX, my + shakeY, mz, mrot - shakeR, 0f);
        // 左手：預設位置 → 拔銷時手掌移到插銷上 → 掏出／收起時手掌托住雷（目標＝右手掌＋偏移，用實際手掌位置換算，不再用估的偏移）
        float fo = mainRight ? -1f : 1f;   // 副手那隻手臂的左右符號
        float[] lt = {-s * ox + shakeX, oy + shakeY, oz};
        if (pinW > 0f) {
            float[] pin = palmToOrigin(hand.x - s * 0.10f - s * 0.5f * pinPull * pinPull, hand.y + 0.10f, hand.z, fo);
            for (int i = 0; i < 3; i++) lt[i] = Mth.lerp(pinW, lt[i], pin[i]);
        }
        if (conv > 0f) {
            float[] hold = palmToOrigin(hand.x - s * 0.09f, hand.y - 0.05f, hand.z + 0.02f, fo);
            for (int i = 0; i < 3; i++) lt[i] = Mth.lerp(conv, lt[i], hold[i]);
        }
        arm(ps, buf, light, p, !mainRight, lt[0], lt[1], lt[2], shakeR, s * lroll);
        // 手榴彈本體（丟出動畫期間不畫：真正的投擲物實體會從這裡飛出去，避免兩顆重疊的飄移感）
        if (!throwing) {
        ps.pushPose();
        ps.translate(hand.x, hand.y + 0.03f, hand.z); // 握在手掌中心（用手臂自己的變換算出，隨手走）
        ps.mulPose(Axis.XP.rotationDegrees(rot + shakeR));
        ps.mulPose(Axis.YP.rotationDegrees(-20f * s));
        ps.scale(scale, scale, scale);
        mc.getEntityRenderDispatcher().getItemInHandRenderer().renderItem(p, stack,
            mainRight ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND : ItemDisplayContext.FIRST_PERSON_LEFT_HAND, !mainRight, ps, buf, light);
        ps.popPose();
        }
        arm(ps, buf, light, p, mainRight, mx * s + shakeX, my + shakeY, mz, mrot - shakeR, 0f);
        ps.popPose();
    }

    /** 想讓某隻手的手掌到 (x,y,z) 時，要傳給 ShoulderArm 的目標點（扣掉原版掌心端偏移）；fo＝該手臂左右符號。 */
    private static float[] palmToOrigin(float x, float y, float z, float fo) {
        return new float[] { x - fo * 0.095f, y - 0.121f, z + 0.418f };
    }

    private static float lowAmt, lowAmtO, lowShow, swayO, sway;

    private static float[] mix(float[] h, float[] l) {
        float[] r = new float[4];
        for (int i = 0; i < 4; i++) r[i] = Mth.lerp(lowShow, h[i], l[i]);
        return r;
    }

    /** TaCZ 動畫引擎接手時，不讓原版用物品 JSON 模型畫出舊版手榴彈（切換瞬間會閃一下）。最後才跑，TaCZ 已處理的就不動。 */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderHandGuard(RenderHandEvent event) {
        if (!event.isCanceled() && event.getItemStack().getItem() instanceof GrenadeItem && com.provinggrounds.compat.PgGrenadeClient.active()) {
            event.setCanceled(true);
        }
    }

    /** 鏡頭輕晃：拔銷抽出的瞬間與丟出時各一下，幅度約 1 度。 */
    @SubscribeEvent
    public static void onCamera(net.minecraftforge.client.event.ViewportEvent.ComputeCameraAngles event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || Minecraft.getInstance().options.getCameraType() != net.minecraft.client.CameraType.FIRST_PERSON) return;
        float pt = (float) event.getPartialTick();
        float k = 0f, roll = 0f;
        if (p.isUsingItem() && p.getUseItem().getItem() instanceof GrenadeItem g) {
            float u = (p.getTicksUsingItem() + pt) / g.prepareTicks();
            if (u > 0.45f && u < 0.7f) { float w = Mth.sin((u - 0.45f) / 0.25f * (float) Math.PI); k += 0.8f * w; roll += 0.6f * w; }
        }
        float ta = p.tickCount - throwStart + pt;
        if (ta >= 0f && ta < THROW_TICKS) { float w = Mth.sin(Mth.clamp(ta / 4f, 0f, 1f) * (float) Math.PI); k += (ClientGrenadeMode.low() ? -1.0f : 1.0f) * w; }
        if (k != 0f || roll != 0f) { event.setPitch(event.getPitch() + k); event.setRoll(event.getRoll() + roll); }
    }

    /** 畫一隻手臂：繞固定肩點旋轉（見 {@link ShoulderArm}）。 */
    private static void arm(PoseStack ps, MultiBufferSource buf, int light, LocalPlayer p, boolean right, float x, float y, float z, float rotX, float roll) {
        ShoulderArm.draw(ps, buf, light, p, right, x, y, z, rotX, roll);
    }
}
