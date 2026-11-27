package com.trading.market_service.candle;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

/** SQL for price history. */
@Repository
public class CandleRepository {

    /** One stock's day, from a bhavcopy file. */
    public record DailyRow(long instrumentId, Candle candle) {
    }

    private static final RowMapper<Candle> DAILY = (rs, i) -> new Candle(
            rs.getObject("trade_date", LocalDate.class).atStartOfDay().toInstant(ZoneOffset.UTC),
            rs.getBigDecimal("open"), rs.getBigDecimal("high"), rs.getBigDecimal("low"), rs.getBigDecimal("close"),
            rs.getLong("volume"));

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

    public List<Candle> daily(long instrumentId, LocalDate from, LocalDate to) {
        return jdbc.query("""
                SELECT trade_date, open, high, low, close, volume FROM candles_1d
                WHERE instrument_id = ? AND trade_date BETWEEN ? AND ?
                ORDER BY trade_date
                """, DAILY, instrumentId, from, to);
    }
}
