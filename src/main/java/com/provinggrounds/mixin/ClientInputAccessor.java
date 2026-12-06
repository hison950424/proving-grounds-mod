package com.provinggrounds.mixin;

import net.minecraft.client.player.ClientInput;
import net.minecraft.world.phys.Vec2;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * 檔案: ClientInputAccessor.java
 * 目的: 允許在 MovementInputUpdateEvent 中讀寫 MC 26.3 ClientInput 的 protected moveVector 欄位。
 */
@Mixin(ClientInput.class)
public interface ClientInputAccessor {
    @Accessor("moveVector")
    Vec2 pg$getMoveVector();

    @Accessor("moveVector")
    void pg$setMoveVector(Vec2 moveVector);
}
