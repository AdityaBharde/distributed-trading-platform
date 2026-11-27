package com.trading.market_service.feed;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * One price update. The same shape travels on Kafka (market.ticks.v1), sits in Redis as the latest quote and
 * goes to the browser. {@code tradeTime} is epoch milliseconds of the last trade; {@code dayVolume} is the
 * total traded so far today. Fields may be added; renaming or removing one needs a new topic version.
 */
public record Tick(String symbol, long instrumentId, BigDecimal price, long tradeTime, long quantity,
                   long dayVolume, BigDecimal previousClose, BigDecimal dayOpen, BigDecimal dayHigh,
                   BigDecimal dayLow) {

    /** The Indian trading date of the last trade. Not part of the JSON: Jackson only reads record components. */
    public LocalDate tradedOn() {
        return LocalDate.ofInstant(Instant.ofEpochMilli(tradeTime), MarketHours.IST);
    }
}
