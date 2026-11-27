package com.trading.market_service.service;

import com.trading.market_service.candle.Candle;
import com.trading.market_service.candle.CandleRepository;
import com.trading.market_service.exception.ImportFailedException;
import com.trading.market_service.feed.MarketHours;
import com.trading.market_service.instrument.InstrumentRef;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Fetches minute history only for stocks somebody actually opens, then keeps it. A repeat request within
 * five minutes is served from the database.
 */
@Service
public class IntradayHistoryService {

    private static final Logger log = LoggerFactory.getLogger(IntradayHistoryService.class);
    private static final Duration FRESH_FOR = Duration.ofMinutes(5);
    private static final int CHUNK_DAYS = 28;

    private record Loaded(LocalDate loadedUntil, OffsetDateTime loadedAt) {
    }

    private final UpstoxHistoryClient upstox;
    private final CandleRepository candles;
    private final JdbcClient jdbc;
    private final int months;
    private final Map<Long, Object> locks = new ConcurrentHashMap<>();

    public IntradayHistoryService(UpstoxHistoryClient upstox, CandleRepository candles, JdbcClient jdbc,
                                  @Value("${market.upstox.intraday-months}") int months) {
        this.upstox = upstox;
        this.candles = candles;
        this.jdbc = jdbc;
        this.months = months;
    }

    /** Brings the stock up to date if possible. Returns a message for the user when it could not. */
    public Optional<String> ensureLoaded(InstrumentRef instrument) {
        if (!upstox.isConfigured()) {
            return Optional.of("No Upstox token is configured, so only candles collected live are shown.");
        }
        // Two requests for the same stock must not download it twice
        synchronized (locks.computeIfAbsent(instrument.id(), id -> new Object())) {
            try {
                load(instrument);
                return Optional.empty();
            } catch (ImportFailedException e) {
                log.warn("Intraday history for {} failed", instrument.symbol(), e);
                return Optional.of("Intraday history could not be fetched from Upstox. Showing stored candles.");
            }
        }
    }

    private void load(InstrumentRef instrument) {
        Optional<Loaded> previous = jdbc
                .sql("SELECT loaded_until, loaded_at FROM intraday_loads WHERE instrument_id = ?")
                .param(instrument.id())
                .query((rs, i) -> new Loaded(rs.getObject("loaded_until", LocalDate.class),
                        rs.getObject("loaded_at", OffsetDateTime.class)))
                .optional();
        if (previous.isPresent() && previous.get().loadedAt().toInstant().isAfter(Instant.now().minus(FRESH_FOR))) {
            return;
        }
        LocalDate today = LocalDate.now(MarketHours.IST);
        LocalDate oldest = today.minusMonths(months);
        // Start again from the last loaded day: it may have been fetched while the market was still open
        LocalDate from = previous.map(Loaded::loadedUntil).filter(d -> d.isAfter(oldest)).orElse(oldest);

        List<Candle> fetched = new ArrayList<>();
        for (LocalDate start = from; start.isBefore(today); start = start.plusDays(CHUNK_DAYS)) {
            LocalDate end = start.plusDays(CHUNK_DAYS - 1);
            fetched.addAll(upstox.history(instrument.upstoxKey(), start,
                    end.isBefore(today) ? end : today.minusDays(1)));
        }
        fetched.addAll(upstox.today(instrument.upstoxKey()));
        candles.upsertHistoricalMinutes(instrument.id(), fetched);

        if (!fetched.isEmpty()) {
            try {
                candles.refreshAggregates(from.minusDays(1).atStartOfDay(MarketHours.IST).toInstant(),
                        today.plusDays(1).atStartOfDay(MarketHours.IST).toInstant());
            } catch (DataAccessException e) {
                // Not recorded as loaded below, so the next request fetches and refreshes the range again
                throw new ImportFailedException("Could not refresh candle aggregates", e);
            }
        }
        jdbc.sql("""
                        INSERT INTO intraday_loads (instrument_id, loaded_until, loaded_at) VALUES (?, ?, now())
                        ON CONFLICT (instrument_id) DO UPDATE SET
                            loaded_until = EXCLUDED.loaded_until, loaded_at = EXCLUDED.loaded_at
                        """)
                .params(instrument.id(), today)
                .update();
    }
}
