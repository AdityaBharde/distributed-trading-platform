package com.trading.analytics_service.signal;

import java.time.LocalDate;

/**
 * Something noteworthy on a stock's latest day, with the reason in plain English.
 *
 * @param code        stable machine name (the UI and the screener may key on it)
 * @param direction   what the pattern is usually read as; NEUTRAL when it can go either way
 * @param explanation the rule and the actual numbers that triggered it, so a reader can check it
 */
public record Signal(String code, LocalDate date, Direction direction, String title, String explanation) {

    public enum Direction { BULLISH, BEARISH, NEUTRAL }
}
