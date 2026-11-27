package com.trading.market_service.feed;

import java.util.Set;
import java.util.function.Consumer;

/** A live price source. Adding another broker means writing another one of these. */
public interface MarketDataAdapter {

    /** False when there are no credentials: nothing will ever arrive. */
    boolean isConfigured();

    boolean isConnected();

    /** Connects and delivers updates to the listener until the application stops. */
    void start(Consumer<FeedUpdate> listener);

    /** May be called before the connection is open; the adapter remembers the keys. */
    void subscribe(Set<String> instrumentKeys);

    void unsubscribe(Set<String> instrumentKeys);

    /** Drops the connection and opens a new one with the same subscriptions. */
    void reconnect();
}
