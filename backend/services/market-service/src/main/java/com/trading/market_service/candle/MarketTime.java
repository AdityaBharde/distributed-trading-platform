package com.trading.market_service.candle;

import java.time.ZoneId;

public final class MarketTime {

    /** NSE dates and publication times are Indian time, wherever the server runs. */
    public static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private MarketTime() {
    }
}
