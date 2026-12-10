package com.trading.analytics_service.indicator;

import com.trading.analytics_service.market.DailyBar;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntToDoubleFunction;
import java.util.function.IntToLongFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * Plain unit tests: no Spring, no database, runs in milliseconds. Expected numbers are worked out by hand
 * (in the comments) rather than copied from the library, so the test checks ta4j as much as our wiring.
 */
class IndicatorCalculatorTest {

    private static final LocalDate START = LocalDate.of(2024, 1, 1);
    private final IndicatorCalculator calculator = new IndicatorCalculator();

    /** {@code days} consecutive days; close and volume given per day index. High/low are close +/- 1. */
    private static List<DailyBar> bars(int days, IntToDoubleFunction close, IntToLongFunction volume) {
        List<DailyBar> bars = new ArrayList<>();
        for (int i = 0; i < days; i++) {
            double c = close.applyAsDouble(i);
            bars.add(new DailyBar(START.plusDays(i), c, c + 1, c - 1, c, volume.applyAsLong(i)));
        }
        return bars;
    }

    @Test
    void smaIsTheAverageOfTheLastNClosesAndEmptyBeforeThat() {
        // closes 1, 2, ..., 25
        List<IndicatorRow> rows = calculator.calculate(bars(25, i -> i + 1, i -> 100));

        assertThat(rows.get(18).sma20()).isNull();                          // only 19 days: not enough
        assertThat(rows.get(19).sma20()).isCloseTo(10.5, within(1e-9));    // (1 + ... + 20) / 20
        assertThat(rows.get(24).sma20()).isCloseTo(15.5, within(1e-9));    // (6 + ... + 25) / 20
    }

    @Test
    void longAveragesNeedTheirFullWarmUp() {
        List<IndicatorRow> rows = calculator.calculate(bars(250, i -> 100 + i % 7, i -> 100));

        assertThat(rows.get(198).sma200()).isNull();
        assertThat(rows.get(199).sma200()).isNotNull();
        // MACD needs 26 days, its 9-day signal line another 9 on top
        assertThat(rows.get(25).macd()).isNull();
        assertThat(rows.get(26).macd()).isNotNull();
        assertThat(rows.get(34).macdSignal()).isNull();
        assertThat(rows.get(35).macdSignal()).isNotNull();
        assertThat(rows.get(35).macdHistogram())
                .isCloseTo(rows.get(35).macd() - rows.get(35).macdSignal(), within(1e-9));
    }

    @Test
    void flatPriceGivesFlatAveragesClosedBandsAndAKnownAtr() {
        List<IndicatorRow> rows = calculator.calculate(bars(60, i -> 100, i -> 100));
        IndicatorRow last = rows.get(59);

        assertThat(last.ema12()).isCloseTo(100, within(1e-9));
        assertThat(last.bbMiddle()).isCloseTo(100, within(1e-9));
        assertThat(last.bbUpper()).isCloseTo(100, within(1e-9));   // no movement: standard deviation 0
        assertThat(last.bbLower()).isCloseTo(100, within(1e-9));
        assertThat(last.atr14()).isCloseTo(2, within(1e-9));       // every day's range is 101 - 99
        assertThat(last.rsi14()).isNull();                         // no gains, no losses: RSI is undefined, not 0
    }

    @Test
    void rsiIs100WhenThePriceOnlyRose() {
        List<IndicatorRow> rows = calculator.calculate(bars(40, i -> 100 + i, i -> 100));

        assertThat(rows.get(13).rsi14()).isNull();
        assertThat(rows.get(39).rsi14()).isCloseTo(100, within(1e-9));
    }

    @Test
    void relativeVolumeComparesTodayWithThePrevious20Days() {
        // 100 shares a day for 20 days, then 300
        List<IndicatorRow> rows = calculator.calculate(bars(21, i -> 100, i -> i < 20 ? 100 : 300));

        assertThat(rows.get(19).relVolume20()).isNull();
        assertThat(rows.get(20).relVolume20()).isCloseTo(3.0, within(1e-9));
    }

    @Test
    void duplicateAndOutOfOrderDaysAreDropped() {
        List<DailyBar> bars = new ArrayList<>(bars(3, i -> 100, i -> 100));
        bars.add(bars.get(1));   // a repeat of day 2, after day 3

        List<IndicatorRow> rows = calculator.calculate(bars);

        assertThat(rows).hasSize(3);
        assertThat(IndicatorCalculator.inDateOrder(bars)).hasSize(3);
    }
}
