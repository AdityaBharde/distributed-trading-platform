package com.trading.analytics_service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Checks the Flyway migration on a real Postgres. @Transactional rolls each test's rows back. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class DailyIndicatorsSchemaTest {

    @Autowired JdbcClient jdbc;

    @Test
    void indicatorsStartEmptyBecauseWarmUpDaysHaveNoValue() {
        jdbc.sql("INSERT INTO daily_indicators (instrument_id, trade_date) VALUES (1, DATE '2026-01-05')").update();

        Double sma200 = jdbc.sql("SELECT sma_200 FROM daily_indicators WHERE instrument_id = 1")
                .query(Double.class).single();

        assertThat(sma200).isNull();   // unknown is not zero
    }

    @Test
    void oneRowPerStockPerDay() {
        jdbc.sql("INSERT INTO daily_indicators (instrument_id, trade_date) VALUES (1, DATE '2026-01-05')").update();

        assertThatThrownBy(() -> jdbc.sql(
                "INSERT INTO daily_indicators (instrument_id, trade_date) VALUES (1, DATE '2026-01-05')").update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void impossibleRsiIsRefused() {
        assertThatThrownBy(() -> jdbc.sql(
                "INSERT INTO daily_indicators (instrument_id, trade_date, rsi_14) VALUES (1, DATE '2026-01-05', 120)")
                .update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
