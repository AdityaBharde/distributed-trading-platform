package com.trading.market_service.service;

import com.trading.market_service.candle.Candle;
import com.trading.market_service.candle.CandleRepository;
import com.trading.market_service.candle.CorporateAction;
import com.trading.market_service.candle.CorporateActionRepository;
import com.trading.market_service.candle.MarketTime;
import com.trading.market_service.candle.PriceAdjuster;
import com.trading.market_service.candle.Timeframe;
import com.trading.market_service.dto.CandleResponse;
import com.trading.market_service.dto.DailyHistory;
import com.trading.market_service.dto.SummaryResponse;
import com.trading.market_service.exception.BadRequestException;
import com.trading.market_service.exception.InstrumentNotFoundException;
import com.trading.market_service.instrument.InstrumentQueries;
import com.trading.market_service.instrument.InstrumentRef;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.function.BinaryOperator;
import java.util.function.Function;

@Service
public class CandleService {

    private static final int DEFAULT_DAYS = 1830;   // about 5 years
    private static final int MAX_DAYS = 7500;       // about 20 years

    private final InstrumentQueries instruments;
    private final CandleRepository candles;
    private final CorporateActionRepository actions;

    public CandleService(InstrumentQueries instruments, CandleRepository candles, CorporateActionRepository actions) {
        this.instruments = instruments;
        this.candles = candles;
        this.actions = actions;
    }

    /** {@code from} and {@code to} are Indian calendar dates, both included; either may be null. */
    public CandleResponse candles(String symbol, Timeframe timeframe, LocalDate from, LocalDate to) {
        InstrumentRef instrument = find(symbol);
        LocalDate end = to != null ? to : LocalDate.now(MarketTime.IST);
        LocalDate start = from != null ? from : end.minusDays(DEFAULT_DAYS);
        if (start.isAfter(end) || ChronoUnit.DAYS.between(start, end) > MAX_DAYS) {
            throw new BadRequestException("from must not be after to, and at most " + MAX_DAYS + " days");
        }

        List<CorporateAction> events = actions.forInstrument(instrument.id());
        List<Candle> bars = PriceAdjuster.adjust(candles.daily(instrument.id(), start, end), events);
        if (timeframe == Timeframe.W1) {
            bars = PriceAdjuster.weekly(bars);
        }
        String notice = bars.isEmpty() ? "Daily history has not been imported for this stock yet." : null;
        return new CandleResponse(instrument.symbol(), timeframe.code(), !events.isEmpty(), notice, bars.stream()
                .map(c -> new CandleResponse.Bar(c.time().getEpochSecond(), c.open(), c.high(), c.low(), c.close(),
                        c.volume()))
                .toList());
    }

    public SummaryResponse summary(String symbol) {
        InstrumentRef instrument = find(symbol);
        List<Candle> daily = PriceAdjuster.adjust(
                candles.daily(instrument.id(), LocalDate.of(1990, 1, 1), LocalDate.now(MarketTime.IST)),
                actions.forInstrument(instrument.id()));
        if (daily.isEmpty()) {
            return new SummaryResponse(instrument.symbol(), null, null, null, null, null, null, null, null, null,
                    null);
        }
        Candle last = daily.get(daily.size() - 1);
        LocalDate lastDate = date(last);
        List<Candle> year = daily.stream().filter(c -> date(c).isAfter(lastDate.minusWeeks(52))).toList();

        return new SummaryResponse(instrument.symbol(), lastDate, last.close(),
                daily.size() > 1 ? daily.get(daily.size() - 2).close() : null,
                last.high(), last.low(),
                extreme(year, Candle::high, BigDecimal::max), extreme(year, Candle::low, BigDecimal::min),
                extreme(daily, Candle::high, BigDecimal::max), extreme(daily, Candle::low, BigDecimal::min),
                date(daily.get(0)));
    }

    /** Internal API: every stock with daily history. */
    public List<InstrumentRef> instrumentsWithHistory() {
        return instruments.withDailyHistory();
    }

    /** Internal API: whole adjusted daily history per stock, in the order the ids were given. */
    public List<DailyHistory> dailyHistories(List<Long> ids) {
        LocalDate today = LocalDate.now(MarketTime.IST);
        return instruments.refsByIds(ids).stream().map(ref -> {
            List<Candle> bars = PriceAdjuster.adjust(candles.daily(ref.id(), LocalDate.of(1990, 1, 1), today),
                    actions.forInstrument(ref.id()));
            return new DailyHistory(ref.id(), ref.symbol(), bars.stream()
                    .map(c -> new DailyHistory.Day(date(c), c.open(), c.high(), c.low(), c.close(), c.volume()))
                    .toList());
        }).toList();
    }

    private InstrumentRef find(String symbol) {
        return instruments.findRef(symbol).orElseThrow(() -> new InstrumentNotFoundException(symbol));
    }

    private static BigDecimal extreme(List<Candle> bars, Function<Candle, BigDecimal> value,
                                      BinaryOperator<BigDecimal> pick) {
        return bars.stream().map(value).reduce(pick).orElseThrow();
    }

    private static LocalDate date(Candle candle) {
        return LocalDate.ofInstant(candle.time(), ZoneOffset.UTC);
    }
}
