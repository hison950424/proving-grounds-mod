package com.provinggrounds.special.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.compat.ClientGunAim;
import com.provinggrounds.core.DiveLock;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.SpecialUsePacket;
import com.provinggrounds.special.*;
import com.provinggrounds.ui.CuboidRenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: SpecialPreviewClient.java
 * 目的: 特殊道具「按 Q 拿到手上 → 右鍵施放」的客戶端（取自 0cbf2ed 的 AX-03／AY-09）：
 *   1. E 拿起、再按 E 收起；滾輪、數字鍵、換格、打開任何畫面也會收起。快捷欄選的格子始終不變。
 *   2. 右鍵：一般道具點一下施放；投擲類按住預備、放開丟出。施放後等伺服器回覆才收起，沒用成就繼續拿著。
 *   3. 拿著時左鍵、丟棄鍵、原本武器的動作都不作用；第一、第三人稱手上顯示那件道具。
 *   4. 有範圍的道具在目標處畫框：綠色 = 可以，紅色 = 伺服器會拒絕（例如 3 格內沒有牆）。只是提示，能不能用由伺服器決定。
 *      放置類（SpecialPreviewSpec.isPlacement／placesBlocks／isDevicePlacement）：方塊類畫半透明的實際方塊輪廓（與伺服器共用
 *      StructureSpecials.plan，掩體跟著面向轉、投擲結構畫在預測落點），地雷與絆線、線圈、跳板畫放置點方框＋作用範圍圈。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class SpecialPreviewClient {

    /** 送出施放後，這幾 tick 內不重複送（等伺服器回覆）。 */
    private static final int CONFIRM_WAIT = 5;
    /** 拿起時從畫面下方升上來的時間（毫秒）。 */
    private static final float RAISE_MS = 150f;
    /** 球類落點最多模擬幾 tick。 */
    private static final int SIM_TICKS = 80;

    private static volatile @Nullable SpecialType localType;
    private static boolean pinPulled;
    /** 丟出後的甩手、收起的放下動畫（只畫外觀）：種類與開始時間。 */
    private static @Nullable SpecialType animType;
    private static long animSince;
    private static boolean animThrow;
    private static final float THROW_MS = 220f, STOW_MS = 150f;
    /** 丟出類走 TaCZ 動畫時的尾段：甩出動畫約 0.5 秒、收起 0.4 秒。 */
    private static final float TACZ_THROW_MS = 700f;

    private static boolean taczHand(@Nullable SpecialType t) {
        return t != null && SpecialPreviewSpec.isThrowable(t) && com.provinggrounds.compat.PgSpecialHand.available();
    }

    private static float tailMs(SpecialType t, boolean thrown) {
        if (taczHand(t)) return thrown ? TACZ_THROW_MS : com.provinggrounds.compat.PgSpecialHand.putAwayMs();
        return thrown ? THROW_MS : STOW_MS;
    }
    private static int heldSlot, confirmWait, pinTicks;
    private static long heldSince;
    /** 其他人手上的特殊道具（實體編號 → 種類）。 */
    private static final Map<Integer, SpecialType> OTHERS = new ConcurrentHashMap<>();

    static { SpecialPreviewManager.setClientProvider(p -> localType != null && p.isLocalPlayer()); }

    private SpecialPreviewClient() {}

    @Nullable
    public static SpecialType localType() { return localType; }

    static boolean pinPulled() { return pinPulled; }

    /** 這個人手上該畫的特殊道具；沒拿著回傳空物品。 */
    public static ItemStack heldStack(Player p) {
        SpecialType t = p.isLocalPlayer() ? localType : OTHERS.get(p.getId());
        return t == null ? ItemStack.EMPTY : new ItemStack(SpecialRegistry.item(t));
    }

    static void clear() {
        drop();
        OTHERS.clear();
    }

    private static void drop() {
        localType = null;
        pinPulled = false;
        confirmWait = 0;
    }

    /** 伺服器同步：別人拿起或收起；收到自己的 0 = 施放成功、不准拿或被迫收起。 */
    static void applySync(int entityId, int code) {
        LocalPlayer p = Minecraft.getInstance().player;
        SpecialType t = SpecialPreviewSpec.decodeSyncCode(code);
        if (p != null && p.getId() == entityId) {
            if (t == null) drop();
        } else if (t == null) {
            OTHERS.remove(entityId);
        } else {
            OTHERS.put(entityId, t);
        }
    }

    // ── 拿起、收起、施放 ─────────────────────────────────────────────────────

    private static boolean handsBusy(LocalPlayer p) { return DiveLock.locked(p) || ActionLock.blocksSpecial(p); }

    /** 按下特殊道具鍵。 */
    static void handleUseKey(LocalPlayer p) {
        if (localType != null) { stow(); return; }
        ItemStack stack = SpecialSlot.get(p);
        SpecialType type = SpecialItem.typeOf(stack);
        if (type == null || SpecialHotbar.pearlFlying || SpecialHotbar.holdingShield(p) || SpecialHotbar.bombReady(stack) || handsBusy(p) || SpecialHotbar.domCooldown(stack) > 0) {
            send(SpecialUsePacket.KEY); // 衝撞、傳送、引爆，或由伺服器說明不能用的原因
            return;
        }
        ClientGunAim.cancelForClimb(p); // 收鏡、取消換彈
        p.stopUsingItem();
        if (!SpecialPreviewSpec.needsAim(type)) { // 不需要瞄準：按一下直接使用（伺服器判斷能不能用）
            send(SpecialUsePacket.KEY);
            return;
        }
        pinPulled = false;
        pinTicks = 0;
        confirmWait = 0;
        if (SpecialPreviewSpec.isThrowable(type)) com.provinggrounds.compat.PgSpecialHand.reset(new ItemStack(SpecialRegistry.item(type)));
        animType = null;
        heldSlot = p.getInventory().selected;
        // 主手是手榴彈等 TaCZ 動畫物品時先播完它的收起動畫，特殊道具才升上來（提早 60 毫秒接手，避免收完那一幀 TaCZ 先重播它的取出）
        long out = com.provinggrounds.compat.PgSpecialHand.swapOut(p.getMainHandItem());
        heldSince = System.currentTimeMillis() + Math.max(0L, out - 60L);
        localType = type;
        send(SpecialUsePacket.HOLD);
    }

    private static void stow() {
        if (localType == null) return;
        if (System.currentTimeMillis() >= heldSince) { // 還在等主手物品收起時（特殊道具根本沒升上來）不必播收起
            if (taczHand(localType)) com.provinggrounds.compat.PgSpecialHand.exit(new ItemStack(SpecialRegistry.item(localType)));
            startAnim(localType, false);
        }
        drop();
        if (Minecraft.getInstance().getConnection() != null) send(SpecialUsePacket.CANCEL);
    }

    private static void send(byte action) { PGNetwork.sendToServer(new SpecialUsePacket(action)); }

    private static void pressUse(LocalPlayer p) {
        if (confirmWait > 0 || pinPulled) return;
        if (SpecialPreviewSpec.isThrowable(localType)) {
            if (taczHand(localType) && System.currentTimeMillis() - heldSince < com.provinggrounds.compat.PgSpecialHand.drawMs()) return; // 取出動畫還沒播完
            pinPulled = true;
            pinTicks = 0;
        } else {
            confirm();
        }
    }

    private static void startAnim(SpecialType t, boolean thrown) {
        animType = t; animThrow = thrown; animSince = System.currentTimeMillis();
    }

    private static void confirm() {
        if (SpecialPreviewSpec.isThrowable(localType)) {
            if (taczHand(localType) && pinTicks < com.provinggrounds.compat.PgSpecialHand.PREPARE) { // 拔銷還沒完成：放開只是取消
                pinPulled = false;
                com.provinggrounds.compat.PgSpecialHand.setUsing(false, 0);
                return;
            }
            startAnim(localType, true);
            com.provinggrounds.compat.PgSpecialHand.setUsing(false, 0);
        }
        pinPulled = false;
        confirmWait = CONFIRM_WAIT;
        send(SpecialUsePacket.CONFIRM);
    }

    // ── 輸入 ─────────────────────────────────────────────────────────────────

    /** 拿著特殊道具而且沒開畫面。 */
    private static boolean active(Minecraft mc) { return localType != null && mc.player != null && mc.screen == null; }

    /** receiveCanceled：持槍時 ClientGunAim 也會取消右鍵（武器鎖住不能開鏡），不能因此收不到。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onMouseButton(InputEvent.MouseButton.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (!active(mc)) return;
        boolean use = mc.options.keyUse.matchesMouse(event.getButton());
        if (event.getAction() == GLFW.GLFW_PRESS) {
            boolean attack = mc.options.keyAttack.matchesMouse(event.getButton());
            if (use || attack) event.setCanceled(true);
            if (use) pressUse(mc.player);
            else if (attack && SpecialPreviewSpec.isThrowable(localType) && !pinPulled) com.provinggrounds.ui.ClientGrenadeMode.toggle(); // 左鍵切高拋／低拋
        } else if (event.getAction() == GLFW.GLFW_RELEASE && use && pinPulled) {
            confirm(); // 放開的事件不取消，讓按鍵狀態照常歸零
        }
    }

    /** 使用鍵改綁到鍵盤時。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onKey(InputEvent.Key event) {
        Minecraft mc = Minecraft.getInstance();
        if (!active(mc) || !mc.options.keyUse.matches(event.getKey(), event.getScanCode())) return;
        if (event.getAction() == GLFW.GLFW_PRESS) pressUse(mc.player);
        else if (event.getAction() == GLFW.GLFW_RELEASE && pinPulled) confirm();
    }

    /** 原本就按著的左右鍵也不能動到手上原本的武器、補品（F 互動不走這個事件，照常可用）。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onInteract(InputEvent.InteractionKeyMappingTriggered event) {
        if (localType == null || event.isPickBlock() || (net.minecraft.client.Minecraft.getInstance().player != null && net.minecraft.client.Minecraft.getInstance().player.isSpectator())) return;
        event.setCanceled(true);
        event.setSwingHand(false);
    }

    /** 滾輪：收起，換格照原版處理。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onScroll(InputEvent.MouseScrollingEvent event) {
        if (active(Minecraft.getInstance())) stow();
    }

    @SubscribeEvent
    public static void onScreenOpen(ScreenEvent.Opening event) {
        if (event.getNewScreen() != null) stow();
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (localType == null || p == null) return;
        if (event.phase == TickEvent.Phase.START) { // 在原版處理按鍵之前
            for (var key : mc.options.keyHotbarSlots) if (key.isDown()) { stow(); return; } // 同一格的數字鍵也算切回武器
            if (com.provinggrounds.ui.ClientWheel.THROW_KEY.isDown()) { stow(); return; }  // G 同數字鍵 5
            while (mc.options.keyUse.consumeClick()) { /* 吃掉 */ }
            while (mc.options.keyAttack.consumeClick()) { /* 吃掉 */ }
            while (mc.options.keyDrop.consumeClick()) { /* 吃掉：不要丟掉看不見的武器 */ }
            return;
        }
        if (confirmWait > 0) confirmWait--;
        if (pinPulled) pinTicks++;
        com.provinggrounds.compat.PgSpecialHand.setUsing(pinPulled, pinTicks);
        if (!p.isAlive() || p.isSpectator() || p.getInventory().selected != heldSlot
            || SpecialItem.typeOf(SpecialSlot.get(p)) != localType || handsBusy(p)) {
            stow();
        } else if (pinPulled && mc.screen == null && !physicallyDown(mc, mc.options.keyUse.getKey())) {
            confirm(); // 沒收到放開的事件
        }
    }

    /** 右鍵按下的事件被取消，KeyMapping 不知道它按著，所以直接問鍵盤滑鼠。 */
    private static boolean physicallyDown(Minecraft mc, InputConstants.Key key) {
        long win = mc.getWindow().getWindow();
        if (key.getType() == InputConstants.Type.MOUSE) return GLFW.glfwGetMouseButton(win, key.getValue()) == GLFW.GLFW_PRESS;
        return key.getType() == InputConstants.Type.KEYSYM && InputConstants.isKeyDown(win, key.getValue());
    }

    // ── 第一人稱手持 ─────────────────────────────────────────────────────────

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRenderHand(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null) return;
        if (localType != null && System.currentTimeMillis() < heldSince) return; // 主手物品還在播收起動畫：交給 TaCZ 畫
        SpecialType shown = localType;
        float animT = animType == null ? 1f : (System.currentTimeMillis() - animSince) / tailMs(animType, animThrow);
        if (shown == null) { // 已經收起／丟出：把剩下的動畫畫完
            if (animType == null || animT >= 1f) return;
            shown = animType;
        }
        event.setCanceled(true);
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        boolean right = p.getMainArm() == HumanoidArm.RIGHT;
        if (taczHand(shown) && com.provinggrounds.compat.PgSpecialHand.render(p, new ItemStack(SpecialRegistry.item(shown)), right,
            event.getPoseStack(), event.getMultiBufferSource(), event.getPackedLight(), event.getPartialTick())) return; // TaCZ 動畫引擎
        float raise = 1f - Math.min(1f, (System.currentTimeMillis() - heldSince) / RAISE_MS);
        float bob = Mth.sin((p.tickCount + event.getPartialTick()) * 0.14f) * 0.012f;
        float pull = pinPulled ? 1f : 0f; // 投擲預備：往上往後收
        float swing = 0f, sink = 0f;
        if (localType == null && animType != null) {
            raise = 0f; pull = 0f;
            if (animThrow) swing = Mth.sin(Mth.clamp(animT, 0f, 1f) * (float) Math.PI); // 往前甩出再收回
            else sink = Mth.clamp(animT, 0f, 1f); // 放下
        }
        PoseStack ps = event.getPoseStack();
        ps.pushPose();
        ps.translate((right ? 0.5f : -0.5f), -0.44f + bob + pull * 0.08f - raise * 0.6f - sink * 0.6f + swing * 0.12f, -0.68f + pull * 0.06f - swing * 0.35f);
        if (swing > 0f) ps.mulPose(com.mojang.math.Axis.XP.rotationDegrees(-swing * 55f));
        ps.scale(0.85f, 0.85f, 0.85f);
        mc.getEntityRenderDispatcher().getItemInHandRenderer().renderItem(p, new ItemStack(SpecialRegistry.item(shown)),
            right ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND : ItemDisplayContext.FIRST_PERSON_LEFT_HAND,
            !right, ps, event.getMultiBufferSource(), event.getPackedLight());
        ps.popPose();
    }

    // ── 施放範圍 ─────────────────────────────────────────────────────────────

    /** at = 圖形底部中心（直線類是終點）；end = 牆或通道的另一端；null 代表用不到。 */
    private record Aim(Vec3 at, @Nullable Vec3 end, boolean valid) {}

    /** 畫「準心指定位置」的範圍圈：雷神錘×2、跳傘指定器、小雞空襲，以及大到不畫方塊的鬼打牆（只畫範圍圈）。 */
    private static boolean showsLandingMark(@Nullable SpecialType t) {
        return t == SpecialType.THOR_HAMMER || t == SpecialType.THOR_HAMMER_PLUS || t == SpecialType.RESKYDIVE_TARGET || t == SpecialType.CHICKEN_STRIKE
            || t == SpecialType.HEDGE_MAZE;
    }

    /** 方塊輪廓的快取：位置沒變就不重算，最久每 10 tick 重算一次（實體、方塊可能變了）。 */
    private static SpecialType ghostType;
    private static long ghostKey;
    private static int ghostTick;
    private static List<AABB> ghostBoxes = List.of();
    private static boolean ghostValid;

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        SpecialType type = localType;
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || type == null) return;
        SpecialPreviewSpec.Profile prof = SpecialPreviewSpec.profileOf(type);
        boolean blocks = SpecialPreviewSpec.placesBlocks(type), device = SpecialPreviewSpec.isDevicePlacement(type);
        if (!blocks && !device && !(prof != null && showsLandingMark(type))) return;
        float pt = event.getPartialTick();
        Vec3 eye = p.getEyePosition(pt), look = p.getViewVector(pt);

        Vec3 cam = event.getCamera().getPosition();
        PoseStack ps = event.getPoseStack();
        ps.pushPose();
        ps.translate(-cam.x, -cam.y, -cam.z);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder buf = Tesselator.getInstance().getBuilder();
        buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        if (blocks) {
            updateGhost(p, type, eye, look, p.getPosition(pt));
            float r = ghostValid ? 0.16f : 0.94f, g = ghostValid ? 0.94f : 0.22f, b = ghostValid ? 0.63f : 0.22f;
            Matrix4f m = ps.last().pose();
            for (AABB box : ghostBoxes) {
                AABB q = box.deflate(0.012); // 略縮一點，不跟真的方塊面重疊閃爍
                CuboidRenderUtil.addCuboidBox(buf, m, q.minX, q.minY, q.minZ, q.maxX, q.maxY, q.maxZ, r, g, b, 0.38f);
            }
        } else {
            if (prof == null && device) prof = DEVICE_BOX;
            if (type.isTripwire()) prof = DEVICE_BOX;
            Aim aim = aim(p, type, prof, eye, look, p.getPosition(pt));
            draw(buf, ps.last().pose(), prof, aim, eye.add(0, -0.25, 0));
        }
        BufferUploader.drawWithShader(buf.end());
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        ps.popPose();
    }

    private static final SpecialPreviewSpec.Profile DEVICE_BOX = new SpecialPreviewSpec.Profile(SpecialPreviewSpec.PreviewShape.DEPLOY_BOX, 0, 0, 0.5, 0.5);

    /** 更新方塊輪廓快取：依道具算出此刻會放的格子（與伺服器共用 StructureSpecials.plan），再轉成各格真實方塊形狀的盒子。 */
    private static void updateGhost(LocalPlayer p, SpecialType type, Vec3 eye, Vec3 look, Vec3 feet) {
        Vec3 at = feet, flight = Vec3.ZERO;
        boolean thrown = SpecialPreviewSpec.isThrowable(type);
        if (thrown) {
            at = landing(p, type, eye, look);
            Vec3 origin = com.provinggrounds.core.ThrowPhysics.origin(eye.x, eye.y, eye.z, com.provinggrounds.ui.ClientGrenadeMode.low());
            flight = at.subtract(origin); // 與 SpecialProjectile 落地時傳給伺服器的「丟出點到落點」相同
        }
        BlockPos fake = type.isFakeCrate() ? SpecialUse.fakeCratePos(p) : null;
        long key = thrown ? java.util.Objects.hash(type, Math.round(at.x * 4), Math.round(at.y * 4), Math.round(at.z * 4), StructureDir.of(flight, p.getYRot()))
            : java.util.Objects.hash(type, Math.round(p.getX() * 8), Math.round(p.getY() * 8), Math.round(p.getZ() * 8), Math.round(p.getYRot() / 3f), fake);
        if (type == ghostType && key == ghostKey && p.tickCount - ghostTick < 10) return;
        ghostType = type; ghostKey = key; ghostTick = p.tickCount;
        var level = p.level();
        Map<BlockPos, DeployedStructures.Cell> cells;
        String fail = null;
        if (type.isFakeCrate()) { // 假箱：放的就是同階真箱的方塊
            BlockPos pos = fake != null ? fake : p.blockPosition().relative(p.getDirection());
            var block = switch (type) {
                case FAKE_CRATE_MID -> com.provinggrounds.registry.PGBlocks.CRATE_MID.get();
                case FAKE_CRATE_HIGH -> com.provinggrounds.registry.PGBlocks.CRATE_HIGH.get();
                default -> com.provinggrounds.registry.PGBlocks.CRATE_LOW.get();
            };
            cells = Map.of(pos, new DeployedStructures.Cell(block.defaultBlockState(), 0f));
            if (fake == null) fail = "前方沒有可以放箱子的地面";
        } else {
            StructureSpecials.Built b = StructureSpecials.plan(level, p, type, at, flight);
            if (b == null) { ghostBoxes = List.of(); ghostValid = false; return; }
            cells = b.cells;
            fail = b.fail;
        }
        // 伺服器只會放「放得下」的格子；一格都放不下時整組用紅色顯示
        boolean anyFit = false;
        for (BlockPos k : cells.keySet()) if (type.isFakeCrate() || DeployedStructures.fillableBlock(level, k)) { anyFit = true; break; }
        List<AABB> boxes = new ArrayList<>();
        for (Map.Entry<BlockPos, DeployedStructures.Cell> e : cells.entrySet()) {
            BlockPos k = e.getKey();
            if (anyFit && !type.isFakeCrate() && !DeployedStructures.fillableBlock(level, k)) continue;
            for (AABB a : e.getValue().state().getShape(level, k).toAabbs()) boxes.add(a.move(k));
        }
        ghostBoxes = boxes;
        ghostValid = fail == null && anyFit;
    }

    /** 方向鍵：只為了快取判斷投擲結構的朝向有沒有變。 */
    private static final class StructureDir {
        static int of(Vec3 flight, float yaw) {
            Direction d = flight.horizontalDistanceSqr() < 0.0001 ? Direction.fromYRot(yaw) : Direction.getNearest(flight.x, 0, flight.z);
            return d.get3DDataValue();
        }
    }

    private static void draw(BufferBuilder buf, Matrix4f m, SpecialPreviewSpec.Profile prof, Aim aim, Vec3 from) {
        float r = aim.valid() ? 0.16f : 0.94f, g = aim.valid() ? 0.94f : 0.22f, b = aim.valid() ? 0.63f : 0.22f;
        Vec3 c = aim.at();
        switch (prof.shape()) {
            case ZONE_RING -> ring(buf, m, c, prof.radius(), prof.height(), r, g, b, 0.5f);
            case COLUMN_PRISM -> ring(buf, m, c, prof.radius(), prof.height(), r, g, b, 0.4f);
            case DEPLOY_BOX -> {
                double hw = prof.width() / 2;
                CuboidRenderUtil.addCuboidBox(buf, m, c.x - hw, c.y, c.z - hw, c.x + hw, c.y + prof.height(), c.z + hw, r, g, b, 0.5f);
                if (prof.radius() > prof.width()) ring(buf, m, c, prof.radius(), 0.3, r, g, b, 0.4f);
            }
            case WALL_BOX -> {
                Vec3 e = aim.end() == null ? c : aim.end();
                CuboidRenderUtil.addCuboidWallSegment(buf, m, c.x, c.z, e.x, e.z, c.y, c.y + prof.height(), prof.width() / 2, r, g, b, 0.45f, 0.35f, true);
            }
            case BEAM_RAY -> {
                CuboidRenderUtil.addCuboidBeam(buf, m, from, c, CuboidRenderUtil.STANDARD_BEAM_HALF_WIDTH, r, g, b, 0.75f);
                ring(buf, m, c, prof.radius(), prof.height(), r, g, b, 0.5f);
            }
        }
    }

    private static void ring(BufferBuilder buf, Matrix4f m, Vec3 c, double radius, double height, float r, float g, float b, float alpha) {
        int n = 24;
        for (int i = 0; i < n; i++) {
            double a0 = Math.PI * 2 * i / n, a1 = Math.PI * 2 * (i + 1) / n;
            CuboidRenderUtil.addCuboidWallSegment(buf, m, c.x + Math.cos(a0) * radius, c.z + Math.sin(a0) * radius,
                c.x + Math.cos(a1) * radius, c.z + Math.sin(a1) * radius, c.y + 0.04, c.y + height, 0.07, r, g, b, alpha, alpha * 0.35f, false);
        }
    }

    private static Aim aim(LocalPlayer p, SpecialType type, SpecialPreviewSpec.Profile prof, Vec3 eye, Vec3 look, Vec3 feet) {
        if (type == SpecialType.FIRE_WALL) { // 沿地面往前，成形時還會跟著準心轉
            Vec3 ahead = Vec3.directionFromRotation(0, p.getViewYRot(1f));
            return new Aim(feet.add(ahead), feet.add(ahead.scale(1 + prof.maxRange())), true);
        }
        if (type == SpecialType.SKY_BRIDGE) { // 四方向最近的朝向，往前 10 格
            net.minecraft.core.Direction d = net.minecraft.core.Direction.fromYRot(p.getViewYRot(1f));
            Vec3 ahead = new Vec3(d.getStepX(), 0, d.getStepZ());
            Vec3 start = new Vec3(Math.floor(p.getX()) + 0.5, feet.y - 0.5, Math.floor(p.getZ()) + 0.5).add(ahead);
            return new Aim(start, start.add(ahead.scale(prof.maxRange() - 1)), true);
        }
        if (type == SpecialType.FOLD_COVER) { // 面前 2 格的弧形掩體，寬面朝向自己
            Vec3 ahead = Vec3.directionFromRotation(0, p.getViewYRot(1f));
            Vec3 side = ahead.yRot(Mth.HALF_PI).scale(2);
            Vec3 mid = feet.add(ahead.scale(2));
            return new Aim(mid.subtract(side), mid.add(side), true);
        }
        if (type == SpecialType.CHICKEN_STRIKE) return new Aim(AssaultSpecials.strikeGround(p.level(), p, eye, look), null, true);
        if (type.isBounceBall() || SpecialPreviewSpec.stopsOnHit(type)) {
            Vec3 land = landing(p, type, eye, look);
            if (type == SpecialType.QUICK_CEMENT) { // 寬面對著飛來的方向
                Vec3 flight = new Vec3(land.x - eye.x, 0, land.z - eye.z);
                Vec3 side = (flight.lengthSqr() < 0.01 ? Vec3.directionFromRotation(0, p.getYRot()) : flight.normalize()).yRot(Mth.HALF_PI).scale(2);
                return new Aim(land.subtract(side), land.add(side), true);
            }
            if (type != SpecialType.SNOW_WALL) return new Aim(land, null, true);
            Vec3 d = new Vec3(land.x - feet.x, 0, land.z - feet.z); // 雪牆：沿路升起，最遠 maxRange
            double len = d.length();
            Vec3 end = len <= prof.maxRange() ? land : feet.add(d.scale(prof.maxRange() / len));
            return new Aim(new Vec3(feet.x, Math.min(feet.y, land.y), feet.z), end, true);
        }
        if (type.isMine()) { // 與伺服器相同：放在面前一格的地面（高低差 1 格內貼地），要站在地上
            Vec3 spot = SpecialUse.mineSpot(p);
            return new Aim(spot != null ? spot : feet.add(Vec3.directionFromRotation(0, p.getYRot())), null, spot != null && p.onGround());
        }
        if (type == SpecialType.SMOKE_BURST || type == SpecialType.FAKE_SOUND) return new Aim(feet, null, true);
        if (type.isFakeCrate()) {
            BlockPos pos = SpecialUse.fakeCratePos(p);
            return new Aim(Vec3.atBottomCenterOf(pos != null ? pos : p.blockPosition().relative(p.getDirection())), null, pos != null);
        }
        if (type == SpecialType.PHASE_TUNNEL) {
            double[] span = PlanGSpecials.tunnelSpan(p.level(), eye, look);
            boolean ok = span[0] >= 0 && span[1] >= 0 && span[1] - span[0] <= 12.0;
            double t0 = span[0] >= 0 ? span[0] : prof.maxRange();
            return new Aim(eye.add(look.scale(t0)).subtract(0, 1.4, 0), eye.add(look.scale(ok ? span[1] : t0 + 0.5)), ok);
        }
        if (type == SpecialType.BLIND_ORB) {
            Vec3 c = eye.add(look.scale(prof.maxRange())).subtract(0, 1.5, 0);
            Vec3 side = Vec3.directionFromRotation(0, p.getYRot()).scale(1.5);
            return new Aim(c.subtract(side), c.add(side), true);
        }
        // 直線準心：雷神錘、跳傘指定器沒指到方塊時落在下方地面
        Vec3 far = eye.add(look.scale(prof.maxRange()));
        BlockHitResult hit = clip(p, eye, far);
        if (hit.getType() == HitResult.Type.BLOCK) return new Aim(hit.getLocation(), null, true);
        if (prof.shape() != SpecialPreviewSpec.PreviewShape.ZONE_RING || type == SpecialType.BLACK_HOLE) return new Aim(far, null, true);
        return new Aim(clip(p, far.add(0, 6, 0), far.subtract(0, 24, 0)).getLocation(), null, true);
    }

    private static BlockHitResult clip(LocalPlayer p, Vec3 from, Vec3 to) {
        return com.provinggrounds.core.GapShapes.clip(p.level(), new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
    }

    /** 照 SpecialProjectile 的規則推算球的落點：與手榴彈同一套（core/ThrowPhysics：初速、出手點、重力 0.07、阻力 0.99、反彈），碰地板觸發。 */
    private static Vec3 landing(LocalPlayer p, SpecialType type, Vec3 eye, Vec3 look) {
        boolean low = com.provinggrounds.ui.ClientGrenadeMode.low();
        Vec3 pos = com.provinggrounds.core.ThrowPhysics.origin(eye.x, eye.y, eye.z, low);
        Vec3 vel = com.provinggrounds.core.ThrowPhysics.velocity(look, low);
        int bounces = 0;
        for (int t = 0; t < SIM_TICKS; t++) {
            BlockHitResult hit = clip(p, pos, pos.add(vel));
            if (hit.getType() == HitResult.Type.BLOCK) {
                Direction face = hit.getDirection();
                if (face == Direction.UP || SpecialPreviewSpec.stopsOnHit(type) || (bounces >= 1 && !type.bouncesUntilLanding())) return hit.getLocation();
                bounces++;
                Vec3 n = Vec3.atLowerCornerOf(face.getNormal());
                vel = com.provinggrounds.core.ThrowPhysics.bounce(vel, face);
                pos = hit.getLocation().add(n.scale(0.15));
            }
            pos = pos.add(vel);
            vel = vel.scale(com.provinggrounds.core.ThrowPhysics.DRAG).add(0, -com.provinggrounds.core.ThrowPhysics.GRAVITY, 0);
        }
        return pos;
    }
}
