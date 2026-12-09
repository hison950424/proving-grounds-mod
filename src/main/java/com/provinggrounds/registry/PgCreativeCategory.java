package com.provinggrounds.registry;

import com.provinggrounds.gun.PgAmmoItem;
import com.provinggrounds.gun.PgAttachmentItem;
import com.provinggrounds.gun.PgGunItem;
import com.provinggrounds.item.AdminToolItem;
import com.provinggrounds.item.AiTacticalAnalyzerItem;
import com.provinggrounds.item.PgMedkitItem;
import com.provinggrounds.item.PgMeleeItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import javax.annotation.Nullable;

import java.util.Map;

/**
 * 檔案: PgCreativeCategory.java
 * 目的: 創造模式分頁分類。每個已註冊物品都會落到其中一類（或刻意隱藏），由 {@link PGBlocks} 的六個分頁
 *       掃描 PGBlocks.ITEMS 與 SpecialRegistry.ITEMS 的全部註冊項自動擺放，新物品不必再手動加進分頁清單。
 *
 * 決定順序（{@link #resolve}）：
 *   1. {@link #OVERRIDES} 依物品 id 明確標記（例外狀況，例如模型專用物品要隱藏）；
 *   2. 物品類別實作 {@link Marked}（新物品類別建議用這個「標記分類」）；
 *   3. 既有物品類別的預設對應（{@link #byType}）；
 *   4. 方塊物品 → 管理與建築；其他 → 戰術道具。
 */
public enum PgCreativeCategory {
    /** 槍械與近戰武器（槍械依 data/provinggrounds/weapons 的每把定義各展開一個） */
    WEAPONS("weapons"),
    /** 配件（依 data/provinggrounds/attachments 的每個定義各展開一個） */
    ATTACHMENTS("attachments"),
    AMMO("ammo"),
    MEDICAL("medical"),
    /** 投擲物、閃光盾、背包、護甲電池、降落傘、復活牌與特殊道具等其餘裝備 */
    TACTICAL("tactical_gear"),
    /** 管理員工具、AI 分析儀與所有方塊（箱子、祭壇、跑酷、戰術玻璃…） */
    ADMIN("admin_tools"),
    /** 只給模型或渲染用、不該出現在創造清單的物品 */
    HIDDEN(null);

    /** 新物品類別實作這個介面即可指定分頁。 */
    public interface Marked {
        PgCreativeCategory creativeCategory();
    }

    /** 依物品 id（不含命名空間）明確指定分類。 */
    public static final Map<String, PgCreativeCategory> OVERRIDES = Map.of(
        "parachute_canopy", HIDDEN,           // 降落傘傘衣模型，只給渲染用
        "revive_card", TACTICAL,
        "knockback_shield_held", TACTICAL
    );

    /** 分頁註冊名（provinggrounds:&lt;tabId&gt;）；HIDDEN 為 null。 */
    @Nullable public final String tabId;

    PgCreativeCategory(@Nullable String tabId) {
        this.tabId = tabId;
    }

    /** 本地化鍵 itemGroup.provinggrounds.&lt;tabId&gt;。 */
    public String translationKey() {
        return "itemGroup.provinggrounds." + tabId;
    }

    /** 純邏輯：依上面的決定順序算出分類。 */
    public static PgCreativeCategory resolve(String id, @Nullable PgCreativeCategory marked,
                                             @Nullable PgCreativeCategory typeDefault, boolean blockItem) {
        PgCreativeCategory override = OVERRIDES.get(id);
        if (override != null) return override;
        if (marked != null) return marked;
        if (typeDefault != null) return typeDefault;
        return blockItem ? ADMIN : TACTICAL;
    }

    public static PgCreativeCategory of(String id, Item item) {
        PgCreativeCategory marked = item instanceof Marked m ? m.creativeCategory() : null;
        return resolve(id, marked, byType(item), item instanceof BlockItem);
    }

    /** 既有物品類別的預設分類；不在表內的交給 {@link #resolve} 的最後一條規則。 */
    @Nullable
    static PgCreativeCategory byType(Item item) {
        if (item instanceof PgGunItem || item instanceof PgMeleeItem) return WEAPONS;
        if (item instanceof PgAttachmentItem) return ATTACHMENTS;
        if (item instanceof PgAmmoItem) return AMMO;
        if (item instanceof PgMedkitItem) return MEDICAL;
        if (item instanceof AdminToolItem || item instanceof AiTacticalAnalyzerItem) return ADMIN;
        return null;
    }
}
