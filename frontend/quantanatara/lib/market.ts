// Price data shapes (as market-service returns them) and the rules for applying a live quote to a chart.

export const TIMEFRAMES = ["1m", "5m", "15m", "1h", "1d", "1w"] as const;
export type Timeframe = (typeof TIMEFRAMES)[number];

export type Bar = { time: number; open: number; high: number; low: number; close: number; volume: number };

export type CandleData = {
  symbol: string;
  timeframe: Timeframe;
  adjusted: boolean;
  notice: string | null;
  candles: Bar[];
};

export type Quote = {
  symbol: string;
  price: number;
  tradeTime: number; // epoch milliseconds
  quantity: number;
  dayVolume: number;
  previousClose: number | null;
  dayOpen: number | null;
  dayHigh: number | null;
  dayLow: number | null;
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
  quote: Quote | null;
};

export type FeedStatus = { configured: boolean; connected: boolean; marketOpen: boolean; stale: boolean };

/** India has one time zone with no daylight saving: UTC+5:30. */
export const IST_SECONDS = 19_800;
const DAY = 86_400;

const INTRADAY: Partial<Record<Timeframe, { size: number; offset: number }>> = {
  "1m": { size: 60, offset: 0 },
  "5m": { size: 300, offset: 0 },
  "15m": { size: 900, offset: 0 },
  "1h": { size: 3600, offset: 2700 }, // hourly bars start at 09:15 IST = 03:45 UTC
};

export function isIntraday(timeframe: Timeframe): boolean {
  return timeframe in INTRADAY;
}

/**
 * The last bar after a new trade: an updated copy, or a new bar. Null when the quote does not belong on this
 * chart (older than the last bar, or outside market hours on an intraday chart).
 * The server's own candles remain the record; the page reloads them periodically.
 */
export function mergeQuote(last: Bar | undefined, quote: Quote, timeframe: Timeframe): Bar | null {
  const traded = Math.floor(quote.tradeTime / 1000);
  const intraday = INTRADAY[timeframe];
  let time: number;
  if (intraday) {
    const minuteOfDay = Math.floor(((traded + IST_SECONDS) % DAY) / 60);
    if (minuteOfDay < 9 * 60 + 15 || minuteOfDay > 15 * 60 + 30) return null;
    time = Math.floor((traded - intraday.offset) / intraday.size) * intraday.size + intraday.offset;
  } else {
    const day = Math.floor((traded + IST_SECONDS) / DAY);
    // 1 January 1970 was a Thursday, so (day + 3) % 7 counts days since Monday
    time = (timeframe === "1w" ? day - ((day + 3) % 7) : day) * DAY;
  }
  if (last && time < last.time) return null;

  const { price } = quote;
  const high = intraday ? price : (quote.dayHigh ?? price);
  const low = intraday ? price : (quote.dayLow ?? price);

  if (!last || time > last.time) {
    const open = intraday ? price : (quote.dayOpen ?? price);
    return { time, open, high, low, close: price, volume: intraday ? quote.quantity : quote.dayVolume };
  }
  return {
    time,
    open: last.open,
    high: Math.max(last.high, high),
    low: Math.min(last.low, low),
    close: price,
    volume: timeframe === "1d" ? quote.dayVolume : last.volume,
  };
}
