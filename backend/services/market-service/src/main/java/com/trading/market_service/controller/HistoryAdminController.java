package com.trading.market_service.controller;

import com.trading.market_service.exception.BadRequestException;
import com.trading.market_service.exception.ImportInProgressException;
import com.trading.market_service.feed.MarketHours;
import com.trading.market_service.service.BhavcopyImportService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.concurrent.CompletableFuture;

/** ADMIN only: load a range of bhavcopy days now. Runs in the background; progress is in the log. */
@RestController
public class HistoryAdminController {

    private static final Logger log = LoggerFactory.getLogger(HistoryAdminController.class);

    private final BhavcopyImportService history;

    public HistoryAdminController(BhavcopyImportService history) {
        this.history = history;
    }

    @PostMapping("/admin/history/import")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void load(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        LocalDate end = to != null ? to : LocalDate.now(MarketHours.IST);
        if (from.isAfter(end) || from.isBefore(end.minusYears(15))) {
            throw new BadRequestException("from must be before to, and at most 15 years back");
        }
        if (history.isRunning()) {
            throw new ImportInProgressException();
        }
        CompletableFuture.runAsync(() -> history.load(from, end))
                .exceptionally(e -> {
                    log.error("History import failed", e);
                    return null;
                });
    }
}
