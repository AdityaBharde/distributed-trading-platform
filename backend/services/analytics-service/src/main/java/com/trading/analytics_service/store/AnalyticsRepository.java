package com.trading.analytics_service.store;

import com.trading.analytics_service.indicator.IndicatorRow;
import com.trading.analytics_service.market.MarketInstrument;
import com.trading.analytics_service.signal.Signal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/** All SQL of analytics-service. Plain SQL (no JPA), like market-service. */
@Repository
public class AnalyticsRepository {

    private static final int BATCH = 1000;

    private static final RowMapper<IndicatorRow> ROW = (rs, i) -> new IndicatorRow(
            rs.getObject("trade_date", LocalDate.class),
            num(rs, "sma_20"), num(rs, "sma_50"), num(rs, "sma_200"),
            num(rs, "ema_12"), num(rs, "ema_26"),
            num(rs, "rsi_14"),
            num(rs, "macd"), num(rs, "macd_signal"), num(rs, "macd_histogram"),
            num(rs, "bb_upper"), num(rs, "bb_middle"), num(rs, "bb_lower"),
            num(rs, "atr_14"),
            num(rs, "rel_volume_20"));

    private static final String COLUMNS = """
            trade_date, sma_20, sma_50, sma_200, ema_12, ema_26, rsi_14, macd, macd_signal, macd_histogram,
            bb_upper, bb_middle, bb_lower, atr_14, rel_volume_20""";

    private final JdbcTemplate jdbc;
    private final JdbcClient sql;

    public AnalyticsRepository(JdbcTemplate jdbc, JdbcClient sql) {
        this.jdbc = jdbc;
        this.sql = sql;
    }

    // ---- writes (recalculation job) ----

    /**
     * Refreshes the local id -> symbol copy. A symbol that moved to a new id (a re-listing) is removed from its old
     * id first, because symbol is UNIQUE.
     */
    @Transactional
    public void saveInstruments(List<MarketInstrument> instruments) {
        jdbc.batchUpdate("DELETE FROM instruments WHERE symbol = ? AND id <> ?", instruments, BATCH, (ps, m) -> {
            ps.setString(1, m.symbol());
            ps.setLong(2, m.id());
        });
        jdbc.batchUpdate("""
                INSERT INTO instruments (id, symbol) VALUES (?, ?)
                ON CONFLICT (id) DO UPDATE SET symbol = EXCLUDED.symbol, updated_at = now()
                """, instruments, BATCH, (ps, m) -> {
            ps.setLong(1, m.id());
            ps.setString(2, m.symbol());
        });
    }

    /**
     * Replaces one stock's indicators and signals in ONE transaction: readers see the old set or the new set, never
     * half of each (Postgres MVCC keeps the old rows visible to others until COMMIT).
     * Delete-then-insert also removes days that no longer exist upstream. The cost is dead rows for autovacuum.
     */
    @Transactional
    public void replaceStock(long instrumentId, List<IndicatorRow> rows, List<Signal> signals) {
        jdbc.update("DELETE FROM daily_indicators WHERE instrument_id = ?", instrumentId);
        jdbc.batchUpdate("INSERT INTO daily_indicators (instrument_id, " + COLUMNS + ") "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                rows, BATCH, (ps, r) -> {
                    ps.setLong(1, instrumentId);
                    ps.setObject(2, r.date());
                    set(ps, 3, r.sma20());
                    set(ps, 4, r.sma50());
                    set(ps, 5, r.sma200());
                    set(ps, 6, r.ema12());
                    set(ps, 7, r.ema26());
                    set(ps, 8, r.rsi14());
                    set(ps, 9, r.macd());
                    set(ps, 10, r.macdSignal());
                    set(ps, 11, r.macdHistogram());
                    set(ps, 12, r.bbUpper());
                    set(ps, 13, r.bbMiddle());
                    set(ps, 14, r.bbLower());
                    set(ps, 15, r.atr14());
                    set(ps, 16, r.relVolume20());
                });
        jdbc.update("DELETE FROM signals WHERE instrument_id = ?", instrumentId);
        jdbc.batchUpdate("""
                INSERT INTO signals (instrument_id, code, trade_date, direction, title, explanation)
                VALUES (?, ?, ?, ?, ?, ?)
                """, signals, BATCH, (ps, s) -> {
            ps.setLong(1, instrumentId);
            ps.setString(2, s.code());
            ps.setObject(3, s.date());
            ps.setString(4, s.direction().name());
            ps.setString(5, s.title());
            ps.setString(6, s.explanation());
        });
    }

    // ---- reads (API) ----

    public Optional<Long> instrumentId(String symbol) {
        return sql.sql("SELECT id FROM instruments WHERE symbol = ?").param(symbol).query(Long.class).optional();
    }

    public List<IndicatorRow> indicators(long instrumentId, LocalDate from) {
        return jdbc.query("SELECT " + COLUMNS + " FROM daily_indicators WHERE instrument_id = ? AND trade_date >= ? "
                + "ORDER BY trade_date", ROW, instrumentId, from);
    }

    public Optional<IndicatorRow> latest(long instrumentId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM daily_indicators WHERE instrument_id = ? "
                + "ORDER BY trade_date DESC LIMIT 1", ROW, instrumentId).stream().findFirst();
    }

    public List<Signal> signals(long instrumentId) {
        return jdbc.query("""
                        SELECT code, trade_date, direction, title, explanation FROM signals
                        WHERE instrument_id = ? ORDER BY code
                        """,
                (rs, i) -> new Signal(rs.getString("code"), rs.getObject("trade_date", LocalDate.class),
                        Signal.Direction.valueOf(rs.getString("direction")), rs.getString("title"),
                        rs.getString("explanation")),
                instrumentId);
    }

    public boolean hasAnyIndicators() {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM daily_indicators)", Boolean.class));
    }

    // ---- recalculation state (one row, id = 1). Times come from the database clock, one clock for everyone. ----

    public record RunState(Instant requestedAt, Instant startedAt, Instant finishedAt, int stocksDone,
                           int stocksFailed, String lastError) {
    }

    public void requestRun() {
        jdbc.update("UPDATE recalculation_state SET requested_at = now() WHERE id = 1");
    }

    /**
     * True when a run was requested after the last one started, and nothing new arrived for {@code quietSeconds}.
     * During the 5-year backfill an event arrives every second or so; waiting for quiet turns hundreds of events
     * into one run ("debouncing").
     */
    public boolean runIsDue(int quietSeconds) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT requested_at IS NOT NULL
                   AND (started_at IS NULL OR requested_at > started_at)
                   AND requested_at < now() - make_interval(secs => ?)
                FROM recalculation_state WHERE id = 1
                """, Boolean.class, quietSeconds));
    }

    public void markStarted() {
        jdbc.update("""
                UPDATE recalculation_state SET started_at = now(), finished_at = NULL, stocks_done = 0,
                    stocks_failed = 0, last_error = NULL
                WHERE id = 1
                """);
    }

    public void markProgress(int done, int failed) {
        jdbc.update("UPDATE recalculation_state SET stocks_done = ?, stocks_failed = ? WHERE id = 1", done, failed);
    }

    public void markFinished(int done, int failed, String error) {
        jdbc.update("""
                UPDATE recalculation_state SET finished_at = now(), stocks_done = ?, stocks_failed = ?, last_error = ?
                WHERE id = 1
                """, done, failed, error);
    }

    public RunState state() {
        return jdbc.queryForObject("SELECT * FROM recalculation_state WHERE id = 1", (rs, i) -> new RunState(
                instant(rs, "requested_at"), instant(rs, "started_at"), instant(rs, "finished_at"),
                rs.getInt("stocks_done"), rs.getInt("stocks_failed"), rs.getString("last_error")));
    }

    // ---- helpers ----

    private static void set(PreparedStatement ps, int index, Double value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.DOUBLE);   // NULL, never 0: "not enough history yet"
        } else {
            ps.setDouble(index, value);
        }
    }

    private static Double num(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;   // getDouble turns NULL into 0.0; wasNull tells the difference
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
