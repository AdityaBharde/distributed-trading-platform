package com.trading.market_service.feed;

import com.upstox.ApiClient;
import com.upstox.feeder.MarketDataStreamerV3;
import com.upstox.feeder.MarketUpdateV3;
import com.upstox.feeder.constants.Mode;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Upstox Market Data Feed V3 through the official SDK. FULL mode is used because it carries the day's total
 * volume and open/high/low, which candle volume and the day range need.
 */
public class UpstoxMarketDataAdapter implements MarketDataAdapter {

    private static final Logger log = LoggerFactory.getLogger(UpstoxMarketDataAdapter.class);

    private final String accessToken;
    private final Set<String> wanted = ConcurrentHashMap.newKeySet();
    private volatile boolean connected;
    private volatile MarketDataStreamerV3 streamer;
    private Consumer<FeedUpdate> listener;

    public UpstoxMarketDataAdapter(String accessToken) {
        this.accessToken = accessToken;
    }

    @Override
    public boolean isConfigured() {
        return true;
    }

    @Override
    public boolean isConnected() {
        return connected;
    }

    @Override
    public synchronized void start(Consumer<FeedUpdate> listener) {
        this.listener = listener;
        connect();
    }

    private void connect() {
        try {
            ApiClient client = new ApiClient();
            client.setAccessToken(accessToken);
            MarketDataStreamerV3 next = new MarketDataStreamerV3(client);
            next.setOnOpenListener(() -> {
                connected = true;
                log.info("Upstox feed connected");
                send(next, wanted, true);
            });
            next.setOnCloseListener((code, reason) -> {
                connected = false;
                log.warn("Upstox feed closed: {} {}", code, reason);
            });
            next.setOnErrorListener(error -> log.warn("Upstox feed error: {}", error.getMessage()));
            next.setOnAutoReconnectStoppedListener(message -> log.warn("Upstox stopped reconnecting: {}", message));
            next.setOnMarketUpdateListener(this::onUpdate);
            next.autoReconnect(true, 5, 20);
            streamer = next;
            next.connect();
        } catch (RuntimeException e) {
            log.warn("Could not start the Upstox feed: {}", e.getMessage());
        }
    }

    @Override
    public synchronized void reconnect() {
        disconnect();
        connect();
    }

    @PreDestroy
    public synchronized void disconnect() {
        if (streamer != null) {
            try {
                streamer.disconnect();
            } catch (RuntimeException e) {
                log.debug("Disconnect failed", e);
            }
        }
        connected = false;
    }

    @Override
    public void subscribe(Set<String> instrumentKeys) {
        wanted.addAll(instrumentKeys);
        send(streamer, instrumentKeys, true);
    }

    @Override
    public void unsubscribe(Set<String> instrumentKeys) {
        wanted.removeAll(instrumentKeys);
        send(streamer, instrumentKeys, false);
    }

    private void send(MarketDataStreamerV3 target, Set<String> keys, boolean subscribe) {
        if (target == null || !connected || keys.isEmpty()) {
            return;   // everything in "wanted" is sent when the connection opens
        }
        try {
            if (subscribe) {
                target.subscribe(new HashSet<>(keys), Mode.FULL);
            } else {
                target.unsubscribe(new HashSet<>(keys));
            }
        } catch (Exception e) {
            log.warn("Upstox {} failed: {}", subscribe ? "subscribe" : "unsubscribe", e.getMessage());
        }
    }

    private void onUpdate(MarketUpdateV3 update) {
        if (update == null || update.getFeeds() == null) {
            return;   // market status messages carry no prices
        }
        for (Map.Entry<String, MarketUpdateV3.Feed> entry : update.getFeeds().entrySet()) {
            try {
                FeedUpdate mapped = map(entry.getKey(), entry.getValue());
                if (mapped != null) {
                    listener.accept(mapped);
                }
            } catch (RuntimeException e) {
                log.warn("Bad update for {}", entry.getKey(), e);
            }
        }
    }

    static FeedUpdate map(String instrumentKey, MarketUpdateV3.Feed feed) {
        if (feed.getFullFeed() == null || feed.getFullFeed().getMarketFF() == null) {
            return null;
        }
        MarketUpdateV3.MarketFullFeed full = feed.getFullFeed().getMarketFF();
        MarketUpdateV3.LTPC last = full.getLtpc();
        if (last == null) {
            return null;
        }
        MarketUpdateV3.OHLC day = full.getMarketOHLC() == null || full.getMarketOHLC().getOhlc() == null ? null
                : full.getMarketOHLC().getOhlc().stream()
                        .filter(o -> "1d".equals(o.getInterval())).findFirst().orElse(null);
        return new FeedUpdate(instrumentKey, price(last.getLtp()), last.getLtt(), last.getLtq(), full.getVtt(),
                price(last.getCp()),
                day == null ? null : price(day.getOpen()),
                day == null ? null : price(day.getHigh()),
                day == null ? null : price(day.getLow()));
    }

    /** The feed's doubles become exact decimals; zero means "not given". */
    private static BigDecimal price(double value) {
        return value > 0 ? BigDecimal.valueOf(value) : null;
    }
}
