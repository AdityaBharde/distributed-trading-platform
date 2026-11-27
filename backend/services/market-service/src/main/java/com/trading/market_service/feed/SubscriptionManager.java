package com.trading.market_service.feed;

import com.trading.market_service.instrument.InstrumentQueries;
import com.trading.market_service.instrument.InstrumentRef;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Decides which stocks the feed is asked for: everything a user is looking at, then the NIFTY 500, never more
 * than the broker allows. Viewed stocks come first so the limit never hides what is on screen.
 */
@Component
public class SubscriptionManager {

    private static final Logger log = LoggerFactory.getLogger(SubscriptionManager.class);

    private static final class Viewed {
        private final InstrumentRef instrument;
        private int viewers;

        private Viewed(InstrumentRef instrument) {
            this.instrument = instrument;
        }
    }

    private final MarketDataAdapter adapter;
    private final InstrumentQueries instruments;
    private final boolean includeNifty500;
    private final int maxInstruments;

    private final Map<String, Viewed> viewed = new LinkedHashMap<>();   // by instrument key
    private final Map<String, InstrumentRef> subscribed = new ConcurrentHashMap<>();
    private List<InstrumentRef> universe = List.of();

    public SubscriptionManager(MarketDataAdapter adapter, InstrumentQueries instruments,
                               @Value("${market.feed.subscribe-nifty500}") boolean includeNifty500,
                               @Value("${market.feed.max-instruments}") int maxInstruments) {
        this.adapter = adapter;
        this.instruments = instruments;
        this.includeNifty500 = includeNifty500;
        this.maxInstruments = maxInstruments;
    }

    /** Index membership changes with the daily instrument import. */
    @Scheduled(initialDelay = 5_000, fixedDelay = 600_000)
    public synchronized void refreshUniverse() {
        if (adapter.isConfigured() && includeNifty500) {
            universe = instruments.nifty500Refs();
            sync();
        }
    }

    /** A user started looking at a stock. Every call must be matched by one {@link #release}. */
    public synchronized void view(InstrumentRef instrument) {
        viewed.computeIfAbsent(instrument.upstoxKey(), key -> new Viewed(instrument)).viewers++;
        sync();
    }

    public synchronized void release(InstrumentRef instrument) {
        Viewed entry = viewed.get(instrument.upstoxKey());
        if (entry != null && --entry.viewers <= 0) {
            viewed.remove(instrument.upstoxKey());
            sync();
        }
    }

    /** Which stock a feed update belongs to; null if it is not (or no longer) subscribed. */
    public InstrumentRef instrumentFor(String instrumentKey) {
        return subscribed.get(instrumentKey);
    }

    public int subscribedCount() {
        return subscribed.size();
    }

    private void sync() {
        if (!adapter.isConfigured()) {
            return;
        }
        Map<String, InstrumentRef> desired = new LinkedHashMap<>();
        viewed.forEach((key, entry) -> add(desired, entry.instrument));
        universe.forEach(instrument -> add(desired, instrument));

        Map<String, InstrumentRef> added = new HashMap<>(desired);
        added.keySet().removeAll(subscribed.keySet());
        Set<String> removed = new java.util.HashSet<>(subscribed.keySet());
        removed.removeAll(desired.keySet());

        subscribed.keySet().removeAll(removed);
        subscribed.putAll(desired);
        if (!removed.isEmpty()) {
            adapter.unsubscribe(removed);
        }
        if (!added.isEmpty()) {
            adapter.subscribe(added.keySet());
            log.debug("Subscribed {} more instruments, {} in total", added.size(), subscribed.size());
        }
    }

    private void add(Map<String, InstrumentRef> desired, InstrumentRef instrument) {
        if (desired.size() < maxInstruments) {
            desired.putIfAbsent(instrument.upstoxKey(), instrument);
        }
    }
}
