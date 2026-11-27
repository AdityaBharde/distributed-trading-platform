package com.trading.market_service.candle;

import com.trading.market_service.exception.BadRequestException;

import java.util.Arrays;

/** The timeframes the API offers. Both come from daily candles. */
public enum Timeframe {

    D1("1d"),
    W1("1w");

    private final String code;

    Timeframe(String code) {
        this.code = code;
    }

    public static Timeframe of(String code) {
        return Arrays.stream(values()).filter(t -> t.code.equals(code)).findFirst()
                .orElseThrow(() -> new BadRequestException("tf must be 1d or 1w"));
    }

    public String code() {
        return code;
    }
}
