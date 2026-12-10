package com.trading.market_service.service;

import com.trading.market_service.candle.Candle;
import com.trading.market_service.candle.CandleRepository;
import com.trading.market_service.candle.CandleRepository.DailyRow;
import com.trading.market_service.exception.ImportFailedException;
import com.trading.market_service.exception.ImportInProgressException;
import com.trading.market_service.candle.MarketTime;
import com.trading.market_service.event.CandleEventPublisher;
import com.trading.market_service.instrument.InstrumentQueries;
import com.trading.market_service.instrument.InstrumentRef;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Loads daily candles from bhavcopy files, newest first so recent charts appear early. Each day is its own
 * transaction and is recorded, so the job can stop at any point and carry on later.
 * Weekends are skipped, which also skips the rare special weekend sessions.
 */
@Service
public class BhavcopyImportService {

    private static final Logger log = LoggerFactory.getLogger(BhavcopyImportService.class);
    private static final int MAX_FAILURES_IN_A_ROW = 3;   // stop instead of hammering a server that refuses us
    private static final LocalTime PUBLISHED_AFTER = LocalTime.of(18, 0);

    public record Result(int daysLoaded, int daysMissing, int rows) {
    }

    private final BhavcopyClient client;
    private final BhavcopyParser parser;
    private final CandleRepository candles;
    private final InstrumentQueries instruments;
    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;
    private final CandleEventPublisher events;
    private final long delayMillis;
    private final AtomicBoolean running = new AtomicBoolean();

    public BhavcopyImportService(BhavcopyClient client, BhavcopyParser parser, CandleRepository candles,
                                 InstrumentQueries instruments, JdbcClient jdbc, TransactionTemplate transaction,
                                 CandleEventPublisher events,
                                 @Value("${market.history.delay-ms}") long delayMillis) {
        this.client = client;
        this.parser = parser;
        this.candles = candles;
        this.instruments = instruments;
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.events = events;
        this.delayMillis = delayMillis;
    }

    public boolean isRunning() {
        return running.get();
    }

    /** Loads every weekday in the range that is not recorded yet. */
    public Result load(LocalDate from, LocalDate to) {
        if (!running.compareAndSet(false, true)) {
            throw new ImportInProgressException();
        }
        try {
            // Match by ISIN first; a split can change the ISIN, so fall back to the symbol
            Map<String, Long> byIsin = new HashMap<>();
            Map<String, Long> bySymbol = new HashMap<>();
            for (InstrumentRef ref : instruments.allRefs()) {
                byIsin.put(ref.isin(), ref.id());
                bySymbol.put(ref.symbol(), ref.id());
            }
            if (byIsin.isEmpty()) {
                log.warn("History import skipped: the instrument list is empty");
                return new Result(0, 0, 0);
            }
            Set<LocalDate> done = new HashSet<>(jdbc.sql(
                            "SELECT trade_date FROM bhavcopy_days WHERE trade_date BETWEEN ? AND ?")
                    .params(from, to).query(LocalDate.class).list());

            ZonedDateTime now = ZonedDateTime.now(MarketTime.IST);
            LocalDate newest = now.toLocalTime().isBefore(PUBLISHED_AFTER)
                    ? now.toLocalDate().minusDays(1) : now.toLocalDate();
            int loaded = 0;
            int missing = 0;
            int total = 0;
            int failures = 0;
            for (LocalDate date = to.isAfter(newest) ? newest : to; !date.isBefore(from); date = date.minusDays(1)) {
                if (done.contains(date) || date.getDayOfWeek() == DayOfWeek.SATURDAY
                        || date.getDayOfWeek() == DayOfWeek.SUNDAY) {
                    continue;
                }
                try {
                    Optional<String> csv = client.download(date);
                    if (csv.isPresent()) {
                        total += store(date, parser.parse(csv.get(), date), byIsin, bySymbol);
                        loaded++;
                    } else if (date.isBefore(now.toLocalDate().minusDays(5))) {
                        record(date, "MISSING", 0);   // old enough to be sure it was a holiday
                        missing++;
                    }
                    failures = 0;
                } catch (ImportFailedException e) {
                    log.warn("History import failed for {}: {}", date, e.getMessage());
                    if (++failures >= MAX_FAILURES_IN_A_ROW) {
                        log.error("History import stopped after {} failures in a row", failures);
                        break;
                    }
                }
                if (!pause()) {
                    break;
                }
            }
            Result result = new Result(loaded, missing, total);
            if (loaded + missing > 0) {
                log.info("History import done: {}", result);
            }
            return result;
        } finally {
            running.set(false);
        }
    }

    private int store(LocalDate date, List<BhavcopyParser.Row> rows, Map<String, Long> byIsin,
                      Map<String, Long> bySymbol) {
        List<DailyRow> matched = new ArrayList<>(rows.size());
        for (BhavcopyParser.Row row : rows) {
            Long id = byIsin.containsKey(row.isin()) ? byIsin.get(row.isin()) : bySymbol.get(row.symbol());
            if (id != null) {
                matched.add(new DailyRow(id, new Candle(date.atStartOfDay().toInstant(ZoneOffset.UTC),
                        row.open(), row.high(), row.low(), row.close(), row.volume())));
            }
        }
        transaction.executeWithoutResult(status -> {
            candles.upsertDaily(matched);
            record(date, "LOADED", matched.size());
        });
        // After the commit, never inside it: listeners must be able to read what the event announces
        events.dayLoaded(date, matched.size());
        return matched.size();
    }

    private void record(LocalDate date, String status, int rows) {
        jdbc.sql("""
                        INSERT INTO bhavcopy_days (trade_date, status, row_count) VALUES (?, ?, ?)
                        ON CONFLICT (trade_date) DO UPDATE SET status = EXCLUDED.status,
                            row_count = EXCLUDED.row_count, processed_at = now()
                        """)
                .params(date, status, rows)
                .update();
    }

    private boolean pause() {
        try {
            Thread.sleep(delayMillis);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
