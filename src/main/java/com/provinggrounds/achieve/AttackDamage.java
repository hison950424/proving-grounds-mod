package com.provinggrounds.achieve;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;

import javax.annotation.Nullable;

/**
 * 檔案: AttackDamage.java
 * 目的: 特殊道具造成的傷害來源（第 35 批）。種類與擊殺歸屬跟原本完全相同，只多記「真正的使用者」，
 *   讓成就分得出：①這不是用刀打的（道具傷害也是 player_attack 類型）；②被自己的道具害死（對自己與隊友的傷害原本不掛使用者）。
 */
public final class AttackDamage extends DamageSource {

    @Nullable public final Entity user;

    private AttackDamage(DamageSource base, @Nullable Entity user) {
        super(base.typeHolder(), base.getDirectEntity(), base.getEntity());
        this.user = user;
    }

    public static DamageSource of(DamageSource base, @Nullable Entity user) { return new AttackDamage(base, user); }
}
