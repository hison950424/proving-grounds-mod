package com.provinggrounds.item;

import com.provinggrounds.core.DiveLock;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;

/**
 * 檔案: GrenadeItem.java（計畫書 44）
 * 目的: 本模組自製定時手榴彈的共用基底：按住右鍵拉環（準備 prepareTicks 之後才丟得出去），繼續按住會掐雷（引信照握住的時間燒，
 *   燒完在手上爆），放開投出 {@link GrenadeEntity}。之後的閃光、燃燒瓶等只要繼承這裡、實作 {@link #explode}。
 *   屬於 provinggrounds:throwable 標籤（第 5 格、投擲物輪盤）。身法中不能丟。
 */
public abstract class GrenadeItem extends Item {

    protected GrenadeItem(Properties props) {
        super(props);
    }

    /** 物品代號（AI 辨認與掐雷表用，格式同 lrtactical 的 ThrowableId）。 */
    public abstract String throwableId();

    /** 準備時間：與第一人稱拔插銷動畫（0.8 秒）同步，拔完前放開不會投出。 */
    public int prepareTicks() { return 8; }

    /** 第一人稱交給 TaCZ 動畫引擎（計畫書 50）；沒裝 TaCZ 或資產沒載入時回傳 null，照舊用 ClientGrenadeHand。 */
    @Override
    public void initializeClient(java.util.function.Consumer<net.minecraftforge.client.extensions.common.IClientItemExtensions> consumer) {
        consumer.accept(new net.minecraftforge.client.extensions.common.IClientItemExtensions() {
            @Override
            public net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer getCustomRenderer() {
                net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer r = com.provinggrounds.compat.PgGrenadeClient.renderer(assetName());
                return r != null ? r : net.minecraftforge.client.extensions.common.IClientItemExtensions.super.getCustomRenderer();
            }
        });
    }

    public int fuseTicks() { return 50; }

    /** 資產名稱（TaCZ 模型 throwable/<名>_geo、貼圖 textures/item/<名>.png）。動畫與狀態機所有手榴彈共用。 */
    public String assetName() { return "frag_grenade"; }

    /** 可不可以掐雷（準備完繼續按住會燒引信）。 */
    public boolean cookable() { return true; }

    /** 丟出時的引信：remaining＝掐雷後剩下的引信 tick（預設照剩餘時間）。 */
    public int throwFuse(int remaining) { return remaining; }

    /** 爆炸後彈體是不是留在場上（煙霧彈：煙散完才移除，煙跟著彈體走）。 */
    public boolean lingers() { return false; }

    /** 掐到引信燒完在手上爆時，是不是改成垂直掉在腳下（煙霧彈用）。 */
    public boolean dropAtFeetOnCook() { return false; }

    /** 往下落地（撞到地板）就立刻爆；撞牆與天花板照常反彈（燃燒彈用）。 */
    public boolean groundDetonate() { return false; }

    /** 碰到方塊或活人就立刻爆（撞擊式）。 */
    public boolean impactDetonate() { return false; }

    /** 出手速度（高拋）；低拋再乘 {@link GrenadeMode#LOW_SPEED_FACTOR}。1.54＝最初 1.1 的 1.4 倍（使用者指示，計畫書 49）。 */
    public float throwSpeed() { return com.provinggrounds.core.ThrowPhysics.BASE_SPEED; }
    /** 高拋出手初速（使用者指定 2.0）；低拋仍是 throwSpeed()×0.65（約 1.0），兩者互不影響。 */
    public static final float HIGH_THROW_SPEED = com.provinggrounds.core.ThrowPhysics.HIGH_SPEED;

    /** 重力、反彈比例與特殊道具丟出類共用（core/ThrowPhysics）。 */
    public float gravity() { return (float) com.provinggrounds.core.ThrowPhysics.GRAVITY; }

    /** 反彈後保留的速度比例。 */
    public float bounce() { return (float) com.provinggrounds.core.ThrowPhysics.BOUNCE; }

    /** 引信燒完時的爆炸（伺服器端）。 */
    public abstract void explode(ServerLevel level, GrenadeEntity grenade);

    /** 直接打中人的傷害；0＝不算。 */
    public float directDamage() { return 0; }

    protected SoundEvent pinSound() { return com.provinggrounds.special.SpecialRegistry.GRENADE_PIN.get(); }

    @Override
    public int getUseDuration(ItemStack stack) {
        return 72000;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.NONE; // 第一人稱不做矛的拉弓位移，手榴彈固定在視野右下
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (DiveLock.weaponsLocked(player)) return InteractionResultHolder.fail(stack);
        // 取出／丟完要等動畫（TaCZ 流程）：伺服器擋住提早使用；客戶端用同一套時間預測，避免畫面先拔銷
        if (!level.isClientSide() ? com.provinggrounds.core.EquipLock.grenadeLocked(player) : com.provinggrounds.ui.ClientGrenadeBusy.busy(player)) return InteractionResultHolder.fail(stack);
        player.startUsingItem(hand);
        if (!level.isClientSide()) {
            level.playSound(null, player.getX(), player.getY() + 1.4, player.getZ(), pinSound(), SoundSource.PLAYERS, 0.8f, 1.0f);
        }
        return InteractionResultHolder.consume(stack);
    }

    /** 掐到引信燒完：在手上爆炸。 */
    @Override
    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remaining) {
        // 引信從拔銷完成（prepareTicks）之後才開始燒
        if (!cookable() || level.isClientSide() || getUseDuration(stack) - remaining - prepareTicks() < fuseTicks()) return;
        entity.stopUsingItem();
        // 時間到：瞬間丟出並爆炸（在眼前約 0.8 格處引爆，同時播出手音效）
        GrenadeEntity g = GrenadeEntity.create(level, entity, stack, throwSpeed(), 1);
        if (dropAtFeetOnCook()) { g.setPos(entity.getX(), entity.getY() + 0.1, entity.getZ()); g.setDeltaMovement(0, 0, 0); }
        else g.setPos(entity.getEyePosition().add(entity.getLookAngle().scale(0.8)).add(0, -0.12, 0));
        level.playSound(null, entity.getX(), entity.getY() + 1.4, entity.getZ(), net.minecraft.sounds.SoundEvents.SNOWBALL_THROW, SoundSource.PLAYERS, 0.8f, 0.8f);
        if (entity instanceof Player p) {
            p.awardStat(Stats.ITEM_USED.get(this));
            if (!p.getAbilities().instabuild) stack.shrink(1);
        } else stack.shrink(1);
        g.detonate();
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeLeft) {
        int held = getUseDuration(stack) - timeLeft;
        if (held < prepareTicks() || DiveLock.weaponsLocked(entity) || level.isClientSide()) return;
        boolean low = entity instanceof Player lp && GrenadeMode.isLow(lp);
        GrenadeEntity.create(level, entity, stack, (low ? throwSpeed() * GrenadeMode.LOW_SPEED_FACTOR : HIGH_THROW_SPEED), Math.max(1, throwFuse(cookable() ? fuseTicks() - (held - prepareTicks()) : fuseTicks())), low);
        level.playSound(null, entity.getX(), entity.getY() + 1.4, entity.getZ(), net.minecraft.sounds.SoundEvents.SNOWBALL_THROW, SoundSource.PLAYERS, 0.8f, 0.8f);
        if (entity instanceof Player p) {
            if (!p.getAbilities().instabuild) com.provinggrounds.core.EquipLock.lockGrenade(p, 7 + com.provinggrounds.core.EquipLock.GRENADE_DRAW); // 甩出＋收手 7＋取下一顆（取出時間），和第一人稱動畫同長
            p.awardStat(Stats.ITEM_USED.get(this));
            if (p.getAbilities().instabuild) return;
        }
        stack.shrink(1);
    }
}
