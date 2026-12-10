package com.provinggrounds.client.anim;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * 檔案: FirstPersonArmIk.java
 * 目的: 第一人稱雙節手臂（手掌＋小臂＋手肘＋大臂）的雙骨骼逆向運動學（2-Bone IK），純數學、可單元測試。
 *   - 末端（手腕）由動畫握姿決定：手掌貼握把，小臂「偏好方向」＝握姿的手臂軸（換彈時與槍身平行）；
 *   - 肩窩錨點固定在 root（相機空間）：geo 的 locator right_shoulder／left_shoulder，由產生器依腰射握姿算出（畫面右下／左下外側）；
 *   - 解算：手肘先放在「小臂沿偏好方向走一個小臂長」處；肩膀到這點的距離落在大臂長的軟性區間內，
 *     就由大臂伸縮吸收（小臂完全不動，跟握把保持平行）；超出區間才真的折小臂：在「以手腕為心、小臂長為半徑」與
 *     「以肩膀為心、大臂長（夾在區間端點）為半徑」兩球的交圓上，取最靠近偏好手肘的點（偏好手肘＝極向量），手肘自然往下外折；
 *     肩膀太遠搆不到時，小臂指向肩膀、大臂拉長補足，肩膀端永遠接回錨點。
 *   座標一律是 px（1/16 公尺）、未鏡像；鏡像（左手持槍）由渲染層在外面共軛。
 *   長度與 scripts/generate_gun_models.py 的 ARM_* 常數一致。
 */
public final class FirstPersonArmIk {

    /**
     * 手臂截面縮放（Steve 4px／Alex 3px 皮膚寬 × 本值）。2026-12 第二版由 0.72 縮到 0.56（約 22%），
     * 跟 M416 護木、Glock 握把比例協調；與產生器 ARM_CROSS_SECTION 一致（geo 的 cross_section_scale）。
     */
    public static final float CROSS_SECTION_SCALE = 0.56f;
    /**
     * 肩窩錨點離「腰射靜止手肘」幾個大臂長（與產生器 ARM_SHOULDER_REACH 一致）：肩窩往外、往後推到鏡頭平面附近或後方，
     * 靜止時大臂被等比拉長到 UPPER_ARM_LEN×SHOULDER_REACH，一出手肘就斜離畫面，不再貼著鏡頭佔滿左下／右下角。
     */
    public static final float SHOULDER_REACH = 1.7f;

    /** 手腕關節在手臂局部座標（虎口軸心）的 z（px）。 */
    public static final float WRIST_Z = 2.0f;
    /** 手腕 → 手肘。 */
    public static final float FOREARM_LEN = 6.0f;
    /** 手肘 → 肩膀（大臂方塊在手肘局部座標 z 0..UPPER_ARM_LEN）。 */
    public static final float UPPER_ARM_LEN = 8.0f;
    /**
     * 大臂長度的軟性區間（大臂長的倍數）：區間內小臂完全不折、只伸縮大臂。
     * 第一人稱持槍姿勢不是真人搆得到的距離（Glock 換彈把槍往前推 5 px 並上揚，肩膀到「貼握把的手肘」約 17 px；
     * M416 側翻時縮到約 4 px），而側翻期間手肘與大臂都在畫面下緣外，所以讓看不到的大臂吸收，看得到的小臂守住握把。
     */
    public static final float UPPER_STRETCH_MIN = 0.45f;
    /** 肩窩外移後靜止就是 1.7 倍，上限跟著放寬到 3.0 倍（換彈把槍往前推時仍只伸縮看不到的大臂）。 */
    public static final float UPPER_STRETCH_MAX = 3.0f;

    private FirstPersonArmIk() {}

    /**
     * @param wrist      手腕（px）
     * @param elbow      手肘（px）
     * @param shoulder   肩窩錨點（px）
     * @param upperLen   大臂實際長度（手肘到肩膀）
     * @param forearmDeviationDeg 小臂離開偏好方向（握姿軸）的角度
     * @param elbowBendDeg 手肘折角（小臂方向與大臂方向的夾角，0＝打直）
     */
    public record Solution(Vector3f wrist, Vector3f elbow, Vector3f shoulder, float upperLen,
                           float forearmDeviationDeg, float elbowBendDeg) {}

    /**
     * 雙骨骼解算。
     * @param prefDir 小臂偏好方向（手腕 → 手肘，單位向量）
     */
    public static Solution solve(Vector3f wrist, Vector3f prefDir, Vector3f shoulder) {
        Vector3f dir = new Vector3f(prefDir);
        if (dir.lengthSquared() < 1e-10f) dir.set(0f, 0f, 1f);
        dir.normalize();
        Vector3f prefElbow = new Vector3f(dir).mul(FOREARM_LEN).add(wrist);
        float prefUpper = prefElbow.distance(shoulder);
        float minUpper = UPPER_ARM_LEN * UPPER_STRETCH_MIN;
        float maxUpper = UPPER_ARM_LEN * UPPER_STRETCH_MAX;

        Vector3f elbow;
        if (prefUpper >= minUpper && prefUpper <= maxUpper) {
            elbow = prefElbow;
        } else {
            float l1 = FOREARM_LEN;
            float l2 = Math.min(maxUpper, Math.max(minUpper, prefUpper));
            Vector3f ws = new Vector3f(shoulder).sub(wrist);
            float d = ws.length();
            if (d < 1e-5f) {
                elbow = prefElbow;
            } else if (d >= l1 + l2) {
                // 搆不到：手臂朝肩膀打直，大臂拉長接回錨點
                elbow = new Vector3f(ws).mul(l1 / d).add(wrist);
            } else {
                Vector3f n = new Vector3f(ws).div(d);
                float dd = Math.max(d, Math.abs(l1 - l2) + 1e-4f);
                float a = (l1 * l1 - l2 * l2 + dd * dd) / (2f * dd);
                float r = (float) Math.sqrt(Math.max(0f, l1 * l1 - a * a));
                Vector3f center = new Vector3f(n).mul(a).add(wrist);
                // 極向量：偏好手肘（握姿方向）在垂直肩腕連線平面上的投影；退化時往下
                Vector3f pole = new Vector3f(prefElbow).sub(center);
                pole.sub(new Vector3f(n).mul(pole.dot(n)));
                if (pole.lengthSquared() < 1e-8f) {
                    pole.set(0f, -1f, 0f).sub(new Vector3f(n).mul(-n.y));
                    if (pole.lengthSquared() < 1e-8f) pole.set(1f, 0f, 0f);
                }
                pole.normalize();
                elbow = new Vector3f(pole).mul(r).add(center);
            }
        }
        Vector3f fore = new Vector3f(elbow).sub(wrist);
        Vector3f up = new Vector3f(shoulder).sub(elbow);
        float upperLen = up.length();
        float dev = angleDeg(fore, dir);
        float bend = upperLen < 1e-5f ? 0f : angleDeg(fore, up);
        return new Solution(new Vector3f(wrist), elbow, new Vector3f(shoulder), upperLen, dev, bend);
    }

    /**
     * 手臂段在手臂局部座標（px、未鏡像）的變換。
     * @param forearm 小臂：繞手腕關節（0,0,WRIST_Z）轉到解出的方向
     * @param upperArm 大臂：原點在手肘、+Z 指向肩膀，z 方向縮放成實際大臂長
     */
    public record Segments(Matrix4f forearm, Matrix4f upperArm, Solution solution) {}

    /**
     * @param armPx    手臂骨骼（虎口軸心）在 root 空間的矩陣，位移單位 px、未鏡像
     * @param shoulder 肩窩錨點（root 空間 px）
     */
    public static Segments segments(Matrix4f armPx, Vector3f shoulder) {
        Vector3f wrist = armPx.transformPosition(new Vector3f(0f, 0f, WRIST_Z));
        Vector3f pref = armPx.transformDirection(new Vector3f(0f, 0f, 1f)).normalize();
        Solution sol = solve(wrist, pref, shoulder);

        Matrix4f inv = new Matrix4f(armPx).invert();
        Vector3f joint = new Vector3f(0f, 0f, WRIST_Z);
        Vector3f elbowL = inv.transformPosition(new Vector3f(sol.elbow()));
        Vector3f shoulderL = inv.transformPosition(new Vector3f(sol.shoulder()));
        Vector3f foreDir = new Vector3f(elbowL).sub(joint);
        if (foreDir.lengthSquared() < 1e-10f) foreDir.set(0f, 0f, 1f);
        foreDir.normalize();
        Quaternionf qf = new Quaternionf().rotationTo(new Vector3f(0f, 0f, 1f), foreDir);
        Matrix4f forearm = new Matrix4f().translate(joint).rotate(qf).translate(-joint.x, -joint.y, -joint.z);

        // 手肘位置＝小臂方塊的手肘端（保證關節處兩段接在同一點）
        Vector3f elbowOnForearm = new Vector3f(foreDir).mul(FOREARM_LEN).add(joint);
        Vector3f upDir = new Vector3f(shoulderL).sub(elbowOnForearm);
        float upLen = upDir.length();
        if (upLen < 1e-5f) {
            upDir.set(foreDir);
            upLen = 1e-3f;
        } else {
            upDir.div(upLen);
        }
        // 大臂截面方向接續小臂（最小旋轉），關節處的皮膚不會扭一圈
        Quaternionf qu = new Quaternionf().rotationTo(foreDir, upDir).mul(qf);
        Matrix4f upper = new Matrix4f().translate(elbowOnForearm).rotate(qu).scale(1f, 1f, upLen / UPPER_ARM_LEN);
        return new Segments(forearm, upper, sol);
    }

    static float angleDeg(Vector3f a, Vector3f b) {
        float la = a.length(), lb = b.length();
        if (la < 1e-8f || lb < 1e-8f) return 0f;
        float c = a.dot(b) / (la * lb);
        return (float) Math.toDegrees(Math.acos(Math.max(-1f, Math.min(1f, c))));
    }
}
