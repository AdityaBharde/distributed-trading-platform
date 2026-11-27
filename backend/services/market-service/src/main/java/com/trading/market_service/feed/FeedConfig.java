package com.trading.market_service.feed;

import org.apache.kafka.clients.admin.NewTopic;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
@EnableScheduling
public class FeedConfig {

    public static final String TICKS_TOPIC = "market.ticks.v1";

    @Bean
    MarketDataAdapter marketDataAdapter(@Value("${market.upstox.access-token}") String token) {
        if (token.isBlank()) {
            LoggerFactory.getLogger(FeedConfig.class).warn("No UPSTOX_ACCESS_TOKEN: live prices are unavailable");
            return new DisabledMarketDataAdapter();
        }
        return new UpstoxMarketDataAdapter(token.strip());
    }

    /** Keyed by symbol, so one stock's ticks stay in order. Ticks are only useful briefly. */
    @Bean
    NewTopic ticksTopic() {
        return TopicBuilder.name(TICKS_TOPIC).partitions(3).replicas(1)
                .config("retention.ms", String.valueOf(6 * 60 * 60 * 1000))
                .build();
    }

    /** If the database or Redis is down, keep retrying instead of skipping ticks. */
    @Bean
    CommonErrorHandler kafkaErrorHandler() {
        return new DefaultErrorHandler(new FixedBackOff(2000, FixedBackOff.UNLIMITED_ATTEMPTS));
    }
}
