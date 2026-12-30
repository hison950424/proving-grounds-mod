package com.provinggrounds.lift;

import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: LiftQueue.java（第 28 批，純資料，有單測）
 * 目的: 電梯的呼叫排程。
 *   車上有人而且選了樓層：朝目的地走，路上（到最遠目的地為止）有人呼叫就順路停；同方向的目的地都到了才反向。
 *   其他情況（空車，或車上的人還沒選樓層）：先按先服務，路上不停。
 */
public final class LiftQueue {

    /** stop＝停靠高度；car＝在平台面板上選的（false＝樓層按鈕呼叫的）。 */
    public record Request(int stop, boolean car) {}

    private final List<Request> list = new ArrayList<>();
    private int dir;

    /** 加入一筆；同一層已經在排隊回傳 false（車內與樓層按鈕分開算，亮燈看的是有沒有這一層）。 */
    public boolean add(int stop, boolean car) {
        Request r = new Request(stop, car);
        if (list.contains(r)) return false;
        list.add(r);
        return true;
    }

    public boolean isEmpty() { return list.isEmpty(); }

    public boolean has(int stop) {
        for (Request r : list) if (r.stop == stop) return true;
        return false;
    }

    /** 到站：這一層的呼叫全部完成。 */
    public void served(int stop) {
        list.removeIf(r -> r.stop == stop);
        if (list.isEmpty()) dir = 0;
    }

    /** 樓層按鈕有變動：不存在的樓層移除。 */
    public void retain(int[] stops) {
        list.removeIf(r -> {
            for (int s : stops) if (s == r.stop) return false;
            return true;
        });
        if (list.isEmpty()) dir = 0;
    }

    public void clear() {
        list.clear();
        dir = 0;
    }

    public int[] pending() { return LiftMath.sorted(list.stream().map(Request::stop).toList()); }

    /** 現在該去的停靠高度；沒有呼叫回傳 null。 */
    public Integer next(double y, double v) {
        if (list.isEmpty()) return null;
        Request firstCar = null;
        for (Request r : list) if (r.car) { firstCar = r; break; }
        if (firstCar == null) { // 只有樓層呼叫：先按先服務（電梯不偵測車上有沒有人，只看按過的車內按鈕）
            int s = list.get(0).stop;
            dir = (int) Math.signum(s - y);
            return s;
        }
        if (v != 0) dir = (int) Math.signum(v);
        if (dir == 0) dir = firstCar.stop >= y ? 1 : -1;
        Integer ahead = pick(y, v, dir);
        if (ahead != null) return ahead;
        dir = -dir;
        Integer back = pick(y, 0, dir);
        return back != null ? back : (Integer) firstCar.stop;
    }

    /** 往 d 方向，到最遠的車內目的地為止，最近而且煞得住的一層。 */
    private Integer pick(double y, double v, int d) {
        double brake = LiftMath.brakeDistance(v);
        Integer far = null;
        for (Request r : list) {
            double ahead = (r.stop - y) * d;
            if (r.car && ahead >= brake - 1.0e-6 && (far == null || (r.stop - far) * d > 0)) far = r.stop;
        }
        if (far == null) return null;
        Integer near = null;
        for (Request r : list) {
            double ahead = (r.stop - y) * d;
            if (ahead < brake - 1.0e-6 || (r.stop - far) * d > 0) continue;
            if (near == null || (r.stop - near) * d < 0) near = r.stop;
        }
        return near;
    }
}
