package com.provinggrounds.core;

import net.minecraft.advancements.AdvancementHolder;

/**
 * 檔案: VanillaAdvancements.java
 * 目的: 決定哪些進度要停用（PlayerAdvancementsMixin 使用）。
 *   有畫面資訊（display）的才是玩家看得到的「成就」；沒有 display 的是配方解鎖與資料包觸發器，保留。
 */
public final class VanillaAdvancements {

    private VanillaAdvancements() {}

    public static boolean isBlocked(AdvancementHolder holder) {
        return holder.value().display().isPresent();
    }
}
