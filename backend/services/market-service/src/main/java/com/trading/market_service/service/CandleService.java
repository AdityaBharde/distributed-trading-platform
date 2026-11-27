package com.trading.market_service.service;

import com.trading.market_service.candle.Candle;
import com.trading.market_service.candle.CandleRepository;
import com.trading.market_service.candle.CorporateAction;
import com.trading.market_service.candle.CorporateActionRepository;
import com.trading.market_service.candle.PriceAdjuster;
import com.trading.market_service.candle.Timeframe;
import com.trading.market_service.dto.CandleResponse;
import com.trading.market_service.dto.SummaryResponse;
import com.trading.market_service.exception.BadRequestException;
import com.trading.market_service.exception.InstrumentNotFoundException;
import com.trading.market_service.feed.MarketHours;
import com.trading.market_service.feed.Tick;
import com.trading.market_service.instrument.InstrumentQueries;
import com.trading.market_service.instrument.InstrumentRef;
import com.trading.market_service.live.QuoteCache;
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

    private final InstrumentQueries instruments;
    private final CandleRepository candles;
    private final CorporateActionRepository actions;
    private final IntradayHistoryService intraday;
    private final QuoteCache quotes;

    public CandleService(InstrumentQueries instruments, CandleRepository candles, CorporateActionRepository actions,
                         IntradayHistoryService intraday, QuoteCache quotes) {
        this.instruments = instruments;
        this.candles = candles;
        this.actions = actions;
        this.intraday = intraday;
        this.quotes = quotes;
    }

    /** {@code from} and {@code to} are Indian calendar dates, both included; either may be null. */
    public CandleResponse candles(String symbol, Timeframe timeframe, LocalDate from, LocalDate to) {
        InstrumentRef instrument = find(symbol);
        LocalDate end = to != null ? to : LocalDate.now(MarketHours.IST);
        LocalDate start = from != null ? from : end.minusDays(timeframe.defaultDays());
        if (start.isAfter(end) || ChronoUnit.DAYS.between(start, end) > timeframe.maxDays()) {
            throw new BadRequestException("from must not be after to, and " + timeframe.code()
                    + " covers at most " + timeframe.maxDays() + " days");
        }

        if (timeframe.intraday()) {
            // Intraday prices are shown as the broker sent them; only daily history is adjusted here
            String notice = intraday.ensureLoaded(instrument).orElse(null);
            List<Candle> bars = candles.intraday(instrument.id(), timeframe,
                    start.atStartOfDay(MarketHours.IST).toInstant(),
                    end.plusDays(1).atStartOfDay(MarketHours.IST).toInstant());
            return response(instrument, timeframe, false, notice, bars);
        }
        List<CorporateAction> events = actions.forInstrument(instrument.id());
        List<Candle> bars = PriceAdjuster.adjust(candles.daily(instrument.id(), start, end), events);
        if (timeframe == Timeframe.W1) {
            bars = PriceAdjuster.weekly(bars);
        }
        String notice = bars.isEmpty() ? "Daily history has not been imported for this stock yet." : null;
        return response(instrument, timeframe, !events.isEmpty(), notice, bars);
    }

    public SummaryResponse summary(String symbol) {
        InstrumentRef instrument = find(symbol);
        List<Candle> daily = PriceAdjuster.adjust(
                candles.daily(instrument.id(), LocalDate.of(1990, 1, 1), LocalDate.now(MarketHours.IST)),
                actions.forInstrument(instrument.id()));
        Tick quote = quotes.get(instrument.symbol()).orElse(null);
        if (daily.isEmpty()) {
            return new SummaryResponse(instrument.symbol(), null, null, null,
                    quote == null ? null : quote.dayHigh(), quote == null ? null : quote.dayLow(),
                    null, null, null, null, null, quote);
        }
        Candle last = daily.get(daily.size() - 1);
        LocalDate lastDate = date(last);
        List<Candle> year = daily.stream().filter(c -> date(c).isAfter(lastDate.minusWeeks(52))).toList();
        // A quote newer than the last stored day can already have set a new high or low
        Tick fresh = quote != null && quote.tradedOn().isAfter(lastDate) ? quote : null;
        Tick day = quote != null && !quote.tradedOn().isBefore(lastDate) ? quote : null;

        return new SummaryResponse(instrument.symbol(), lastDate, last.close(),
                daily.size() > 1 ? daily.get(daily.size() - 2).close() : null,
                day != null && day.dayHigh() != null ? day.dayHigh() : last.high(),
                day != null && day.dayLow() != null ? day.dayLow() : last.low(),
                extreme(year, Candle::high, fresh == null ? null : fresh.dayHigh(), BigDecimal::max),
                extreme(year, Candle::low, fresh == null ? null : fresh.dayLow(), BigDecimal::min),
                extreme(daily, Candle::high, fresh == null ? null : fresh.dayHigh(), BigDecimal::max),
                extreme(daily, Candle::low, fresh == null ? null : fresh.dayLow(), BigDecimal::min),
                date(daily.get(0)), quote);
    }

    private InstrumentRef find(String symbol) {
        return instruments.findRef(symbol).orElseThrow(() -> new InstrumentNotFoundException(symbol));
    }

    private static BigDecimal extreme(List<Candle> bars, Function<Candle, BigDecimal> value, BigDecimal live,
                                      BinaryOperator<BigDecimal> pick) {
        BigDecimal result = bars.stream().map(value).reduce(pick).orElseThrow();
        return live == null ? result : pick.apply(result, live);
    }

    private static LocalDate date(Candle candle) {
        return LocalDate.ofInstant(candle.time(), ZoneOffset.UTC);
    }

    private static CandleResponse response(InstrumentRef instrument, Timeframe timeframe, boolean adjusted,
                                           String notice, List<Candle> bars) {
        return new CandleResponse(instrument.symbol(), timeframe.code(), adjusted, notice, bars.stream()
                .map(c -> new CandleResponse.Bar(c.time().getEpochSecond(), c.open(), c.high(), c.low(), c.close(),
                        c.volume()))
                .toList());
    }
}
