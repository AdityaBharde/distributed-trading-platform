package com.trading.market_service.feed;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/** NSE's regular session. Exchange holidays are not known here, so a holiday looks like a silent feed. */
public final class MarketHours {

    public static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final LocalTime OPEN = LocalTime.of(9, 15);
    private static final LocalTime CLOSE = LocalTime.of(15, 30);

    private MarketHours() {
    }

    /** True from 09:15 up to and including 15:30:59 on a weekday. */
    public static boolean isOpen(Instant instant) {
        ZonedDateTime time = instant.atZone(IST);
        if (time.getDayOfWeek() == DayOfWeek.SATURDAY || time.getDayOfWeek() == DayOfWeek.SUNDAY) {
            return false;
        }
        LocalTime clock = time.toLocalTime();
        return !clock.isBefore(OPEN) && clock.isBefore(CLOSE.plusMinutes(1));
    }
}
