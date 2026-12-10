package com.trading.analytics_service.api;

import com.trading.analytics_service.api.IndicatorResponses.Point;
import com.trading.analytics_service.api.IndicatorResponses.Series;
import com.trading.analytics_service.api.IndicatorResponses.Signals;
import com.trading.analytics_service.exception.BadRequestException;
import com.trading.analytics_service.indicator.IndicatorRow;
import com.trading.analytics_service.store.AnalyticsRepository;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * For any signed-in user; through the gateway as /analytics/indicators and /analytics/signals.
 * Reads only what the recalculation job stored: no calculation happens per request, so answers are fast and
 * every user sees the same numbers.
 */
@RestController
public class IndicatorController {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final int DEFAULT_YEARS = 5;
    // NSE symbols: letters, digits and & - (e.g. M&M, BAJAJ-AUTO). Anything else cannot exist.
    private static final Pattern SYMBOL = Pattern.compile("[A-Z0-9&\\-]{1,20}");
    private static final String NOT_YET = "Indicators have not been calculated for this stock yet.";

    private final AnalyticsRepository store;

    public IndicatorController(AnalyticsRepository store) {
        this.store = store;
    }

    @GetMapping("/indicators")
    public Series indicators(@RequestParam String symbol,
                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from) {
        String clean = check(symbol);
        Optional<Long> id = store.instrumentId(clean);
        if (id.isEmpty()) {
            return new Series(clean, null, NOT_YET, List.of());
        }
        LocalDate start = from != null ? from : LocalDate.now(IST).minusYears(DEFAULT_YEARS);
        List<Point> points = store.indicators(id.get(), start).stream().map(Point::of).toList();
        LocalDate asOf = points.isEmpty() ? null : points.get(points.size() - 1).date();
        return new Series(clean, asOf, points.isEmpty() ? NOT_YET : null, points);
    }

    @GetMapping("/signals")
    public Signals signals(@RequestParam String symbol) {
        String clean = check(symbol);
        Optional<Long> id = store.instrumentId(clean);
        Optional<IndicatorRow> latest = id.flatMap(store::latest);
        if (latest.isEmpty()) {
            return new Signals(clean, null, NOT_YET, null, List.of(), IndicatorResponses.DISCLAIMER);
        }
        return new Signals(clean, latest.get().date(), null, Point.of(latest.get()), store.signals(id.get()),
                IndicatorResponses.DISCLAIMER);
    }

    private static String check(String symbol) {
        String upper = symbol.trim().toUpperCase();
        if (!SYMBOL.matcher(upper).matches()) {
            throw new BadRequestException("Unknown symbol format");
        }
        return upper;
    }
}
