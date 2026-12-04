package com.provinggrounds.modes.br.ai;

import javax.annotation.Nullable;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * 檔案: IAiTacticalModule.java
 * 目的: 戰鬥執行模組的固定介面。只有仲裁器 {@link AiArbitrator} 會呼叫：
 *   canExecute = 現在輪不輪得到它；tickExecute = 做這一 tick，回傳 false 代表做不出事（模組自己收尾）；
 *   onAbort = 被換掉（切換主狀態或變體）時呼叫，一定早於下一個模組啟動。
 *   onAbort 只清「這次執行用的」私有計時器與暫存路徑點，不清感知與小隊共享的判斷（受擊區域、迷惘時間、突襲威脅、小隊打法）。
 */
interface IAiTacticalModule {

    /** 這 tick 的情境。target 可能是 null。 */
    record Context(AiBrain brain, @Nullable AiSenses.Contact target, long now) {}

    boolean canExecute(Context ctx);

    boolean tickExecute(Context ctx);

    void onAbort(Context ctx);

    /** 用三段小函式組成一個模組。 */
    static IAiTacticalModule of(Predicate<Context> can, Predicate<Context> tick, Consumer<Context> abort) {
        return new IAiTacticalModule() {
            @Override
            public boolean canExecute(Context ctx) { return can.test(ctx); }

            @Override
            public boolean tickExecute(Context ctx) { return tick.test(ctx); }

            @Override
            public void onAbort(Context ctx) { abort.accept(ctx); }
        };
    }
}
