package com.trading.market_service.controller;

import com.trading.market_service.dto.DailyHistory;
import com.trading.market_service.exception.BadRequestException;
import com.trading.market_service.instrument.InstrumentRef;
import com.trading.market_service.service.CandleService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Service-to-service API (ROLE_SERVICE via the shared secret, see SecurityConfig). Not reachable through the gateway.
 * Shaped for a batch job: one call lists the work, then each call fetches many stocks at once, so recalculating
 * ~2,000 stocks takes ~40 requests instead of 2,000.
 */
@RestController
@RequestMapping("/internal")
public class InternalCandleController {

    /** Upper bound per call: 50 stocks x ~1,250 days is a few MB of JSON. Bigger batches risk memory and timeouts. */
    static final int MAX_BATCH = 50;

    private final CandleService candles;

    public InternalCandleController(CandleService candles) {
        this.candles = candles;
    }

    /** Stocks that have at least one daily candle: the work list for a recalculation. */
    @GetMapping("/instruments")
    public List<InstrumentRef> instrumentsWithHistory() {
        return candles.instrumentsWithHistory();
    }

    /** {@code ?ids=1,2,3}: full adjusted daily history of each. Unknown ids are left out of the answer. */
    @GetMapping("/candles/daily")
    public List<DailyHistory> daily(@RequestParam List<Long> ids) {
        if (ids.isEmpty() || ids.size() > MAX_BATCH) {
            throw new BadRequestException("ids must name between 1 and " + MAX_BATCH + " instruments");
        }
        return candles.dailyHistories(ids);
    }
}
