package com.provinggrounds.compat;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import java.util.function.Predicate;

/**
 * 檔案: GunAdapter.java
 * 目的: 槍械適配層介面。核心程式只認這個介面，不直接 import 任何槍械模組。
 *       目前實作：TaczGunAdapter（TACZ）。之後換成自製槍械時，新增一個實作即可。
 */
public interface GunAdapter {

    /** 適配的槍械系統名稱（記錄用）。 */
    String name();

    /**
     * 註冊攔截：當 blocked 對開槍者回傳 true 時，取消開槍、近戰、換彈。
     * @return 是否成功掛上
     */
    boolean registerBlocker(Predicate<LivingEntity> blocked);

    /** 子彈命中通知（伺服器端，在扣血之前）：被打的實體、子彈實體、是否爆頭。 */
    @FunctionalInterface
    interface HitListener {
        void onHit(Entity target, Entity bullet, boolean headshot);
    }

    /**
     * 註冊命中通知（防彈計算用來判斷爆頭）。
     * @return 是否成功掛上
     */
    boolean registerHitListener(HitListener listener);

    /** 命中過濾（伺服器端，在扣血之前）：回傳 false 代表「其實沒打中」，這次傷害取消。 */
    @FunctionalInterface
    interface HitFilter {
        boolean accept(Entity target, Entity bullet);
    }

    /**
     * 註冊命中過濾（精準命中判定用）。
     * @return 是否成功掛上
     */
    default boolean registerHitFilter(HitFilter filter) { return false; }

    /** 子彈打到方塊通知（伺服器端，在槍械模組處理之前，例如打破玻璃之前）。 */
    @FunctionalInterface
    interface BlockHitListener {
        /** damage＝這一發打在玩家身上會顯示的傷害（已含槍械平衡與距離；取不到時為 0）。 */
        void onBlockHit(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos, net.minecraft.world.level.block.state.BlockState state, float damage);
    }

    /**
     * 註冊子彈打到方塊的通知（記錄被打破的玻璃，每局開始時修回去）。
     * @return 是否成功掛上
     */
    boolean registerBlockHitListener(BlockHitListener listener);

    /** 目前載入的所有槍 ID（字串）。 */
    default java.util.Set<String> allGunIds() { return java.util.Set.of(); }

    /** 判斷物品是不是槍、是手槍還是大型槍（兩端都可呼叫）。 */
    default GunClass classify(net.minecraft.world.item.ItemStack stack) { return GunClass.NONE; }

    /** 這個物品是不是槍械配件（瞄具、槍口、握把、槍托、雷射、擴充彈匣…；子彈不算）。兩端都可呼叫。 */
    default boolean isAttachment(net.minecraft.world.item.ItemStack stack) { return false; }

    /** 配件的部位名稱；查不到回傳 null。 */
    default String attachmentType(net.minecraft.world.item.ItemStack attachment) { return null; }

    /** 配件 ID；查不到回傳 null。 */
    default String attachmentId(net.minecraft.world.item.ItemStack attachment) { return null; }

    /** 槍上某部位的配件 ID；空著回傳空字串，查不到回傳 null。 */
    default String installedAttachmentId(net.minecraft.world.item.ItemStack gun, String type) { return null; }

    /** 這把槍能不能裝這個配件（只看能不能裝，不管槍上是不是已經裝了同類型）。兩端都可呼叫。 */
    default boolean canAttach(net.minecraft.world.item.ItemStack gun, net.minecraft.world.item.ItemStack attachment) { return false; }

    /**
     * 把配件裝到槍上（伺服器端；會改動 gun）。
     * @return 換下來的舊配件（沒有舊配件時是空物品）；裝不上時回傳 null
     */
    @javax.annotation.Nullable
    default net.minecraft.world.item.ItemStack installAttachment(net.minecraft.world.entity.player.Player player,
            net.minecraft.world.item.ItemStack gun, net.minecraft.world.item.ItemStack attachment) { return null; }

    /**
     * 把槍上所有配件拆下來（伺服器端；會改動 gun）。有配件鎖的槍不拆（回傳空清單）。
     * 拆下擴充彈匣時，槍裡的子彈照 TACZ 行為退給玩家。
     */
    default java.util.List<net.minecraft.world.item.ItemStack> removeAttachments(net.minecraft.world.entity.player.Player player,
            net.minecraft.world.item.ItemStack gun) { return java.util.List.of(); }

    /** 槍上某部位目前裝的配件（複本；空著或查不到回傳空物品）。兩端都可呼叫。 */
    default net.minecraft.world.item.ItemStack installedAttachmentStack(net.minecraft.world.item.ItemStack gun, String type) { return net.minecraft.world.item.ItemStack.EMPTY; }

    /** 這把槍有哪些配件部位可以裝（SCOPE、MUZZLE…）；查不到回傳空清單。兩端都可呼叫。 */
    default java.util.List<String> allowedAttachmentTypes(net.minecraft.world.item.ItemStack gun) { return java.util.List.of(); }

    /** 只拆槍上某個部位的配件（伺服器端；會改動 gun）。回傳拆下的配件，拆不下回傳空物品。 */
    default net.minecraft.world.item.ItemStack removeAttachment(net.minecraft.world.entity.player.Player player,
            net.minecraft.world.item.ItemStack gun, String type) { return net.minecraft.world.item.ItemStack.EMPTY; }

    /** 這把槍有沒有裝消音器（槍口配件 ID 含 silencer／suppressor）。兩端都可呼叫。 */
    default boolean isSilenced(net.minecraft.world.item.ItemStack gun) { return false; }

    /** 槍的類型（pistol、shotgun、smg、rifle、mg、sniper、rpg…）；不是槍回傳 null。 */
    @javax.annotation.Nullable
    default String gunType(net.minecraft.world.item.ItemStack stack) { return null; }

    /** 這個類型的所有槍 ID（槍械模式用）。 */
    default java.util.List<net.minecraft.resources.ResourceLocation> gunsOfType(String type) { return java.util.List.of(); }

    /** 做出一把槍（預設射擊模式、空彈匣）；做不出來回傳空物品。 */
    default net.minecraft.world.item.ItemStack createGun(net.minecraft.resources.ResourceLocation gunId) { return net.minecraft.world.item.ItemStack.EMPTY; }

    /** 補上這把槍的出廠內建配件（跟創造模式拿槍一樣，含消音器）；已有的部位不動，不是槍或沒有內建配件就不做事。 */
    default void applyFactoryAttachments(net.minecraft.world.item.ItemStack gun) {}

    /** 做一把上好子彈的槍（彈匣滿、膛內一發）；fireMode 是射擊模式名稱（AUTO、SEMI…，null = 預設）。 */
    default net.minecraft.world.item.ItemStack createLoadedGun(net.minecraft.resources.ResourceLocation gunId, @javax.annotation.Nullable String fireMode) { return createGun(gunId); }

    /** 把一把槍裝滿子彈（給玩家前用）。 */
    default void fillAmmo(net.minecraft.world.item.ItemStack gun) {}

    /** 客戶端：告訴槍械模組這一刻是在介面裡畫槍（要用完整模型，不要用遠處的簡化模型）。 */
    default void markGuiRender() {}

    /** 彈匣容量（算上擴充彈匣）；查不到回傳 0。 */
    default int magazineWithAttachments(net.minecraft.world.item.ItemStack gun) { return 0; }

    /** 某個部位的所有配件 ID（照槍械包的排序，不含隱藏的）。 */
    default java.util.List<String> attachmentsOfType(String type) { return java.util.List.of(); }

    /** 做出裝好這些配件、彈匣全滿的槍；裝不上的配件略過。lock＝鎖住配件，不能再拆裝。 */
    default net.minecraft.world.item.ItemStack buildGun(net.minecraft.resources.ResourceLocation gunId, java.util.Collection<String> attachments, boolean lock) {
        return createLoadedGun(gunId, null);
    }

    /** 槍的原始數值（槍械平衡用）；查不到回傳 null。 */
    @javax.annotation.Nullable
    default com.provinggrounds.core.GunBalance.Stats gunStats(net.minecraft.resources.ResourceLocation gunId) { return null; }

    /**
     * 註冊傷害調整（伺服器端，子彈命中、扣血之前）：依槍與距離重新計算這一發的傷害與爆頭倍率。
     * @return 是否成功掛上
     */
    default boolean registerDamageBalancer() { return false; }

    /** 槍的 ID（例如 tacz:ak47）；不是槍時回傳 null。 */
    @javax.annotation.Nullable
    default net.minecraft.resources.ResourceLocation gunId(net.minecraft.world.item.ItemStack stack) { return null; }

    /**
     * 在實體的位置播放這把槍的射擊聲（伺服器端呼叫，附近的玩家都聽得到；假槍聲用）。
     * @return 是否成功（失敗時呼叫端改用原版音效）
     */
    default boolean playGunSound(net.minecraft.world.entity.Entity at, net.minecraft.world.item.ItemStack gun) { return false; }

    /** 註冊「真的開了一槍」的通知（沒被取消才算；兩端都會觸發）。@return 是否成功掛上 */
    default boolean registerShootListener(java.util.function.Consumer<LivingEntity> listener) { return false; }

    /** 實體目前的開鏡進度（0 = 腰射、1 = 完全開鏡；兩端都可呼叫）。 */
    default float aimProgress(LivingEntity entity) { return 0f; }

    /** 中斷開鏡／換彈等持槍動作（例如攀爬收起武器時）。 */
    default void cancelGunAction(LivingEntity entity) {}
}

