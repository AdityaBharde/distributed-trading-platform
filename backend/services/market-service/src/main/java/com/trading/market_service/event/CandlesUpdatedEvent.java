package com.trading.market_service.event;

import java.time.Instant;
import java.time.LocalDate;

/**
 * "Daily candles changed": a small NOTIFICATION, not the data itself. Listeners fetch the candles they need over
 * REST, already adjusted for splits, so the order and number of events never matter.
 * Topic: {@code market.candles-updated.v1}. The ".v1" lets us change this shape later without breaking listeners.
 *
 * @param type       DAY_LOADED (a bhavcopy day was imported) or ADJUSTMENTS_CHANGED (a split or bonus was added or removed)
 * @param tradeDate  the imported day for DAY_LOADED; the ex-date for ADJUSTMENTS_CHANGED (null when one was deleted)
 * @param rowCount   stocks in that day's file (0 for ADJUSTMENTS_CHANGED)
 * @param occurredAt when market-service published it
 */
public record CandlesUpdatedEvent(Type type, LocalDate tradeDate, int rowCount, Instant occurredAt) {

    public enum Type { DAY_LOADED, ADJUSTMENTS_CHANGED }

    public static final String TOPIC = "market.candles-updated.v1";
}
