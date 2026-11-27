package com.trading.market_service.controller;

import com.trading.market_service.candle.Timeframe;
import com.trading.market_service.dto.CandleResponse;
import com.trading.market_service.dto.SummaryResponse;
import com.trading.market_service.service.CandleService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/** For any signed-in user; through the gateway as /market/candles. */
@RestController
public class CandleController {

    private final CandleService candles;

    public CandleController(CandleService candles) {
        this.candles = candles;
    }

    // symbol is a query parameter so that "M&M" needs only normal URL encoding
    @GetMapping("/candles")
    public CandleResponse candles(
            @RequestParam String symbol,
            @RequestParam(defaultValue = "1d") String tf,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return candles.candles(symbol, Timeframe.of(tf), from, to);
    }

    @GetMapping("/candles/summary")
    public SummaryResponse summary(@RequestParam String symbol) {
        return candles.summary(symbol);
    }
}
