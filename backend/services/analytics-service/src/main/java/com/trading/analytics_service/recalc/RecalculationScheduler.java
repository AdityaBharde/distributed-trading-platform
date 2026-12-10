package com.trading.analytics_service.recalc;

import com.trading.analytics_service.store.AnalyticsRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Three ways a run gets requested, one place that starts it:
 * <ol>
 *   <li>Kafka events (CandleEventListener), the normal path;</li>
 *   <li>startup, when there are no indicators yet or the last run never finished (the service crashed mid-run);</li>
 *   <li>nightly, as a safety net for any missed event ("reconciliation": events for speed, a periodic full check for
 *       correctness).</li>
 * </ol>
 * Every minute, {@link #runIfDue()} starts a run if one is wanted and requests have been quiet for a while.
 */
@Component
@EnableScheduling
@ConditionalOnProperty(name = "analytics.recalc.enabled", havingValue = "true", matchIfMissing = true)
public class RecalculationScheduler {

    private static final Logger log = LoggerFactory.getLogger(RecalculationScheduler.class);

    private final RecalculationService recalculation;
    private final AnalyticsRepository store;
    private final int quietSeconds;

    public RecalculationScheduler(RecalculationService recalculation, AnalyticsRepository store,
                                  @Value("${analytics.recalc.quiet-seconds:120}") int quietSeconds) {
        this.recalculation = recalculation;
        this.store = store;
        this.quietSeconds = quietSeconds;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        AnalyticsRepository.RunState state = store.state();
        boolean crashed = state.startedAt() != null && state.finishedAt() == null;
        if (!store.hasAnyIndicators() || crashed) {
            log.info("Requesting an indicator run at startup ({})", crashed ? "last run did not finish" : "no indicators yet");
            recalculation.request();
        }
    }

    @Scheduled(initialDelayString = "${analytics.recalc.check-ms:60000}", fixedDelayString = "${analytics.recalc.check-ms:60000}")
    public void runIfDue() {
        try {
            if (!recalculation.isRunning() && store.runIsDue(quietSeconds)) {
                recalculation.run();
            }
        } catch (RuntimeException e) {
            log.error("Indicator scheduler failed", e);   // never let an exception kill the scheduled task
        }
    }

    /** 21:30 India time, after the day's bhavcopy is normally published and imported. */
    @Scheduled(cron = "${analytics.recalc.nightly-cron:0 30 21 * * *}", zone = "Asia/Kolkata")
    public void nightly() {
        recalculation.request();
    }
}
