package com.trading.market_service.ws;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.trading.market_service.feed.FeedHealthMonitor;
import com.trading.market_service.feed.SubscriptionManager;
import com.trading.market_service.feed.Tick;
import com.trading.market_service.instrument.InstrumentQueries;
import com.trading.market_service.instrument.InstrumentRef;
import com.trading.market_service.live.QuoteCache;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Browser protocol. Client sends {"action":"subscribe"|"unsubscribe","symbols":["TCS"]}.
 * Server sends {"type":"quotes","quotes":[...]} at most every flush interval per symbol, and
 * {"type":"status",...} every 10 seconds, which doubles as the heartbeat.
 */
@Component
public class MarketSocketHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(MarketSocketHandler.class);
    private static final int MAX_SYMBOLS_PER_CLIENT = 50;
    private static final int SEND_TIME_LIMIT_MILLIS = 5_000;
    private static final int SEND_BUFFER_BYTES = 256 * 1024;   // a client slower than this is disconnected

    /** Not a record: it is used as a map key, so equality must be identity, not the changing symbol set. */
    private static final class Client {
        private final WebSocketSession session;
        private final Map<String, InstrumentRef> symbols = new ConcurrentHashMap<>();

        private Client(WebSocketSession session) {
            this.session = session;
        }
    }

    private final ObjectMapper json;
    private final InstrumentQueries instruments;
    private final SubscriptionManager subscriptions;
    private final QuoteCache quotes;
    private final FeedHealthMonitor health;

    private final Map<String, Client> clients = new ConcurrentHashMap<>();           // by session id
    private final Map<String, Map<String, Client>> watchers = new ConcurrentHashMap<>();   // symbol -> clients
    private final Map<String, Tick> pending = new ConcurrentHashMap<>();             // latest unsent per symbol
    private final ExecutorService senders = Executors.newFixedThreadPool(8);

    public MarketSocketHandler(ObjectMapper json, InstrumentQueries instruments, SubscriptionManager subscriptions,
                               QuoteCache quotes, FeedHealthMonitor health) {
        this.json = json;
        this.instruments = instruments;
        this.subscriptions = subscriptions;
        this.quotes = quotes;
        this.health = health;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        // The decorator makes sending from several threads safe
        Client client = new Client(
                new ConcurrentWebSocketSessionDecorator(session, SEND_TIME_LIMIT_MILLIS, SEND_BUFFER_BYTES));
        clients.put(session.getId(), client);
        send(client, statusMessage());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws IOException {
        Client client = clients.get(session.getId());
        if (client == null) {
            return;
        }
        JsonNode request;
        try {
            request = json.readTree(message.getPayload());
        } catch (JsonProcessingException e) {
            session.close(CloseStatus.BAD_DATA);
            return;
        }
        String action = request.path("action").asText();
        if (!(action.equals("subscribe") || action.equals("unsubscribe"))) {
            return;   // e.g. a client ping
        }
        List<Tick> snapshot = new ArrayList<>();
        for (JsonNode node : request.path("symbols")) {
            if (action.equals("subscribe")) {
                subscribe(client, node.asText(), snapshot);
            } else {
                unsubscribe(client, node.asText());
            }
        }
        if (!snapshot.isEmpty()) {
            send(client, quotesMessage(snapshot));   // show the last known price immediately
        }
    }

    private void subscribe(Client client, String symbol, List<Tick> snapshot) {
        if (symbol.length() > 32 || client.symbols.size() >= MAX_SYMBOLS_PER_CLIENT) {
            return;
        }
        instruments.findRef(symbol).ifPresent(instrument -> {
            if (client.symbols.putIfAbsent(instrument.symbol(), instrument) != null) {
                return;
            }
            watchers.compute(instrument.symbol(), (key, set) -> {
                Map<String, Client> result = set != null ? set : new ConcurrentHashMap<>();
                result.put(client.session.getId(), client);
                return result;
            });
            subscriptions.view(instrument);
            quotes.get(instrument.symbol()).ifPresent(snapshot::add);
        });
    }

    private void unsubscribe(Client client, String symbol) {
        InstrumentRef instrument = client.symbols.remove(symbol.toUpperCase(java.util.Locale.ROOT));
        if (instrument == null) {
            return;
        }
        watchers.computeIfPresent(instrument.symbol(), (key, set) -> {
            set.remove(client.session.getId());
            return set.isEmpty() ? null : set;
        });
        subscriptions.release(instrument);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Client client = clients.remove(session.getId());
        if (client != null) {
            new ArrayList<>(client.symbols.keySet()).forEach(symbol -> unsubscribe(client, symbol));
        }
    }

    /** Called for every tick; only the newest one per symbol is kept until the next flush. */
    public void offer(Tick tick) {
        if (watchers.containsKey(tick.symbol())) {
            pending.put(tick.symbol(), tick);
        }
    }

    /** Conflation: however fast the market moves, a client gets at most one price per symbol per interval. */
    @Scheduled(fixedRateString = "${market.ws.flush-ms}")
    public void flush() {
        if (pending.isEmpty()) {
            return;
        }
        Map<Client, List<Tick>> outgoing = new HashMap<>();
        for (String symbol : new ArrayList<>(pending.keySet())) {
            Tick tick = pending.remove(symbol);
            Map<String, Client> set = watchers.get(symbol);
            if (tick != null && set != null) {
                set.values().forEach(client -> outgoing.computeIfAbsent(client, c -> new ArrayList<>()).add(tick));
            }
        }
        outgoing.forEach((client, ticks) -> senders.execute(() -> send(client, quotesMessage(ticks))));
    }

    @Scheduled(fixedRate = 10_000)
    public void heartbeat() {
        if (clients.isEmpty()) {
            return;
        }
        TextMessage message = statusMessage();
        clients.values().forEach(client -> senders.execute(() -> send(client, message)));
    }

    @PreDestroy
    public void stop() {
        senders.shutdownNow();
    }

    private TextMessage statusMessage() {
        FeedHealthMonitor.Status status = health.status();
        return message(Map.of("type", "status", "configured", status.configured(), "connected", status.connected(),
                "marketOpen", status.marketOpen(), "stale", status.stale()));
    }

    private TextMessage quotesMessage(List<Tick> ticks) {
        return message(Map.of("type", "quotes", "quotes", ticks));
    }

    private TextMessage message(Object body) {
        try {
            return new TextMessage(json.writeValueAsString(body));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private void send(Client client, TextMessage message) {
        try {
            if (client.session.isOpen()) {
                client.session.sendMessage(message);
            }
        } catch (IOException | RuntimeException e) {
            // Includes the decorator's "too slow" signal; the browser reconnects on its own
            log.debug("Dropping a WebSocket client: {}", e.getMessage());
            try {
                client.session.close(CloseStatus.SESSION_NOT_RELIABLE);
            } catch (IOException ignored) {
                // already gone
            }
        }
    }
}
