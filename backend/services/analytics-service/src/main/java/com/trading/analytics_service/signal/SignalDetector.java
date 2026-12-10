package com.trading.analytics_service.signal;

import com.trading.analytics_service.indicator.IndicatorRow;
import com.trading.analytics_service.market.DailyBar;
import com.trading.analytics_service.signal.Signal.Direction;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Rule-based signals on the LATEST day. Each rule is a small method that returns a signal or nothing, so a rule can
 * be read, tested and changed on its own. Rules only look at today and the past: never at a later day.
 * <p>
 * These are descriptions of what the chart shows, not advice. The UI says so next to them.
 */
@Component
public class SignalDetector {

    static final int CROSS_LOOKBACK = 10;     // a 50/200 cross counts as "recent" for 10 sessions
    static final int CHANNEL_DAYS = 20;       // breakout: beyond the previous 20 days' range
    static final double OVERBOUGHT = 70;
    static final double OVERSOLD = 30;
    static final double UNUSUAL_VOLUME = 2.0;

    /** {@code bars} and {@code rows} are the same days in the same order (as IndicatorCalculator returns them). */
    public List<Signal> detect(List<DailyBar> bars, List<IndicatorRow> rows) {
        if (bars.isEmpty() || bars.size() != rows.size()) {
            return List.of();
        }
        int last = bars.size() - 1;
        List<Signal> found = new ArrayList<>();
        add(found, trend(bars, rows, last));
        add(found, movingAverageCross(rows, last));
        add(found, rsi(rows, last));
        add(found, macdCross(rows, last));
        add(found, breakout(bars, rows, last));
        add(found, bollinger(bars, rows, last));
        add(found, volume(rows, last));
        return found;
    }

    private static void add(List<Signal> found, Signal signal) {
        if (signal != null) {
            found.add(signal);
        }
    }

    /** Price above the 50-day average, which is above the 200-day: the textbook uptrend (and the mirror image). */
    static Signal trend(List<DailyBar> bars, List<IndicatorRow> rows, int i) {
        IndicatorRow r = rows.get(i);
        if (r.sma50() == null || r.sma200() == null) {
            return null;
        }
        double close = bars.get(i).close();
        String numbers = "close %s, 50-day average %s, 200-day average %s"
                .formatted(price(close), price(r.sma50()), price(r.sma200()));
        if (close > r.sma50() && r.sma50() > r.sma200()) {
            return new Signal("TREND_UP", r.date(), Direction.BULLISH, "Uptrend",
                    "The price is above its 50-day average, which is above its 200-day average (" + numbers
                            + "). Prices have been rising over both the medium and the long term.");
        }
        if (close < r.sma50() && r.sma50() < r.sma200()) {
            return new Signal("TREND_DOWN", r.date(), Direction.BEARISH, "Downtrend",
                    "The price is below its 50-day average, which is below its 200-day average (" + numbers
                            + "). Prices have been falling over both the medium and the long term.");
        }
        return null;
    }

    /** "Golden cross" / "death cross": the 50-day average crossed the 200-day within the last 10 sessions. */
    static Signal movingAverageCross(List<IndicatorRow> rows, int last) {
        for (int i = last; i > last - CROSS_LOOKBACK && i > 0; i--) {
            IndicatorRow today = rows.get(i);
            IndicatorRow before = rows.get(i - 1);
            if (today.sma50() == null || today.sma200() == null || before.sma50() == null || before.sma200() == null) {
                return null;
            }
            boolean wasBelow = before.sma50() <= before.sma200();
            boolean isAbove = today.sma50() > today.sma200();
            if (wasBelow && isAbove) {
                return new Signal("GOLDEN_CROSS", rows.get(last).date(), Direction.BULLISH, "Golden cross",
                        "On %s the 50-day average (%s) rose above the 200-day average (%s). Often read as the start of a longer rise; it lags, because both are averages of past prices."
                                .formatted(today.date(), price(today.sma50()), price(today.sma200())));
            }
            if (!wasBelow && !isAbove) {
                return new Signal("DEATH_CROSS", rows.get(last).date(), Direction.BEARISH, "Death cross",
                        "On %s the 50-day average (%s) fell below the 200-day average (%s). Often read as the start of a longer fall; it lags, because both are averages of past prices."
                                .formatted(today.date(), price(today.sma50()), price(today.sma200())));
            }
        }
        return null;
    }

    /** RSI 70+ = rose fast; 30- = fell fast. Strong trends can stay "overbought" for weeks, so this is a caution. */
    static Signal rsi(List<IndicatorRow> rows, int i) {
        IndicatorRow r = rows.get(i);
        if (r.rsi14() == null) {
            return null;
        }
        if (r.rsi14() >= OVERBOUGHT) {
            return new Signal("RSI_OVERBOUGHT", r.date(), Direction.BEARISH, "RSI overbought",
                    "RSI(14) is %s, at or above %s: recent gains have far outweighed losses. Prices that rose this fast often pause or pull back, but in a strong trend RSI can stay high for a long time."
                            .formatted(number(r.rsi14()), number(OVERBOUGHT)));
        }
        if (r.rsi14() <= OVERSOLD) {
            return new Signal("RSI_OVERSOLD", r.date(), Direction.BULLISH, "RSI oversold",
                    "RSI(14) is %s, at or below %s: recent losses have far outweighed gains. Prices that fell this fast often bounce, but in a strong downtrend RSI can stay low for a long time."
                            .formatted(number(r.rsi14()), number(OVERSOLD)));
        }
        return null;
    }

    /** MACD crossing its signal line TODAY: momentum turning. */
    static Signal macdCross(List<IndicatorRow> rows, int i) {
        if (i < 1) {
            return null;
        }
        IndicatorRow today = rows.get(i);
        IndicatorRow before = rows.get(i - 1);
        if (today.macd() == null || today.macdSignal() == null || before.macd() == null || before.macdSignal() == null) {
            return null;
        }
        if (before.macd() <= before.macdSignal() && today.macd() > today.macdSignal()) {
            return new Signal("MACD_BULLISH_CROSS", today.date(), Direction.BULLISH, "MACD crossed up",
                    "MACD (%s) crossed above its signal line (%s) today: short-term momentum is turning upward."
                            .formatted(number(today.macd()), number(today.macdSignal())));
        }
        if (before.macd() >= before.macdSignal() && today.macd() < today.macdSignal()) {
            return new Signal("MACD_BEARISH_CROSS", today.date(), Direction.BEARISH, "MACD crossed down",
                    "MACD (%s) crossed below its signal line (%s) today: short-term momentum is turning downward."
                            .formatted(number(today.macd()), number(today.macdSignal())));
        }
        return null;
    }

    /** Close beyond the highest high / lowest low of the previous 20 sessions (today excluded from the range). */
    static Signal breakout(List<DailyBar> bars, List<IndicatorRow> rows, int i) {
        if (i < CHANNEL_DAYS) {
            return null;
        }
        double highest = Double.NEGATIVE_INFINITY;
        double lowest = Double.POSITIVE_INFINITY;
        for (int d = i - CHANNEL_DAYS; d < i; d++) {
            highest = Math.max(highest, bars.get(d).high());
            lowest = Math.min(lowest, bars.get(d).low());
        }
        double close = bars.get(i).close();
        if (close > highest) {
            return new Signal("BREAKOUT_20D", rows.get(i).date(), Direction.BULLISH, "20-day breakout",
                    "The close (%s) is above the highest price of the previous 20 sessions (%s). Breakouts are more convincing on high volume."
                            .formatted(price(close), price(highest)));
        }
        if (close < lowest) {
            return new Signal("BREAKDOWN_20D", rows.get(i).date(), Direction.BEARISH, "20-day breakdown",
                    "The close (%s) is below the lowest price of the previous 20 sessions (%s). Breakdowns are more convincing on high volume."
                            .formatted(price(close), price(lowest)));
        }
        return null;
    }

    /** Close outside the Bollinger Bands: an unusually large move for this stock's recent volatility. */
    static Signal bollinger(List<DailyBar> bars, List<IndicatorRow> rows, int i) {
        IndicatorRow r = rows.get(i);
        if (r.bbUpper() == null || r.bbLower() == null) {
            return null;
        }
        double close = bars.get(i).close();
        if (close > r.bbUpper()) {
            return new Signal("ABOVE_UPPER_BAND", r.date(), Direction.NEUTRAL, "Above upper Bollinger Band",
                    "The close (%s) is above the upper band (%s), two standard deviations over the 20-day average. An unusually strong move: it can mean strength, or a stretch that often eases back."
                            .formatted(price(close), price(r.bbUpper())));
        }
        if (close < r.bbLower()) {
            return new Signal("BELOW_LOWER_BAND", r.date(), Direction.NEUTRAL, "Below lower Bollinger Band",
                    "The close (%s) is below the lower band (%s), two standard deviations under the 20-day average. An unusually weak move: it can mean weakness, or a stretch that often eases back."
                            .formatted(price(close), price(r.bbLower())));
        }
        return null;
    }

    /** Volume at least twice the previous 20-day average: something drew unusual interest. */
    static Signal volume(List<IndicatorRow> rows, int i) {
        IndicatorRow r = rows.get(i);
        if (r.relVolume20() == null || r.relVolume20() < UNUSUAL_VOLUME) {
            return null;
        }
        return new Signal("UNUSUAL_VOLUME", r.date(), Direction.NEUTRAL, "Unusual volume",
                "Today's volume is %sx the average of the previous 20 sessions. Heavy trading often comes with news; check announcements."
                        .formatted(number(r.relVolume20())));
    }

    private static String price(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private static String number(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }
}
