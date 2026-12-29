package com.provinggrounds.mixin;

import com.google.gson.JsonElement;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.ServerAdvancementManager;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

/**
 * 檔案: AdvancementsOffMixin.java
 * 目的: 移除所有原版（與其他模組、槍包）的進度（第 35 批）：讀取資料包時把進度清單清空，伺服器上一個都不會有，
 *   所以不會觸發、不會跳通知、也不會在聊天室廣播。模組自己的成就在 achieve/ 套件，與這裡無關。
 *   方法要寫完整描述子：同名的還有一個參數是 Object 的橋接方法。
 */
@Mixin(ServerAdvancementManager.class)
public abstract class AdvancementsOffMixin {

    @Inject(method = {
        "apply(Ljava/util/Map;Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/util/profiling/ProfilerFiller;)V",
        "m_5787_(Ljava/util/Map;Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/util/profiling/ProfilerFiller;)V"
    }, at = @At("HEAD"), remap = false)
    private void provinggrounds$noAdvancements(Map<ResourceLocation, JsonElement> map, ResourceManager manager, ProfilerFiller profiler, CallbackInfo ci) {
        map.clear();
    }
}
