-- A local copy of market-service's id -> symbol mapping, refreshed on every recalculation.
-- Why a copy: the browser asks by symbol ("RELIANCE"), our rows are keyed by id. Asking market-service on every
-- page view would couple the two services at request time; a small "read model" refreshed in the background does not.
CREATE TABLE instruments (
    id         BIGINT      PRIMARY KEY,
    symbol     TEXT        NOT NULL UNIQUE,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Signals found on each stock's LATEST day only (replaced per stock on every run).
-- One row per signal kind per stock: the primary key makes "the same signal twice" impossible.
CREATE TABLE signals (
    instrument_id BIGINT NOT NULL,
    code          TEXT   NOT NULL,          -- machine name, e.g. RSI_OVERBOUGHT
    trade_date    DATE   NOT NULL,          -- the day it was seen on
    direction     TEXT   NOT NULL CHECK (direction IN ('BULLISH', 'BEARISH', 'NEUTRAL')),
    title         TEXT   NOT NULL,          -- short label for the UI
    explanation   TEXT   NOT NULL,          -- plain-English reason, with the numbers behind it
    PRIMARY KEY (instrument_id, code)
);

-- The recalculation job's state, as ONE row (id is always 1). Kafka events only set requested_at; the scheduler
-- runs when a request is newer than the last start and has been quiet for a while ("debouncing").
CREATE TABLE recalculation_state (
    id            SMALLINT    PRIMARY KEY CHECK (id = 1),
    requested_at  TIMESTAMPTZ,              -- last time someone asked for a run
    started_at    TIMESTAMPTZ,              -- last run's start
    finished_at   TIMESTAMPTZ,              -- last run's end (NULL while running or if it crashed)
    stocks_done   INTEGER     NOT NULL DEFAULT 0,
    stocks_failed INTEGER     NOT NULL DEFAULT 0,
    last_error    TEXT
);
INSERT INTO recalculation_state (id) VALUES (1);
