package com.trading.market_service.instrument;

/** Just enough of an instrument for the price pipeline. */
public record InstrumentRef(long id, String symbol, String isin) {

    /** How Upstox names an NSE stock. */
    public String upstoxKey() {
        return "NSE_EQ|" + isin;
    }
}
