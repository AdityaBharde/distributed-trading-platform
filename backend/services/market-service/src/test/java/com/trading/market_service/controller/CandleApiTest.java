package com.trading.market_service.controller;

import com.trading.market_service.TestcontainersConfiguration;
import com.trading.market_service.candle.Candle;
import com.trading.market_service.candle.CandleRepository;
import com.trading.market_service.candle.CandleRepository.DailyRow;
import com.trading.market_service.candle.CandleRepository.LiveRow;
import com.trading.market_service.service.BhavcopyClient;
import com.trading.market_service.service.BhavcopyImportService;
import com.trading.market_service.service.BhavcopyImportService.Result;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Candles, aggregates, adjustment and the history import against a real TimescaleDB. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CandleApiTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired CandleRepository candles;
    @Autowired BhavcopyImportService history;
    @MockitoBean BhavcopyClient files;
    @MockitoBean JwtDecoder jwtDecoder;

    private long id;

    @BeforeEach
    void stock() {
        when(jwtDecoder.decode("user")).thenReturn(token("USER"));
        when(jwtDecoder.decode("admin")).thenReturn(token("ADMIN"));
        jdbc.sql("DELETE FROM instruments").update();
        jdbc.sql("DELETE FROM bhavcopy_days").update();
        // Ids keep growing, so candles left by an earlier test never belong to this stock
        id = jdbc.sql("""
                        INSERT INTO instruments (exchange, isin, symbol, name, series)
                        VALUES ('NSE', 'INE242C01024', 'ANANTRAJ', 'Anant Raj Limited', 'EQ') RETURNING id
                        """)
                .query(Long.class).single();
    }

    private static Jwt token(String role) {
        return Jwt.withTokenValue(role).header("alg", "none").subject("someone").claim("role", role).build();
    }

    private ResultActions call(String url) throws Exception {
        return mvc.perform(get(url).header("Authorization", "Bearer user"));
    }

    private static Candle bar(Instant time, String open, String high, String low, String close, long volume) {
        return new Candle(time, new BigDecimal(open), new BigDecimal(high), new BigDecimal(low),
                new BigDecimal(close), volume);
    }

    private static Candle day(String date, String price, long volume) {
        return bar(LocalDate.parse(date).atStartOfDay().toInstant(ZoneOffset.UTC), price, price, price, price, volume);
    }

    @Test
    void intradayTimeframesRollUpAndHoursStartAtTheOpen() throws Exception {
        // 03:45 UTC = 09:15 IST
        candles.upsertHistoricalMinutes(id, List.of(
                bar(Instant.parse("2026-11-25T03:45:00Z"), "10", "12", "9", "11", 100),
                bar(Instant.parse("2026-11-25T03:46:00Z"), "11", "15", "11", "14", 200),
                bar(Instant.parse("2026-11-25T04:44:00Z"), "14", "14", "8", "13", 300),
                bar(Instant.parse("2026-11-25T04:45:00Z"), "13", "13", "13", "13", 400)));
        candles.refreshAggregates(Instant.parse("2026-11-24T00:00:00Z"), Instant.parse("2026-11-27T00:00:00Z"));

        String range = "&from=2026-11-25&to=2026-11-25";
        call("/candles?symbol=ANANTRAJ&tf=1m" + range)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.candles.length()").value(4))
                .andExpect(jsonPath("$.notice").exists());   // no Upstox token in tests
        call("/candles?symbol=ANANTRAJ&tf=5m" + range)
                .andExpect(jsonPath("$.candles.length()").value(3))
                .andExpect(jsonPath("$.candles[0].open").value(10.0))
                .andExpect(jsonPath("$.candles[0].high").value(15.0))
                .andExpect(jsonPath("$.candles[0].close").value(14.0))
                .andExpect(jsonPath("$.candles[0].volume").value(300));
        call("/candles?symbol=ANANTRAJ&tf=1h" + range)
                .andExpect(jsonPath("$.candles.length()").value(2))
                .andExpect(jsonPath("$.candles[0].time").value(Instant.parse("2026-11-25T03:45:00Z").getEpochSecond()))
                .andExpect(jsonPath("$.candles[0].low").value(8.0))
                .andExpect(jsonPath("$.candles[0].volume").value(600));
    }

    @Test
    void replayingLiveTicksDoesNotDoubleTheVolume() {
        Instant minute = Instant.parse("2026-11-25T04:00:00Z");
        LiveRow first = new LiveRow(id, bar(minute, "10", "11", "10", "11", 50), 1000, 1050);
        LiveRow later = new LiveRow(id, bar(minute, "11", "12", "9", "12", 20), 1050, 1070);

        candles.mergeLiveMinutes(List.of(first));
        candles.mergeLiveMinutes(List.of(later));
        candles.mergeLiveMinutes(List.of(first));
        candles.mergeLiveMinutes(List.of(later));

        assertThat(jdbc.sql("SELECT open || '/' || high || '/' || low || '/' || close || '/' || volume "
                        + "FROM candles_1m WHERE instrument_id = ?")
                .param(id).query(String.class).single())
                .isEqualTo("10.0000/12.0000/9.0000/12.0000/70");
    }

    @Test
    void corporateActionsAdjustDailyHistoryAndNeedAnAdmin() throws Exception {
        candles.upsertDaily(List.of(new DailyRow(id, day("2024-05-31", "1000", 10)),
                new DailyRow(id, day("2024-06-03", "200", 50))));
        String split = """
                {"symbol":"ANANTRAJ","exDate":"2024-06-03","type":"SPLIT","sharesBefore":1,"sharesAfter":5}
                """;

        mvc.perform(post("/admin/corporate-actions").header("Authorization", "Bearer user")
                .contentType(MediaType.APPLICATION_JSON).content(split)).andExpect(status().isForbidden());
        mvc.perform(post("/admin/corporate-actions").header("Authorization", "Bearer admin")
                .contentType(MediaType.APPLICATION_JSON).content(split)).andExpect(status().isCreated());
        mvc.perform(post("/admin/corporate-actions").header("Authorization", "Bearer admin")
                .contentType(MediaType.APPLICATION_JSON).content(split)).andExpect(status().isConflict());

        call("/candles?symbol=ANANTRAJ&tf=1d&from=2024-05-01&to=2024-06-30")
                .andExpect(jsonPath("$.adjusted").value(true))
                .andExpect(jsonPath("$.candles[0].close").value(200.0))
                .andExpect(jsonPath("$.candles[0].volume").value(50));
        call("/candles/summary?symbol=ANANTRAJ")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.historyHigh").value(200.0))
                .andExpect(jsonPath("$.historyFrom").value("2024-05-31"));
    }

    @Test
    void badRequestsAreRefused() throws Exception {
        mvc.perform(get("/candles?symbol=ANANTRAJ")).andExpect(status().isUnauthorized());
        call("/candles?symbol=NOPE").andExpect(status().isNotFound());
        call("/candles?symbol=ANANTRAJ&tf=2m").andExpect(status().isBadRequest());
        call("/candles?symbol=ANANTRAJ&tf=1m&from=2020-01-01&to=2026-01-01").andExpect(status().isBadRequest());
    }

    @Test
    void historyImportStoresDaysRemembersHolidaysAndDoesNotDownloadTwice() {
        when(files.download(LocalDate.of(2024, 1, 2))).thenReturn(Optional.of("""
                TradDt,ISIN,TckrSymb,SctySrs,OpnPric,HghPric,LwPric,ClsPric,TtlTradgVol
                2024-01-02,INE242C01024,ANANTRAJ,EQ,303.20,309.00,300.30,304.45,2179168
                2024-01-02,INE000000000,UNKNOWN,EQ,1,1,1,1,1
                """));
        when(files.download(LocalDate.of(2024, 1, 1))).thenReturn(Optional.empty());

        assertThat(history.load(LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 2)))
                .isEqualTo(new Result(1, 1, 1));
        assertThat(history.load(LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 2)))
                .isEqualTo(new Result(0, 0, 0));
        assertThat(candles.daily(id, LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 31))).hasSize(1);
    }
}
