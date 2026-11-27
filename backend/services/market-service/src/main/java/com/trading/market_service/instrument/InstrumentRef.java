package com.trading.market_service.instrument;

/** The identifiers price data is matched on. */
public record InstrumentRef(long id, String symbol, String isin) {
}
