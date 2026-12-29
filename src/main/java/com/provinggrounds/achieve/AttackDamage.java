package com.provinggrounds.achieve;

import com.provinggrounds.special.SpecialType;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;

import javax.annotation.Nullable;

/**
 * 檔案: AttackDamage.java
 * 目的: 特殊道具造成的傷害來源（第 35 批）。種類與擊殺歸屬跟原本完全相同，只多記「真正的使用者」，
 *   讓成就分得出：①這不是用刀打的（道具傷害也是 player_attack 類型）；②被自己的道具害死（對自己與隊友的傷害原本不掛使用者）。
 *   第 37 批：另記是哪一種特殊道具（type）或哪一個物品（icon，例如燃燒彈火場），擊殺／倒地通知的武器圖示用它，
 *   不再顯示手上拿的刀或槍；兩者皆 null ＝ 沒有指定圖示，照舊顯示手上的東西。
 */
public final class AttackDamage extends DamageSource {

    @Nullable public final Entity user;
    @Nullable public final SpecialType type;
    @Nullable public final Item icon;

    private AttackDamage(DamageSource base, @Nullable Entity user, @Nullable SpecialType type, @Nullable Item icon) {
        super(base.typeHolder(), base.getDirectEntity(), base.getEntity());
        this.user = user;
        this.type = type;
        this.icon = icon;
    }

    public static DamageSource of(DamageSource base, @Nullable Entity user) { return new AttackDamage(base, user, null, null); }

    /** 特殊道具的傷害：type 是造成傷害的那一種道具。 */
    public static DamageSource of(DamageSource base, @Nullable Entity user, @Nullable SpecialType type) { return new AttackDamage(base, user, type, null); }

    /** 非特殊道具但要指定圖示的傷害（燃燒彈火場）。 */
    public static DamageSource of(DamageSource base, @Nullable Entity user, @Nullable Item icon) { return new AttackDamage(base, user, null, icon); }
}
