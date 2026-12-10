package com.trading.analytics_service.market;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Calls market-service's internal API. This class is the only place that knows market-service's URLs and JSON;
 * the rest of analytics-service sees plain Java records (an "anti-corruption layer" in small).
 * <p>
 * Every call has timeouts. Without them, one hung connection would freeze the recalculation job forever.
 */
@Component
public class MarketClient {

    private static final Logger log = LoggerFactory.getLogger(MarketClient.class);
    private static final String TOKEN_HEADER = "X-Internal-Token";   // must match market-service's InternalTokenFilter

    private final RestClient http;

    public MarketClient(RestClient.Builder builder,
                        @Value("${analytics.market.url}") String baseUrl,
                        @Value("${analytics.market.internal-token:}") String token) {
        if (token.isBlank()) {
            log.error("INTERNAL_API_TOKEN is not set: market-service will refuse every call (401)");
        }
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(Duration.ofSeconds(60));   // a batch of 50 stocks is a few MB; allow time for it
        this.http = builder
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .defaultHeader(TOKEN_HEADER, token)
                .build();
    }

    /** Every stock that has daily history. */
    public List<MarketInstrument> instruments() {
        List<MarketInstrument> body = http.get().uri("/internal/instruments")
                .retrieve()
                .body(new ParameterizedTypeReference<>() {
                });
        return body == null ? List.of() : body;
    }

    /** Full adjusted history of up to 50 stocks. Throws on any HTTP error or timeout. */
    public List<StockHistory> dailyHistories(List<Long> ids) {
        String joined = ids.stream().map(String::valueOf).collect(Collectors.joining(","));
        List<StockHistory> body = http.get().uri(uri -> uri.path("/internal/candles/daily").queryParam("ids", joined).build())
                .retrieve()
                .body(new ParameterizedTypeReference<>() {
                });
        return body == null ? List.of() : body;
    }
}
