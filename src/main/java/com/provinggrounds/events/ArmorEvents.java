package com.provinggrounds.events;

import com.provinggrounds.config.PGConfig;
import com.provinggrounds.core.EvoShieldSystem;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.ArmorMaterials;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.HashMap;
import java.util.Map;

/**
 * 檔案: ArmorEvents.java
 * 目的: 判斷傷害打中哪個部位，交給進化護甲（core/EvoShieldSystem）用那個部位的護盾擋（伺服器端）。
 *
 * TACZ 的子彈傷害流程（已確認 1.1.8）：
 *   1. 算出傷害（距離衰減 × 爆頭倍率），觸發 EntityHurtByGunEvent.Pre（帶爆頭判定）。
 *   2. 依槍的穿甲率拆成「一般」與「穿甲」兩次扣血；兩次都打在同一個部位的護盾上。
 *
 * 規則：
 *   - 被打中的部位（Hitbox.armorSlotHit）：頭 → 頭盔、身體與手 → 胸甲、腳上半 → 護腿、腳下 1/3 → 靴子。
 *     判斷不出來時：爆頭 → 頭盔，其他 → 胸甲。
 *   - 玩家與 AI 敵人：先扣該部位護盾，打穿的部分直接扣血；不再用材質防彈百分比，也不扣耐久。
 *   - 其他實體（分身、斷線留下的身體）沒有護盾：一般子彈照舊減該材質的防彈比例（bulletproof_*），耐久只扣那一件。
 *   - 原版「全身護甲加總」的減傷不套用（mixin/ArmorAbsorbMixin）。
 */
public class ArmorEvents {

    private static final TagKey<DamageType> BULLETS =
        com.provinggrounds.compat.GunCompat.BULLET_DAMAGE;

    /** 最近一次命中（同一 tick、同一顆子彈才算數）。key = 被打實體的 id。 */
    private record Hit(int bulletId, boolean headshot, long gameTime, @javax.annotation.Nullable EquipmentSlot slot) {}
    private static final Map<Integer, Hit> HITS = new HashMap<>();

    /** TACZ 命中事件（扣血之前）呼叫，記下是否爆頭。 */
    public static void recordHit(Entity target, Entity bullet, boolean headshot) {
        long now = target.level().getGameTime();
        if (HITS.size() > 512) HITS.values().removeIf(h -> h.gameTime() != now); // 清掉舊紀錄
        net.minecraft.world.phys.Vec3 v = bullet.getDeltaMovement();
        EquipmentSlot slot = com.provinggrounds.core.Hitbox.armorSlotHit(target, bullet.position().subtract(v), bullet.position().add(v));
        HITS.put(target.getId(), new Hit(bullet.getId(), headshot, now, slot));
    }

    /** 玩家（含 AI 敵人）：由進化護甲的護盾處理，原版護甲減傷與耐久都不套用（虛空與 /kill 除外）。 */
    public static boolean handlesArmor(LivingEntity target, DamageSource source) {
        if (target instanceof net.minecraft.server.level.ServerPlayer) return EvoShieldSystem.handlesDamage(source);
        return bulletproof(source);
    }

    /** 玩家以外的實體（例如分身、斷線留下的身體）：子彈照舊用材質防彈比例。 */
    private static boolean bulletproof(DamageSource source) {
        try {
            return PGConfig.SERVER.bulletproofEnabled.get() && source.is(BULLETS) && !source.is(DamageTypeTags.BYPASSES_ARMOR);
        } catch (IllegalStateException e) {
            return false;
        }
    }

    /** 要比職業加減傷、訓練場歸零、擬態解除等（NORMAL 以前）晚跑：護盾只擋最後算出來的傷害。 */
    @SubscribeEvent(priority = EventPriority.LOW)
    public void onHurt(LivingHurtEvent event) {
        DamageSource source = event.getSource();
        LivingEntity target = event.getEntity();
        if (target.level().isClientSide || event.getAmount() <= 0 || !handlesArmor(target, source)) return;

        EquipmentSlot slot = lookupSlot(target, source);
        if (slot == null) slot = Boolean.TRUE.equals(lookupHeadshot(target, source)) ? EquipmentSlot.HEAD : EquipmentSlot.CHEST;
        float amount = event.getAmount();
        ItemStack piece = target.getItemBySlot(slot);
        if (target instanceof net.minecraft.server.level.ServerPlayer) {
            if (source.is(BULLETS)) amount *= (float) EvoShieldSystem.bulletMultiplier(target.getItemBySlot(EquipmentSlot.CHEST)); // 強化護甲修復包
            // 特殊彈匣（第 8 批）：對護盾與對血量各有倍率。先用護盾倍率算進護盾，打穿溢出的血量傷害再換成血量倍率
            com.provinggrounds.core.SpecialMags.Effect mag = source.is(BULLETS) ? com.provinggrounds.core.SpecialMags.of(source.getDirectEntity(), source.getEntity()) : null;
            float fs = mag == null ? 1f : (float) mag.shield(), fh = mag == null ? 1f : (float) mag.hp();
            float out = EvoShieldSystem.processHurt(target, source, amount * fs, slot);
            if (mag != null && fs != fh) out = out * fh / fs;
            event.setAmount(out);
            if (mag != null && mag.burn() && source.getEntity() instanceof net.minecraft.server.level.ServerPlayer shooter
                    && shooter != target && !com.provinggrounds.special.Engines.ally(shooter, target)) {
                com.provinggrounds.core.BulletBurn.hit(target, shooter); // 燃燒彈匣：命中開始（或重設）燃燒 5 秒
            }
            return;
        }
        if (!(piece.getItem() instanceof ArmorItem armor)) return; // 那個部位沒穿：不減傷
        PGConfig cfg = PGConfig.SERVER;
        float reduced = (float) (amount * (1.0 - fullSetReduction(armor.getMaterial(), cfg)));
        if (!cfg.bulletIgnoresVanillaArmor.get()) { // 預設 true：子彈只算防彈率，不吃原版護甲值
            reduced = net.minecraft.world.damagesource.CombatRules.getDamageAfterAbsorb(reduced, armor.getDefense(), armor.getToughness());
        }
        event.setAmount(Math.max(0, reduced));
        final EquipmentSlot s = slot;
        piece.hurtAndBreak(Math.max(1, (int) (amount / 4.0f)), target, e -> e.broadcastBreakEvent(s)); // 耐久只扣被打中的那一件
    }

    /** 這次傷害打中的部位；沒有紀錄或判斷不出來回傳 null。 */
    @javax.annotation.Nullable
    private static EquipmentSlot lookupSlot(LivingEntity target, DamageSource source) {
        Hit hit = HITS.get(target.getId());
        if (hit == null || hit.gameTime() != target.level().getGameTime()) return null;
        Entity direct = source.getDirectEntity();
        if (direct != null && direct.getId() != hit.bulletId()) return null;
        return hit.slot();
    }

    /** 給擊殺提示用：這次傷害是不是爆頭（沒有紀錄回傳 null）。 */
    public static Boolean wasHeadshot(LivingEntity target, DamageSource source) { return lookupHeadshot(target, source); }

    /** 這次傷害是不是爆頭；沒有對應的命中紀錄就回傳 null。 */
    private static Boolean lookupHeadshot(LivingEntity target, DamageSource source) {
        Hit hit = HITS.get(target.getId());
        if (hit == null || hit.gameTime() != target.level().getGameTime()) return null;
        Entity direct = source.getDirectEntity();
        if (direct != null && direct.getId() != hit.bulletId()) return null;
        return hit.headshot();
    }

    /** 該材質「穿全套」的減傷比例；其他模組的防具不在表上就是 0。 */
    private static double fullSetReduction(ArmorMaterial m, PGConfig cfg) {
        if (m == ArmorMaterials.LEATHER)   return cfg.bulletproofLeather.get();
        if (m == ArmorMaterials.CHAIN)     return cfg.bulletproofChainmail.get();
        if (m == ArmorMaterials.IRON)      return cfg.bulletproofIron.get();
        if (m == ArmorMaterials.GOLD)      return cfg.bulletproofGold.get();
        if (m == ArmorMaterials.DIAMOND)   return cfg.bulletproofDiamond.get();
        if (m == ArmorMaterials.NETHERITE) return cfg.bulletproofNetherite.get();
        if (m == ArmorMaterials.TURTLE)    return cfg.bulletproofTurtle.get();
        return 0;
    }
}
