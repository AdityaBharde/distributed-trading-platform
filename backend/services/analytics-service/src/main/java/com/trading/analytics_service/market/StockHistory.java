package com.trading.analytics_service.market;

import java.util.List;

/** One stock's whole daily history, oldest day first. Matches market-service's DailyHistory JSON. */
public record StockHistory(long instrumentId, String symbol, List<DailyBar> candles) {
}
