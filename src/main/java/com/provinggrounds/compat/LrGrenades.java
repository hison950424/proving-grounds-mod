package com.provinggrounds.compat;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Optional;

/**
 * 檔案: LrGrenades.java
 * 目的: 在指定位置生成 LR Tactical 的手雷實體（閃光絆線用）。反射呼叫；版本不符或沒裝模組時回傳 false，由呼叫端用備用做法。
 */
public final class LrGrenades {

    private LrGrenades() {}

    /** 生成一顆引信 life tick 的閃光彈，算在 thrower 頭上。 */
    public static boolean spawnFlash(ServerLevel level, Vec3 pos, LivingEntity thrower, Vec3 motion, int life) {
        try {
            // LR Tactical 的投擲物都是 lrtactical:throwable ＋ NBT ThrowableId，沒有各自的物品
            Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation("lrtactical", "throwable"));
            if (item == null || item == Items.AIR) return false;
            ItemStack stack = new ItemStack(item);
            stack.getOrCreateTag().putString("ThrowableId", "lrtactical:flash_grenade");
            Object throwable = Class.forName("me.xjqsh.lrtactical.api.item.IThrowable").getMethod("of", ItemStack.class).invoke(null, stack);
            if (throwable == null) return false;
            Object found = throwable.getClass().getMethod("getThrowableIndex", ItemStack.class).invoke(throwable, stack);
            if (!(found instanceof Optional<?> index) || index.isEmpty()) return false;
            Object made = index.get().getClass().getMethod("createEntity", ItemStack.class, LivingEntity.class).invoke(index.get(), stack, thrower);
            if (!(made instanceof Entity e)) return false;
            setLife(e, life);
            if (e instanceof Projectile p) p.setOwner(thrower);
            e.setPos(pos.x, pos.y, pos.z);
            e.setDeltaMovement(motion);
            return level.addFreshEntity(e);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            return false;
        }
    }

    private static void setLife(Entity e, int life) throws NoSuchMethodException, IllegalAccessException, InvocationTargetException {
        Method m = e.getClass().getMethod("setLife", int.class);
        m.invoke(e, life);
    }
}
