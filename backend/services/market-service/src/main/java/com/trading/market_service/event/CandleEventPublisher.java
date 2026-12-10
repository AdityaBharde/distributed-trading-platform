package com.trading.market_service.event;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Publishes {@link CandlesUpdatedEvent} as JSON text. Called only AFTER the database transaction committed, so a
 * listener never hears about data it cannot read yet.
 * <p>
 * Publishing never fails the caller: the candles are already saved, and a lost notification is repaired by
 * analytics-service's nightly full recalculation. (The stronger fix, a "transactional outbox" table, is noted as a
 * tradeoff in the change log.)
 */
@Component
public class CandleEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(CandleEventPublisher.class);

    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper json;
    private final boolean enabled;

    public CandleEventPublisher(KafkaTemplate<String, String> kafka, ObjectMapper json,
                                @Value("${market.events.enabled:true}") boolean enabled) {
        this.kafka = kafka;
        this.json = json;
        this.enabled = enabled;
    }

    public void dayLoaded(LocalDate tradeDate, int rowCount) {
        publish(new CandlesUpdatedEvent(CandlesUpdatedEvent.Type.DAY_LOADED, tradeDate, rowCount, Instant.now()));
    }

    public void adjustmentsChanged(LocalDate exDate) {
        publish(new CandlesUpdatedEvent(CandlesUpdatedEvent.Type.ADJUSTMENTS_CHANGED, exDate, 0, Instant.now()));
    }

    private void publish(CandlesUpdatedEvent event) {
        if (!enabled) {
            return;
        }
        try {
            // The key decides the partition. One constant key = one partition = strict order, which is what we want.
            kafka.send(CandlesUpdatedEvent.TOPIC, "candles", json.writeValueAsString(event))
                    .whenComplete((result, failure) -> {
                        if (failure != null) {
                            log.warn("Could not publish {}: {}", event, failure.getMessage());
                        }
                    });
        } catch (JsonProcessingException | RuntimeException e) {
            // send() itself throws if the broker cannot be reached within max.block.ms
            log.warn("Could not publish {}: {}", event, e.getMessage());
        }
    }
}
