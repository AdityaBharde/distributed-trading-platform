package com.trading.market_service.candle;

import java.math.BigDecimal;
import java.time.Instant;

/** One bar. {@code time} is the start of the period; for daily bars it is midnight UTC of the trading date. */
public record Candle(Instant time, BigDecimal open, BigDecimal high, BigDecimal low, BigDecimal close, long volume) {
}
