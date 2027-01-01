package com.provinggrounds.special;

import javax.annotation.Nullable;

/**
 * 檔案: SpecialPreviewSpec.java
 * 目的: 特殊道具「按 Q 拿起 → 右鍵施放」的規格表（雙端共用、不碰客戶端類別，方便單元測試）。取自 0cbf2ed 的 AX-03／AY-09。
 *   所有特殊道具預設都走這個流程，新增道具不用另外登記：
 *     - 一般道具：點右鍵立刻施放。
 *     - 投擲類（isThrowable：反彈球、傳送珠、火焰鑽頭、黑洞、碰到就停的球）：按住右鍵預備、放開丟出。新的球要在 throwSpeed 補初速，伺服器丟出也用這個值。
 *     - 需要顯示施放範圍的道具：在 profileOf 補一列。
 */
public final class SpecialPreviewSpec {

    /** 施放目標處的預覽形狀。 */
    public enum PreviewShape {
        /** 圓形範圍。 */
        ZONE_RING,
        /** 牆或通道。 */
        WALL_BOX,
        /** 直立光柱。 */
        COLUMN_PRISM,
        /** 放在地上的東西。 */
        DEPLOY_BOX,
        /** 直線。 */
        BEAM_RAY
    }

    /** maxRange：直線類的最遠距離（球類照彈道算，不看這個）；其餘為預覽圖形的尺寸。 */
    public record Profile(PreviewShape shape, double maxRange, double radius, double width, double height) {}

    private SpecialPreviewSpec() {}

    /** 右鍵要「按住預備、放開丟出」的投擲類。 */
    public static boolean isThrowable(@Nullable SpecialType type) {
        return type != null && (type.isBounceBall() || type == SpecialType.WARP_PEARL || type == SpecialType.FIRE_DRILL
            || type == SpecialType.BLACK_HOLE || stopsOnHit(type));
    }

    /**
     * 需要「先拿出、再確認」的道具：丟出類（炸彈包除外，它按一下就丟）、靠準心指定位置的幾種，
     * 以及所有要放在地上的道具（地雷、假箱、速成鷹架，見 isPlacement）；維持「按鍵拿起、右鍵施放」並顯示預覽。
     * 其餘全部按特殊道具鍵立刻使用，不拿起、不畫預覽。
     */
    public static boolean needsAim(@Nullable SpecialType type) {
        if (type == null) return false;
        if (isThrowable(type) && type != SpecialType.BOMB_PACK) return true;
        if (isPlacement(type)) return true;
        return type == SpecialType.THOR_HAMMER || type == SpecialType.THOR_HAMMER_PLUS || type == SpecialType.RESKYDIVE_TARGET
            || type == SpecialType.CHICKEN_STRIKE || type == SpecialType.FIRE_WALL || type == SpecialType.GRAPPLE_HOOK
            || type == SpecialType.PHASE_TUNNEL || type == SpecialType.FOLD_COVER || type == SpecialType.SKY_BRIDGE;
    }

    /**
     * 「放在自己面前或腳下」的放置類：拿出後預覽實際放下的樣子，右鍵確認才放。
     * 方塊類（摺疊掩體、空橋、速成鷹架、假箱）畫實際方塊輪廓；地雷畫放置點與觸發範圍。
     * 丟出去才放的結構、水泥、絆線、線圈、跳板一樣屬於放置類，但走投擲流程（預覽畫在預測落點，見 placesBlocks／isDevicePlacement）。
     */
    public static boolean isPlacement(@Nullable SpecialType type) {
        return type != null && (type.isMine() || type.isFakeCrate() || type == SpecialType.QUICK_TOWER
            || type == SpecialType.FOLD_COVER || type == SpecialType.SKY_BRIDGE);
    }

    /** 預覽要畫成實際方塊輪廓的道具（站著放：掩體、空橋、鷹架、假箱；投擲放：泡沫、碉堡、違章建築、衝天柱、路障、樓梯、水泥）。 */
    public static boolean placesBlocks(@Nullable SpecialType type) {
        return type != null && (type.isFakeCrate() || type == SpecialType.FOLD_COVER || type == SpecialType.SKY_BRIDGE || type == SpecialType.QUICK_TOWER
            || type == SpecialType.QUICK_CEMENT || type == SpecialType.STRUCTURAL_FOAM || type == SpecialType.BLAST_BUNKER
            || type == SpecialType.ILLEGAL_SHACK || type == SpecialType.GROUND_PILLAR || type == SpecialType.ROADWORKS || type == SpecialType.HOGWARTS_STAIRS);
    }

    /** 預覽畫成「放置點方框＋作用範圍圈」的裝置：地雷、絆線節點、靜電線圈、彈簧跳板。 */
    public static boolean isDevicePlacement(@Nullable SpecialType type) {
        return type != null && (type.isMine() || type.isTripwire() || type == SpecialType.STATIC_COIL || type == SpecialType.SPRING_PAD);
    }

    /**
     * 飛行規則與手榴彈完全相同的丟出類（初速、出手點、重力、空氣阻力、反彈力度都用 core/ThrowPhysics，拋法跟著左鍵的高拋／低拋）。
     * 例外（飛行方式是道具本身的特色）：傳送珠、火焰鑽頭、微型黑洞不受重力。
     */
    public static boolean grenadeFlight(@Nullable SpecialType type) {
        return isThrowable(type) && type != SpecialType.WARP_PEARL && type != SpecialType.FIRE_DRILL && type != SpecialType.BLACK_HOLE;
    }

    /** 碰到方塊就停住或觸發、完全不反彈的投擲物。 */
    public static boolean stopsOnHit(SpecialType type) {
        return type == SpecialType.SONIC_BOMB || type == SpecialType.BOMB_PACK || type.isStructureThrow() || type.isTripwire();
    }

    /** 投擲初速（格／tick）；0 = 不是固定初速的投擲物（傳送珠看設定檔）。 */
    public static float throwSpeed(SpecialType type) {
        return switch (type) {
            case SNOW_WALL -> 1.5f;
            case WIND_BOMB, SONIC_BOMB -> 1.4f;
            case MAGNET_GRENADE -> 1.35f;
            case ROOT_ORB, UPDRAFT, SPRING_PAD, STINK_BOMB, DRAGON_BOMB, SLOW_BALL, QUICK_CEMENT, FREEZE_BOMB, STATIC_COIL,
                 FLASH_TRIPWIRE, QUAKE_TRIPWIRE, ROOT_TRIPWIRE, STRUCTURAL_FOAM, BLAST_BUNKER, ILLEGAL_SHACK, GROUND_PILLAR, ROADWORKS, HOGWARTS_STAIRS, HEDGE_MAZE -> 1.3f;
            case GAS_GRENADE, FIRE_DRILL -> 1.2f;
            case BOMB_PACK -> 1.1f;
            case BLACK_HOLE -> 0.275f;
            default -> 0f;
        };
    }

    /** 拿著時要畫的施放範圍；null = 不用畫（自身增益、偵測、以自己為中心的全體效果）。 */
    @Nullable
    public static Profile profileOf(@Nullable SpecialType type) {
        if (type == null) return null;
        return switch (type) {
            case THOR_HAMMER, THOR_HAMMER_PLUS -> new Profile(PreviewShape.ZONE_RING, 100, 10, 0, 3);
            case RESKYDIVE_TARGET -> new Profile(PreviewShape.ZONE_RING, 100, 5, 0, 3);
            case SMOKE_BURST -> new Profile(PreviewShape.ZONE_RING, 0, 8, 0, 3.2);
            case MAGNET_GRENADE -> new Profile(PreviewShape.ZONE_RING, 0, 5, 0, 1.6);
            case GAS_GRENADE -> new Profile(PreviewShape.DEPLOY_BOX, 0, 0, 3, 2.5);
            case ROOT_ORB -> new Profile(PreviewShape.ZONE_RING, 0, 4.5, 0, 1.6);
            case WIND_BOMB -> new Profile(PreviewShape.ZONE_RING, 0, 2.5, 0, 1.6);
            case WARP_PEARL -> new Profile(PreviewShape.BEAM_RAY, 35, 0.6, 0, 1.8);
            case GRAPPLE_HOOK -> new Profile(PreviewShape.BEAM_RAY, 15, 0.45, 0, 0.45);
            case FIRE_DRILL -> new Profile(PreviewShape.BEAM_RAY, 60, 0.6, 0, 0.6);
            case SNOW_WALL -> new Profile(PreviewShape.WALL_BOX, 15, 0, 1, 4);
            case BLIND_ORB -> new Profile(PreviewShape.WALL_BOX, 1.5, 0, 3, 3);
            case PHASE_TUNNEL -> new Profile(PreviewShape.WALL_BOX, 3.5, 0, 2, 2);
            case UPDRAFT -> new Profile(PreviewShape.COLUMN_PRISM, 0, 1.5, 0, 17);
            case SPRING_PAD -> new Profile(PreviewShape.DEPLOY_BOX, 0, 0.9, 1.5, 0.45);
            case RECON_MINE, LAND_MINE, FIRE_MINE, SHOCK_MINE -> new Profile(PreviewShape.DEPLOY_BOX, 0, 3, 0.8, 0.4);
            case FAKE_CRATE_LOW, FAKE_CRATE_MID, FAKE_CRATE_HIGH -> new Profile(PreviewShape.DEPLOY_BOX, 0, 0, 1, 1);
            case FREEZE_BOMB, STINK_BOMB, SLOW_BALL -> new Profile(PreviewShape.ZONE_RING, 0, 5, 0, 1.6);
            case DRAGON_BOMB -> new Profile(PreviewShape.ZONE_RING, 0, 3.5, 0, 1.6);
            case SONIC_BOMB -> new Profile(PreviewShape.ZONE_RING, 0, AssaultSpecials.SONIC_RADIUS, 0, 1.6);
            case STATIC_COIL -> new Profile(PreviewShape.ZONE_RING, 0, 6, 0, 1.8);
            case BOMB_PACK -> new Profile(PreviewShape.ZONE_RING, 0, AssaultSpecials.BOMB_RADIUS, 0, 1.5);
            case CHICKEN_STRIKE -> new Profile(PreviewShape.ZONE_RING, 25, 4, 0, 2.5);
            case BLACK_HOLE -> new Profile(PreviewShape.ZONE_RING, 24, AssaultSpecials.HOLE_RADIUS, 0, 1.8);
            case FIRE_WALL -> new Profile(PreviewShape.WALL_BOX, 15, 0, 0.3, 4);
            case FAKE_SOUND -> new Profile(PreviewShape.ZONE_RING, 0, 15, 0, 0.6);
            case QUICK_CEMENT -> new Profile(PreviewShape.WALL_BOX, 0, 0, 1, 2);
            case STRUCTURAL_FOAM -> new Profile(PreviewShape.ZONE_RING, 0, StructureSpecials.FOAM_RADIUS, 0, 1.6);
            case BLAST_BUNKER -> new Profile(PreviewShape.ZONE_RING, 0, 3.5, 0, 1.6);
            case ILLEGAL_SHACK -> new Profile(PreviewShape.ZONE_RING, 0, 2.8, 0, 1.6);
            case GROUND_PILLAR -> new Profile(PreviewShape.ZONE_RING, 0, 1.4, 0, 1.6);
            case ROADWORKS -> new Profile(PreviewShape.ZONE_RING, 0, 3.5, 0, 1.0);
            case HOGWARTS_STAIRS -> new Profile(PreviewShape.ZONE_RING, 0, 2.4, 0, 1.6);
            case HEDGE_MAZE -> new Profile(PreviewShape.ZONE_RING, 0, 19.5, 0, 3.5); // 預設 19 格＝39×39（設定 maze_cells 改了預覽不跟著變）
            case SKY_BRIDGE -> new Profile(PreviewShape.WALL_BOX, 10, 0, 2, 1);
            case FOLD_COVER -> new Profile(PreviewShape.WALL_BOX, 0, 0, 1, 1.5);
            case FLASH_TRIPWIRE, QUAKE_TRIPWIRE, ROOT_TRIPWIRE -> new Profile(PreviewShape.BEAM_RAY, 0, 0.25, 0, 0.25);
            default -> null;
        };
    }

    /** 同步封包用：0 = 沒拿著，其餘為種類順序 + 1。 */
    public static int encodeSyncCode(@Nullable SpecialType type) {
        return type == null ? 0 : type.ordinal() + 1;
    }

    @Nullable
    public static SpecialType decodeSyncCode(int code) {
        SpecialType[] all = SpecialType.values();
        return code <= 0 || code > all.length ? null : all[code - 1];
    }
}
