package com.provinggrounds.core;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.Marker;
import org.apache.logging.log4j.core.Filter;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.filter.AbstractFilter;
import org.apache.logging.log4j.message.Message;

/**
 * 檔案: QuietTagErrors.java
 * 目的: 隱藏第三方槍包 immersive_ballistic 的方塊標籤載入錯誤（它引用了沒安裝的 doomsday_decoration、connectedglass 方塊，
 *   只影響那幾種方塊的彈孔與音效，不影響遊戲）。只過濾「TagLoader 的 Couldn't load tag immersive_ballistic:」這一類訊息，
 *   其他標籤錯誤照常顯示。
 */
public final class QuietTagErrors extends AbstractFilter {
    private QuietTagErrors() {
        super(Filter.Result.DENY, Filter.Result.NEUTRAL);
    }

    public static void install() {
        try {
            org.apache.logging.log4j.Logger l = org.apache.logging.log4j.LogManager.getLogger("net.minecraft.tags.TagLoader");
            if (l instanceof org.apache.logging.log4j.core.Logger core) core.addFilter(new QuietTagErrors());
        } catch (Throwable ignored) { /* 日誌系統不是 log4j-core 就不處理 */ }
    }

    private static boolean match(String s) {
        return s != null && s.contains("Couldn't load tag immersive_ballistic:");
    }

    @Override
    public Result filter(LogEvent event) {
        Message m = event.getMessage();
        return m != null && match(m.getFormattedMessage()) ? onMatch : onMismatch;
    }

    @Override
    public Result filter(org.apache.logging.log4j.core.Logger logger, Level level, Marker marker, Message msg, Throwable t) {
        return msg != null && match(msg.getFormattedMessage()) ? onMatch : onMismatch;
    }

    @Override
    public Result filter(org.apache.logging.log4j.core.Logger logger, Level level, Marker marker, String msg, Object... params) {
        if (msg == null) return onMismatch;
        String f = params == null ? msg : org.apache.logging.log4j.message.ParameterizedMessage.format(msg, params);
        return match(f) ? onMatch : onMismatch;
    }

    @Override
    public Result filter(org.apache.logging.log4j.core.Logger logger, Level level, Marker marker, Object msg, Throwable t) {
        return msg != null && match(msg.toString()) ? onMatch : onMismatch;
    }
}
