package com.trading.market_service.candle;

import com.trading.market_service.exception.BadRequestException;

import java.util.Arrays;

/** The timeframes the API offers, where each is stored, and how many days a request may cover. */
public enum Timeframe {

    M1("1m", "candles_1m", "ts", 5, 31),
    M5("5m", "candles_5m", "bucket", 20, 120),
    M15("15m", "candles_15m", "bucket", 40, 200),
    H1("1h", "candles_1h", "bucket", 90, 400),
    D1("1d", null, null, 1830, 7500),
    W1("1w", null, null, 1830, 7500);

    private final String code;
    private final String table;
    private final String timeColumn;
    private final int defaultDays;
    private final int maxDays;

    Timeframe(String code, String table, String timeColumn, int defaultDays, int maxDays) {
        this.code = code;
        this.table = table;
        this.timeColumn = timeColumn;
        this.defaultDays = defaultDays;
        this.maxDays = maxDays;
    }

    public static Timeframe of(String code) {
        return Arrays.stream(values()).filter(t -> t.code.equals(code)).findFirst()
                .orElseThrow(() -> new BadRequestException("tf must be one of 1m, 5m, 15m, 1h, 1d, 1w"));
    }

    public String code() {
        return code;
    }

    public boolean intraday() {
        return table != null;
    }

    String table() {
        return table;
    }

    String timeColumn() {
        return timeColumn;
    }

    public int defaultDays() {
        return defaultDays;
    }

    public int maxDays() {
        return maxDays;
    }
}
