package com.trading.market_service.live;

import com.trading.market_service.candle.CandleRepository;
import com.trading.market_service.feed.FeedConfig;
import com.trading.market_service.feed.Tick;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Stores ticks: one-minute candles in Timescale, latest quote in Redis. The offset is committed only after both
 * writes, so after a crash the batch is read again; both writes are safe to repeat.
 */
@Component
public class TickStoreConsumer {

    private final CandleRepository candles;
    private final QuoteCache quotes;

    public TickStoreConsumer(CandleRepository candles, QuoteCache quotes) {
        this.candles = candles;
        this.quotes = quotes;
    }

    @KafkaListener(id = "market-store", topics = FeedConfig.TICKS_TOPIC, groupId = "market-store")
    public void onTicks(List<Tick> batch) {
        // A message that could not be read arrives as null and is skipped
        List<Tick> ticks = batch.stream().filter(Objects::nonNull).toList();
        candles.mergeLiveMinutes(CandleAggregator.aggregate(ticks));

        Map<String, Tick> latest = new LinkedHashMap<>();
        ticks.forEach(tick -> latest.put(tick.symbol(), tick));
        latest.values().forEach(quotes::save);
    }
}
