package com.trading.market_service.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * One stock's full daily history, adjusted for splits and bonuses, oldest day first. Internal API only
 * (analytics-service). Dates are plain calendar dates here: a machine reads this, not a chart.
 */
public record DailyHistory(long instrumentId, String symbol, List<Day> candles) {

    public record Day(LocalDate date, BigDecimal open, BigDecimal high, BigDecimal low, BigDecimal close,
                      long volume) {
    }
}
