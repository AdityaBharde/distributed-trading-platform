package com.trading.analytics_service.indicator;

import java.time.LocalDate;

/**
 * Every indicator for one stock on one day. A null field means "not enough history yet" (the warm-up period),
 * never zero. Field names match the daily_indicators columns.
 */
public record IndicatorRow(
        LocalDate date,
        Double sma20, Double sma50, Double sma200,
        Double ema12, Double ema26,
        Double rsi14,
        Double macd, Double macdSignal, Double macdHistogram,
        Double bbUpper, Double bbMiddle, Double bbLower,
        Double atr14,
        Double relVolume20) {
}
