package com.trading.market_service.live;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.trading.market_service.TestcontainersConfiguration;
import com.trading.market_service.feed.FeedUpdate;
import com.trading.market_service.feed.MarketDataAdapter;
import com.trading.market_service.feed.SubscriptionManager;
import com.trading.market_service.feed.TickIngestService;
import com.trading.market_service.ws.TicketService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.ConfluentKafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.when;

/**
 * The whole F4 path with real Kafka, Redis and TimescaleDB: a browser socket subscribes, the broker adapter
 * (faked) delivers a trade, and it arrives on the socket, in Redis and in the one-minute candle.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.kafka.listener.auto-startup=true",
        "spring.kafka.admin.auto-create=true"})
@Import({TestcontainersConfiguration.class, LivePipelineTest.Containers.class})
class LivePipelineTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class Containers {

        @Bean
        @ServiceConnection
        ConfluentKafkaContainer kafka() {
            return new ConfluentKafkaContainer(DockerImageName.parse("confluentinc/cp-kafka:7.5.0"));
        }

        @Bean
        @ServiceConnection(name = "redis")
        GenericContainer<?> redis() {
            return new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);
        }
    }

    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    @Autowired TickIngestService ingest;
    @Autowired SubscriptionManager subscriptions;
    @Autowired TicketService tickets;
    @Autowired QuoteCache quotes;
    @Autowired KafkaListenerEndpointRegistry listeners;
    @Autowired ObjectMapper json;
    @MockitoBean MarketDataAdapter adapter;
    @MockitoBean JwtDecoder jwtDecoder;

    private final BlockingQueue<String> received = new LinkedBlockingQueue<>();

    private WebSocketSession connect(String ticket) throws Exception {
        return new StandardWebSocketClient().execute(new TextWebSocketHandler() {
            @Override
            protected void handleTextMessage(WebSocketSession session, TextMessage message) {
                received.add(message.getPayload());
            }
        }, "ws://localhost:" + port + "/ws/market?ticket=" + ticket).get(10, TimeUnit.SECONDS);
    }

    private JsonNode next(String type) throws Exception {
        while (true) {
            String message = received.poll(20, TimeUnit.SECONDS);
            assertThat(message).as("a %s message", type).isNotNull();
            JsonNode node = json.readTree(message);
            if (node.path("type").asText().equals(type)) {
                return node;
            }
        }
    }

    @Test
    void aTradeReachesTheBrowserRedisAndTheCandle() throws Exception {
        when(adapter.isConfigured()).thenReturn(true);
        jdbc.sql("DELETE FROM instruments").update();
        long id = jdbc.sql("""
                        INSERT INTO instruments (exchange, isin, symbol, name, series)
                        VALUES ('NSE', 'INE467B01029', 'TCS', 'Tata Consultancy Services', 'EQ') RETURNING id
                        """)
                .query(Long.class).single();
        // The broadcast listener starts at the newest message, so it must be ready before we publish
        MessageListenerContainer broadcast = listeners.getListenerContainer("market-broadcast");
        await().atMost(Duration.ofSeconds(30)).until(() -> broadcast.getAssignedPartitions() != null
                && broadcast.getAssignedPartitions().size() == 3);

        String ticket = tickets.issue("someone");
        WebSocketSession session = connect(ticket);
        assertThatThrownBy(() -> connect(ticket)).hasMessageContaining("401");   // a ticket works once

        assertThat(next("status").path("configured").asBoolean()).isTrue();
        session.sendMessage(new TextMessage("{\"action\":\"subscribe\",\"symbols\":[\"TCS\"]}"));
        await().until(() -> subscriptions.instrumentFor("NSE_EQ|INE467B01029") != null);

        long traded = Instant.parse("2026-11-25T04:30:05Z").toEpochMilli();   // 10:00 IST
        ingest.accept(new FeedUpdate("NSE_EQ|INE467B01029", new BigDecimal("3500.5"), traded, 10, 1000,
                new BigDecimal("3480"), new BigDecimal("3490"), new BigDecimal("3510"), new BigDecimal("3470")));

        JsonNode quote = next("quotes").path("quotes").get(0);
        assertThat(quote.path("symbol").asText()).isEqualTo("TCS");
        assertThat(quote.path("price").decimalValue()).isEqualByComparingTo("3500.5");
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            assertThat(quotes.get("TCS")).isPresent();
            assertThat(jdbc.sql("SELECT volume FROM candles_1m WHERE instrument_id = ?")
                    .param(id).query(Long.class).list()).containsExactly(10L);
        });

        session.close();
        await().until(() -> subscriptions.instrumentFor("NSE_EQ|INE467B01029") == null);
    }
}
