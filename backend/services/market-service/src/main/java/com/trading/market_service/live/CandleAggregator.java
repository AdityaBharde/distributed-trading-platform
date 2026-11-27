package com.trading.market_service.live;

import com.trading.market_service.candle.Candle;
import com.trading.market_service.candle.CandleRepository.LiveRow;
import com.trading.market_service.feed.MarketHours;
import com.trading.market_service.feed.Tick;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Turns a batch of ticks (in order per stock) into one partial candle per stock and minute. Pure. */
public final class CandleAggregator {

    private record Minute(long instrumentId, Instant start) {
    }

    private CandleAggregator() {
    }

    public static List<LiveRow> aggregate(List<Tick> ticks) {
        Map<Minute, LiveRow> rows = new LinkedHashMap<>();
        for (Tick tick : ticks) {
            Instant traded = Instant.ofEpochMilli(tick.tradeTime());
            if (!MarketHours.isOpen(traded)) {
                continue;   // pre-open and snapshots received after hours do not make candles
            }
            Instant start = traded.truncatedTo(ChronoUnit.MINUTES);
            // Volume traded before this trade, and including it
            long from = Math.max(0, tick.dayVolume() - tick.quantity());
            rows.merge(new Minute(tick.instrumentId(), start),
                    new LiveRow(tick.instrumentId(), new Candle(start, tick.price(), tick.price(), tick.price(),
                            tick.price(), tick.dayVolume() - from), from, tick.dayVolume()),
                    CandleAggregator::combine);
        }
        return new ArrayList<>(rows.values());
    }

    private static LiveRow combine(LiveRow first, LiveRow next) {
        Candle a = first.candle();
        Candle b = next.candle();
        long from = Math.min(first.volumeFrom(), next.volumeFrom());
        long to = Math.max(first.volumeTo(), next.volumeTo());
        return new LiveRow(first.instrumentId(), new Candle(a.time(), a.open(), a.high().max(b.high()),
                a.low().min(b.low()), b.close(), to - from), from, to);
    }
}
