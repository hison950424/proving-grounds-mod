package com.provinggrounds.compat;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.events.ArmorEvents;
import com.provinggrounds.modes.br.BRDowned;
import net.minecraftforge.fml.ModList;

/**
 * 檔案: GunCompat.java
 * 目的: 在模組設定階段挑選並啟用槍械適配層（有裝哪個槍械模組就用哪個）。
 *       倒地中的玩家不能開槍、近戰、換彈。
 */
public final class GunCompat {

    private static GunAdapter active;

    /**
     * 子彈造成的傷害類型（資料驅動：data/provinggrounds/tags/damage_type/bullets.json，目前包含 #tacz:bullets）。
     * 日後換成自製槍械時只改這個標籤檔。
     */
    public static final net.minecraft.tags.TagKey<net.minecraft.world.damagesource.DamageType> BULLET_DAMAGE =
        net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.DAMAGE_TYPE,
            new net.minecraft.resources.ResourceLocation(ProvingGroundsMod.MOD_ID, "bullets"));

    /** 物品分類標籤（資料驅動，data/provinggrounds/tags/items/）：彈藥、配件、近戰。 */
    public static final net.minecraft.tags.TagKey<net.minecraft.world.item.Item> AMMO = itemTag("ammo"), ATTACHMENT = itemTag("attachment"), MELEE = itemTag("melee");

    private static net.minecraft.tags.TagKey<net.minecraft.world.item.Item> itemTag(String name) {
        return net.minecraft.tags.ItemTags.create(new net.minecraft.resources.ResourceLocation(ProvingGroundsMod.MOD_ID, name));
    }

    private GunCompat() {}

    /** 是不是槍械配件；優先判斷原生 PgAttachmentItem，其次才查外部適配層。 */
    public static boolean isAttachment(net.minecraft.world.item.ItemStack stack) {
        if (com.provinggrounds.gun.GunDataHelper.isNativeAttachment(stack)) return true;
        return active != null && active.isAttachment(stack);
    }

    /** 這把槍能不能裝這個配件；沒有槍械模組時一律 false。 */
    public static boolean canAttach(net.minecraft.world.item.ItemStack gun, net.minecraft.world.item.ItemStack attachment) {
        if (com.provinggrounds.gun.GunDataHelper.isNativeGun(gun) && com.provinggrounds.gun.GunDataHelper.isNativeAttachment(attachment)) {
            var w = com.provinggrounds.gun.GunDataHelper.resolveWeapon(gun);
            String aid = com.provinggrounds.gun.GunDataHelper.getAttachmentItemId(attachment);
            var ad = aid == null ? null : com.provinggrounds.gun.GunDefinitionRegistry.getAttachment(aid);
            return w != null && ad != null && w.isAttachmentAllowed(ad.slot(), ad.id());
        }
        return active != null && active.canAttach(gun, attachment);
    }

    /** 配件的部位（SCOPE、MUZZLE、GRIP、MAGAZINE、STOCK）；查不到回傳 null。 */
    @javax.annotation.Nullable
    public static String attachmentType(net.minecraft.world.item.ItemStack attachment) {
        if (com.provinggrounds.gun.GunDataHelper.isNativeAttachment(attachment)
                && attachment.getItem() instanceof com.provinggrounds.gun.PgAttachmentItem pgAtt) {
            return pgAtt.slot().name();
        }
        return active == null ? null : active.attachmentType(attachment);
    }

    /** 配件 ID；查不到回傳 null。 */
    @javax.annotation.Nullable
    public static String attachmentId(net.minecraft.world.item.ItemStack attachment) {
        if (com.provinggrounds.gun.GunDataHelper.isNativeAttachment(attachment)) {
            return com.provinggrounds.gun.GunDataHelper.getAttachmentItemId(attachment);
        }
        return active == null ? null : active.attachmentId(attachment);
    }

    /** 槍上某部位目前裝的配件 ID；空著回傳空字串，查不到回傳 null。 */
    @javax.annotation.Nullable
    public static String installedAttachmentId(net.minecraft.world.item.ItemStack gun, String type) {
        if (com.provinggrounds.gun.GunDataHelper.isNativeGun(gun)) {
            var slot = com.provinggrounds.gun.AttachmentSlot.fromString(type);
            if (slot == null) return null;
            String id = com.provinggrounds.gun.GunDataHelper.getAttachment(gun, slot);
            return id == null ? "" : id;
        }
        return active == null || gun.isEmpty() ? null : active.installedAttachmentId(gun, type);
    }

    /** 這把槍一個彈匣的容量；查不到回傳 0。 */
    public static int magazineSize(net.minecraft.world.item.ItemStack gun) {
        if (com.provinggrounds.gun.GunDataHelper.isNativeGun(gun)) {
            return com.provinggrounds.gun.GunDataHelper.getMaxMagazine(gun);
        }
        if (active == null || gun.isEmpty()) return 0;
        var id = active.gunId(gun);
        var stats = id == null ? null : active.gunStats(id);
        return stats == null ? 0 : stats.magazine();
    }

    /** 物品的槍械分類；優先識別原生 PgGunItem。 */
    public static GunClass classify(net.minecraft.world.item.ItemStack stack) {
        if (com.provinggrounds.gun.GunDataHelper.isNativeGun(stack)) {
            var def = com.provinggrounds.gun.GunDataHelper.resolveWeapon(stack);
            return (def != null && def.category().isSidearm()) ? GunClass.PISTOL : GunClass.LARGE;
        }
        return active == null ? GunClass.NONE : active.classify(stack);
    }

    /** 把配件裝到槍上；回傳換下來的舊配件（可能是空物品），裝不上回傳 null。 */
    @javax.annotation.Nullable
    public static net.minecraft.world.item.ItemStack installAttachment(net.minecraft.world.entity.player.Player p,
            net.minecraft.world.item.ItemStack gun, net.minecraft.world.item.ItemStack attachment) {
        return active == null ? null : active.installAttachment(p, gun, attachment);
    }

    @javax.annotation.Nullable
    public static String gunType(net.minecraft.world.item.ItemStack stack) {
        if (com.provinggrounds.gun.GunDataHelper.isNativeGun(stack)) {
            var def = com.provinggrounds.gun.GunDataHelper.resolveWeapon(stack);
            return def == null ? null : def.category().key;
        }
        return active == null ? null : active.gunType(stack);
    }

    public static java.util.List<net.minecraft.resources.ResourceLocation> gunsOfType(String type) {
        if (active != null) return active.gunsOfType(type);
        java.util.List<net.minecraft.resources.ResourceLocation> out = new java.util.ArrayList<>();
        for (var w : com.provinggrounds.gun.GunDefinitionRegistry.allWeapons()) {
            if (type == null || type.equalsIgnoreCase(w.category().key) || type.equalsIgnoreCase(w.category().name())) {
                out.add(new net.minecraft.resources.ResourceLocation(ProvingGroundsMod.MOD_ID, w.id()));
            }
        }
        return out;
    }

    public static java.util.Set<String> allGunIds() {
        if (active != null) return active.allGunIds();
        return com.provinggrounds.gun.GunDefinitionRegistry.weaponMap().keySet();
    }

    public static net.minecraft.world.item.ItemStack createGun(net.minecraft.resources.ResourceLocation id) {
        if (id != null && ProvingGroundsMod.MOD_ID.equals(id.getNamespace())) {
            return com.provinggrounds.gun.GunDataHelper.createGunStack(id.getPath(), false);
        }
        return active == null ? net.minecraft.world.item.ItemStack.EMPTY : active.createGun(id);
    }

    /** 上好子彈的槍（團隊死鬥／佔點／槍王之王發槍用）。 */
    public static net.minecraft.world.item.ItemStack createLoadedGun(net.minecraft.resources.ResourceLocation id, @javax.annotation.Nullable String fireMode) {
        if (id != null && ProvingGroundsMod.MOD_ID.equals(id.getNamespace())) {
            var st = com.provinggrounds.gun.GunDataHelper.createGunStack(id.getPath(), true);
            if (fireMode != null && !fireMode.isBlank()) {
                try { com.provinggrounds.gun.GunDataHelper.setFireMode(st, com.provinggrounds.gun.FireMode.fromString(fireMode)); } catch (IllegalArgumentException ignored) {}
            }
            return st;
        }
        return active == null ? net.minecraft.world.item.ItemStack.EMPTY : active.createLoadedGun(id, fireMode);
    }

    /** 把槍裝滿子彈（不是槍就不做事）。 */
    public static void fillAmmo(net.minecraft.world.item.ItemStack gun) {
        if (com.provinggrounds.gun.GunDataHelper.isNativeGun(gun)) {
            int max = com.provinggrounds.gun.GunDataHelper.getMaxMagazine(gun);
            if (max > 0) com.provinggrounds.gun.GunDataHelper.setAmmoCount(gun, max);
            return;
        }
        if (active != null) active.fillAmmo(gun);
    }

    /** 這把槍有沒有裝消音器；沒有槍械模組時一律 false。 */
    public static boolean isSilenced(net.minecraft.world.item.ItemStack gun) {
        if (com.provinggrounds.gun.GunDataHelper.isNativeGun(gun)) {
            String muzzle = com.provinggrounds.gun.GunDataHelper.getAttachment(gun, com.provinggrounds.gun.AttachmentSlot.MUZZLE);
            return muzzle != null && muzzle.contains("suppressor");
        }
        return active != null && !gun.isEmpty() && active.isSilenced(gun);
    }

    /** 原生槍械射擊事件廣播給既有的監聽器（AU-01 / 音效衰減等）。 */
    public static void notifyNativeShoot(@javax.annotation.Nullable net.minecraft.world.entity.LivingEntity shooter) {
        if (shooter == null) return;
        for (var l : SHOOT_LISTENERS) l.accept(shooter);
    }

    /** 這把槍經過槍械平衡後的實際數值（面板顯示用）；不是槍或算不出來回傳 null。 */
    @javax.annotation.Nullable
    public static com.provinggrounds.core.GunBalance.Info balanceInfo(net.minecraft.world.item.ItemStack stack) {
        net.minecraft.resources.ResourceLocation id = gunId(stack);
        return id == null ? null : com.provinggrounds.core.GunBalance.describe(id, active.gunStats(id));
    }

    /** 槍的 ID；原生槍支優先回傳 provinggrounds:<id>。 */
    @javax.annotation.Nullable
    public static net.minecraft.resources.ResourceLocation gunId(net.minecraft.world.item.ItemStack stack) {
        if (com.provinggrounds.gun.GunDataHelper.isNativeGun(stack)) {
            String id = com.provinggrounds.gun.GunDataHelper.getGunId(stack);
            return id == null ? null : new net.minecraft.resources.ResourceLocation(ProvingGroundsMod.MOD_ID, id);
        }
        return active == null ? null : active.gunId(stack);
    }

    /** 在實體的位置播放槍聲；沒有槍械模組或失敗時回傳 false。 */
    public static boolean playGunSound(net.minecraft.world.entity.Entity at, net.minecraft.world.item.ItemStack gun) {
        return active != null && active.playGunSound(at, gun);
    }

    private static final java.util.List<java.util.function.Consumer<net.minecraft.world.entity.LivingEntity>> SHOOT_LISTENERS = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final java.util.Map<java.util.UUID, Long> SERVER_LAST_SHOOT_MS = new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile long clientLastShootMs;
    private static volatile @javax.annotation.Nullable java.util.function.Predicate<net.minecraft.world.entity.LivingEntity> clientTriggerHeld;
    private static final long ACTIVE_SHOOT_WINDOW_MS = 180L;

    /** 每次真的開槍時通知（兩端都會呼叫，用 instanceof ServerPlayer 分辨伺服器端）。 */
    public static void onShoot(java.util.function.Consumer<net.minecraft.world.entity.LivingEntity> listener) { SHOOT_LISTENERS.add(listener); }

    /** 客戶端註冊：目前是否正按住板機（開火鍵）。 */
    public static void setClientTriggerHeld(java.util.function.Predicate<net.minecraft.world.entity.LivingEntity> predicate) {
        clientTriggerHeld = predicate;
    }

    /** 是否正在持續開火（按住板機連射或剛觸發射擊間隔內）。 */
    public static boolean isShooting(@javax.annotation.Nullable net.minecraft.world.entity.LivingEntity e) {
        if (e == null || !holdsGun(e)) return false;
        if (com.provinggrounds.gun.PgWeaponRuntime.isShooting(e)) return true;
        long now = System.currentTimeMillis();
        if (e.level().isClientSide) {
            java.util.function.Predicate<net.minecraft.world.entity.LivingEntity> pred = clientTriggerHeld;
            if (pred != null && pred.test(e)) return true;
            return now - clientLastShootMs <= ACTIVE_SHOOT_WINDOW_MS;
        }
        Long last = SERVER_LAST_SHOOT_MS.get(e.getUUID());
        return last != null && (now - last) <= ACTIVE_SHOOT_WINDOW_MS;
    }

    public static void clearShootState(java.util.UUID id) {
        if (id != null) {
            SERVER_LAST_SHOOT_MS.remove(id);
            com.provinggrounds.gun.PgWeaponRuntime.clearEntity(id);
            com.provinggrounds.gun.PgWeaponFireService.clearEntity(id);
        }
    }

    /** 主手拿的是不是槍。 */
    public static boolean holdsGun(net.minecraft.world.entity.LivingEntity e) {
        return classify(e.getMainHandItem()) != GunClass.NONE;
    }

    /** 實體目前的換彈與開鏡進度（同時相容原生槍械與外部適配層）。 */
    public static boolean isReloading(net.minecraft.world.entity.LivingEntity e) {
        if (com.provinggrounds.gun.PgWeaponRuntime.isReloading(e)) return true;
        return active != null && active.isReloading(e);
    }

    public static float aimProgress(net.minecraft.world.entity.LivingEntity e) {
        if (e != null && com.provinggrounds.gun.GunDataHelper.isNativeGun(e.getMainHandItem())) {
            return com.provinggrounds.gun.PgWeaponRuntime.adsProgress(e);
        }
        return active == null ? 0f : active.aimProgress(e);
    }

    /** 中斷開鏡／換彈等持槍動作（例如攀爬收起武器時）。 */
    public static void cancelGunAction(net.minecraft.world.entity.LivingEntity e) {
        if (active != null && e != null) active.cancelGunAction(e);
    }

    private static volatile Class<?> lrMeleeInterface;
    private static volatile boolean lrMeleeChecked;

    @javax.annotation.Nullable
    private static Class<?> lrMeleeInterface() {
        if (!lrMeleeChecked) {
            try {
                lrMeleeInterface = Class.forName("me.xjqsh.lrtactical.api.item.IMeleeWeapon");
            } catch (Throwable ignored) {
                lrMeleeInterface = null;
            }
            lrMeleeChecked = true;
        }
        return lrMeleeInterface;
    }

    /** 這項物品是不是 lrtactical 的近戰武器（用反射檢查 IMeleeWeapon，沒裝 lrtactical 時回傳 false）。 */
    public static boolean isLrtacticalMelee(net.minecraft.world.item.ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        Class<?> cls = lrMeleeInterface();
        return cls != null && cls.isInstance(stack.getItem());
    }

    public static void init() {

        if (ModList.get().isLoaded("tacz")) {
            GunAdapter adapter = new TaczGunAdapter();
            active = adapter;
            if (adapter.registerBlocker(e -> com.provinggrounds.special.ActionLock.blocksActions(e) || com.provinggrounds.modes.arena.ArenaManager.blocksFire(e)
                    || com.provinggrounds.core.DiveLock.fireLocked(e))) {
                ProvingGroundsMod.LOGGER.info("Gun adapter enabled: {}", adapter.name());
            }
            adapter.registerHitListener(ArmorEvents::recordHit); // 防彈：記錄爆頭
            adapter.registerDamageBalancer(); // 槍械平衡（GunBalance）
            // 精準命中＋友軍誤傷＋領域展開過濾：子彈這一 tick 的路線要打到人物模型，且通過友軍誤傷／領域規則才算數
            adapter.registerHitFilter((target, bullet) -> {
                if (!com.provinggrounds.events.FriendlyFireEvents.allowBulletHit(target, bullet)) return false;
                if (com.provinggrounds.special.Plan9Specials.blocksBullet(target, bullet)) return false;
                net.minecraft.world.phys.Vec3 v = bullet.getDeltaMovement();
                return com.provinggrounds.core.Hitbox.hitsModel(target, bullet.position().subtract(v), bullet.position().add(v));
            });
            adapter.registerBlockHitListener(com.provinggrounds.events.GlassEvents::onBulletHit); // 記錄被子彈打破的玻璃
            adapter.registerShootListener(shooter -> {
                if (shooter != null) {
                    long now = System.currentTimeMillis();
                    if (shooter.level().isClientSide) clientLastShootMs = now;
                    else SERVER_LAST_SHOOT_MS.put(shooter.getUUID(), now);
                }
                for (var l : SHOOT_LISTENERS) l.accept(shooter);
            }); // 開槍通知（中斷讀條與 AU-01 持續射擊追蹤）
            TaczRedraw.register(); // 翻爬後重新拿槍不算收槍時間

        } else {
            ProvingGroundsMod.LOGGER.info("No supported gun mod loaded; gun adapter disabled.");
        }
    }
}
