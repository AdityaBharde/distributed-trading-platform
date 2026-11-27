package com.trading.market_service.candle;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;

/** Pure calculations on daily candles: corporate-action adjustment and weekly roll-up. */
public final class PriceAdjuster {

    private PriceAdjuster() {
    }

    /**
     * Rescales candles from before each ex-date so a split or bonus does not look like a crash. Several actions
     * multiply together. The stored data stays raw, so a wrong entry is fixed by deleting it.
     */
    public static List<Candle> adjust(List<Candle> daily, List<CorporateAction> actions) {
        if (actions.isEmpty()) {
            return daily;
        }
        return daily.stream().map(candle -> {
            LocalDate date = LocalDate.ofInstant(candle.time(), ZoneOffset.UTC);
            BigDecimal factor = BigDecimal.ONE;
            for (CorporateAction action : actions) {
                if (date.isBefore(action.exDate())) {
                    factor = factor.multiply(action.priceFactor(), MathContext.DECIMAL64);
                }
            }
            if (factor.compareTo(BigDecimal.ONE) == 0) {
                return candle;
            }
            long volume = BigDecimal.valueOf(candle.volume()).divide(factor, 0, RoundingMode.HALF_UP).longValue();
            return new Candle(candle.time(), scale(candle.open(), factor), scale(candle.high(), factor),
                    scale(candle.low(), factor), scale(candle.close(), factor), volume);
        }).toList();
    }

    private static BigDecimal scale(BigDecimal price, BigDecimal factor) {
        return price.multiply(factor).setScale(2, RoundingMode.HALF_UP);
    }

    /** Daily candles (in date order) into weekly ones, each dated on its Monday. */
    public static List<Candle> weekly(List<Candle> daily) {
        List<Candle> weeks = new ArrayList<>();
        for (Candle day : daily) {
            var monday = LocalDate.ofInstant(day.time(), ZoneOffset.UTC)
                    .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                    .atStartOfDay().toInstant(ZoneOffset.UTC);
            Candle last = weeks.isEmpty() ? null : weeks.get(weeks.size() - 1);
            if (last == null || !last.time().equals(monday)) {
                weeks.add(new Candle(monday, day.open(), day.high(), day.low(), day.close(), day.volume()));
            } else {
                weeks.set(weeks.size() - 1, new Candle(monday, last.open(), last.high().max(day.high()),
                        last.low().min(day.low()), day.close(), last.volume() + day.volume()));
            }
        }
        return weeks;
    }
}
