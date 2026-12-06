package com.provinggrounds.special;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * 檔案: KnockbackShieldItem.java
 * 目的: 擊退盾穿戴後拿在主手的盾（計畫書 4 的 9 號）。耐久 500，擋下的傷害扣耐久。
 *   客戶端手臂姿勢與盾牌渲染於 Stage 3 ClientModEvents 中以 RegisterClientExtensionsEvent 註冊。
 */
public class KnockbackShieldItem extends Item {

    public KnockbackShieldItem(Properties props) {
        super(props);
    }
}
