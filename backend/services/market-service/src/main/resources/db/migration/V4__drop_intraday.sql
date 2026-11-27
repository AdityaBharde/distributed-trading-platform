-- Live and intraday prices were removed (no broker data). Daily candles stay.
DROP MATERIALIZED VIEW candles_5m;
DROP MATERIALIZED VIEW candles_15m;
DROP MATERIALIZED VIEW candles_1h;
DROP TABLE candles_1m;
DROP TABLE intraday_loads;
