package com.provinggrounds.achieve;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 檔案: AchProgress.java
 * 目的: 一位玩家的成就進度（第 35 批，純規則，有單測）：每個系列目前的數字與已解鎖的階級。存在 PlayerStats 的 "ach" 段。
 *   連續類（連勝、連死…）的數字會歸零，但解鎖過的階級永遠保留。
 */
public final class AchProgress {

    private final Map<String, Integer> values = new HashMap<>();
    private final Set<String> done = new LinkedHashSet<>();

    public int value(AchCatalog.Series s) { return values.getOrDefault(s.id(), 0); }

    public boolean unlocked(AchCatalog.Tier t) { return done.contains(t.id()); }

    public int unlockedCount() { return done.size(); }

    /** 把數字設成 v，回傳這次新解鎖的階級（由低到高；沒有就是空清單）。 */
    public List<AchCatalog.Tier> set(AchCatalog.Series s, int v) {
        v = Math.max(0, v);
        if (v == 0) values.remove(s.id());
        else values.put(s.id(), v);
        List<AchCatalog.Tier> out = new ArrayList<>();
        for (AchCatalog.Tier t : s.tiers()) if (v >= t.goal() && done.add(t.id())) out.add(t);
        return out;
    }

    public List<AchCatalog.Tier> add(AchCatalog.Series s, int n) {
        return set(s, (int) Math.min(Integer.MAX_VALUE, (long) value(s) + n));
    }

    /** 只往上更新（最遠距離、單場最多擊殺…）。 */
    public List<AchCatalog.Tier> best(AchCatalog.Series s, int v) {
        return v > value(s) ? set(s, v) : List.of();
    }

    public CompoundTag save() {
        CompoundTag t = new CompoundTag(), v = new CompoundTag();
        values.forEach(v::putInt);
        ListTag d = new ListTag();
        for (String id : done) d.add(StringTag.valueOf(id));
        t.put("values", v);
        t.put("done", d);
        return t;
    }

    /** 讀取；沒有這段（舊存檔）＝全部從零開始。 */
    public static AchProgress load(CompoundTag t) {
        AchProgress p = new AchProgress();
        CompoundTag v = t.getCompound("values");
        for (String k : v.getAllKeys()) p.values.put(k, v.getInt(k));
        ListTag d = t.getList("done", Tag.TAG_STRING);
        for (int i = 0; i < d.size(); i++) p.done.add(d.getString(i));
        return p;
    }
}
