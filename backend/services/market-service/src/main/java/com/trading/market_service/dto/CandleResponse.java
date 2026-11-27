package com.trading.market_service.dto;

import java.math.BigDecimal;
import java.util.List;

/** Chart data. {@code time} is epoch seconds; {@code notice} explains missing data. */
public record CandleResponse(String symbol, String timeframe, boolean adjusted, String notice, List<Bar> candles) {

    public record Bar(long time, BigDecimal open, BigDecimal high, BigDecimal low, BigDecimal close, long volume) {
    }
}
