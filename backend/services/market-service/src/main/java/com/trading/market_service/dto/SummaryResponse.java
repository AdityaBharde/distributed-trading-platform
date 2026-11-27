package com.trading.market_service.dto;

import com.trading.market_service.feed.Tick;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Key levels for the stock page, from adjusted daily history. {@code historyHigh/Low} cover only what has been
 * imported (since {@code historyFrom}), which is not necessarily all time. Nulls mean no history yet.
 */
public record SummaryResponse(String symbol, LocalDate lastDate, BigDecimal lastClose, BigDecimal previousClose,
                              BigDecimal dayHigh, BigDecimal dayLow, BigDecimal week52High, BigDecimal week52Low,
                              BigDecimal historyHigh, BigDecimal historyLow, LocalDate historyFrom, Tick quote) {
}
