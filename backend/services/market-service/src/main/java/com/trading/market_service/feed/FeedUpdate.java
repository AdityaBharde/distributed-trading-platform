package com.trading.market_service.feed;

import java.math.BigDecimal;

/** What a broker adapter delivers, still keyed by the broker's name for the stock. */
public record FeedUpdate(String instrumentKey, BigDecimal price, long tradeTime, long quantity, long dayVolume,
                         BigDecimal previousClose, BigDecimal dayOpen, BigDecimal dayHigh, BigDecimal dayLow) {
}
