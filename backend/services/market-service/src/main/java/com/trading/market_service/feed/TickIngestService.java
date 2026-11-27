package com.trading.market_service.feed;

import com.trading.market_service.instrument.InstrumentRef;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** The only way into the pipeline: check the feed's update, drop repeats, publish it to Kafka. */
@Service
public class TickIngestService {

    private static final Logger log = LoggerFactory.getLogger(TickIngestService.class);

    private record Last(long tradeTime, long dayVolume) {
    }

    private final MarketDataAdapter adapter;
    private final SubscriptionManager subscriptions;
    private final KafkaTemplate<String, Object> kafka;
    private final Map<String, Last> last = new ConcurrentHashMap<>();
    private volatile Instant lastTickAt;

    public TickIngestService(MarketDataAdapter adapter, SubscriptionManager subscriptions,
                             KafkaTemplate<String, Object> kafka) {
        this.adapter = adapter;
        this.subscriptions = subscriptions;
        this.kafka = kafka;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void startFeed() {
        if (adapter.isConfigured()) {
            adapter.start(this::accept);
        }
    }

    public void accept(FeedUpdate update) {
        lastTickAt = Instant.now();   // the connection is alive even if this update is a repeat
        InstrumentRef instrument = subscriptions.instrumentFor(update.instrumentKey());
        if (instrument == null) {
            return;
        }
        String problem = TickValidator.problemWith(update, Instant.now());
        if (problem != null) {
            log.warn("Rejected tick for {}: {}", instrument.symbol(), problem);
            return;
        }
        // The feed also sends order-book changes; without a new trade there is nothing to record
        Last now = new Last(update.tradeTime(), update.dayVolume());
        if (now.equals(last.put(instrument.symbol(), now))) {
            return;
        }
        Tick tick = new Tick(instrument.symbol(), instrument.id(), update.price(), update.tradeTime(),
                update.quantity(), update.dayVolume(), update.previousClose(), update.dayOpen(), update.dayHigh(),
                update.dayLow());
        try {
            kafka.send(FeedConfig.TICKS_TOPIC, tick.symbol(), tick).whenComplete((result, error) -> {
                if (error != null) {
                    log.warn("Could not publish tick for {}: {}", tick.symbol(), error.getMessage());
                }
            });
        } catch (RuntimeException e) {
            log.warn("Could not publish tick for {}: {}", tick.symbol(), e.getMessage());
        }
    }

    public Instant lastTickAt() {
        return lastTickAt;
    }
}
