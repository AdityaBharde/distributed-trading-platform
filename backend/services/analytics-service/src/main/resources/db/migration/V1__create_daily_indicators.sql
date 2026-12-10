-- One row per stock per trading day, holding every indicator value computed from that day's close.
-- instrument_id is market-service's instruments.id. There is NO foreign key: that table lives in another
-- database owned by another service, and the API is the only contract between them.
-- Indicator columns are nullable on purpose: until enough days exist (the "warm-up period"), the honest value is
-- "unknown", never 0. An SMA-200 is empty for a stock's first 199 days.
CREATE TABLE daily_indicators (
    instrument_id  BIGINT           NOT NULL,
    trade_date     DATE             NOT NULL,

    sma_20         DOUBLE PRECISION,
    sma_50         DOUBLE PRECISION,
    sma_200        DOUBLE PRECISION,
    ema_12         DOUBLE PRECISION,
    ema_26         DOUBLE PRECISION,
    rsi_14         DOUBLE PRECISION,
    macd           DOUBLE PRECISION,
    macd_signal    DOUBLE PRECISION,
    macd_histogram DOUBLE PRECISION,
    bb_upper       DOUBLE PRECISION,
    bb_middle      DOUBLE PRECISION,
    bb_lower       DOUBLE PRECISION,
    atr_14         DOUBLE PRECISION,
    rel_volume_20  DOUBLE PRECISION,

    computed_at    TIMESTAMPTZ      NOT NULL DEFAULT now(),

    -- The primary key is also the index that serves "all days of one stock, in order" and "one stock on one day".
    PRIMARY KEY (instrument_id, trade_date),

    -- Both ratios and oscillators have fixed ranges; the database refuses impossible values.
    CONSTRAINT rsi_range CHECK (rsi_14 IS NULL OR rsi_14 BETWEEN 0 AND 100),
    CONSTRAINT rel_volume_non_negative CHECK (rel_volume_20 IS NULL OR rel_volume_20 >= 0),
    CONSTRAINT atr_non_negative CHECK (atr_14 IS NULL OR atr_14 >= 0)
);

-- The screener (a later step) asks "which stocks, on the latest day, have RSI below 30?": date first.
CREATE INDEX daily_indicators_by_date ON daily_indicators (trade_date);
