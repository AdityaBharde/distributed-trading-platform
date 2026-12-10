package com.trading.analytics_service.api;

import com.trading.analytics_service.indicator.IndicatorRow;
import com.trading.analytics_service.signal.Signal;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

/** JSON shapes of the public indicator API (DTOs: the API's contract, kept separate from the table layout). */
public final class IndicatorResponses {

    public static final String DISCLAIMER = "Educational project, not investment advice.";

    private IndicatorResponses() {
    }

    /**
     * One day's indicators. {@code time} is seconds since 1970 at midnight UTC of the trading date: the same
     * convention market-service uses for candles, so the chart lines them up without conversion.
     */
    public record Point(long time, LocalDate date,
                        Double sma20, Double sma50, Double sma200,
                        Double ema12, Double ema26,
                        Double rsi14,
                        Double macd, Double macdSignal, Double macdHistogram,
                        Double bbUpper, Double bbMiddle, Double bbLower,
                        Double atr14,
                        Double relVolume20) {

        static Point of(IndicatorRow r) {
            return new Point(r.date().atStartOfDay().toEpochSecond(ZoneOffset.UTC), r.date(),
                    r.sma20(), r.sma50(), r.sma200(), r.ema12(), r.ema26(), r.rsi14(),
                    r.macd(), r.macdSignal(), r.macdHistogram(),
                    r.bbUpper(), r.bbMiddle(), r.bbLower(), r.atr14(), r.relVolume20());
        }
    }

    /** GET /indicators: the series for chart lines. {@code notice} explains an empty answer. */
    public record Series(String symbol, LocalDate asOf, String notice, List<Point> points) {
    }

    /** GET /signals: the latest values with what they mean, and the signals found on that day. */
    public record Signals(String symbol, LocalDate asOf, String notice, Point latest, List<Signal> signals,
                          String disclaimer) {
    }
}
