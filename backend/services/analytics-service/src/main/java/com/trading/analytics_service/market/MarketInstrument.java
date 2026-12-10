package com.trading.analytics_service.market;

/** A stock market-service has history for. Extra JSON fields (such as isin) are ignored. */
public record MarketInstrument(long id, String symbol) {
}
