package com.trading.market_service.ws;

import com.trading.market_service.feed.FeedConfig;
import com.trading.market_service.feed.Tick;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;

/**
 * Feeds the WebSocket. Every instance of the service needs ALL ticks (its own browsers may watch any stock),
 * so each uses its own consumer group, and starts at the newest message: old prices are of no use to a screen.
 */
@Component
public class TickBroadcastConsumer {

    private final MarketSocketHandler sockets;

    public TickBroadcastConsumer(MarketSocketHandler sockets) {
        this.sockets = sockets;
    }

    @KafkaListener(id = "market-broadcast", topics = FeedConfig.TICKS_TOPIC,
            groupId = "market-ws-${random.uuid}", properties = "auto.offset.reset=latest")
    public void onTicks(List<Tick> batch) {
        batch.stream().filter(Objects::nonNull).forEach(sockets::offer);
    }
}
