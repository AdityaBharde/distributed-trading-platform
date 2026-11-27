-- F3/F4: price history. Needs the TimescaleDB image (timescale/timescaledb-ha:pg16).
CREATE EXTENSION IF NOT EXISTS timescaledb;

-- One row per stock per trading day, as published by NSE (NOT adjusted; adjustment happens when read).
-- No foreign key to instruments: instruments are never deleted, and this table takes bulk writes.
CREATE TABLE candles_1d (
    instrument_id BIGINT         NOT NULL,
    trade_date    DATE           NOT NULL,
    open          NUMERIC(14, 4) NOT NULL,
    high          NUMERIC(14, 4) NOT NULL,
    low           NUMERIC(14, 4) NOT NULL,
    close         NUMERIC(14, 4) NOT NULL,
    volume        BIGINT         NOT NULL,
    PRIMARY KEY (instrument_id, trade_date)
);
SELECT create_hypertable('candles_1d', 'trade_date', chunk_time_interval => INTERVAL '1 year');

-- One-minute candles: Upstox history plus candles built from live ticks.
-- volume_from / volume_to are the day's cumulative volume at the first and last tick seen for a live candle,
-- which makes replaying the same ticks harmless.
CREATE TABLE candles_1m (
    instrument_id BIGINT         NOT NULL,
    ts            TIMESTAMPTZ    NOT NULL,   -- start of the minute
    open          NUMERIC(14, 4) NOT NULL,
    high          NUMERIC(14, 4) NOT NULL,
    low           NUMERIC(14, 4) NOT NULL,
    close         NUMERIC(14, 4) NOT NULL,
    volume        BIGINT         NOT NULL,
    volume_from   BIGINT,
    volume_to     BIGINT,
    PRIMARY KEY (instrument_id, ts)
);
SELECT create_hypertable('candles_1m', 'ts', chunk_time_interval => INTERVAL '7 days');

-- Which bhavcopy dates have been handled, so a restart does not download them again
CREATE TABLE bhavcopy_days (
    trade_date   DATE        PRIMARY KEY,
    status       VARCHAR(8)  NOT NULL CHECK (status IN ('LOADED', 'MISSING')),  -- MISSING: holiday
    row_count    INTEGER     NOT NULL,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Splits and bonuses, entered by an admin. shares_before -> shares_after: 1:5 split = 1 -> 5, 1:1 bonus = 1 -> 2.
CREATE TABLE corporate_actions (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    instrument_id BIGINT      NOT NULL,
    ex_date       DATE        NOT NULL,
    type          VARCHAR(8)  NOT NULL CHECK (type IN ('SPLIT', 'BONUS')),
    shares_before INTEGER     NOT NULL CHECK (shares_before > 0),
    shares_after  INTEGER     NOT NULL CHECK (shares_after > 0),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (instrument_id, ex_date, type)
);

-- How far intraday history has been fetched from Upstox, per stock
CREATE TABLE intraday_loads (
    instrument_id BIGINT      PRIMARY KEY,
    loaded_until  DATE        NOT NULL,
    loaded_at     TIMESTAMPTZ NOT NULL
);
