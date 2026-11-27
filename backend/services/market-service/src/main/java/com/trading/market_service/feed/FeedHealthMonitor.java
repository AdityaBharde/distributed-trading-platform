package com.trading.market_service.feed;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/** Notices a feed that has gone quiet or disconnected, and says so to the log and to browsers. */
@Component
public class FeedHealthMonitor {

    private static final Logger log = LoggerFactory.getLogger(FeedHealthMonitor.class);
    private static final Duration RECONNECT_AFTER = Duration.ofSeconds(60);

    /** {@code stale}: the market is open and nothing has arrived for a while, so prices on screen may be old. */
    public record Status(boolean configured, boolean connected, boolean marketOpen, boolean stale, Instant lastTickAt,
                         int subscribed) {
    }

    private final MarketDataAdapter adapter;
    private final SubscriptionManager subscriptions;
    private final TickIngestService ingest;
    private final Duration staleAfter;
    private Instant disconnectedSince;
    private boolean warned;

    public FeedHealthMonitor(MarketDataAdapter adapter, SubscriptionManager subscriptions, TickIngestService ingest,
                             @Value("${market.feed.stale-after-seconds}") long staleAfterSeconds) {
        this.adapter = adapter;
        this.subscriptions = subscriptions;
        this.ingest = ingest;
        this.staleAfter = Duration.ofSeconds(staleAfterSeconds);
    }

    public Status status() {
        Instant now = Instant.now();
        boolean open = MarketHours.isOpen(now);
        Instant lastTick = ingest.lastTickAt();
        int subscribed = subscriptions.subscribedCount();
        boolean stale = adapter.isConfigured() && open && subscribed > 0
                && (lastTick == null || lastTick.isBefore(now.minus(staleAfter)));
        return new Status(adapter.isConfigured(), adapter.isConnected(), open, stale, lastTick, subscribed);
    }

    @Scheduled(initialDelay = 30_000, fixedDelay = 15_000)
    public void check() {
        if (!adapter.isConfigured()) {
            return;
        }
        Status status = status();
        if (status.stale() && !warned) {
            log.warn("Market data is stale: last tick at {}", status.lastTickAt());
        }
        warned = status.stale();

        // The SDK retries a limited number of times; after that we start over
        if (status.connected()) {
            disconnectedSince = null;
        } else if (disconnectedSince == null) {
            disconnectedSince = Instant.now();
        } else if (disconnectedSince.isBefore(Instant.now().minus(RECONNECT_AFTER))) {
            log.warn("Feed still disconnected, reconnecting");
            disconnectedSince = Instant.now();
            adapter.reconnect();
        }
    }
}
