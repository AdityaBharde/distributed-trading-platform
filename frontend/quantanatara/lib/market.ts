// Price data shapes, as market-service returns them.

export const TIMEFRAMES = ["1d", "1w"] as const;
export type Timeframe = (typeof TIMEFRAMES)[number];

export type Bar = { time: number; open: number; high: number; low: number; close: number; volume: number };

export type CandleData = {
  symbol: string;
  timeframe: Timeframe;
  adjusted: boolean;
  notice: string | null;
  candles: Bar[];
};

export type Summary = {
  lastDate: string | null;
  lastClose: number | null;
  previousClose: number | null;
  dayHigh: number | null;
  dayLow: number | null;
  week52High: number | null;
  week52Low: number | null;
  historyHigh: number | null;
  historyLow: number | null;
  historyFrom: string | null;
};
