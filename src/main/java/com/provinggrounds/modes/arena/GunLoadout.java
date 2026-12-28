package com.provinggrounds.modes.arena;

import net.minecraft.nbt.CompoundTag;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 檔案: GunLoadout.java
 * 目的: 團隊死鬥的配槍：大槍、小槍、兩種投擲物，以及每把槍各自記住的配件。純資料與規則（不碰 TACZ），伺服器、客戶端、測試共用。
 *   - 沒改過配件的槍用預設配件；改過（包含全部拆掉）的才記在 custom。
 *   - 伺服器收到與讀出時一律 sanitize：不存在、放錯類、裝不上的都換回合法的內容。
 */
public final class GunLoadout {

    /** 可以改的配件部位（TACZ 的類型名稱）與顯示名稱。 */
    public static final List<String> ATTACH_TYPES = List.of("SCOPE", "EXTENDED_MAG", "GRIP", "MUZZLE");
    public static final Map<String, String> ATTACH_NAMES = Map.of("SCOPE", "瞄具", "EXTENDED_MAG", "彈匣", "GRIP", "握把", "MUZZLE", "槍口");

    public static final List<String> THROWABLES = List.of("provinggrounds:frag_grenade", "provinggrounds:impact_grenade",
        "provinggrounds:smoke_grenade", "provinggrounds:flash_grenade", "provinggrounds:incendiary_grenade");
    private static final String DEFAULT_A = "provinggrounds:frag_grenade", DEFAULT_B = "provinggrounds:smoke_grenade";

    /** 依護甲等級（無、白、藍、紫、紅）發的電池：{ 大, 小 }。 */
    private static final int[][] BATTERIES = { { 0, 0 }, { 0, 1 }, { 1, 1 }, { 1, 2 }, { 2, 2 } };

    private static final int MAX_CUSTOM = 200;

    /** 有哪些槍、哪些配件裝得上、預設配件是什麼。 */
    public interface Arsenal {
        boolean large(String gun);
        boolean small(String gun);
        boolean fits(String gun, String type, String attachment);
        /** 部位 → 配件 ID。 */
        Map<String, String> defaults(String gun);
        String defaultLarge();
        String defaultSmall();
    }

    public String large = "", small = "", throwA = DEFAULT_A, throwB = DEFAULT_B;
    private final Map<String, Map<String, String>> custom = new LinkedHashMap<>();

    public static int largeBatteries(int armorLevel) { return BATTERIES[clamp(armorLevel)][0]; }
    public static int smallBatteries(int armorLevel) { return BATTERIES[clamp(armorLevel)][1]; }
    private static int clamp(int level) { return Math.max(0, Math.min(BATTERIES.length - 1, level)); }

    /** 這把槍目前的配件（部位 → 配件 ID）。 */
    public Map<String, String> attachments(String gun, Arsenal a) {
        Map<String, String> c = custom.get(gun);
        return new LinkedHashMap<>(c != null ? c : a.defaults(gun));
    }

    public boolean customized(String gun) { return custom.containsKey(gun); }

    /** 裝上（attachment 是空字串 = 拆掉）。 */
    public void setAttachment(String gun, String type, String attachment, Arsenal a) {
        Map<String, String> now = attachments(gun, a);
        if (attachment.isEmpty()) now.remove(type);
        else now.put(type, attachment);
        custom.put(gun, now);
    }

    public void resetAttachments(String gun) { custom.remove(gun); }

    /** 選投擲物：選到另一格已經有的那種就互換，兩格永遠不同。 */
    public void setThrowable(boolean first, String id) {
        if (first) {
            if (id.equals(throwB)) throwB = throwA;
            throwA = id;
        } else {
            if (id.equals(throwA)) throwA = throwB;
            throwB = id;
        }
    }

    public GunLoadout sanitize(Arsenal a) {
        if (!a.large(large)) large = a.defaultLarge();
        if (!a.small(small)) small = a.defaultSmall();
        if (!THROWABLES.contains(throwA)) throwA = DEFAULT_A.equals(throwB) ? DEFAULT_B : DEFAULT_A;
        if (!THROWABLES.contains(throwB) || throwB.equals(throwA)) throwB = DEFAULT_B.equals(throwA) ? DEFAULT_A : DEFAULT_B;
        custom.keySet().removeIf(g -> !a.large(g) && !a.small(g));
        custom.forEach((gun, m) -> m.entrySet().removeIf(e -> !ATTACH_TYPES.contains(e.getKey()) || !a.fits(gun, e.getKey(), e.getValue())));
        return this;
    }

    public CompoundTag toTag() {
        CompoundTag t = new CompoundTag();
        t.putString("large", large);
        t.putString("small", small);
        t.putString("throw_a", throwA);
        t.putString("throw_b", throwB);
        CompoundTag c = new CompoundTag();
        custom.forEach((gun, m) -> {
            CompoundTag g = new CompoundTag();
            m.forEach(g::putString);
            c.put(gun, g);
        });
        t.put("custom", c);
        return t;
    }

    public static GunLoadout fromTag(CompoundTag t) {
        GunLoadout l = new GunLoadout();
        l.large = t.getString("large");
        l.small = t.getString("small");
        if (t.contains("throw_a")) l.throwA = t.getString("throw_a");
        if (t.contains("throw_b")) l.throwB = t.getString("throw_b");
        CompoundTag c = t.getCompound("custom");
        for (String gun : c.getAllKeys()) {
            if (l.custom.size() >= MAX_CUSTOM) break;
            CompoundTag g = c.getCompound(gun);
            Map<String, String> m = new LinkedHashMap<>();
            for (String type : ATTACH_TYPES) if (!g.getString(type).isEmpty()) m.put(type, g.getString(type));
            l.custom.put(gun, m);
        }
        return l;
    }
}
