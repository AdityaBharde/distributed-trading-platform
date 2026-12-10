package com.trading.analytics_service.signal;

import com.trading.analytics_service.indicator.IndicatorRow;
import com.trading.analytics_service.market.DailyBar;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Each rule on hand-made indicator rows: we control exactly what the detector sees. */
class SignalDetectorTest {

    private static final LocalDate START = LocalDate.of(2024, 1, 1);
    private final SignalDetector detector = new SignalDetector();

    private static DailyBar bar(int day, double close) {
        return new DailyBar(START.plusDays(day), close, close + 1, close - 1, close, 1000);
    }

    private static IndicatorRow row(int day, Double sma50, Double sma200, Double rsi, Double macd, Double macdSignal,
                                    Double bbUpper, Double bbLower, Double relVolume) {
        return new IndicatorRow(START.plusDays(day), null, sma50, sma200, null, null, rsi, macd, macdSignal, null,
                bbUpper, null, bbLower, null, relVolume);
    }

    private static IndicatorRow empty(int day) {
        return row(day, null, null, null, null, null, null, null, null);
    }

    private List<String> codes(List<DailyBar> bars, List<IndicatorRow> rows) {
        return detector.detect(bars, rows).stream().map(Signal::code).toList();
    }

    @Test
    void uptrendWhenCloseAboveSma50AboveSma200() {
        List<String> found = codes(List.of(bar(0, 120)), List.of(row(0, 110.0, 100.0, null, null, null, null, null, null)));

        assertThat(found).containsExactly("TREND_UP");
    }

    @Test
    void goldenCrossIsSeenForTenSessions() {
        List<DailyBar> bars = new ArrayList<>();
        List<IndicatorRow> rows = new ArrayList<>();
        bars.add(bar(0, 100));
        rows.add(row(0, 99.0, 100.0, null, null, null, null, null, null));     // 50 below 200
        for (int d = 1; d <= 5; d++) {
            bars.add(bar(d, 100));
            rows.add(row(d, 101.0, 100.0, null, null, null, null, null, null)); // crossed above on day 1
        }

        assertThat(codes(bars, rows)).contains("GOLDEN_CROSS");
    }

    @Test
    void rsiExtremes() {
        assertThat(codes(List.of(bar(0, 100)), List.of(row(0, null, null, 75.0, null, null, null, null, null))))
                .containsExactly("RSI_OVERBOUGHT");
        assertThat(codes(List.of(bar(0, 100)), List.of(row(0, null, null, 25.0, null, null, null, null, null))))
                .containsExactly("RSI_OVERSOLD");
        assertThat(codes(List.of(bar(0, 100)), List.of(row(0, null, null, 50.0, null, null, null, null, null))))
                .isEmpty();
    }

    @Test
    void macdCrossOnlyOnTheDayItHappens() {
        List<DailyBar> bars = List.of(bar(0, 100), bar(1, 100));

        assertThat(codes(bars, List.of(row(0, null, null, null, -1.0, 0.0, null, null, null),
                row(1, null, null, null, 1.0, 0.0, null, null, null)))).containsExactly("MACD_BULLISH_CROSS");
        // already above yesterday: no new cross
        assertThat(codes(bars, List.of(row(0, null, null, null, 1.0, 0.0, null, null, null),
                row(1, null, null, null, 2.0, 0.0, null, null, null)))).isEmpty();
    }

    @Test
    void breakoutAboveThePrevious20DayHigh() {
        List<DailyBar> bars = new ArrayList<>();
        List<IndicatorRow> rows = new ArrayList<>();
        for (int d = 0; d < 20; d++) {
            bars.add(bar(d, 100));   // highs of 101
            rows.add(empty(d));
        }
        bars.add(bar(20, 105));
        rows.add(empty(20));

        assertThat(codes(bars, rows)).containsExactly("BREAKOUT_20D");
    }

    @Test
    void bollingerAndVolume() {
        assertThat(codes(List.of(bar(0, 120)), List.of(row(0, null, null, null, null, null, 110.0, 90.0, 2.5))))
                .containsExactlyInAnyOrder("ABOVE_UPPER_BAND", "UNUSUAL_VOLUME");
    }

    @Test
    void warmUpDaysProduceNoSignals() {
        assertThat(codes(List.of(bar(0, 100)), List.of(empty(0)))).isEmpty();
        assertThat(detector.detect(List.of(), List.of())).isEmpty();
    }

    @Test
    void explanationsCarryTheNumbers() {
        Signal signal = detector.detect(List.of(bar(0, 100)),
                List.of(row(0, null, null, 75.0, null, null, null, null, null))).get(0);

        assertThat(signal.explanation()).contains("75.0");
        assertThat(signal.direction()).isEqualTo(Signal.Direction.BEARISH);
    }
}
