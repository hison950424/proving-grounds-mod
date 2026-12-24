package com.provinggrounds.core;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkSource;
import net.minecraft.world.level.entity.LevelEntityGetter;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.ticks.LevelTickAccess;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 測試用的假世界與假玩家（不跑建構子，只有方塊、位置與視角），讓身法判定能用真的方塊形狀整段跑過。 */
abstract class FakeWorld extends Level {

    Map<BlockPos, BlockState> blocks;

    private FakeWorld() {
        super(null, null, null, null, null, true, false, 0L, 0);
    }

    static FakeWorld create() {
        FakeWorld w = allocate(Impl.class);
        w.blocks = new HashMap<>();
        set(Level.class, w, "isClientSide", true);
        return w;
    }

    FakeWorld put(int x, int y, int z, Block block) {
        blocks.put(new BlockPos(x, y, z), block.defaultBlockState());
        return this;
    }

    /** y=-1 整片地板。 */
    FakeWorld floor() {
        for (int x = -4; x <= 4; x++) for (int z = -4; z <= 6; z++) put(x, -1, z, Blocks.STONE);
        return this;
    }

    @Override public BlockState getBlockState(BlockPos pos) { return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState()); }
    @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }

    @Override
    public boolean noCollision(Entity entity, AABB box) {
        for (BlockPos p : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY - 1, box.minZ),
                BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            for (AABB b : getBlockState(p).getCollisionShape(this, p).toAabbs()) if (b.move(p).intersects(box)) return false;
        }
        return true;
    }

    static FakePlayer player(FakeWorld world, double x, double y, double z, float yaw, boolean onGround) {
        FakePlayer p = allocate(FakePlayer.class);
        p.grounded = onGround;
        p.id = UUID.randomUUID();
        set(Entity.class, p, "level", world);
        set(Entity.class, p, "position", new Vec3(x, y, z));
        set(Entity.class, p, "deltaMovement", Vec3.ZERO);
        set(Entity.class, p, "dimensions", EntityDimensions.scalable(0.6f, 1.8f));
        p.setYRot(yaw);
        return p;
    }

    static final class FakePlayer extends Player {
        boolean grounded;
        UUID id;

        private FakePlayer() { super(null, BlockPos.ZERO, 0f, new GameProfile(UUID.randomUUID(), "x")); }

        @Override public boolean isSpectator() { return false; }
        @Override public boolean isLocalPlayer() { return true; }
        @Override public boolean isDescending() { return false; }
        @Override public boolean isShiftKeyDown() { return false; }
        @Override protected boolean getSharedFlag(int flag) { return false; }
        @Override public boolean isCreative() { return false; }
        @Override public UUID getUUID() { return id; }
        @Override public boolean onGround() { return grounded; }
        @Override public Pose getPose() { return Pose.STANDING; }
        @Override public boolean isPassenger() { return false; }
        @Override public boolean isFallFlying() { return false; }
        @Override public boolean isSleeping() { return false; }
        @Override public boolean isInWater() { return false; }
        @Override public boolean isInLava() { return false; }
        @Override public boolean onClimbable() { return false; }
        @Override public Abilities getAbilities() { return new Abilities(); }
        @Override public ItemStack getItemBySlot(EquipmentSlot slot) { return ItemStack.EMPTY; }
        @Override public ItemStack getMainHandItem() { return ItemStack.EMPTY; }
        @Override public void stopUsingItem() {}
    }

    @SuppressWarnings("unchecked")
    private static <T> T allocate(Class<T> type) {
        try {
            Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            return (T) ((sun.misc.Unsafe) f.get(null)).allocateInstance(type);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void set(Class<?> owner, Object target, String name, Object value) {
        try {
            Field f = owner.getDeclaredField(name);
            f.setAccessible(true);
            f.set(target, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** 抽象方法一律用不到。 */
    private static final class Impl extends FakeWorld {
        @Override public void sendBlockUpdated(BlockPos p, BlockState a, BlockState b, int f) {}
        @Override public void playSeededSound(Player p, double x, double y, double z, Holder<SoundEvent> s, SoundSource c, float v, float t, long r) {}
        @Override public void playSeededSound(Player p, Entity e, Holder<SoundEvent> s, SoundSource c, float v, float t, long r) {}
        @Override public String gatherChunkSourceStats() { return ""; }
        @Override public Entity getEntity(int id) { return null; }
        @Override public MapItemSavedData getMapData(String n) { return null; }
        @Override public void setMapData(String n, MapItemSavedData d) {}
        @Override public int getFreeMapId() { return 0; }
        @Override public void destroyBlockProgress(int a, BlockPos p, int b) {}
        @Override public Scoreboard getScoreboard() { return null; }
        @Override public RecipeManager getRecipeManager() { return null; }
        @Override protected LevelEntityGetter<Entity> getEntities() { return null; }
        @Override public LevelTickAccess<Block> getBlockTicks() { return null; }
        @Override public LevelTickAccess<Fluid> getFluidTicks() { return null; }
        @Override public ChunkSource getChunkSource() { return null; }
        @Override public void levelEvent(Player p, int t, BlockPos b, int d) {}
        @Override public void gameEvent(GameEvent e, Vec3 v, GameEvent.Context c) {}
        @Override public List<? extends Player> players() { return List.of(); }
        @Override public FeatureFlagSet enabledFeatures() { return FeatureFlagSet.of(); }
        @Override public RegistryAccess registryAccess() { return RegistryAccess.EMPTY; }
        @Override public float getShade(Direction d, boolean b) { return 1f; }
        @Override public Holder<Biome> getUncachedNoiseBiome(int x, int y, int z) { return null; }
    }
}
