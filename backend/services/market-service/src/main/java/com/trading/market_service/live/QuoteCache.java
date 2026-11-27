package com.trading.market_service.live;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.trading.market_service.feed.Tick;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;

/** The latest quote per symbol, in Redis. */
@Component
public class QuoteCache {

    private static final Logger log = LoggerFactory.getLogger(QuoteCache.class);
    private static final Duration KEEP = Duration.ofDays(4);   // Friday's close is still there on Monday

    private final StringRedisTemplate redis;
    private final ObjectMapper json;

    public QuoteCache(StringRedisTemplate redis, ObjectMapper json) {
        this.redis = redis;
        this.json = json;
    }

    public void save(Tick tick) {
        try {
            redis.opsForValue().set(key(tick.symbol()), json.writeValueAsString(tick), KEEP);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Empty also when Redis is unavailable: charts and history must keep working without it. */
    public Optional<Tick> get(String symbol) {
        try {
            String value = redis.opsForValue().get(key(symbol));
            return value == null ? Optional.empty() : Optional.of(json.readValue(value, Tick.class));
        } catch (DataAccessException | JsonProcessingException e) {
            log.warn("Could not read the quote for {}: {}", symbol, e.getMessage());
            return Optional.empty();
        }
    }

    private static String key(String symbol) {
        return "quote:" + symbol;
    }
}
