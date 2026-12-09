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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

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
            return mix(a, b, Mth.clamp(alpha, 0.0f, 1.0f));
        }

        /** 不限制 t 的內插：t 略大於 1 代表超過目標（阻尼回正的過衝）。 */
        private static BonePose mix(BonePose a, BonePose b, float t) {
            return new BonePose(
                new Vector3f(a.position).lerp(b.position, t),
                lerpDegrees(a.rotationDeg, b.rotationDeg, t),
                new Vector3f(a.scale).lerp(b.scale, t)
            );
        }
    }

    private static final Map<String, Map<String, AnimationClip>> CLIP_CACHE = new ConcurrentHashMap<>();
    private static final List<String> LOAD_ERRORS = new CopyOnWriteArrayList<>();
    /** 外部覆寫目錄（客戶端啟動時指定；單元測試與伺服器端為 null）。 */
    @Nullable private static volatile Path overrideDir;

    private final Map<String, AnimationClip> clips;
    private String currentState = State.IDLE.clipName;
    private float currentTimeSec;
    @Nullable private String previousState;
    private float blendElapsedSec;
    private float blendDurationSec = DEFAULT_CROSS_FADE_SEC;
    private boolean blendDamped;
    private boolean blendSettle;
    /** 換軌道那一刻的實際姿態；混成一律由它出發（舊軌道不再往前播，不會跳回或折返）。 */
    private Map<String, BonePose> blendFromPose;

    public BedrockKeyframeAnimator(Map<String, AnimationClip> clips) {
        this.clips = Collections.unmodifiableMap(new LinkedHashMap<>(clips));
    }

    @Nullable
    public static BedrockKeyframeAnimator loadFromResources(String resourcePath) {
        Map<String, AnimationClip> parsed = CLIP_CACHE.computeIfAbsent(resourcePath, BedrockKeyframeAnimator::loadMerged);
        return parsed == null ? null : new BedrockKeyframeAnimator(parsed);
    }

    /** 指定外部覆寫目錄；同檔名的 *.animation.json 會逐條覆蓋模組內的同名動畫。 */
    public static void setOverrideDir(@Nullable Path dir) {
        overrideDir = dir;
        clearCache();
    }

    /** 清空解析快取，下次取用時重讀（F3+T 熱重載）。已建立的播放器需由持有端自行丟棄。 */
    public static void clearCache() {
        CLIP_CACHE.clear();
        LOAD_ERRORS.clear();
    }

    /** 最近一次清空快取後，覆寫檔的讀取錯誤。 */
    public static List<String> loadErrors() {
        return List.copyOf(LOAD_ERRORS);
    }

    @Nullable
    private static Map<String, AnimationClip> loadMerged(String resourcePath) {
        Map<String, AnimationClip> merged = new LinkedHashMap<>();
        try (InputStream is = BedrockKeyframeAnimator.class.getClassLoader().getResourceAsStream(resourcePath)) {
            if (is != null) {
                try (InputStreamReader r = new InputStreamReader(is, StandardCharsets.UTF_8)) {
                    merged.putAll(parseClips(JsonParser.parseReader(r).getAsJsonObject()));
                }
            }
        } catch (Exception e) {
            LOAD_ERRORS.add(resourcePath + ": " + e.getMessage());
        }
        Path dir = overrideDir;
        if (dir != null) {
            Path file = dir.resolve(resourcePath.substring(resourcePath.lastIndexOf('/') + 1));
            if (Files.isRegularFile(file)) {
                try {
                    // 整份解析成功才套用；寫壞的覆寫檔會退回模組內版本
                    String json = Files.readString(file, StandardCharsets.UTF_8);
                    if (json.startsWith("\uFEFF")) json = json.substring(1);
                    merged.putAll(parseClips(JsonParser.parseString(json).getAsJsonObject()));
                } catch (Exception e) {
                    LOAD_ERRORS.add(file.getFileName() + ": " + e.getMessage());
                }
            }
        }
        return merged.isEmpty() ? null : merged;
    }

    public List<String> clipNames() {
        return List.copyOf(clips.keySet());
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
                    : (ko.has("vector") && ko.get("vector").isJsonArray() ? readVec3(ko.getAsJsonArray("vector"))
                    // Blockbench 存出的關鍵幀可能只有 post
                    : (ko.has("post") && ko.get("post").isJsonArray() ? readVec3(ko.getAsJsonArray("post")) : new Vector3f()));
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
        transitionTo(clipName, crossFadeSec, restartIfSame, false);
    }

    /** damped＝混成權重走沉重阻尼曲線（重量感），否則線性。 */
    public void transitionTo(String clipName, float crossFadeSec, boolean restartIfSame, boolean damped) {
        if (!clips.containsKey(clipName)) return;
        if (clipName.equals(currentState) && !restartIfSame) return;
        blendFromPose = crossFadeSec > 1e-4f ? sampleCurrent() : null;
        blendDamped = damped;
        blendSettle = false;
        if (crossFadeSec > 1e-4f) {
            this.previousState = this.currentState;
            this.blendDurationSec = crossFadeSec;
            this.blendElapsedSec = 0.0f;
        } else {
            this.previousState = null;
            this.blendElapsedSec = 0.0f;
        }
        this.currentState = clipName;
        this.currentTimeSec = 0.0f;
    }

    /** 回正過渡（衝刺放下槍等）：超過目標一點，再阻尼收回。 */
    public void settleTo(String clipName, float crossFadeSec) {
        if (!clips.containsKey(clipName) || clipName.equals(currentState)) return;
        transitionTo(clipName, crossFadeSec, false, false);
        blendSettle = true;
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
            if (blendDamped) alpha = com.provinggrounds.gun.WeaponHandling.heavyCurve(alpha);
            if (blendSettle) alpha = DampedEase.arrive(alpha);
            return blendPoses(blendFromPose, evaluateClip(currentState, currentTimeSec), alpha);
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
            Vector3f r = tr.rotation().isEmpty() ? new Vector3f(0, 0, 0) : sampleRotation(tr.rotation(), t);
            Vector3f s = tr.scale().isEmpty() ? new Vector3f(1, 1, 1) : sampleChannel(tr.scale(), t);
            out.put(entry.getKey(), new BonePose(p, r, s));
        }
        return out;
    }

    public Map<String, BonePose> sampleBlended(String fromClip, float fromTimeSec,
                                               String toClip, float toTimeSec, float blendAlpha) {
        return blendPoses(evaluateClip(fromClip, fromTimeSec), evaluateClip(toClip, toTimeSec), blendAlpha);
    }

    private static Map<String, BonePose> blendPoses(Map<String, BonePose> a, Map<String, BonePose> b, float blendAlpha) {
        float alpha = Mth.clamp(blendAlpha, 0.0f, 1.0f + DampedEase.ARRIVE_OVERSHOOT);
        Map<String, BonePose> out = new LinkedHashMap<>();
        for (String bone : a.keySet()) {
            BonePose pa = a.get(bone);
            BonePose pb = b.getOrDefault(bone, new BonePose());
            out.put(bone, BonePose.mix(pa, pb, alpha));
        }
        for (String bone : b.keySet()) {
            if (!out.containsKey(bone)) {
                out.put(bone, BonePose.mix(new BonePose(), b.get(bone), alpha));
            }
        }
        return out;
    }

    public static Vector3f sampleChannel(List<Keyframe> frames, float timeSec) {
        return sample(frames, timeSec, false);
    }

    /** 旋轉通道：相鄰關鍵幀一律走最短弧（350° → 10° 轉 20°，不倒轉 340°）。 */
    public static Vector3f sampleRotation(List<Keyframe> frames, float timeSec) {
        return sample(frames, timeSec, true);
    }

    public static Vector3f lerpDegrees(Vector3f a, Vector3f b, float t) {
        return new Vector3f(a).lerp(nearestAngles(b, a), t);
    }

    /** 把 v 的每個分量換成與 ref 相差不超過 180° 的等效角度。 */
    private static Vector3f nearestAngles(Vector3f v, Vector3f ref) {
        return new Vector3f(
            ref.x + Mth.wrapDegrees(v.x - ref.x),
            ref.y + Mth.wrapDegrees(v.y - ref.y),
            ref.z + Mth.wrapDegrees(v.z - ref.z));
    }

    private static Vector3f sample(List<Keyframe> frames, float timeSec, boolean angular) {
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
            if (angular) {
                p0 = nearestAngles(p0, p1);
                p2 = nearestAngles(p2, p1);
                p3 = nearestAngles(p3, p2);
            }
            return catmullRom(p0, p1, p2, p3, u);
        }
        return angular ? lerpDegrees(k1.postValue(), k2.value(), u) : new Vector3f(k1.postValue()).lerp(k2.value(), u);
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
