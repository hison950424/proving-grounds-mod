package com.provinggrounds.modes.br.ai;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 檔案: AiRoute.java
 * 目的: 讓 AI 以外的功能（特殊道具「你的褲子脫線鉤到我的鞋子了」）借用 AI 的尋路。
 */
public final class AiRoute {

    private AiRoute() {}

    /** 從 from 走到 to 附近的路線節點（腳底座標）。走不到回傳空清單。 */
    public static List<Vec3> walkable(ServerLevel level, Vec3 from, Vec3 to) {
        AiPathfinder.Result r = AiPathfinder.find(level, from, to, 1.5, false, false, false, Map.of(), 2500, List.of());
        if (!r.reached()) return List.of();
        List<Vec3> out = new ArrayList<>();
        out.add(from);
        for (AiPathfinder.Step s : r.steps()) out.add(s.pos());
        return out;
    }
}
