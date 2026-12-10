package com.trading.market_service.event;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.TopicConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

import java.time.Duration;

/**
 * Creates the topic deliberately instead of relying on the broker's auto-creation, so its settings are written in
 * code and reviewed like code. Spring's KafkaAdmin creates it at startup if it is missing (and leaves it alone if it
 * exists). If Kafka is down at startup, the service still starts; the topic is created by the first send instead.
 */
@Configuration
public class KafkaTopicConfig {

    @Bean
    NewTopic candlesUpdatedTopic() {
        return TopicBuilder.name(CandlesUpdatedEvent.TOPIC)
                // One partition keeps every event in order. Plenty: a few hundred small messages a day at most.
                .partitions(1)
                // One broker in this project. In production: 3, so one broker can die without losing messages.
                .replicas(1)
                // Notifications are useless after a week (a missed one is covered by the nightly safety-net run)
                .config(TopicConfig.RETENTION_MS_CONFIG, String.valueOf(Duration.ofDays(7).toMillis()))
                .build();
    }
}
