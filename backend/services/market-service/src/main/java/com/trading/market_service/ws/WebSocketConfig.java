package com.trading.market_service.ws;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/** Reached from the browser as ws://gateway/market/ws/market?ticket=... */
@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    private final MarketSocketHandler handler;
    private final TicketHandshakeInterceptor tickets;
    private final String[] allowedOrigins;

    public WebSocketConfig(MarketSocketHandler handler, TicketHandshakeInterceptor tickets,
                           @Value("${market.ws.allowed-origins}") String[] allowedOrigins) {
        this.handler = handler;
        this.tickets = tickets;
        this.allowedOrigins = allowedOrigins;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        // Origin check: a page on another site must not open a socket from a user's browser
        registry.addHandler(handler, "/ws/market")
                .addInterceptors(tickets)
                .setAllowedOrigins(allowedOrigins);
    }
}
