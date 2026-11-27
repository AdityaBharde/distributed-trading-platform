package com.trading.market_service.candle;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;

@Repository
public class CorporateActionRepository {

    private final JdbcClient jdbc;

    public CorporateActionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<CorporateAction> forInstrument(long instrumentId) {
        return jdbc.sql("""
                        SELECT id, ex_date, type, shares_before, shares_after FROM corporate_actions
                        WHERE instrument_id = :id ORDER BY ex_date
                        """)
                .param("id", instrumentId)
                .query(CorporateAction.class)
                .list();
    }

    public CorporateAction add(long instrumentId, LocalDate exDate, String type, int before, int after) {
        return jdbc.sql("""
                        INSERT INTO corporate_actions (instrument_id, ex_date, type, shares_before, shares_after)
                        VALUES (:instrument, :exDate, :type, :before, :after)
                        RETURNING id, ex_date, type, shares_before, shares_after
                        """)
                .param("instrument", instrumentId)
                .param("exDate", exDate)
                .param("type", type)
                .param("before", before)
                .param("after", after)
                .query(CorporateAction.class)
                .single();
    }

    public boolean delete(long id) {
        return jdbc.sql("DELETE FROM corporate_actions WHERE id = :id").param("id", id).update() > 0;
    }
}
