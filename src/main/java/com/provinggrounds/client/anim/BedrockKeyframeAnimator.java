package com.provinggrounds.client.anim;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: BedrockKeyframeAnimator.java
 * 目的: 輕量級 Blockbench 基岩版（*.animation.json，format_version 1.8.0）關鍵幀動畫播放器與狀態機：
 *   - 支援各骨骼 position / rotation / scale 時間軸關鍵幀，以及 linear / catmullrom 插值曲線。
 *   - 內建狀態機與 Cross-Fade 過渡混成（預設 0.12 秒平滑過渡）：
 *     支援 idle / walk / sprint / reload_tactical / reload_empty / equip 與近戰 melee_combo_1~3 / melee_heavy。
 */
public final class BedrockKeyframeAnimator {

    public static final float DEFAULT_CROSS_FADE_SEC = 0.12f;

    public enum State {
        IDLE("idle"),
        WALK("walk"),
        SPRINT("sprint"),
        RELOAD_TACTICAL("reload_tactical"),
        RELOAD_EMPTY("reload_empty"),
        EQUIP("equip"),
        MELEE_COMBO_1("melee_combo_1"),
        MELEE_COMBO_2("melee_combo_2"),
        MELEE_COMBO_3("melee_combo_3"),
        MELEE_HEAVY("melee_heavy");

        public final String clipName;

        State(String clipName) {
            this.clipName = clipName;
        }
    }

    public enum LerpMode {
        LINEAR,
        CATMULLROM
    }

    public record Keyframe(float timeSec, Vector3f value, Vector3f postValue, LerpMode lerpMode) {}

    public record BoneTrack(
        List<Keyframe> position,
        List<Keyframe> rotation,
        List<Keyframe> scale
    ) {}

    public record AnimationClip(
        String name,
        float animationLength,
        boolean loop,
        Map<String, BoneTrack> bones
    ) {}

    public static final class BonePose {
        public final Vector3f position;
        public final Vector3f rotationDeg;
        public final Vector3f scale;

        public BonePose() {
            this.position = new Vector3f(0.0f, 0.0f, 0.0f);
            this.rotationDeg = new Vector3f(0.0f, 0.0f, 0.0f);
            this.scale = new Vector3f(1.0f, 1.0f, 1.0f);
        }

        public BonePose(Vector3f position, Vector3f rotationDeg, Vector3f scale) {
            this.position = new Vector3f(position);
            this.rotationDeg = new Vector3f(rotationDeg);
            this.scale = new Vector3f(scale);
        }

        public BonePose copy() {
            return new BonePose(position, rotationDeg, scale);
        }

        public static BonePose lerp(BonePose a, BonePose b, float alpha) {
            float t = Mth.clamp(alpha, 0.0f, 1.0f);
            return new BonePose(
                new Vector3f(a.position).lerp(b.position, t),
                new Vector3f(a.rotationDeg).lerp(b.rotationDeg, t),
                new Vector3f(a.scale).lerp(b.scale, t)
            );
        }
    }

    private static final Map<String, Map<String, AnimationClip>> CLIP_CACHE = new ConcurrentHashMap<>();

    private final Map<String, AnimationClip> clips;
    private String currentState = State.IDLE.clipName;
    private float currentTimeSec;
    @Nullable private String previousState;
    private float previousTimeSec;
    private float blendElapsedSec;
    private float blendDurationSec = DEFAULT_CROSS_FADE_SEC;

    public BedrockKeyframeAnimator(Map<String, AnimationClip> clips) {
        this.clips = Collections.unmodifiableMap(new LinkedHashMap<>(clips));
    }

    @Nullable
    public static BedrockKeyframeAnimator loadFromResources(String resourcePath) {
        Map<String, AnimationClip> parsed = CLIP_CACHE.computeIfAbsent(resourcePath, path -> {
            try (InputStream is = BedrockKeyframeAnimator.class.getClassLoader().getResourceAsStream(path)) {
                if (is == null) return null;
                try (InputStreamReader r = new InputStreamReader(is, StandardCharsets.UTF_8)) {
                    return parseClips(JsonParser.parseReader(r).getAsJsonObject());
                }
            } catch (Exception ignored) {
                return null;
            }
        });
        return parsed == null ? null : new BedrockKeyframeAnimator(parsed);
    }

    public static BedrockKeyframeAnimator parse(String json) {
        return new BedrockKeyframeAnimator(parseClips(JsonParser.parseString(json).getAsJsonObject()));
    }

    public static Map<String, AnimationClip> parseClips(JsonObject root) {
        Map<String, AnimationClip> out = new LinkedHashMap<>();
        JsonObject anims = root.getAsJsonObject("animations");
        if (anims == null) return out;
        for (var entry : anims.entrySet()) {
            String name = entry.getKey();
            JsonObject ao = entry.getValue().getAsJsonObject();
            float len = ao.has("animation_length") ? ao.get("animation_length").getAsFloat() : 1.0f;
            boolean loop = ao.has("loop") && ao.get("loop").isJsonPrimitive() && ao.get("loop").getAsBoolean();
            Map<String, BoneTrack> boneMap = new LinkedHashMap<>();
            if (ao.has("bones") && ao.get("bones").isJsonObject()) {
                for (var be : ao.getAsJsonObject("bones").entrySet()) {
                    JsonObject bo = be.getValue().getAsJsonObject();
                    List<Keyframe> pos = parseChannel(bo.get("position"));
                    List<Keyframe> rot = parseChannel(bo.get("rotation"));
                    List<Keyframe> sc = parseChannel(bo.get("scale"));
                    boneMap.put(be.getKey(), new BoneTrack(pos, rot, sc));
                }
            }
            out.put(name, new AnimationClip(name, Math.max(1e-4f, len), loop, Collections.unmodifiableMap(boneMap)));
        }
        return out;
    }

    private static List<Keyframe> parseChannel(@Nullable JsonElement el) {
        if (el == null) return List.of();
        if (el.isJsonArray()) {
            Vector3f v = readVec3(el.getAsJsonArray());
            return List.of(new Keyframe(0.0f, v, v, LerpMode.LINEAR));
        }
        if (!el.isJsonObject()) return List.of();
        JsonObject obj = el.getAsJsonObject();
        List<Keyframe> frames = new ArrayList<>();
        for (var entry : obj.entrySet()) {
            float t;
            try {
                t = Float.parseFloat(entry.getKey());
            } catch (NumberFormatException ignored) {
                continue;
            }
            JsonElement valEl = entry.getValue();
            if (valEl.isJsonArray()) {
                Vector3f v = readVec3(valEl.getAsJsonArray());
                frames.add(new Keyframe(t, v, v, LerpMode.LINEAR));
            } else if (valEl.isJsonObject()) {
                JsonObject ko = valEl.getAsJsonObject();
                Vector3f pre = ko.has("pre") && ko.get("pre").isJsonArray()
                    ? readVec3(ko.getAsJsonArray("pre"))
                    : (ko.has("vector") && ko.get("vector").isJsonArray() ? readVec3(ko.getAsJsonArray("vector")) : new Vector3f());
                Vector3f post = ko.has("post") && ko.get("post").isJsonArray()
                    ? readVec3(ko.getAsJsonArray("post"))
                    : pre;
                LerpMode mode = ko.has("lerp_mode") && "catmullrom".equalsIgnoreCase(ko.get("lerp_mode").getAsString())
                    ? LerpMode.CATMULLROM
                    : LerpMode.LINEAR;
                frames.add(new Keyframe(t, pre, post, mode));
            }
        }
        frames.sort((a, b) -> Float.compare(a.timeSec(), b.timeSec()));
        return List.copyOf(frames);
    }

    public boolean hasClip(String name) {
        return clips.containsKey(name);
    }

    @Nullable
    public AnimationClip getClip(String name) {
        return clips.get(name);
    }

    public String currentState() {
        return currentState;
    }

    public float currentTimeSec() {
        return currentTimeSec;
    }

    public boolean isTransitioning() {
        return previousState != null && blendElapsedSec < blendDurationSec;
    }

    public float currentBlendAlpha() {
        if (previousState == null || blendDurationSec <= 1e-5f) return 1.0f;
        return Mth.clamp(blendElapsedSec / blendDurationSec, 0.0f, 1.0f);
    }

    public void transitionTo(State state) {
        transitionTo(state.clipName, DEFAULT_CROSS_FADE_SEC, false);
    }

    public void transitionTo(String clipName, float crossFadeSec, boolean restartIfSame) {
        if (!clips.containsKey(clipName)) return;
        if (clipName.equals(currentState) && !restartIfSame) return;
        if (crossFadeSec > 1e-4f) {
            this.previousState = this.currentState;
            this.previousTimeSec = this.currentTimeSec;
            this.blendDurationSec = crossFadeSec;
            this.blendElapsedSec = 0.0f;
        } else {
            this.previousState = null;
            this.blendElapsedSec = 0.0f;
        }
        this.currentState = clipName;
        this.currentTimeSec = 0.0f;
    }

    public void setTimeSec(float timeSec) {
        AnimationClip clip = clips.get(currentState);
        if (clip == null) {
            this.currentTimeSec = Math.max(0.0f, timeSec);
            return;
        }
        if (clip.loop()) {
            this.currentTimeSec = wrapTime(timeSec, clip.animationLength());
        } else {
            this.currentTimeSec = Mth.clamp(timeSec, 0.0f, clip.animationLength());
        }
    }

    /** 僅推進 Cross-Fade 過渡混成計時（供外部精確同步時間軸之換彈動畫使用）。 */
    public Map<String, BonePose> advanceCrossFadeOnly(float dtSec) {
        float dt = Math.max(0.0f, dtSec);
        if (previousState != null) {
            previousTimeSec = stepTime(clips.get(previousState), previousTimeSec + dt);
            blendElapsedSec += dt;
            if (blendElapsedSec >= blendDurationSec) {
                previousState = null;
                blendElapsedSec = blendDurationSec;
            }
        }
        return sampleCurrent();
    }

    /** 推進狀態機與 Cross-Fade 過渡時間並回傳混成後的各骨骼局部姿態。 */
    public Map<String, BonePose> advance(float dtSec) {
        float dt = Math.max(0.0f, dtSec);
        currentTimeSec = stepTime(clips.get(currentState), currentTimeSec + dt);
        if (previousState != null) {
            previousTimeSec = stepTime(clips.get(previousState), previousTimeSec + dt);
            blendElapsedSec += dt;
            if (blendElapsedSec >= blendDurationSec) {
                previousState = null;
                blendElapsedSec = blendDurationSec;
            }
        }
        return sampleCurrent();
    }

    public Map<String, BonePose> sampleCurrent() {
        if (previousState != null && blendDurationSec > 1e-5f && blendElapsedSec < blendDurationSec) {
            float alpha = Mth.clamp(blendElapsedSec / blendDurationSec, 0.0f, 1.0f);
            return sampleBlended(previousState, previousTimeSec, currentState, currentTimeSec, alpha);
        }
        return evaluateClip(currentState, currentTimeSec);
    }

    public Map<String, BonePose> evaluateAt(State state, float timeSec) {
        return evaluateClip(state.clipName, timeSec);
    }

    public Map<String, BonePose> evaluateClip(String clipName, float timeSec) {
        AnimationClip clip = clips.get(clipName);
        if (clip == null) return Map.of();
        float t = stepTime(clip, timeSec);
        Map<String, BonePose> out = new LinkedHashMap<>();
        for (var entry : clip.bones().entrySet()) {
            BoneTrack tr = entry.getValue();
            Vector3f p = tr.position().isEmpty() ? new Vector3f(0, 0, 0) : sampleChannel(tr.position(), t);
            Vector3f r = tr.rotation().isEmpty() ? new Vector3f(0, 0, 0) : sampleChannel(tr.rotation(), t);
            Vector3f s = tr.scale().isEmpty() ? new Vector3f(1, 1, 1) : sampleChannel(tr.scale(), t);
            out.put(entry.getKey(), new BonePose(p, r, s));
        }
        return out;
    }

    public Map<String, BonePose> sampleBlended(String fromClip, float fromTimeSec,
                                               String toClip, float toTimeSec, float blendAlpha) {
        Map<String, BonePose> a = evaluateClip(fromClip, fromTimeSec);
        Map<String, BonePose> b = evaluateClip(toClip, toTimeSec);
        float alpha = Mth.clamp(blendAlpha, 0.0f, 1.0f);
        Map<String, BonePose> out = new LinkedHashMap<>();
        for (String bone : a.keySet()) {
            BonePose pa = a.get(bone);
            BonePose pb = b.getOrDefault(bone, new BonePose());
            out.put(bone, BonePose.lerp(pa, pb, alpha));
        }
        for (String bone : b.keySet()) {
            if (!out.containsKey(bone)) {
                out.put(bone, BonePose.lerp(new BonePose(), b.get(bone), alpha));
            }
        }
        return out;
    }

    public static Vector3f sampleChannel(List<Keyframe> frames, float timeSec) {
        int n = frames.size();
        if (n == 0) return new Vector3f();
        if (n == 1 || timeSec <= frames.get(0).timeSec()) {
            return new Vector3f(frames.get(0).postValue());
        }
        if (timeSec >= frames.get(n - 1).timeSec()) {
            return new Vector3f(frames.get(n - 1).value());
        }
        int idx = 0;
        for (int i = 0; i < n - 1; i++) {
            if (timeSec >= frames.get(i).timeSec() && timeSec <= frames.get(i + 1).timeSec()) {
                idx = i;
                break;
            }
        }
        Keyframe k1 = frames.get(idx);
        Keyframe k2 = frames.get(idx + 1);
        float span = Math.max(1e-5f, k2.timeSec() - k1.timeSec());
        float u = Mth.clamp((timeSec - k1.timeSec()) / span, 0.0f, 1.0f);

        if (k1.lerpMode() == LerpMode.CATMULLROM || k2.lerpMode() == LerpMode.CATMULLROM) {
            Vector3f p1 = k1.postValue();
            Vector3f p2 = k2.value();
            Vector3f p0 = idx > 0 ? frames.get(idx - 1).postValue() : new Vector3f(p1).mul(2.0f).sub(p2);
            Vector3f p3 = idx + 2 < n ? frames.get(idx + 2).value() : new Vector3f(p2).mul(2.0f).sub(p1);
            return catmullRom(p0, p1, p2, p3, u);
        }
        return new Vector3f(k1.postValue()).lerp(k2.value(), u);
    }

    /** 標準 Catmull-Rom 樣條曲線插值（tau = 0.5）。 */
    public static Vector3f catmullRom(Vector3f p0, Vector3f p1, Vector3f p2, Vector3f p3, float u) {
        float u2 = u * u;
        float u3 = u2 * u;
        float x = 0.5f * ((2.0f * p1.x)
            + (-p0.x + p2.x) * u
            + (2.0f * p0.x - 5.0f * p1.x + 4.0f * p2.x - p3.x) * u2
            + (-p0.x + 3.0f * p1.x - 3.0f * p2.x + p3.x) * u3);
        float y = 0.5f * ((2.0f * p1.y)
            + (-p0.y + p2.y) * u
            + (2.0f * p0.y - 5.0f * p1.y + 4.0f * p2.y - p3.y) * u2
            + (-p0.y + 3.0f * p1.y - 3.0f * p2.y + p3.y) * u3);
        float z = 0.5f * ((2.0f * p1.z)
            + (-p0.z + p2.z) * u
            + (2.0f * p0.z - 5.0f * p1.z + 4.0f * p2.z - p3.z) * u2
            + (-p0.z + 3.0f * p1.z - 3.0f * p2.z + p3.z) * u3);
        return new Vector3f(x, y, z);
    }

    private static float stepTime(@Nullable AnimationClip clip, float timeSec) {
        if (clip == null) return Math.max(0.0f, timeSec);
        if (clip.loop()) return wrapTime(timeSec, clip.animationLength());
        return Mth.clamp(timeSec, 0.0f, clip.animationLength());
    }

    private static float wrapTime(float timeSec, float len) {
        if (len <= 1e-5f) return 0.0f;
        float m = timeSec % len;
        return m < 0.0f ? m + len : m;
    }

    private static Vector3f readVec3(JsonArray arr) {
        if (arr.size() < 3) return new Vector3f();
        return new Vector3f(arr.get(0).getAsFloat(), arr.get(1).getAsFloat(), arr.get(2).getAsFloat());
    }
}
