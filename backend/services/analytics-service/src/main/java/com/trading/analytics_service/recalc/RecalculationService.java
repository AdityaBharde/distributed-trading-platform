package com.trading.analytics_service.recalc;

import com.trading.analytics_service.indicator.IndicatorCalculator;
import com.trading.analytics_service.indicator.IndicatorRow;
import com.trading.analytics_service.market.DailyBar;
import com.trading.analytics_service.market.MarketClient;
import com.trading.analytics_service.market.MarketInstrument;
import com.trading.analytics_service.market.StockHistory;
import com.trading.analytics_service.signal.Signal;
import com.trading.analytics_service.signal.SignalDetector;
import com.trading.analytics_service.store.AnalyticsRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Recalculates indicators and signals for every stock: fetch history in batches from market-service, compute, save.
 * <p>
 * Always a FULL recalculation. A split changes years of adjusted prices, and EMA/RSI carry information from every
 * earlier day, so "only the new day" would be wrong in exactly the cases that matter. Full runs are simple and
 * idempotent: running twice gives the same rows.
 * <p>
 * Failures are contained: one bad stock is counted and skipped; three failed batches in a row stop the run (market-service
 * is probably down), and the next request or the nightly run tries again.
 */
@Service
public class RecalculationService {

    private static final Logger log = LoggerFactory.getLogger(RecalculationService.class);
    static final int BATCH_SIZE = 50;   // market-service's maximum per call
    private static final int MAX_FAILED_BATCHES_IN_A_ROW = 3;

    public record Result(int done, int failed, String error) {
    }

    private final MarketClient market;
    private final IndicatorCalculator calculator;
    private final SignalDetector detector;
    private final AnalyticsRepository store;
    private final AtomicBoolean running = new AtomicBoolean();

    public RecalculationService(MarketClient market, IndicatorCalculator calculator, SignalDetector detector,
                                AnalyticsRepository store) {
        this.market = market;
        this.calculator = calculator;
        this.detector = detector;
        this.store = store;
    }

    /** Asks for a run; the scheduler starts it once requests have gone quiet. Cheap and safe to call any number of times. */
    public void request() {
        store.requestRun();
    }

    public boolean isRunning() {
        return running.get();
    }

    /** Runs now, in the calling thread. Returns null if a run is already going (one at a time). */
    public Result run() {
        // compareAndSet: check and set in one atomic step, so two threads can never both start
        if (!running.compareAndSet(false, true)) {
            return null;
        }
        long started = System.currentTimeMillis();
        int done = 0;
        int failed = 0;
        String error = null;
        try {
            store.markStarted();
            List<MarketInstrument> instruments = market.instruments();
            store.saveInstruments(instruments);
            log.info("Indicator recalculation started for {} stocks", instruments.size());

            int failedBatchesInARow = 0;
            for (int from = 0; from < instruments.size(); from += BATCH_SIZE) {
                List<Long> ids = instruments.subList(from, Math.min(from + BATCH_SIZE, instruments.size())).stream()
                        .map(MarketInstrument::id).toList();
                List<StockHistory> histories;
                try {
                    histories = market.dailyHistories(ids);
                    failedBatchesInARow = 0;
                } catch (RuntimeException e) {
                    failed += ids.size();
                    log.warn("Could not fetch candles for {} stocks: {}", ids.size(), e.getMessage());
                    if (++failedBatchesInARow >= MAX_FAILED_BATCHES_IN_A_ROW) {
                        error = "Stopped: market-service failed " + failedBatchesInARow + " times in a row ("
                                + e.getMessage() + ")";
                        break;
                    }
                    continue;
                }
                for (StockHistory history : histories) {
                    try {
                        recalculate(history);
                        done++;
                    } catch (RuntimeException e) {
                        failed++;
                        log.warn("Indicators failed for {}: {}", history.symbol(), e.getMessage());
                    }
                }
                store.markProgress(done, failed);
            }
        } catch (RuntimeException e) {
            error = e.getMessage();
            log.error("Indicator recalculation failed", e);
        } finally {
            store.markFinished(done, failed, error);
            running.set(false);
        }
        log.info("Indicator recalculation finished in {} s: {} stocks done, {} failed",
                (System.currentTimeMillis() - started) / 1000, done, failed);
        return new Result(done, failed, error);
    }

    /** One stock: compute everything, then replace its rows in one transaction. */
    void recalculate(StockHistory history) {
        List<DailyBar> bars = IndicatorCalculator.inDateOrder(history.candles());
        List<IndicatorRow> rows = calculator.calculate(bars);
        List<Signal> signals = detector.detect(bars, rows);   // same days, same order as the rows
        store.replaceStock(history.instrumentId(), rows, signals);
    }
}
