package com.trading.analytics_service.api;

import com.trading.analytics_service.recalc.RecalculationService;
import com.trading.analytics_service.store.AnalyticsRepository;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** ADMIN only (/admin/**, see SecurityConfig). Through the gateway: /analytics/admin/indicators/... */
@RestController
@RequestMapping("/admin/indicators")
public class IndicatorAdminController {

    private final RecalculationService recalculation;
    private final AnalyticsRepository store;

    public IndicatorAdminController(RecalculationService recalculation, AnalyticsRepository store) {
        this.recalculation = recalculation;
        this.store = store;
    }

    /**
     * 202 Accepted: "noted, it will happen soon", not "done". The scheduler starts the run once requests are quiet
     * (about 2 minutes). Long work never runs inside an HTTP request: the caller would time out.
     */
    @PostMapping("/recalculate")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public AnalyticsRepository.RunState recalculate() {
        recalculation.request();
        return store.state();
    }

    @GetMapping("/status")
    public AnalyticsRepository.RunState status() {
        return store.state();
    }
}
