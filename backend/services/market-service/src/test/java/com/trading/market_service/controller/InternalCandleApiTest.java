package com.trading.market_service.controller;

import com.trading.market_service.TestcontainersConfiguration;
import com.trading.market_service.candle.Candle;
import com.trading.market_service.candle.CandleRepository;
import com.trading.market_service.candle.CandleRepository.DailyRow;
import com.trading.market_service.candle.CorporateActionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The service-to-service API: shared-secret access only, adjusted history, batch limit. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class InternalCandleApiTest {

    private static final String SECRET = "test-internal-token";   // src/test/resources/config/application.properties

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired CandleRepository candles;
    @Autowired CorporateActionRepository actions;
    @MockitoBean JwtDecoder jwtDecoder;

    private long id;

    @BeforeEach
    void stock() {
        when(jwtDecoder.decode("admin")).thenReturn(Jwt.withTokenValue("admin").header("alg", "none")
                .subject("someone").claim("role", "ADMIN").build());
        jdbc.sql("DELETE FROM corporate_actions").update();
        jdbc.sql("DELETE FROM instruments").update();
        id = jdbc.sql("""
                        INSERT INTO instruments (exchange, isin, symbol, name, series)
                        VALUES ('NSE', 'INE002A01018', 'RELIANCE', 'Reliance Industries Limited', 'EQ') RETURNING id
                        """)
                .query(Long.class).single();
    }

    private static Candle day(String date, String price, long volume) {
        BigDecimal p = new BigDecimal(price);
        return new Candle(LocalDate.parse(date).atStartOfDay().toInstant(ZoneOffset.UTC), p, p, p, p, volume);
    }

    private ResultActions internal(String url) throws Exception {
        return mvc.perform(get(url).header("X-Internal-Token", SECRET));
    }

    @Test
    void onlyTheSharedSecretOpensInternalEndpoints() throws Exception {
        mvc.perform(get("/internal/instruments")).andExpect(status().isUnauthorized());
        mvc.perform(get("/internal/instruments").header("X-Internal-Token", "wrong"))
                .andExpect(status().isUnauthorized());
        // Even an ADMIN user's token is not a service identity
        mvc.perform(get("/internal/instruments").header("Authorization", "Bearer admin"))
                .andExpect(status().isUnauthorized());
        internal("/internal/instruments").andExpect(status().isOk());
    }

    @Test
    void historyIsAdjustedAndListsOnlyStocksWithCandles() throws Exception {
        candles.upsertDaily(List.of(new DailyRow(id, day("2024-05-31", "1000", 10)),
                new DailyRow(id, day("2024-06-03", "200", 50))));
        actions.add(id, LocalDate.parse("2024-06-03"), "SPLIT", 1, 5);

        internal("/internal/instruments")
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].symbol").value("RELIANCE"));
        internal("/internal/candles/daily?ids=" + id + ",999999")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))   // the unknown id is left out
                .andExpect(jsonPath("$[0].candles[0].date").value("2024-05-31"))
                .andExpect(jsonPath("$[0].candles[0].close").value(200.0))   // 1000 before a 1:5 split
                .andExpect(jsonPath("$[0].candles[0].volume").value(50));
    }

    @Test
    void batchesAreLimited() throws Exception {
        String tooMany = String.join(",", java.util.stream.LongStream.rangeClosed(1, 51).mapToObj(Long::toString)
                .toList());
        internal("/internal/candles/daily?ids=" + tooMany).andExpect(status().isBadRequest());
    }
}
