package com.trading.market_service.ws;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;

/**
 * A browser cannot put an Authorization header on a WebSocket, and the access token must not appear in a URL
 * (URLs get logged). So a signed-in call gets a random ticket that works once, for 30 seconds.
 */
@Service
public class TicketService {

    public static final Duration LIFETIME = Duration.ofSeconds(30);
    private static final String PREFIX = "ws-ticket:";

    private final StringRedisTemplate redis;
    private final SecureRandom random = new SecureRandom();

    public TicketService(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public String issue(String userId) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String ticket = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        redis.opsForValue().set(PREFIX + ticket, userId, LIFETIME);
        return ticket;
    }

    /** The user the ticket was issued to, removing it so that it cannot be used again. */
    public Optional<String> redeem(String ticket) {
        if (ticket == null || ticket.isBlank() || ticket.length() > 100) {
            return Optional.empty();
        }
        return Optional.ofNullable(redis.opsForValue().getAndDelete(PREFIX + ticket));
    }
}
