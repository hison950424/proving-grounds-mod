package com.provinggrounds.gun;

import com.google.gson.JsonElement;
import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.util.profiling.ProfilerFiller;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Consumer;

/**
 * 檔案: GunJsonReloadListeners.java
 * 目的: 計畫書 47-02 / 49-04 伺服器端 JSON 資源包重載器：
 *   讀取 data/provinggrounds/weapons/*.json 與 data/provinggrounds/attachments/*.json。
 */
public final class GunJsonReloadListeners {

    private GunJsonReloadListeners() {}

    public static SimpleJsonResourceReloadListener<JsonElement> createWeaponLoader() {
        return new JsonMapReloadListener<>("weapons",
            (id, json) -> GunDefinitionRegistry.parseWeaponJson(id, json.getAsJsonObject()),
            GunDefinitionRegistry::replaceWeapons);
    }

    public static SimpleJsonResourceReloadListener<JsonElement> createAttachmentLoader() {
        return new JsonMapReloadListener<>("attachments",
            (id, json) -> GunDefinitionRegistry.parseAttachmentJson(id, json.getAsJsonObject()),
            GunDefinitionRegistry::replaceAttachments);
    }

    private static final class JsonMapReloadListener<T> extends SimpleJsonResourceReloadListener<JsonElement> {
        private final String folder;
        private final BiFunction<String, JsonElement, T> parser;
        private final Consumer<Map<String, T>> sink;

        private JsonMapReloadListener(String folder, BiFunction<String, JsonElement, T> parser, Consumer<Map<String, T>> sink) {
            super(ExtraCodecs.JSON, FileToIdConverter.json(folder));
            this.folder = folder;
            this.parser = parser;
            this.sink = sink;
        }

        @Override
        protected void apply(Map<Identifier, JsonElement> entries, ResourceManager resourceManager, ProfilerFiller profiler) {
            Map<String, T> parsed = new LinkedHashMap<>();
            for (Map.Entry<Identifier, JsonElement> e : entries.entrySet()) {
                if (!ProvingGroundsMod.MOD_ID.equals(e.getKey().getNamespace())) continue;
                String fallbackId = e.getKey().getPath();
                try {
                    if (!e.getValue().isJsonObject()) {
                        ProvingGroundsMod.LOGGER.warn("Skipping non-object JSON in {}/{}.json", folder, fallbackId);
                        continue;
                    }
                    T value = parser.apply(fallbackId, e.getValue());
                    String key = GunDefinitionRegistry.normalizeId(fallbackId);
                    if (e.getValue().getAsJsonObject().has("id")) {
                        key = GunDefinitionRegistry.normalizeId(e.getValue().getAsJsonObject().get("id").getAsString());
                    }
                    parsed.put(key, value);
                } catch (Exception ex) {
                    ProvingGroundsMod.LOGGER.error("Failed parsing provinggrounds {} JSON '{}': {}",
                        folder, e.getKey(), ex.getMessage());
                }
            }
            sink.accept(parsed);
        }
    }
}
