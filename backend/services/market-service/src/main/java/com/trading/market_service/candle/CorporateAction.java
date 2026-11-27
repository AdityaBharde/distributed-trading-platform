package com.trading.market_service.candle;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;

/**
 * A split or bonus: holders of {@code sharesBefore} shares have {@code sharesAfter} from {@code exDate}.
 * A 1-to-5 split is 1 -> 5; a 1:1 bonus is 1 -> 2; a 1:2 bonus is 2 -> 3.
 */
public record CorporateAction(long id, LocalDate exDate, String type, int sharesBefore, int sharesAfter) {

    /** What earlier prices are multiplied by (and volumes divided by). */
    public BigDecimal priceFactor() {
        return BigDecimal.valueOf(sharesBefore).divide(BigDecimal.valueOf(sharesAfter), MathContext.DECIMAL64);
    }
}
