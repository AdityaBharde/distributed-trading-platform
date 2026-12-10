package com.trading.analytics_service.market;

import java.time.LocalDate;

/**
 * One trading day of one stock, as market-service sends it (already adjusted for splits and bonuses).
 * Prices are doubles here on purpose: indicators are approximations, and doubles are much faster than BigDecimal.
 * Money that is stored or shown as a price stays NUMERIC/BigDecimal in market-service.
 */
public record DailyBar(LocalDate date, double open, double high, double low, double close, long volume) {
}
