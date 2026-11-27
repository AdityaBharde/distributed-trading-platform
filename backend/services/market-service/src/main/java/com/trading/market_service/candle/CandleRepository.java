package com.trading.market_service.candle;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

/** SQL for price history. */
@Repository
public class CandleRepository {

    /** One stock's day, from a bhavcopy file. */
    public record DailyRow(long instrumentId, Candle candle) {
    }

    /** One minute of one stock built from live ticks (see the V2 migration for volume_from/to). */
    public record LiveRow(long instrumentId, Candle candle, long volumeFrom, long volumeTo) {
    }

    private static final RowMapper<Candle> DAILY = (rs, i) -> new Candle(
            rs.getObject("trade_date", LocalDate.class).atStartOfDay().toInstant(ZoneOffset.UTC),
            rs.getBigDecimal("open"), rs.getBigDecimal("high"), rs.getBigDecimal("low"), rs.getBigDecimal("close"),
            rs.getLong("volume"));

    private static final RowMapper<Candle> INTRADAY = (rs, i) -> new Candle(
            rs.getObject("time", OffsetDateTime.class).toInstant(),
            rs.getBigDecimal("open"), rs.getBigDecimal("high"), rs.getBigDecimal("low"), rs.getBigDecimal("close"),
            rs.getLong("volume"));

    private static final int REFRESH_ATTEMPTS = 6;

    private final JdbcTemplate jdbc;

    public CandleRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void upsertDaily(List<DailyRow> rows) {
        jdbc.batchUpdate("""
                INSERT INTO candles_1d (instrument_id, trade_date, open, high, low, close, volume)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (instrument_id, trade_date) DO UPDATE SET
                    open = EXCLUDED.open, high = EXCLUDED.high, low = EXCLUDED.low,
                    close = EXCLUDED.close, volume = EXCLUDED.volume
                """, rows, 500, (ps, row) -> {
            Candle c = row.candle();
            ps.setLong(1, row.instrumentId());
            ps.setObject(2, LocalDate.ofInstant(c.time(), ZoneOffset.UTC));
            ps.setBigDecimal(3, c.open());
            ps.setBigDecimal(4, c.high());
            ps.setBigDecimal(5, c.low());
            ps.setBigDecimal(6, c.close());
            ps.setLong(7, c.volume());
        });
    }

    /** Minute candles from the broker's history. They are authoritative and replace what was built live. */
    public void upsertHistoricalMinutes(long instrumentId, List<Candle> candles) {
        jdbc.batchUpdate("""
                INSERT INTO candles_1m (instrument_id, ts, open, high, low, close, volume)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (instrument_id, ts) DO UPDATE SET
                    open = EXCLUDED.open, high = EXCLUDED.high, low = EXCLUDED.low,
                    close = EXCLUDED.close, volume = EXCLUDED.volume, volume_from = NULL, volume_to = NULL
                """, candles, 1000, (ps, c) -> {
            ps.setLong(1, instrumentId);
            ps.setObject(2, c.time().atOffset(ZoneOffset.UTC));
            ps.setBigDecimal(3, c.open());
            ps.setBigDecimal(4, c.high());
            ps.setBigDecimal(5, c.low());
            ps.setBigDecimal(6, c.close());
            ps.setLong(7, c.volume());
        });
    }

    /**
     * Merges live data into the minute's candle: the first open stays, high/low widen, close moves.
     * Idempotent, so a redelivered Kafka batch changes nothing. LEAST/GREATEST ignore NULLs.
     */
    public void mergeLiveMinutes(List<LiveRow> rows) {
        jdbc.batchUpdate("""
                INSERT INTO candles_1m AS c (instrument_id, ts, open, high, low, close, volume, volume_from, volume_to)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (instrument_id, ts) DO UPDATE SET
                    high = GREATEST(c.high, EXCLUDED.high),
                    low = LEAST(c.low, EXCLUDED.low),
                    close = EXCLUDED.close,
                    volume_from = LEAST(c.volume_from, EXCLUDED.volume_from),
                    volume_to = GREATEST(c.volume_to, EXCLUDED.volume_to),
                    volume = GREATEST(c.volume, GREATEST(c.volume_to, EXCLUDED.volume_to)
                                                - LEAST(c.volume_from, EXCLUDED.volume_from))
                """, rows, 500, (ps, row) -> {
            Candle c = row.candle();
            ps.setLong(1, row.instrumentId());
            ps.setObject(2, c.time().atOffset(ZoneOffset.UTC));
            ps.setBigDecimal(3, c.open());
            ps.setBigDecimal(4, c.high());
            ps.setBigDecimal(5, c.low());
            ps.setBigDecimal(6, c.close());
            ps.setLong(7, c.volume());
            ps.setLong(8, row.volumeFrom());
            ps.setLong(9, row.volumeTo());
        });
    }

    public List<Candle> daily(long instrumentId, LocalDate from, LocalDate to) {
        return jdbc.query("""
                SELECT trade_date, open, high, low, close, volume FROM candles_1d
                WHERE instrument_id = ? AND trade_date BETWEEN ? AND ?
                ORDER BY trade_date
                """, DAILY, instrumentId, from, to);
    }

    /** Table and column names come from the enum, never from the request. */
    public List<Candle> intraday(long instrumentId, Timeframe timeframe, Instant from, Instant to) {
        String sql = """
                SELECT %2$s AS time, open, high, low, close, volume FROM %1$s
                WHERE instrument_id = ? AND %2$s >= ? AND %2$s < ?
                ORDER BY %2$s
                """.formatted(timeframe.table(), timeframe.timeColumn());
        return jdbc.query(sql, INTRADAY, instrumentId,
                from.atOffset(ZoneOffset.UTC), to.atOffset(ZoneOffset.UTC));
    }

    /**
     * Materialises older minutes that were just backfilled; without this they stay invisible in 5m/15m/1h.
     * Timescale refuses a refresh while another one (usually its background policy) is running, so we wait and
     * try again. Synchronized so that our own requests do not collide. Must not run inside a transaction.
     */
    public synchronized void refreshAggregates(Instant from, Instant to) {
        for (String view : List.of("candles_5m", "candles_15m", "candles_1h")) {
            refresh(view, from, to);
        }
    }

    private void refresh(String view, Instant from, Instant to) {
        for (int attempt = 1; ; attempt++) {
            try {
                jdbc.update("CALL refresh_continuous_aggregate('" + view + "', ?::timestamptz, ?::timestamptz)",
                        from.atOffset(ZoneOffset.UTC).toString(), to.atOffset(ZoneOffset.UTC).toString());
                return;
            } catch (DataAccessException e) {
                if (attempt == REFRESH_ATTEMPTS) {
                    throw e;
                }
                try {
                    Thread.sleep(500L * attempt);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }
}
