package com.trading.market_service.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.trading.market_service.candle.Candle;
import com.trading.market_service.exception.ImportFailedException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/** One-minute candles from Upstox's V3 history API. */
@Component
public class UpstoxHistoryClient {

    private final RestClient http;
    private final boolean configured;

    public UpstoxHistoryClient(RestClient.Builder builder,
                               @Value("${market.upstox.base-url}") String baseUrl,
                               @Value("${market.upstox.access-token}") String token) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(20));
        this.configured = !token.isBlank();
        this.http = builder.requestFactory(factory)
                .baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token.strip())
                .defaultHeader(HttpHeaders.ACCEPT, "application/json")
                .build();
    }

    public boolean isConfigured() {
        return configured;
    }

    /** Past days. Upstox allows about one month of minute data per request. */
    public List<Candle> history(String instrumentKey, LocalDate from, LocalDate to) {
        return fetch("/v3/historical-candle/{key}/minutes/1/{to}/{from}", instrumentKey, to, from);
    }

    /** Today so far (the history endpoint does not include the current day). */
    public List<Candle> today(String instrumentKey) {
        return fetch("/v3/historical-candle/intraday/{key}/minutes/1", instrumentKey);
    }

    private List<Candle> fetch(String path, Object... variables) {
        try {
            return parse(http.get().uri(path, variables).retrieve().body(JsonNode.class));
        } catch (RestClientException e) {
            throw new ImportFailedException("Upstox history request failed", e);
        }
    }

    /** Rows are [timestamp, open, high, low, close, volume, openInterest], newest first. */
    static List<Candle> parse(JsonNode body) {
        if (body == null || !body.path("data").path("candles").isArray()) {
            throw new ImportFailedException("Unexpected Upstox history response");
        }
        List<Candle> candles = new ArrayList<>();
        for (JsonNode row : body.path("data").path("candles")) {
            candles.add(new Candle(OffsetDateTime.parse(row.get(0).asText()).toInstant(),
                    row.get(1).decimalValue(), row.get(2).decimalValue(), row.get(3).decimalValue(),
                    row.get(4).decimalValue(), row.get(5).asLong()));
        }
        return candles;
    }
}
