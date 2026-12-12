package com.provinggrounds.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.gun.GunDataHelper;
import com.provinggrounds.gun.GunDefinitionRegistry;
import com.provinggrounds.gun.MuzzleSmokeCurve;
import com.provinggrounds.gun.PgWeaponRuntime;
import com.provinggrounds.gun.WeaponCategory;
import com.provinggrounds.gun.WeaponDefinition;
import com.provinggrounds.gun.WeaponTransformHelper;
import com.provinggrounds.network.S2CBulletTracePacket;
import com.provinggrounds.network.S2CImpactDecalPacket;
import com.provinggrounds.registry.PgSounds;
import com.provinggrounds.ui.ClientGunAnim;
import com.provinggrounds.ui.CuboidRenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import org.joml.Matrix4f;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: ClientGunEffectsRenderer.java
 * 目的: 計畫書 v0.52.2 客戶端槍械 3D 實景物理特效核心：
 *   1. 立體星芒槍口火光（Muzzle Flash）：純 3D 多邊形十字星芒，消音器自動縮減為淡煙。
 *   2. 槍管積熱分級煙霧（Barrel Heat Wisps）：超過 0.35 冒淡淡細煙、超過 0.70 冒濃密過熱蒸氣。
 *   3. 3D 物理拋殼（shell_9mm）：依左右手對稱方向與 ejection_vel 拋出空心黃銅彈殼，具重力、旋轉、方塊彈跳與銅殼落地音效，停留 6 秒後淡出。
 *   4. WYSIWYG 單向往前延伸曳光軌跡（Clamped Tail）：起點緊扣真實槍管末端（支援 ADS／28°側傾／左右手鏡像），尾端絕不倒退穿透槍身與鏡頭。
 *   5. 高溫冷卻漸變彈孔貼花（Thermal Impact Decals，環形池上限 128）：僅於未穿透實心方塊表面生成（0~1.2s 高溫橘紅 -> 1.2~3.5s 冷卻焦黑 -> 15s 淡出）。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientGunEffectsRenderer {

    private static final int MAX_SHELLS = 72;
    public static final float SHELL_DROP_VOLUME = 0.08f;
    public static final double SHELL_DROP_MAX_RANGE = 3.5;
    private static final int MAX_TRACERS = 96;
    private static final int MAX_DECALS = 128;
    private static final long FLASH_DURATION_NS = 55_000_000L;
    private static final Identifier MUZZLE_SMOKE_TEX =
        Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "textures/particle/muzzle_smoke.png");

    /** 第一人稱槍口煙絲（只在手部繪製，鎖在 muzzle_point 前方）。 */
    private record Wisp(long bornMs, float strength, float driftX, float roll) {}

    private static final ArrayDeque<Wisp> FP_WISPS = new ArrayDeque<>();

    private static void addFirstPersonWisp(float strength) {
        synchronized (FP_WISPS) {
            while (FP_WISPS.size() >= MuzzleSmokeCurve.MAX_WISPS) FP_WISPS.removeFirst();
            FP_WISPS.add(new Wisp(System.currentTimeMillis(), strength,
                (RNG.nextFloat() - 0.5f) * 0.02f, RNG.nextFloat() * Mth.TWO_PI));
        }
    }

    /** 第三人稱／旁觀用的世界煙粒子：縮小、短命。 */
    private static void addSmallSmoke(Vec3 at, double vx, double vy, double vz) {
        var particle = Minecraft.getInstance().particleEngine.createParticle(
            ParticleTypes.SMOKE, at.x, at.y, at.z, vx, vy, vz);
        if (particle != null) {
            particle.scale(0.45f);
            particle.setLifetime(7);
        }
    }

    private static void renderFirstPersonWisps(PoseStack gunRootPose, SubmitNodeCollector collector,
                                               WeaponDefinition.Vec3f muzzlePos) {
        List<Wisp> live;
        long now = System.currentTimeMillis();
        synchronized (FP_WISPS) {
            FP_WISPS.removeIf(w -> now - w.bornMs() >= MuzzleSmokeCurve.LIFE_MS);
            if (FP_WISPS.isEmpty()) return;
            live = new ArrayList<>(FP_WISPS);
        }
        float ads = PgWeaponRuntime.adsProgress(Minecraft.getInstance().player);
        gunRootPose.pushPose();
        gunRootPose.translate(muzzlePos.x(), muzzlePos.y(), muzzlePos.z());
        collector.submitCustomGeometry(gunRootPose, RenderTypes.entityTranslucentEmissive(MUZZLE_SMOKE_TEX), (pose, vc) -> {
            for (Wisp w : live) {
                float u = (now - w.bornMs()) / (float) MuzzleSmokeCurve.LIFE_MS;
                int alpha = Math.round(255.0f * MuzzleSmokeCurve.alpha(u, w.strength(), ads));
                if (alpha <= 2) continue;
                Vec3 center = new Vec3(w.driftX() * u, 0.035 * u, -0.02 - 0.07 * u);
                emitRotatedRosette(vc, pose, center, new Vec3(1, 0, 0), new Vec3(0, 1, 0),
                    w.roll() + u, MuzzleSmokeCurve.radius(u), 190, 190, 190, alpha);
            }
        });
        gunRootPose.popPose();
    }
    private static final long SHELL_LIFETIME_MS = 6_000L;
    private static final long DECAL_LIFETIME_MS = 15_000L;
    private static final Random RNG = new Random();

    private static final Map<String, ItemStack> SHELL_STACK_CACHE = new ConcurrentHashMap<>();

    private static final Identifier[] MUZZLE_FLASH_TEX = {
        Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "textures/particle/muzzle_flash_0.png"),
        Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "textures/particle/muzzle_flash_1.png"),
        Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "textures/particle/muzzle_flash_2.png"),
        Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "textures/particle/muzzle_flash_3.png"),
    };

    private static final class MuzzleFlashFx {
        final Vec3 pos;
        final Vec3 forward;
        final long expireNs;
        final float rollRad;
        final float scale;
        final boolean suppressed;
        final int variant;

        MuzzleFlashFx(Vec3 pos, Vec3 forward, long expireNs, float rollRad, float scale, boolean suppressed, int variant) {
            this.pos = pos;
            this.forward = forward;
            this.expireNs = expireNs;
            this.rollRad = rollRad;
            this.scale = scale;
            this.suppressed = suppressed;
            this.variant = Math.floorMod(variant, MUZZLE_FLASH_TEX.length);
        }
    }

    private static final class EjectedShell {
        final ItemStack stack;
        final long spawnMs;
        final float renderScale;
        final float bounceDamp;
        final float soundPitch;
        final boolean isMag;
        Vec3 pos;
        Vec3 prevPos;
        Vec3 vel;
        float pitch;
        float yaw;
        float prevPitch;
        float prevYaw;
        float spinPitch;
        float spinYaw;
        int bounces;
        boolean asleep;

        EjectedShell(ItemStack stack, Vec3 pos, Vec3 vel) {
            this(stack, pos, vel, 0.095f, 0.42f, 0.92f + RNG.nextFloat() * 0.18f, false);
        }

        EjectedShell(ItemStack stack, Vec3 pos, Vec3 vel,
                     float renderScale, float bounceDamp, float soundPitch, boolean isMag) {
            this.stack = stack;
            this.spawnMs = System.currentTimeMillis();
            this.renderScale = renderScale;
            this.bounceDamp = bounceDamp;
            this.soundPitch = soundPitch;
            this.isMag = isMag;
            this.pos = pos;
            this.prevPos = pos;
            this.vel = vel;
            this.pitch = isMag ? -22.5f : RNG.nextFloat() * 360.0f;
            this.yaw = RNG.nextFloat() * 360.0f;
            this.prevPitch = this.pitch;
            this.prevYaw = this.yaw;
            this.spinPitch = isMag ? (14.0f + RNG.nextFloat() * 14.0f) : (28.0f + RNG.nextFloat() * 34.0f);
            this.spinYaw = (RNG.nextBoolean() ? 1f : -1f) * (isMag ? (10.0f + RNG.nextFloat() * 14.0f) : (20.0f + RNG.nextFloat() * 28.0f));
        }
    }

    private static final class BulletTracer {
        final Vec3 muzzleAnchor;
        Vec3 visualOffset;
        Vec3 pos;
        Vec3 prevPos;
        Vec3 vel;
        final double gravity;
        final double airDrag;
        final int colorRgb;
        final float length;
        final float width;
        int ticksAlive;
        boolean alive = true;

        BulletTracer(Vec3 visualStart, Vec3 serverOrigin, Vec3 initialVel,
                     double gravity, double airDrag, int colorRgb, float length, float width) {
            this.muzzleAnchor = visualStart;
            this.visualOffset = visualStart.subtract(serverOrigin);
            this.pos = serverOrigin;
            this.prevPos = serverOrigin;
            this.vel = initialVel;
            this.gravity = gravity;
            this.airDrag = airDrag;
            this.colorRgb = colorRgb;
            this.length = Math.max(0.8f, length);
            this.width = Math.max(0.012f, width);
        }
    }

    private static final class ImpactDecal {
        final Vec3 pos;
        final Vec3 normal;
        final Vec3 uAxis;
        final Vec3 vAxis;
        final long spawnMs;
        final float radius;

        ImpactDecal(Vec3 hitPos, Vec3 normal) {
            Vec3 n = normal.lengthSqr() > 1e-6 ? normal.normalize() : new Vec3(0, 1, 0);
            // 沿法線外推 0.003f 防止 Z-Fighting 閃爍
            this.pos = hitPos.add(n.scale(0.003));
            this.normal = n;
            Vec3 ref = Math.abs(n.y) > 0.92 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
            Vec3 baseU = ref.cross(n).normalize();
            Vec3 baseV = n.cross(baseU).normalize(); // 保證 (baseU × baseV) == +normal
            double roll = RNG.nextDouble() * Math.PI * 2.0;
            double c = Math.cos(roll);
            double s = Math.sin(roll);
            this.uAxis = baseU.scale(c).add(baseV.scale(s));
            this.vAxis = baseV.scale(c).subtract(baseU.scale(s));
            this.spawnMs = System.currentTimeMillis();
            this.radius = 0.036f + RNG.nextFloat() * 0.012f;
        }
    }

    private static final List<MuzzleFlashFx> FLASHES = new ArrayList<>();
    private static final List<EjectedShell> SHELLS = new ArrayList<>();
    private static final List<BulletTracer> TRACERS = new ArrayList<>();
    private static final ArrayDeque<ImpactDecal> DECALS = new ArrayDeque<>(MAX_DECALS + 4);
    private static long lastHeatSmokeTickMs;

    // 第一人稱本機槍口火光（直接在 RenderHandEvent 共用 PoseStack + hudProjection 渲染，與槍口像素級鎖定）
    private static volatile long localFpFlashExpireNs;
    private static volatile float localFpFlashRollRad;
    private static volatile float localFpFlashScale = 1.0f;
    private static volatile boolean localFpFlashSuppressed;
    private static volatile int localFpFlashVariant;

    private ClientGunEffectsRenderer() {}

    /** 本機開火瞬間立即觸發體積感多層高溫槍口火光（4 張隨機火焰變體）。 */
    public static void onLocalMuzzleTrigger(Player player, WeaponDefinition def, boolean suppressed) {
        Minecraft mc = Minecraft.getInstance();
        if (player == null || mc.level == null) return;
        float jitter = 0.88f + RNG.nextFloat() * 0.26f;
        int variant = RNG.nextInt(MUZZLE_FLASH_TEX.length);
        boolean firstPerson = mc.options.getCameraType().isFirstPerson();
        if (firstPerson) {
            localFpFlashExpireNs = System.nanoTime() + FLASH_DURATION_NS;
            localFpFlashRollRad = RNG.nextFloat() * Mth.TWO_PI;
            // 開鏡時火光縮小，避免蓋住照門
            localFpFlashScale = (suppressed ? 0.30f : 1.0f) * jitter * (1.0f - 0.35f * PgWeaponRuntime.adsProgress(player));
            localFpFlashSuppressed = suppressed;
            localFpFlashVariant = variant;
            addFirstPersonWisp(suppressed ? 1.0f : 0.8f);
            return;
        }
        Vec3 muzzle = ClientGunAnim.computeWorldSocket(player, def.id(), def.sockets().muzzlePos(), 1.0f, false);
        Vec3 forward = player.getLookAngle().normalize();
        synchronized (FLASHES) {
            FLASHES.add(new MuzzleFlashFx(muzzle, forward, System.nanoTime() + FLASH_DURATION_NS,
                RNG.nextFloat() * Mth.TWO_PI, (suppressed ? 0.30f : 1.0f) * jitter, suppressed, variant));
        }
        if (suppressed) {
            addSmallSmoke(muzzle, forward.x * 0.05, 0.012, forward.z * 0.05);
        }
    }

    /** 退匣瞬間於握把彈匣井底部生成具重力、旋轉、地面反彈與清脆落地聲的 3D 空彈匣實體（6 秒後淡出）。 */
    public static void onLocalMagEject(Player player, WeaponDefinition def, WeaponDefinition.Vec3f magWellPos) {
        Minecraft mc = Minecraft.getInstance();
        if (player == null || mc.level == null) return;
        boolean firstPerson = mc.options.getCameraType().isFirstPerson() && player == mc.player;
        String wid = def != null ? def.id() : "glock_17";
        Vec3 dropPos = ClientGunAnim.computeWorldSocket(player, wid, magWellPos, 1.0f, firstPerson);
        Vec3 look = player.getViewVector(1.0f).normalize();
        Vec3 worldUp = Math.abs(look.y) > 0.96 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 right = look.cross(worldUp).normalize();
        float side = ClientGunAnim.mainHandSide(player);
        Vec3 dropVel = player.getDeltaMovement().scale(0.5)
            .add(right.scale(-side * (0.024 + RNG.nextDouble() * 0.014)))
            .add(look.scale(0.015))
            .add(0.0, -0.055, 0.0);
        String magId = def != null && def.sockets().emptyMagItemId() != null && !def.sockets().emptyMagItemId().isBlank()
            ? def.sockets().emptyMagItemId() : "glock_17_mag_empty";
        ItemStack magStack = resolveShellStack(magId);
        synchronized (SHELLS) {
            if (SHELLS.size() >= MAX_SHELLS) SHELLS.remove(0);
            SHELLS.add(new EjectedShell(magStack, dropPos, dropVel, 0.22f, 0.34f,
                0.56f + RNG.nextFloat() * 0.12f, true));
        }
    }

    /** 直接於 RenderHandEvent 共用武器根節點 PoseStack 與 hudProjection 繪製體積感多層高溫火光。 */
    public static void renderFirstPersonMuzzleFlashInHandPose(PoseStack gunRootPose, SubmitNodeCollector collector,
                                                               int light, WeaponDefinition.Vec3f muzzlePos) {
        renderFirstPersonWisps(gunRootPose, collector, muzzlePos);
        long nowNs = System.nanoTime();
        if (nowNs >= localFpFlashExpireNs) return;
        float lifeFrac = Mth.clamp((localFpFlashExpireNs - nowNs) / (float) FLASH_DURATION_NS, 0.0f, 1.0f);
        if (lifeFrac <= 0.01f) return;

        // 倍鏡開鏡：火光縮小、變淡並壓低，不在準心正下方閃成一團
        final float scoped = com.provinggrounds.ui.ClientGunHudAndAds.highPowerAdsWeight();
        final float alphaMul = 1.0f - 0.70f * scoped;
        final float roll = localFpFlashRollRad;
        final float sc = localFpFlashScale * 0.85f * (1.0f - 0.50f * scoped);
        final boolean supp = localFpFlashSuppressed;
        final Identifier tex = MUZZLE_FLASH_TEX[Math.floorMod(localFpFlashVariant, MUZZLE_FLASH_TEX.length)];

        gunRootPose.pushPose();
        gunRootPose.translate(muzzlePos.x(), muzzlePos.y() - 0.04f * scoped, muzzlePos.z());
        collector.submitCustomGeometry(gunRootPose, RenderTypes.entityTranslucentEmissive(tex), (pose, vc) ->
            emitVolumetricFlash(vc, pose, Vec3.ZERO,
                new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, -1),
                roll, sc, lifeFrac, supp, alphaMul)
        );
        gunRootPose.popPose();
    }

    /** 收到伺服器實體方塊命中封包（未穿透停止），寫入 128 上限環形彈孔緩衝池。 */
    public static void onServerImpactDecal(S2CImpactDecalPacket pkt) {
        if (Minecraft.getInstance().level == null) return;
        ImpactDecal decal = new ImpactDecal(
            new Vec3(pkt.hitX(), pkt.hitY(), pkt.hitZ()),
            new Vec3(pkt.normalX(), pkt.normalY(), pkt.normalZ())
        );
        synchronized (DECALS) {
            while (DECALS.size() >= MAX_DECALS) {
                DECALS.removeFirst();
            }
            DECALS.addLast(decal);
        }
    }

    /** 收到伺服器精準彈道向量後，生成對齊槍口起點之單向往前曳光、3D 物理彈殼與遠距射手火光。 */
    public static void onServerBulletTrace(S2CBulletTracePacket pkt) {
        Minecraft mc = Minecraft.getInstance();
        Level level = mc.level;
        if (level == null) return;

        if (pkt.firstPellet()) ClientTacticalPoseSync.markShot(pkt.shooterEntityId());

        Entity shooterEnt = level.getEntity(pkt.shooterEntityId());
        WeaponDefinition def = GunDefinitionRegistry.getWeapon(pkt.weaponId());
        WeaponDefinition.WeaponSockets sockets = def != null
            ? def.sockets()
            : WeaponDefinition.WeaponSockets.defaultsFor(WeaponCategory.PISTOL, pkt.weaponId());

        boolean isLocal = mc.player != null && pkt.shooterEntityId() == mc.player.getId();
        boolean firstPersonLocal = isLocal && mc.options.getCameraType().isFirstPerson();

        Vec3 visualMuzzle;
        if (shooterEnt instanceof Player sp) {
            // 本人第一人稱：曳光起點＝這一幀實際畫出的 3D 槍口尖端（命中判定仍是伺服器沿準心線的射線）
            visualMuzzle = firstPersonLocal
                ? ClientGunAnim.computeWorldMuzzleTip(sp, pkt.weaponId(), sockets.muzzlePos())
                : ClientGunAnim.computeWorldSocket(sp, pkt.weaponId(), sockets.muzzlePos(), 1.0f, false);
        } else if (shooterEnt instanceof LivingEntity le) {
            Vec3 eye = le.getEyePosition(1.0f);
            Vec3 look = le.getLookAngle().normalize();
            visualMuzzle = eye.add(look.scale(0.65)).add(0, -0.18, 0);
        } else {
            visualMuzzle = new Vec3(pkt.originX(), pkt.originY(), pkt.originZ());
        }

        if (!isLocal && pkt.firstPellet()) {
            Vec3 fwd = new Vec3(pkt.velX(), pkt.velY(), pkt.velZ()).normalize();
            float jitter = 0.88f + RNG.nextFloat() * 0.26f;
            synchronized (FLASHES) {
                FLASHES.add(new MuzzleFlashFx(visualMuzzle, fwd, System.nanoTime() + FLASH_DURATION_NS,
                    RNG.nextFloat() * Mth.TWO_PI, (pkt.suppressed() ? 0.30f : 0.95f) * jitter,
                    pkt.suppressed(), RNG.nextInt(MUZZLE_FLASH_TEX.length)));
            }
        }

        Vec3 serverOrigin = new Vec3(pkt.originX(), pkt.originY(), pkt.originZ());
        Vec3 initialVel = new Vec3(pkt.velX(), pkt.velY(), pkt.velZ());
        synchronized (TRACERS) {
            if (TRACERS.size() >= MAX_TRACERS) TRACERS.remove(0);
            TRACERS.add(new BulletTracer(
                visualMuzzle, serverOrigin, initialVel,
                pkt.gravity(), pkt.airDrag(),
                pkt.tracerColorRgb(), pkt.tracerLength(), pkt.tracerWidth()
            ));
        }

        if (pkt.firstPellet() && shooterEnt instanceof Player sp) {
            Vec3 ejectPos = ClientGunAnim.computeWorldSocket(sp, pkt.weaponId(), sockets.ejectionPos(), 1.0f, firstPersonLocal);
            float side = ClientGunAnim.mainHandSide(sp);
            Vec3 look = sp.getViewVector(1.0f).normalize();
            Vec3 worldUp = Math.abs(look.y) > 0.96 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
            Vec3 right = look.cross(worldUp).normalize();
            Vec3 up = right.cross(look).normalize();
            WeaponDefinition.Vec3f ev = sockets.ejectionVel();
            Vec3 worldVel = sp.getDeltaMovement()
                .add(right.scale(ev.x() * (0.85 + RNG.nextDouble() * 0.35)))
                .add(up.scale(ev.y() * (0.90 + RNG.nextDouble() * 0.25)))
                .add(look.scale(ev.z()));
            ItemStack shellStack = resolveShellStack(pkt.shellItemId());
            synchronized (SHELLS) {
                if (SHELLS.size() >= MAX_SHELLS) SHELLS.remove(0);
                SHELLS.add(new EjectedShell(shellStack, ejectPos, worldVel));
            }
        }
    }

    /** v0.52.15：彈殼落地微音控制（0.08f 極低環境細節音量，且嚴格限制 3.5m 內線性衰減）。 */
    public static float computeShellDropVolume(double distMeters) {
        if (distMeters >= SHELL_DROP_MAX_RANGE || distMeters < 0.0) return 0.0f;
        return SHELL_DROP_VOLUME * (float) (1.0 - distMeters / SHELL_DROP_MAX_RANGE);
    }

    private static ItemStack resolveShellStack(String shellId) {
        String idStr = (shellId != null && !shellId.isBlank()) ? shellId : "shell_9mm";
        return SHELL_STACK_CACHE.computeIfAbsent(idStr, key -> {
            ItemStack st = new ItemStack(Items.BRICK);
            Identifier rl = key.contains(":") ? Identifier.parse(key) : Identifier.fromNamespaceAndPath("provinggrounds", key);
            st.set(DataComponents.ITEM_MODEL, rl);
            return st;
        });
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        Level level = mc.level;
        if (level == null || mc.player == null) {
            synchronized (FLASHES) { FLASHES.clear(); }
            synchronized (SHELLS) { SHELLS.clear(); }
            synchronized (TRACERS) { TRACERS.clear(); }
            synchronized (DECALS) { DECALS.clear(); }
            return;
        }

        tickHeatWisps(mc, level);

        long nowMs = System.currentTimeMillis();
        synchronized (DECALS) {
            while (!DECALS.isEmpty() && (nowMs - DECALS.peekFirst().spawnMs) >= DECAL_LIFETIME_MS) {
                DECALS.removeFirst();
            }
        }

        synchronized (SHELLS) {
            Iterator<EjectedShell> it = SHELLS.iterator();
            while (it.hasNext()) {
                EjectedShell s = it.next();
                if ((nowMs - s.spawnMs) >= SHELL_LIFETIME_MS) {
                    it.remove();
                    continue;
                }
                s.prevPos = s.pos;
                s.prevPitch = s.pitch;
                s.prevYaw = s.yaw;
                if (s.asleep) continue;

                s.vel = s.vel.scale(0.985).add(0.0, -0.042, 0.0);
                Vec3 nextPos = s.pos.add(s.vel);
                BlockHitResult hit = level.clip(new ClipContext(
                    s.pos, nextPos, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
                if (hit.getType() == HitResult.Type.BLOCK) {
                    Vec3 n = Vec3.atLowerCornerOf(hit.getDirection().getUnitVec3i());
                    double vn = s.vel.dot(n);
                    Vec3 reflect = s.vel.subtract(n.scale(2.0 * vn)).scale(s.bounceDamp);
                    s.pos = hit.getLocation().add(n.scale(s.isMag ? 0.04 : 0.025));
                    s.vel = reflect;
                    s.spinPitch *= 0.55f;
                    s.spinYaw *= 0.55f;
                    if (s.bounces == 0) {
                        double dist = mc.player != null ? mc.player.position().distanceTo(s.pos) : 0.0;
                        float clinkVol = computeShellDropVolume(dist);
                        if (clinkVol > 0.001f) {
                            level.playLocalSound(s.pos.x, s.pos.y, s.pos.z,
                                PgSounds.WEAPON_SHELL_CLINK.get(), SoundSource.PLAYERS,
                                s.isMag ? clinkVol * 1.25f : clinkVol, s.soundPitch, false);
                        }
                        if (s.isMag) {
                            level.playLocalSound(s.pos.x, s.pos.y, s.pos.z,
                                SoundEvents.ARMOR_EQUIP_IRON.value(), SoundSource.PLAYERS,
                                0.14f, 0.72f + RNG.nextFloat() * 0.10f, false);
                        }
                    }
                    s.bounces++;
                    if (s.vel.lengthSqr() < 0.0018 || s.bounces >= 4) {
                        s.asleep = true;
                        s.vel = Vec3.ZERO;
                    }
                } else {
                    s.pos = nextPos;
                    s.pitch += s.spinPitch;
                    s.yaw += s.spinYaw;
                }
            }
        }

        double dt = 0.25;
        synchronized (TRACERS) {
            Iterator<BulletTracer> it = TRACERS.iterator();
            while (it.hasNext()) {
                BulletTracer t = it.next();
                t.prevPos = t.pos;
                if (!t.alive || t.ticksAlive >= 45) {
                    it.remove();
                    continue;
                }
                double stepDrag = Math.pow(t.airDrag, dt);
                for (int sub = 0; sub < 4; sub++) {
                    Vec3 nextVel = t.vel.scale(stepDrag).add(0.0, -t.gravity * dt, 0.0);
                    Vec3 end = t.pos.add(nextVel.scale(dt));
                    BlockHitResult hit = level.clip(new ClipContext(
                        t.pos, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
                    t.vel = nextVel;
                    if (hit.getType() == HitResult.Type.BLOCK && !level.getBlockState(hit.getBlockPos()).isAir()) {
                        t.pos = hit.getLocation();
                        t.alive = false;
                        break;
                    }
                    t.pos = end;
                    t.visualOffset = t.visualOffset.scale(0.72);
                }
                t.ticksAlive++;
            }
        }
    }

    private static void tickHeatWisps(Minecraft mc, Level level) {
        Player p = mc.player;
        if (p == null || !p.isAlive()) return;
        ItemStack held = p.getMainHandItem();
        if (!GunDataHelper.isNativeGun(held)) return;
        float heat = GunDataHelper.getBarrelHeat(held);
        if (heat <= 0.35f) return;

        long now = System.currentTimeMillis();
        long interval = heat > 0.70f ? 65L : 150L;
        if (now - lastHeatSmokeTickMs < interval) return;
        lastHeatSmokeTickMs = now;

        WeaponDefinition def = GunDataHelper.resolveWeapon(held);
        String wid = def != null ? def.id() : GunDataHelper.getGunId(held);
        WeaponDefinition.WeaponSockets sockets = def != null
            ? def.sockets()
            : WeaponDefinition.WeaponSockets.defaultsFor(WeaponCategory.PISTOL, "glock_17");
        boolean fp = mc.options.getCameraType().isFirstPerson();
        if (fp) {
            addFirstPersonWisp(heat > 0.70f ? 0.7f : 0.45f);
            return;
        }
        Vec3 muzzle = ClientGunAnim.computeWorldSocket(p, wid, sockets.muzzlePos(), 1.0f, false);
        addSmallSmoke(muzzle, (RNG.nextDouble() - 0.5) * 0.006, 0.016 + heat * 0.014, (RNG.nextDouble() - 0.5) * 0.006);
    }

    @SubscribeEvent
    public static void onRenderLevel(SubmitCustomGeometryEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;

        var camState = event.getLevelRenderState().cameraRenderState;
        float m11 = camState.projectionMatrix.m11();
        if (m11 > 0.05f) {
            float worldFovDeg = (float) Math.toDegrees(2.0 * Math.atan(1.0 / m11));
            WeaponTransformHelper.updateFovCalibration(camState.hudFov, worldFovDeg);
        }

        float pt = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        Vec3 cam = camState.pos;
        PoseStack ps = event.getPoseStack();

        long nowMs = System.currentTimeMillis();
        List<EjectedShell> shellSnap;
        synchronized (SHELLS) {
            shellSnap = new ArrayList<>(SHELLS);
        }
        if (!shellSnap.isEmpty()) {
            for (EjectedShell s : shellSnap) {
                long age = nowMs - s.spawnMs;
                float fadeScale = age > (SHELL_LIFETIME_MS - 900L)
                    ? Mth.clamp((SHELL_LIFETIME_MS - age) / 900.0f, 0.0f, 1.0f) : 1.0f;
                if (fadeScale <= 0.02f) continue;
                Vec3 p = s.prevPos.lerp(s.pos, pt);
                ps.pushPose();
                ps.translate(p.x - cam.x, p.y - cam.y, p.z - cam.z);
                // 旋轉跟位置一樣用 partialTick 插值（自旋角度是每 tick 累加、不繞回 360，直接線性內插）
                ps.rotate(Axis.YP.rotationDegrees(Mth.lerp(pt, s.prevYaw, s.yaw)));
                ps.rotate(Axis.XP.rotationDegrees(s.asleep ? 90.0f : Mth.lerp(pt, s.prevPitch, s.pitch)));
                float sc = s.renderScale * fadeScale;
                ps.scale(sc, sc, sc);
                PgClientCompat.submitItem(s.stack, ItemDisplayContext.FIXED, ps,
                    event.getSubmitNodeCollector(), LightCoordsUtil.FULL_BRIGHT, 0);
                ps.popPose();
            }
        }

        List<BulletTracer> tracerSnap;
        synchronized (TRACERS) {
            tracerSnap = new ArrayList<>(TRACERS);
        }
        List<MuzzleFlashFx> flashSnap;
        long nowNs = System.nanoTime();
        synchronized (FLASHES) {
            FLASHES.removeIf(f -> nowNs >= f.expireNs);
            flashSnap = new ArrayList<>(FLASHES);
        }
        List<ImpactDecal> decalSnap;
        synchronized (DECALS) {
            decalSnap = new ArrayList<>(DECALS);
        }
        if (tracerSnap.isEmpty() && flashSnap.isEmpty() && decalSnap.isEmpty()) return;

        ps.pushPose();
        ps.translate(-cam.x, -cam.y, -cam.z);
        if (!decalSnap.isEmpty() || !tracerSnap.isEmpty()) {
            event.getSubmitNodeCollector().submitCustomGeometry(ps, RenderTypes.debugQuads(), (pose, vc) -> {
                Matrix4f m = pose.pose();
                for (ImpactDecal d : decalSnap) {
                    renderThermalDecal(vc, m, d, nowMs);
                }
                for (BulletTracer t : tracerSnap) {
                    renderTracerRibbon(vc, m, t, pt);
                }
            });
        }
        for (MuzzleFlashFx f : flashSnap) {
            event.getSubmitNodeCollector().submitCustomGeometry(
                ps, RenderTypes.entityTranslucentEmissive(MUZZLE_FLASH_TEX[f.variant]),
                (pose, vc) -> renderMuzzleStarburst(vc, pose, f, nowNs)
            );
        }
        ps.popPose();
    }

    /** 繪製高溫冷卻漸變彈孔貼花（0~1.2s 高溫亮橘紅 -> 1.2~3.5s 漸變焦黑 -> 13~15s 淡出）。 */
    private static void renderThermalDecal(VertexConsumer vc, Matrix4f m, ImpactDecal d, long nowMs) {
        float ageSec = Math.max(0.0f, (nowMs - d.spawnMs) / 1000.0f);
        if (ageSec >= 15.0f) return;

        float fadeAlpha = ageSec <= 13.0f ? 1.0f : Mth.clamp(1.0f - (ageSec - 13.0f) / 2.0f, 0.0f, 1.0f);
        if (fadeAlpha <= 0.02f) return;

        Vec3 u = d.uAxis;
        Vec3 v = d.vAxis;
        Vec3 nLift1 = d.normal.scale(0.0005);
        Vec3 nLift2 = d.normal.scale(0.0010);

        // 1. 外圈焦黑撞擊環＋十字放射細裂紋
        float rOuter = d.radius;
        addSurfaceQuad(vc, m, d.pos, u.scale(rOuter), v.scale(rOuter),
            0.09f, 0.08f, 0.08f, 0.85f * fadeAlpha);
        // 兩條放射裂紋條
        addSurfaceQuad(vc, m, d.pos.add(nLift1), u.scale(rOuter * 1.45), v.scale(rOuter * 0.16),
            0.06f, 0.06f, 0.06f, 0.72f * fadeAlpha);
        addSurfaceQuad(vc, m, d.pos.add(nLift1), u.scale(rOuter * 0.16), v.scale(rOuter * 1.45),
            0.06f, 0.06f, 0.06f, 0.72f * fadeAlpha);

        // 2. 中心高溫餘燼 -> 深焦黑弾坑動態色階漸變
        float rInner = rOuter * 0.56f;
        float heatR, heatG, heatB;
        if (ageSec < 1.2f) {
            float t = ageSec / 1.2f;
            heatR = Mth.lerp(t, 1.0f, 0.96f);
            heatG = Mth.lerp(t, 0.52f, 0.28f);
            heatB = Mth.lerp(t, 0.10f, 0.04f);
        } else if (ageSec < 3.5f) {
            float t = (ageSec - 1.2f) / 2.3f;
            float cool = t * t;
            heatR = Mth.lerp(cool, 0.96f, 0.05f);
            heatG = Mth.lerp(cool, 0.28f, 0.04f);
            heatB = Mth.lerp(cool, 0.04f, 0.04f);
        } else {
            heatR = 0.04f;
            heatG = 0.04f;
            heatB = 0.05f;
        }
        addSurfaceQuad(vc, m, d.pos.add(nLift2), u.scale(rInner), v.scale(rInner),
            heatR, heatG, heatB, 0.96f * fadeAlpha);
    }

    private static void addSurfaceQuad(VertexConsumer vc, Matrix4f m, Vec3 c, Vec3 u, Vec3 v,
                                       float r, float g, float b, float a) {
        Vec3 p0 = c.subtract(u).subtract(v);
        Vec3 p1 = c.add(u).subtract(v);
        Vec3 p2 = c.add(u).add(v);
        Vec3 p3 = c.subtract(u).add(v);
        addQuad(vc, m, p0, p1, p2, p3, r, g, b, a);
    }

    /** 繪製發光長條矩型方柱，尾端嚴格截斷於 max(槍口起點距離, 當前飛行距離 - 光條長度)，絕不向後穿透槍身。 */
    private static void renderTracerRibbon(VertexConsumer vc, Matrix4f m, BulletTracer t, float pt) {
        Vec3 head = t.prevPos.lerp(t.pos, pt).add(t.visualOffset);
        Vec3 dir = t.vel.lengthSqr() > 1e-6 ? t.vel.normalize() : new Vec3(0, 0, 1);

        double forwardDist = head.subtract(t.muzzleAnchor).dot(dir);
        if (forwardDist <= 0.03) return;
        double clampedLen = Math.min(t.length, forwardDist);
        Vec3 tail = head.subtract(dir.scale(clampedLen));

        Vec3 upRef = Math.abs(dir.y) > 0.96 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 u = dir.cross(upRef).normalize().scale(t.width * 0.5);
        Vec3 v = dir.cross(u).normalize().scale(t.width * 0.5);

        float r = ((t.colorRgb >> 16) & 255) / 255.0f;
        float g = ((t.colorRgb >> 8) & 255) / 255.0f;
        float b = (t.colorRgb & 255) / 255.0f;
        float alpha = Math.max(0.20f, 0.92f - t.ticksAlive * 0.025f);

        addOrientedBox(vc, m, tail, head, u, v, r, g, b, alpha);
    }

    private static void renderMuzzleStarburst(VertexConsumer vc, PoseStack.Pose pose, MuzzleFlashFx f, long nowNs) {
        float lifeFrac = Mth.clamp((f.expireNs - nowNs) / (float) FLASH_DURATION_NS, 0.0f, 1.0f);
        if (lifeFrac <= 0.01f) return;
        Vec3 dir = f.forward.lengthSqr() > 1e-6 ? f.forward.normalize() : new Vec3(0, 0, -1);
        Vec3 ref = Math.abs(dir.y) > 0.96 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 rx = dir.cross(ref).normalize();
        Vec3 ry = dir.cross(rx).normalize();
        emitVolumetricFlash(vc, pose, f.pos, rx, ry, dir, f.rollRad, f.scale, lifeFrac, f.suppressed);
    }

    /** 繪製多角度 3D 體積火焰噴射錐（3 片縱向交錯火舌 + 2 片正交火環薔薇），支援雙面全亮貼圖渲染。 */
    private static void emitVolumetricFlash(VertexConsumer vc, PoseStack.Pose pose,
                                            Vec3 origin, Vec3 rx, Vec3 ry, Vec3 forward,
                                            float rollRad, float scale, float lifeFrac, boolean suppressed) {
        emitVolumetricFlash(vc, pose, origin, rx, ry, forward, rollRad, scale, lifeFrac, suppressed, 1.0f);
    }

    private static void emitVolumetricFlash(VertexConsumer vc, PoseStack.Pose pose,
                                            Vec3 origin, Vec3 rx, Vec3 ry, Vec3 forward,
                                            float rollRad, float scale, float lifeFrac, boolean suppressed,
                                            float alphaMul) {
        double jetLen = (0.28 + 0.09 * lifeFrac) * scale;
        double finR = (0.145 + 0.04 * lifeFrac) * scale;
        double discR1 = (0.135 + 0.045 * lifeFrac) * scale;
        double discR2 = (0.095 + 0.03 * lifeFrac) * scale;

        int r = suppressed ? 210 : 255;
        int g = suppressed ? 195 : 246;
        int b = suppressed ? 175 : 230;
        int alpha = Mth.clamp(Math.round((suppressed ? 115 : 245) * lifeFrac * alphaMul), 0, 255);
        if (alpha <= 4) return;

        // 1. 三層交錯縱向火焰噴射舌片（從槍口冠緣沿砲口軸往前高速噴射，側視／斜視皆呈飽滿火錐）
        Vec3 backOff = origin.subtract(forward.scale(0.012 * scale));
        Vec3 tipOff = origin.add(forward.scale(jetLen));
        for (int k = 0; k < 3; k++) {
            double ang = rollRad + k * (Math.PI / 3.0);
            Vec3 radial = rx.scale(Math.cos(ang)).add(ry.scale(Math.sin(ang))).scale(finR);
            Vec3 b0 = backOff.subtract(radial);
            Vec3 b1 = backOff.add(radial);
            Vec3 t0 = tipOff.subtract(radial);
            Vec3 t1 = tipOff.add(radial);
            addTexQuadDoubleSided(vc, pose, b0, b1, t1, t0, 0f, 0.50f, 1f, 0.0f, r, g, b, alpha);
        }

        // 2. 兩層錯角正面氣流星芒片（直視／ADS 視角完整呈現多瓣不規則燃氣花型）
        Vec3 c1 = origin.add(forward.scale(0.025 * scale));
        emitRotatedRosette(vc, pose, c1, rx, ry, rollRad, discR1, r, g, b, alpha);
        Vec3 c2 = origin.add(forward.scale(0.068 * scale));
        emitRotatedRosette(vc, pose, c2, rx, ry, rollRad + 0.85f, discR2, 255, Math.min(255, g + 8), Math.min(255, b + 15),
            Math.max(10, Math.round(alpha * 0.82f)));
    }

    private static void emitRotatedRosette(VertexConsumer vc, PoseStack.Pose pose,
                                           Vec3 center, Vec3 rx, Vec3 ry,
                                           float rollRad, double radius,
                                           int r, int g, int b, int a) {
        double c = Math.cos(rollRad) * radius;
        double s = Math.sin(rollRad) * radius;
        Vec3 u = rx.scale(c).add(ry.scale(s));
        Vec3 v = rx.scale(-s).add(ry.scale(c));
        Vec3 p0 = center.subtract(u).subtract(v);
        Vec3 p1 = center.add(u).subtract(v);
        Vec3 p2 = center.add(u).add(v);
        Vec3 p3 = center.subtract(u).add(v);
        addTexQuadDoubleSided(vc, pose, p0, p1, p2, p3, 0f, 0f, 1f, 1f, r, g, b, a);
    }

    private static void addTexQuadDoubleSided(VertexConsumer vc, PoseStack.Pose pose,
                                              Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3,
                                              float u0, float v0, float u1, float v1,
                                              int r, int g, int b, int a) {
        addTexVertex(vc, pose, p0, u0, v0, r, g, b, a);
        addTexVertex(vc, pose, p1, u1, v0, r, g, b, a);
        addTexVertex(vc, pose, p2, u1, v1, r, g, b, a);
        addTexVertex(vc, pose, p3, u0, v1, r, g, b, a);

        addTexVertex(vc, pose, p3, u0, v1, r, g, b, a);
        addTexVertex(vc, pose, p2, u1, v1, r, g, b, a);
        addTexVertex(vc, pose, p1, u1, v0, r, g, b, a);
        addTexVertex(vc, pose, p0, u0, v0, r, g, b, a);
    }

    private static void addTexVertex(VertexConsumer vc, PoseStack.Pose pose, Vec3 p,
                                     float u, float v, int r, int g, int b, int a) {
        vc.addVertex(pose, (float) p.x, (float) p.y, (float) p.z)
            .setColor(r, g, b, a)
            .setUv(u, v)
            .setOverlay(OverlayTexture.NO_OVERLAY)
            .setLight(LightCoordsUtil.FULL_BRIGHT)
            .setNormal(pose, 0.0f, 1.0f, 0.0f);
    }

    private static void addOrientedBox(VertexConsumer vc, Matrix4f m, Vec3 p0, Vec3 p1, Vec3 u, Vec3 v,
                                       float r, float g, float b, float a) {
        Vec3 a0 = p0.subtract(u).subtract(v);
        Vec3 b0 = p0.add(u).subtract(v);
        Vec3 c0 = p0.add(u).add(v);
        Vec3 d0 = p0.subtract(u).add(v);

        Vec3 a1 = p1.subtract(u).subtract(v);
        Vec3 b1 = p1.add(u).subtract(v);
        Vec3 c1 = p1.add(u).add(v);
        Vec3 d1 = p1.subtract(u).add(v);

        addQuad(vc, m, a0, b0, b1, a1, r, g, b, a);
        addQuad(vc, m, b0, c0, c1, b1, r, g, b, a);
        addQuad(vc, m, c0, d0, d1, c1, r, g, b, a);
        addQuad(vc, m, d0, a0, a1, d1, r, g, b, a);
    }

    private static void addQuad(VertexConsumer vc, Matrix4f m, Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3,
                                float r, float g, float b, float a) {
        vc.addVertex(m, (float) p0.x, (float) p0.y, (float) p0.z).setColor(r, g, b, a);
        vc.addVertex(m, (float) p1.x, (float) p1.y, (float) p1.z).setColor(r, g, b, a);
        vc.addVertex(m, (float) p2.x, (float) p2.y, (float) p2.z).setColor(r, g, b, a);
        vc.addVertex(m, (float) p3.x, (float) p3.y, (float) p3.z).setColor(r, g, b, a);
    }
}
