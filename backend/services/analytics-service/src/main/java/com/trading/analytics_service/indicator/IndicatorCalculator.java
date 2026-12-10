package com.trading.analytics_service.indicator;

import com.trading.analytics_service.market.DailyBar;
import org.springframework.stereotype.Component;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.ATRIndicator;
import org.ta4j.core.indicators.MACDIndicator;
import org.ta4j.core.indicators.RSIIndicator;
import org.ta4j.core.indicators.averages.EMAIndicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.bollinger.BollingerBandsLowerIndicator;
import org.ta4j.core.indicators.bollinger.BollingerBandsMiddleIndicator;
import org.ta4j.core.indicators.bollinger.BollingerBandsUpperIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.statistics.StandardDeviationIndicator;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.Num;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/**
 * Turns one stock's daily bars into one {@link IndicatorRow} per day, using ta4j.
 * <p>
 * Pure: no database, no network, no clock. Same input, same output. That is what makes it easy to test, and safe to
 * run again and again (a recalculation simply overwrites the previous answer).
 * <p>
 * Settings are the common defaults that charting tools use, so values can be compared with them:
 * SMA 20/50/200, EMA 12/26, RSI 14 (Wilder), MACD 12/26/9, Bollinger 20 with 2 population standard deviations,
 * ATR 14 (Wilder), relative volume = today's volume / average of the previous 20 days.
 */
@Component
public class IndicatorCalculator {

    static final int RELATIVE_VOLUME_DAYS = 20;

    public List<IndicatorRow> calculate(List<DailyBar> bars) {
        BarSeries series = toSeries(bars);
        int count = series.getBarCount();

        ClosePriceIndicator close = new ClosePriceIndicator(series);
        SMAIndicator sma20 = new SMAIndicator(close, 20);
        SMAIndicator sma50 = new SMAIndicator(close, 50);
        SMAIndicator sma200 = new SMAIndicator(close, 200);
        EMAIndicator ema12 = new EMAIndicator(close, 12);
        EMAIndicator ema26 = new EMAIndicator(close, 26);
        RSIIndicator rsi14 = new RSIIndicator(close, 14);
        MACDIndicator macd = new MACDIndicator(close, 12, 26);
        Indicator<Num> macdSignal = macd.getSignalLine(9);
        Indicator<Num> macdHistogram = macd.getHistogram(9);
        // ta4j counts only the signal line's own 9 days as warm-up, but its input (MACD) needs 26 first.
        // Warm-ups add up: the signal is reliable only after 26 + 9 days.
        int signalReady = macd.getCountOfUnstableBars() + 9;
        BollingerBandsMiddleIndicator bbMiddle = new BollingerBandsMiddleIndicator(sma20);
        StandardDeviationIndicator deviation = StandardDeviationIndicator.ofPopulation(close, 20);
        Num two = series.numFactory().numOf(2);
        BollingerBandsUpperIndicator bbUpper = new BollingerBandsUpperIndicator(bbMiddle, deviation, two);
        BollingerBandsLowerIndicator bbLower = new BollingerBandsLowerIndicator(bbMiddle, deviation, two);
        ATRIndicator atr14 = new ATRIndicator(series, 14);

        List<IndicatorRow> rows = new ArrayList<>(count);
        // Index order matters: ta4j caches each value, and EMA-type indicators build on the previous day's value
        for (int i = 0; i < count; i++) {
            LocalDate date = LocalDate.ofInstant(series.getBar(i).getBeginTime(), ZoneOffset.UTC);
            rows.add(new IndicatorRow(date,
                    value(sma20, i), value(sma50, i), value(sma200, i),
                    value(ema12, i), value(ema26, i),
                    rsi(rsi14, series, i),
                    value(macd, i), value(macdSignal, i, signalReady), value(macdHistogram, i, signalReady),
                    value(bbUpper, i), value(bbMiddle, i), value(bbLower, i),
                    value(atr14, i),
                    relativeVolume(series, i)));
        }
        return rows;
    }

    /**
     * The bars with any duplicate or out-of-order day dropped (ta4j would throw on them). Callers that line bars up
     * with the returned rows (SignalDetector) must use this same list.
     */
    public static List<DailyBar> inDateOrder(List<DailyBar> bars) {
        List<DailyBar> clean = new ArrayList<>(bars.size());
        for (DailyBar bar : bars) {
            if (clean.isEmpty() || bar.date().isAfter(clean.get(clean.size() - 1).date())) {
                clean.add(bar);
            }
        }
        return clean;
    }

    /** ta4j works on its own bar objects. */
    static BarSeries toSeries(List<DailyBar> bars) {
        BarSeries series = new BaseBarSeriesBuilder()
                .withName("daily")
                .withNumFactory(DoubleNumFactory.getInstance())   // fast double maths instead of BigDecimal
                .build();
        for (DailyBar bar : inDateOrder(bars)) {
            series.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .beginTime(bar.date().atStartOfDay().toInstant(ZoneOffset.UTC))
                    .endTime(bar.date().plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC))
                    .openPrice(bar.open())
                    .highPrice(bar.high())
                    .lowPrice(bar.low())
                    .closePrice(bar.close())
                    .volume(bar.volume())
                    .add();
        }
        return series;
    }

    /**
     * The value at {@code index}, or null while the indicator is still warming up. ta4j reports how many leading bars
     * are unreliable ("unstable"); some indicators return a number there anyway, so we must not trust it.
     */
    static Double value(Indicator<Num> indicator, int index) {
        return value(indicator, index, 0);
    }

    /** As above, but never before {@code readyFrom}, for indicators whose warm-up ta4j under-reports. */
    static Double value(Indicator<Num> indicator, int index, int readyFrom) {
        if (index < Math.max(readyFrom, indicator.getCountOfUnstableBars())) {
            return null;
        }
        Num num = indicator.getValue(index);
        if (Num.isNaNOrNull(num)) {
            return null;
        }
        double result = num.doubleValue();
        return Double.isFinite(result) ? result : null;
    }

    /**
     * RSI compares average gains with average losses. If the price did not move at all for 14 days, both are zero and
     * RSI is undefined (0/0). ta4j answers 0 there, which would read as "extremely oversold"; we answer null instead.
     */
    static Double rsi(Indicator<Num> rsi, BarSeries series, int index) {
        Double value = value(rsi, index);
        if (value != null && value == 0.0 && unchangedFor(series, index, 14)) {
            return null;
        }
        return value;
    }

    private static boolean unchangedFor(BarSeries series, int index, int days) {
        Num close = series.getBar(index).getClosePrice();
        for (int i = Math.max(0, index - days); i < index; i++) {
            if (!series.getBar(i).getClosePrice().isEqual(close)) {
                return false;
            }
        }
        return true;
    }

    /** Today's volume divided by the average of the 20 days BEFORE today (today must not dilute its own baseline). */
    static Double relativeVolume(BarSeries series, int index) {
        if (index < RELATIVE_VOLUME_DAYS) {
            return null;
        }
        double sum = 0;
        for (int i = index - RELATIVE_VOLUME_DAYS; i < index; i++) {
            sum += series.getBar(i).getVolume().doubleValue();
        }
        double average = sum / RELATIVE_VOLUME_DAYS;
        return average > 0 ? series.getBar(index).getVolume().doubleValue() / average : null;
    }
}
