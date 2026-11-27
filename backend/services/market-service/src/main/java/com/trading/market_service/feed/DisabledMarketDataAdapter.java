package com.trading.market_service.feed;

import java.util.Set;
import java.util.function.Consumer;

/** Used without a broker token. Live prices are reported as unavailable; nothing is made up. */
public class DisabledMarketDataAdapter implements MarketDataAdapter {

    @Override
    public boolean isConfigured() {
        return false;
    }

    @Override
    public boolean isConnected() {
        return false;
    }

    @Override
    public void start(Consumer<FeedUpdate> listener) {
    }

    @Override
    public void subscribe(Set<String> instrumentKeys) {
    }

    @Override
    public void unsubscribe(Set<String> instrumentKeys) {
    }

    @Override
    public void reconnect() {
    }
}
