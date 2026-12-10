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

// Indicator shapes, as analytics-service returns them. null = not enough history yet (warm-up), never 0.

export type IndicatorPoint = {
  time: number; // midnight UTC of the trading date, in seconds: the same convention as Bar.time
  date: string;
  sma20: number | null;
  sma50: number | null;
  sma200: number | null;
  ema12: number | null;
  ema26: number | null;
  rsi14: number | null;
  macd: number | null;
  macdSignal: number | null;
  macdHistogram: number | null;
  bbUpper: number | null;
  bbMiddle: number | null;
  bbLower: number | null;
  atr14: number | null;
  relVolume20: number | null;
};

export type IndicatorSeries = {
  symbol: string;
  asOf: string | null;
  notice: string | null;
  points: IndicatorPoint[];
};

export type Signal = {
  code: string;
  date: string;
  direction: "BULLISH" | "BEARISH" | "NEUTRAL";
  title: string;
  explanation: string;
};

export type SignalData = {
  symbol: string;
  asOf: string | null;
  notice: string | null;
  latest: IndicatorPoint | null;
  signals: Signal[];
  disclaimer: string;
};
