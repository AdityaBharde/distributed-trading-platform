package com.trading.analytics_service.recalc;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Listens for market-service's "candles updated" notifications. It only RECORDS that a run is wanted; the scheduler
 * does the work later. So handling a message is one tiny UPDATE, and:
 * <ul>
 *   <li>duplicates are harmless (Kafka delivers at least once): asking twice = asking once ("idempotent consumer");</li>
 *   <li>order does not matter: every run recalculates everything from market-service's current data;</li>
 *   <li>the consumer never falls behind, because it never does slow work.</li>
 * </ul>
 * The message body is not even parsed: any notification means "something changed". We log it for debugging.
 * groupId: all analytics-service instances share one group, so each message is handled by one of them.
 */
@Component
public class CandleEventListener {

    private static final Logger log = LoggerFactory.getLogger(CandleEventListener.class);

    private final RecalculationService recalculation;

    public CandleEventListener(RecalculationService recalculation) {
        this.recalculation = recalculation;
    }

    @KafkaListener(topics = "market.candles-updated.v1", groupId = "analytics-service",
            autoStartup = "${analytics.events.enabled:true}")
    public void onCandlesUpdated(String message) {
        log.debug("Candles updated: {}", message);
        // If the database is down this throws; Spring Kafka retries the message, then logs and skips it.
        // The nightly run repairs anything missed.
        recalculation.request();
    }
}
