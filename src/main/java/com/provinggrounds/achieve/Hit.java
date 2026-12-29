package com.provinggrounds.achieve;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.events.ArmorEvents;
import com.provinggrounds.item.GrenadeEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * 檔案: Hit.java
 * 目的: 致命一擊是怎麼打的（第 35 批）。倒地當下就要記：之後流血死亡時原本的武器、爆頭、距離都查不到了。
 */
record Hit(@Nullable UUID attacker, boolean self, boolean headshot, boolean knife, int gunDistance, @Nullable UUID blast, boolean lastHp) {

    static Hit of(ServerPlayer victim, DamageSource src) {
        Entity by = src.getEntity(), direct = src.getDirectEntity();
        boolean special = src instanceof AttackDamage;
        boolean self = by == victim || src instanceof AttackDamage a && a.user == victim;
        if (!(by instanceof ServerPlayer p) || self) return new Hit(null, self, false, false, 0, null, false);
        boolean bullet = src.is(GunCompat.BULLET_DAMAGE);
        boolean knife = !special && !bullet && direct == by && src.is(DamageTypes.PLAYER_ATTACK) && p.getMainHandItem().is(GunCompat.MELEE);
        boolean blast = direct != null && direct != by && (direct instanceof GrenadeEntity || src.is(DamageTypeTags.IS_EXPLOSION));
        return new Hit(p.getUUID(), false, Boolean.TRUE.equals(ArmorEvents.wasHeadshot(victim, src)), knife,
            bullet && p.level() == victim.level() ? (int) p.distanceTo(victim) : 0,
            blast ? direct.getUUID() : null, p.isAlive() && p.getHealth() <= 1f);
    }
}
