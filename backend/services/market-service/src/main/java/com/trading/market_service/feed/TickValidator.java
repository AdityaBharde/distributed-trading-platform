package com.trading.market_service.feed;

import java.math.BigDecimal;
import java.time.Instant;

/** Sanity checks before a feed update is believed. */
public final class TickValidator {

    private static final long MAX_CLOCK_SKEW_MILLIS = 5 * 60 * 1000;
    // Wider than any circuit limit, so it only catches broken data (a misplaced decimal point, zero)
    private static final BigDecimal LOWEST_RATIO = new BigDecimal("0.5");
    private static final BigDecimal HIGHEST_RATIO = new BigDecimal("1.5");

    private TickValidator() {
    }

    /** Returns why the update is unusable, or null if it is fine. */
    public static String problemWith(FeedUpdate update, Instant now) {
        BigDecimal price = update.price();
        if (price == null || price.signum() <= 0) {
            return "no price";
        }
        if (update.tradeTime() <= 0 || update.tradeTime() > now.toEpochMilli() + MAX_CLOCK_SKEW_MILLIS) {
            return "impossible trade time";
        }
        if (update.quantity() < 0 || update.dayVolume() < 0) {
            return "negative volume";
        }
        BigDecimal previous = update.previousClose();
        if (previous != null && (price.compareTo(previous.multiply(LOWEST_RATIO)) < 0
                || price.compareTo(previous.multiply(HIGHEST_RATIO)) > 0)) {
            return "price " + price + " is too far from the previous close " + previous;
        }
        return null;
    }
}
