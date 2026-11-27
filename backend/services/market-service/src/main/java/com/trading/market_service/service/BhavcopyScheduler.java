package com.trading.market_service.service;

import com.trading.market_service.exception.ImportInProgressException;
import com.trading.market_service.candle.MarketTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

/**
 * Hourly: load whatever is missing in the last N years. One job covers the first backfill, days the laptop was
 * off and today's file once it appears. When nothing is missing it does two queries and stops.
 */
@Component
@EnableScheduling
@ConditionalOnProperty(name = "market.history.enabled", havingValue = "true", matchIfMissing = true)
public class BhavcopyScheduler {

    private static final Logger log = LoggerFactory.getLogger(BhavcopyScheduler.class);

    private final BhavcopyImportService history;
    private final int years;

    public BhavcopyScheduler(BhavcopyImportService history, @Value("${market.history.years}") int years) {
        this.history = history;
        this.years = years;
    }

    // Starts a minute after startup so the instrument import (needed to match rows) can finish first
    @Scheduled(initialDelay = 60_000, fixedDelay = 3_600_000)
    public void catchUp() {
        LocalDate today = LocalDate.now(MarketTime.IST);
        try {
            history.load(today.minusYears(years), today);
        } catch (ImportInProgressException e) {
            log.debug("History import already running");
        } catch (RuntimeException e) {
            log.error("History import failed", e);
        }
    }
}
