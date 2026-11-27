package com.trading.market_service.live;

import com.trading.market_service.candle.CandleRepository.LiveRow;
import com.trading.market_service.feed.FeedUpdate;
import com.trading.market_service.feed.Tick;
import com.trading.market_service.feed.TickValidator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Minute building and tick sanity checks. */
class CandleAggregatorTest {

    private static Tick tick(String time, String price, long quantity, long dayVolume) {
        return new Tick("TCS", 7, new BigDecimal(price), Instant.parse(time).toEpochMilli(), quantity, dayVolume,
                new BigDecimal("100"), null, null, null);
    }

    @Test
    void groupsByMinuteAndTakesVolumeFromTheDayTotal() {
        // 04:30 UTC = 10:00 IST on a Wednesday
        List<LiveRow> rows = CandleAggregator.aggregate(List.of(
                tick("2026-11-25T04:30:01Z", "100", 10, 1000),
                tick("2026-11-25T04:30:30Z", "103", 5, 1040),    // trades in between are counted too
                tick("2026-11-25T04:30:59Z", "99", 1, 1041),
                tick("2026-11-25T04:31:00Z", "101", 9, 1050)));

        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).candle().open()).isEqualByComparingTo("100");
        assertThat(rows.get(0).candle().high()).isEqualByComparingTo("103");
        assertThat(rows.get(0).candle().low()).isEqualByComparingTo("99");
        assertThat(rows.get(0).candle().close()).isEqualByComparingTo("99");
        assertThat(rows.get(0).candle().volume()).isEqualTo(1041 - 990);
        assertThat(rows.get(1).candle().volume()).isEqualTo(9);
    }

    @Test
    void ignoresTradesOutsideTheSession() {
        assertThat(CandleAggregator.aggregate(List.of(
                tick("2026-11-25T03:40:00Z", "100", 1, 1),       // 09:10 IST, pre-open
                tick("2026-11-28T04:30:00Z", "100", 1, 1))))     // Saturday
                .isEmpty();
    }

    @Test
    void validatorRejectsBrokenData() {
        Instant now = Instant.parse("2026-11-25T05:00:00Z");
        assertThat(TickValidator.problemWith(update("101", now), now)).isNull();
        assertThat(TickValidator.problemWith(update("1010", now), now)).contains("too far");
        assertThat(TickValidator.problemWith(update("0", now), now)).isEqualTo("no price");
        assertThat(TickValidator.problemWith(update("101", now.plusSeconds(3600)), now)).contains("time");
    }

    private static FeedUpdate update(String price, Instant traded) {
        return new FeedUpdate("NSE_EQ|X", new BigDecimal(price), traded.toEpochMilli(), 1, 1,
                new BigDecimal("100"), null, null, null);
    }
}
