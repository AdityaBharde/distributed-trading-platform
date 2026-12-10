package com.trading.analytics_service.api;

import com.trading.analytics_service.TestcontainersConfiguration;
import com.trading.analytics_service.market.DailyBar;
import com.trading.analytics_service.market.MarketClient;
import com.trading.analytics_service.market.MarketInstrument;
import com.trading.analytics_service.market.StockHistory;
import com.trading.analytics_service.recalc.RecalculationService;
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

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The whole analytics path against a real Postgres: market data in (market-service replaced by a Mockito fake),
 * recalculation, then the HTTP API out.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class IndicatorApiTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired RecalculationService recalculation;
    @MockitoBean MarketClient market;
    @MockitoBean JwtDecoder jwtDecoder;

    /** 260 days of a steady rise: an uptrend with RSI at 100. */
    private static List<DailyBar> risingHistory() {
        List<DailyBar> bars = new ArrayList<>();
        for (int i = 0; i < 260; i++) {
            double close = 100 + i;
            bars.add(new DailyBar(LocalDate.of(2025, 1, 1).plusDays(i), close, close + 1, close - 1, close, 1000));
        }
        return bars;
    }

    @BeforeEach
    void setUp() {
        jdbc.sql("DELETE FROM daily_indicators").update();
        jdbc.sql("DELETE FROM signals").update();
        jdbc.sql("DELETE FROM instruments").update();
        when(jwtDecoder.decode("user")).thenReturn(token("USER"));
        when(jwtDecoder.decode("admin")).thenReturn(token("ADMIN"));
        when(market.instruments()).thenReturn(List.of(new MarketInstrument(7, "RELIANCE")));
        when(market.dailyHistories(anyList())).thenReturn(List.of(new StockHistory(7, "RELIANCE", risingHistory())));
    }

    private static Jwt token(String role) {
        return Jwt.withTokenValue(role).header("alg", "none").subject("someone").claim("role", role).build();
    }

    private ResultActions call(String url) throws Exception {
        return mvc.perform(get(url).header("Authorization", "Bearer user"));
    }

    @Test
    void recalculationStoresIndicatorsAndSignalsThatTheApiServes() throws Exception {
        RecalculationService.Result result = recalculation.run();

        assertThat(result.done()).isEqualTo(1);
        call("/indicators?symbol=RELIANCE&from=2025-01-01")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.points.length()").value(260))
                .andExpect(jsonPath("$.points[0].sma20").doesNotExist())      // warm-up: null, not 0
                .andExpect(jsonPath("$.points[259].sma200").exists())
                .andExpect(jsonPath("$.points[0].time").value(1735689600));   // 2025-01-01T00:00:00Z
        call("/signals?symbol=reliance")                                       // case does not matter
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.latest.rsi14").value(100.0))
                .andExpect(jsonPath("$.signals[?(@.code == 'TREND_UP')]").exists())
                .andExpect(jsonPath("$.signals[?(@.code == 'RSI_OVERBOUGHT')]").exists())
                .andExpect(jsonPath("$.disclaimer").value(IndicatorResponses.DISCLAIMER));
    }

    @Test
    void runningTwiceGivesTheSameRows() {
        recalculation.run();
        recalculation.run();

        assertThat(jdbc.sql("SELECT count(*) FROM daily_indicators").query(Long.class).single()).isEqualTo(260);
    }

    @Test
    void unknownStocksGetANoticeAndBadInputIsRefused() throws Exception {
        call("/indicators?symbol=NOPE").andExpect(status().isOk())
                .andExpect(jsonPath("$.notice").exists())
                .andExpect(jsonPath("$.points.length()").value(0));
        call("/signals?symbol=a;drop").andExpect(status().isBadRequest());
        mvc.perform(get("/indicators?symbol=RELIANCE")).andExpect(status().isUnauthorized());
    }

    @Test
    void onlyAdminsCanAskForARecalculation() throws Exception {
        mvc.perform(post("/admin/indicators/recalculate").header("Authorization", "Bearer user"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/admin/indicators/recalculate").header("Authorization", "Bearer admin"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.requestedAt").exists());
    }
}
