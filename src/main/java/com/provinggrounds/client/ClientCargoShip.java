package com.provinggrounds.client;

import com.provinggrounds.data.HarborPort;
import com.provinggrounds.modes.br.CargoShip;
import com.provinggrounds.network.CargoShipPacket;

import javax.annotation.Nullable;

/** 客戶端的貨輪狀態（第 29 批）：最近一次封包加上之後經過的 tick。不引用任何客戶端專用類別，伺服器載入也安全。 */
public final class ClientCargoShip {

    private ClientCargoShip() {}

    /** 超過這麼久沒收到封包就不畫（伺服器每秒送一次；碼頭施工期間會停幾秒）。 */
    private static final int TIMEOUT = 400;
    /** 靠妥後多畫幾 tick，等真的方塊區塊重畫完。 */
    public static final int KEEP = 12;

    @Nullable private static CargoShipPacket last;
    private static int since;

    public static void set(CargoShipPacket p) {
        if (p.site() == null) {
            clear();
            return;
        }
        // 同一階段的例行同步：差不到 5 tick 就沿用自己的時鐘，避免網路抖動讓船一頓一頓
        if (last != null && last.phase() == p.phase() && Math.abs(last.age() + since - p.age()) < 5 && last.site().equals(p.site())) {
            int now = last.age() + since;
            last = new CargoShipPacket(p.site(), p.phase(), now, p.sailTicks(), p.containers());
        } else {
            last = p;
        }
        since = 0;
    }

    public static void clear() {
        last = null;
        since = 0;
    }

    /** 每個客戶端 tick（暫停時不呼叫）。 */
    public static void tick() {
        if (last != null && ++since > TIMEOUT) clear();
    }

    @Nullable public static CargoShipPacket get() { return last; }

    /** 目前階段已過時間（含畫面內插）。 */
    public static double age(float partial) { return last == null ? 0 : last.age() + since + partial; }

    /** 現在要不要畫船（航行中，以及換成真方塊前後的一小段）；回傳船的位置，不畫回 null。 */
    @Nullable
    public static HarborPort.Pose pose(float partial) {
        CargoShipPacket p = last;
        if (p == null) return null;
        HarborPort.Site s = p.site();
        double t = age(partial);
        return switch (p.phase()) {
            case SAIL_IN -> HarborPort.pose(s.side(), s.runU(), s.runV(), t / p.sailTicks(), false);
            case DOCKING, UNDOCKING -> HarborPort.pose(s.side(), s.runU(), s.runV(), 1, false);
            case UNLOADING -> t < KEEP ? HarborPort.pose(s.side(), s.runU(), s.runV(), 1, false) : null;
            case SAIL_OUT -> t < p.sailTicks() ? HarborPort.pose(s.side(), s.runU(), s.runV(), t / p.sailTicks(), true) : null;
            default -> null;
        };
    }

    /** 船上還有沒有物資貨櫃（離港時已卸完）。 */
    public static boolean loaded() {
        return last != null && last.phase().ordinal() <= CargoShip.Phase.UNLOADING.ordinal();
    }
}
