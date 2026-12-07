package com.provinggrounds.mixin;

import com.provinggrounds.config.PGConfig;
import com.provinggrounds.core.EvoShieldSystem;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 檔案: ItemStackMixin.java
 * 目的: 所有防具（ArmorItem）的最大耐久度乘上設定倍率 armor_durability_multiplier（預設 2.0，計畫書 A14）。
 *       改在 ItemStack.getMaxDamage()，物品欄的耐久條、提示文字、壞掉的判斷都會自動跟著變，不用改物品資料。
 *       伺服器設定會在登入時同步到客戶端，兩邊算出來的值相同。
 *   為什麼用 Mixin：耐久上限由原版物品類別決定，Forge 沒有對應的事件可以改。
 *   方法名稱同時寫開發環境的名稱（getMaxDamage）與正式環境的 SRG 名稱（m_41776_），
 *   不需要 refmap；找不到其中一個不會報錯（defaultRequire = 0）。
 */
@Mixin(ItemStack.class)
public abstract class ItemStackMixin {

    /** 大逃殺防具耐久倍率（計畫書 AG-01）：保留 40%。 */
    @org.spongepowered.asm.mixin.Unique
    private static final float BR_ARMOR_DURABILITY = 0.4f;

    @org.spongepowered.asm.mixin.Unique
    private static boolean provinggrounds$brActive() {
        try {
            if (net.neoforged.fml.loading.FMLEnvironment.getDist() == net.neoforged.api.distmarker.Dist.CLIENT) {
                return com.provinggrounds.client.ClientBRState.active();
            }
            return com.provinggrounds.modes.BattleRoyaleMode.get().isRunning();
        } catch (Throwable t) {
            return false; // 模式還沒初始化（主畫面等）：當作沒有大逃殺
        }
    }

    @Inject(method = "getMaxDamage", at = @At("RETURN"), cancellable = true)
    private void provinggrounds$armorDurability(CallbackInfoReturnable<Integer> cir) {
        ItemStack self = (ItemStack) (Object) this;
        if (self.getItem() instanceof com.provinggrounds.gun.PgGunItem) {
            cir.setReturnValue(0);
            return;
        }
        if (!EvoShieldSystem.isArmorStack(self)) return;
        double mult;
        try {
            mult = PGConfig.SERVER.armorDurabilityMultiplier.get();
        } catch (IllegalStateException e) {
            return; // 設定還沒載入（例如主畫面）：用原版耐久
        }
        // 護甲修復包：每件護甲耐久上限 +25%（不可疊加）
        boolean boosted = com.provinggrounds.data.helper.PgItemDataHelper.getInt(self, com.provinggrounds.special.SpecialUse.DURA_TAG, 0) > 0;
        double bonus = 0;
        if (boosted) {
            try { bonus = PGConfig.SERVER.special.armorRepairDuraBonus.get(); } catch (IllegalStateException e) { bonus = 0.25; }
        }
        // 計畫書 AG-01：大逃殺進行中（雙端各自判斷：伺服器看對局階段、客戶端看同步下來的階段）所有防具改為原數值 × 0.4，
        // 在現行耐久（原版 × armor_durability_multiplier）上再乘 0.4；公式 max(1, round(原版耐久 × 全域倍率 × 0.4))，護甲修復包的 +25% 仍疊在後面。
        if (provinggrounds$brActive()) {
            int base = cir.getReturnValue(); // RETURN 時回傳的是原版值（全域倍率尚未套用）
            double scaled = Math.max(1, Math.round(base * mult * BR_ARMOR_DURABILITY)) * (1 + bonus); // 現行耐久（原版 × 全域倍率）再 × 0.4
            cir.setReturnValue((int) Math.max(1, Math.round(scaled)));
            return;
        }
        if (mult != 1.0 || bonus != 0) cir.setReturnValue((int) Math.round(cir.getReturnValue() * mult * (1 + bonus)));
    }
}
