package com.trading.market_service.controller;

import com.trading.market_service.candle.CorporateAction;
import com.trading.market_service.candle.CorporateActionRepository;
import com.trading.market_service.event.CandleEventPublisher;
import com.trading.market_service.exception.BadRequestException;
import com.trading.market_service.exception.InstrumentNotFoundException;
import com.trading.market_service.instrument.InstrumentQueries;
import com.trading.market_service.instrument.InstrumentRef;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/** ADMIN only (/admin/**): splits and bonuses used to adjust daily history. */
@RestController
@RequestMapping("/admin/corporate-actions")
public class CorporateActionController {

    public record NewAction(@NotBlank String symbol,
                            @NotNull LocalDate exDate,
                            @NotNull @Pattern(regexp = "SPLIT|BONUS") String type,
                            @Positive int sharesBefore,
                            @Positive int sharesAfter) {
    }

    private final CorporateActionRepository actions;
    private final InstrumentQueries instruments;
    private final CandleEventPublisher events;

    public CorporateActionController(CorporateActionRepository actions, InstrumentQueries instruments,
                                     CandleEventPublisher events) {
        this.actions = actions;
        this.instruments = instruments;
        this.events = events;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CorporateAction add(@Valid @RequestBody NewAction request) {
        if (request.sharesBefore() == request.sharesAfter()) {
            throw new BadRequestException("sharesBefore and sharesAfter must differ");
        }
        CorporateAction added = actions.add(find(request.symbol()).id(), request.exDate(), request.type(),
                request.sharesBefore(), request.sharesAfter());
        events.adjustmentsChanged(request.exDate());   // past prices of this stock just changed
        return added;
    }

    @GetMapping
    public List<CorporateAction> list(@RequestParam String symbol) {
        return actions.forInstrument(find(symbol).id());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable long id) {
        if (!actions.delete(id)) {
            return ResponseEntity.notFound().build();
        }
        events.adjustmentsChanged(null);   // the ex-date is gone with the row; listeners recalculate anyway
        return ResponseEntity.noContent().build();
    }

    private InstrumentRef find(String symbol) {
        return instruments.findRef(symbol).orElseThrow(() -> new InstrumentNotFoundException(symbol));
    }
}
