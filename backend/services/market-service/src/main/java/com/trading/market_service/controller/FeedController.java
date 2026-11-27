package com.trading.market_service.controller;

import com.trading.market_service.feed.FeedHealthMonitor;
import com.trading.market_service.ws.TicketService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** For signed-in users: feed health, and the ticket needed to open the live-price WebSocket. */
@RestController
public class FeedController {

    public record Ticket(String ticket, long expiresInSeconds) {
    }

    private final FeedHealthMonitor health;
    private final TicketService tickets;

    public FeedController(FeedHealthMonitor health, TicketService tickets) {
        this.health = health;
        this.tickets = tickets;
    }

    @GetMapping("/feed/status")
    public FeedHealthMonitor.Status status() {
        return health.status();
    }

    @PostMapping("/ws-ticket")
    public Ticket ticket(@AuthenticationPrincipal Jwt user) {
        return new Ticket(tickets.issue(user.getSubject()), TicketService.LIFETIME.toSeconds());
    }
}
