package com.trading.market_service.candle;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PriceAdjusterTest {

    private static Candle day(String date, String price, long volume) {
        BigDecimal p = new BigDecimal(price);
        return new Candle(LocalDate.parse(date).atStartOfDay().toInstant(ZoneOffset.UTC), p, p, p, p, volume);
    }

    @Test
    void splitAndBonusRescaleOnlyEarlierDaysAndMultiply() {
        List<Candle> raw = List.of(day("2024-01-01", "1000", 100), day("2024-06-03", "200", 500),
                day("2024-09-02", "100", 1000));
        List<CorporateAction> actions = List.of(
                new CorporateAction(1, LocalDate.of(2024, 6, 3), "SPLIT", 1, 5),    // 1 share becomes 5
                new CorporateAction(2, LocalDate.of(2024, 9, 2), "BONUS", 1, 2));   // 1:1 bonus

        List<Candle> adjusted = PriceAdjuster.adjust(raw, actions);

        assertThat(adjusted.get(0).close()).isEqualByComparingTo("100");   // 1000 / 5 / 2
        assertThat(adjusted.get(0).volume()).isEqualTo(1000);
        assertThat(adjusted.get(1).close()).isEqualByComparingTo("100");   // only the bonus is later
        assertThat(adjusted.get(2)).isEqualTo(raw.get(2));
    }

    @Test
    void weeklyBarsUseFirstOpenLastCloseAndTheExtremes() {
        List<Candle> weeks = PriceAdjuster.weekly(List.of(
                day("2024-01-01", "10", 1), day("2024-01-02", "14", 2), day("2024-01-05", "12", 3),
                day("2024-01-08", "20", 4)));

        assertThat(weeks).hasSize(2);
        assertThat(weeks.get(0).open()).isEqualByComparingTo("10");
        assertThat(weeks.get(0).high()).isEqualByComparingTo("14");
        assertThat(weeks.get(0).close()).isEqualByComparingTo("12");
        assertThat(weeks.get(0).volume()).isEqualTo(6);
    }
}
