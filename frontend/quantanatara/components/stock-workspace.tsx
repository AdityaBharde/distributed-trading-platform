"use client";

import { useRouter } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import { PriceChart, type ChartType } from "@/components/price-chart";
import { buttonVariants } from "@/components/ui/button";
import {
  isIntraday,
  TIMEFRAMES,
  type CandleData,
  type FeedStatus,
  type Quote,
  type Summary,
  type Timeframe,
} from "@/lib/market";
import { subscribeQuotes } from "@/lib/market-socket";
import { errorMessage } from "@/lib/schemas";

const CHART_TYPES: ChartType[] = ["candles", "line", "area"];
const RELOAD_LIVE_MS = 60_000;

const money = new Intl.NumberFormat("en-IN", { minimumFractionDigits: 2, maximumFractionDigits: 2 });

function format(value: number | null | undefined): string {
  return value == null ? "-" : money.format(value);
}

function feedLabel(status: FeedStatus | null): string {
  if (!status) return "Connecting to live prices...";
  if (!status.configured) return "Live prices unavailable (no market data token)";
  if (!status.connected) return "Market feed disconnected";
  if (status.stale) return "Delayed: no recent data from the market";
  return status.marketOpen ? "Live" : "Market closed";
}

export function StockWorkspace({ symbol }: { symbol: string }) {
  const router = useRouter();
  const [timeframe, setTimeframe] = useState<Timeframe>("1d");
  const [type, setType] = useState<ChartType>("candles");
  const [data, setData] = useState<CandleData | null>(null);
  const [summary, setSummary] = useState<Summary | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [quote, setQuote] = useState<Quote | null>(null);
  const [status, setStatus] = useState<FeedStatus | null>(null);
  const [reload, setReload] = useState(0);

  const getJson = useCallback(
    async <T,>(url: string, signal: AbortSignal): Promise<T> => {
      const response = await fetch(url, { signal });
      if (response.status === 401) {
        router.replace("/login");
        router.refresh();
      }
      if (!response.ok) throw new Error(await errorMessage(response));
      return (await response.json()) as T;
    },
    [router],
  );

  useEffect(() => {
    const controller = new AbortController();
    const query = new URLSearchParams({ symbol, tf: timeframe });
    getJson<CandleData>(`/api/candles?${query}`, controller.signal)
      .then((result) => {
        setData(result);
        setError(null);
      })
      .catch((failure: Error) => {
        if (!controller.signal.aborted) setError(failure.message || "Could not load the chart.");
      });
    return () => controller.abort();
  }, [getJson, symbol, timeframe, reload]);

  useEffect(() => {
    const controller = new AbortController();
    getJson<Summary>(`/api/candles/summary?${new URLSearchParams({ symbol })}`, controller.signal)
      .then(setSummary)
      .catch(() => {}); // the chart's error message covers an unreachable server
    return () => controller.abort();
  }, [getJson, symbol, reload]);

  useEffect(() => {
    let wasConnected = false;
    let dropped = false;
    return subscribeQuotes(symbol, setQuote, (next) => {
      setStatus(next);
      // After a reconnect (for example a service restart) fetch what was missed
      if (next && dropped) {
        dropped = false;
        setReload((n) => n + 1);
      }
      if (!next && wasConnected) dropped = true;
      wasConnected = next !== null;
    });
  }, [symbol]);

  // While trading, replace the locally extended intraday bar with the server's candles every minute
  const live = isIntraday(timeframe) && status?.connected && status.marketOpen;
  useEffect(() => {
    if (!live) return;
    const timer = setInterval(() => setReload((n) => n + 1), RELOAD_LIVE_MS);
    return () => clearInterval(timer);
  }, [live]);

  const current = quote ?? summary?.quote ?? null;
  const price = current?.price ?? summary?.lastClose ?? null;
  const reference = current ? current.previousClose : (summary?.previousClose ?? null);
  const change = price != null && reference ? price - reference : null;
  const shown = data?.timeframe === timeframe ? data : null; // never draw one timeframe's bars as another's

  const stats: [string, string][] = [
    ["Day range", `${format(quote?.dayLow ?? summary?.dayLow)} - ${format(quote?.dayHigh ?? summary?.dayHigh)}`],
    ["52-week range", `${format(summary?.week52Low)} - ${format(summary?.week52High)}`],
    [
      summary?.historyFrom ? `Range since ${summary.historyFrom}` : "Full range",
      `${format(summary?.historyLow)} - ${format(summary?.historyHigh)}`,
    ],
  ];

  return (
    <section className="flex flex-col gap-4" aria-label="Prices">
      <div className="flex flex-wrap items-baseline gap-3">
        <span className="text-3xl font-semibold tabular-nums">{format(price)}</span>
        {change != null && reference != null && (
          <span className={`text-sm tabular-nums ${change >= 0 ? "text-green-600" : "text-red-600"}`}>
            {change >= 0 ? "+" : ""}
            {money.format(change)} ({((change / reference) * 100).toFixed(2)}%)
          </span>
        )}
        <span role="status" className="text-xs text-muted-foreground">
          {feedLabel(status)}
          {!current && summary?.lastDate && ` · last close ${summary.lastDate}`}
        </span>
      </div>

      <div className="flex flex-wrap justify-between gap-2">
        <div className="flex gap-1" role="group" aria-label="Timeframe">
          {TIMEFRAMES.map((option) => (
            <button
              key={option}
              type="button"
              aria-pressed={option === timeframe}
              onClick={() => setTimeframe(option)}
              className={buttonVariants({ variant: option === timeframe ? "default" : "outline", size: "sm" })}
            >
              {option}
            </button>
          ))}
        </div>
        <div className="flex gap-1" role="group" aria-label="Chart type">
          {CHART_TYPES.map((option) => (
            <button
              key={option}
              type="button"
              aria-pressed={option === type}
              onClick={() => setType(option)}
              className={`${buttonVariants({ variant: option === type ? "default" : "outline", size: "sm" })} capitalize`}
            >
              {option}
            </button>
          ))}
        </div>
      </div>

      {error && (
        <div className="flex items-center gap-3">
          <p role="alert" className="text-sm text-destructive">{error}</p>
          <button
            type="button"
            onClick={() => setReload((n) => n + 1)}
            className={buttonVariants({ variant: "outline", size: "sm" })}
          >
            Try again
          </button>
        </div>
      )}
      {shown?.notice && <p className="text-sm text-muted-foreground">{shown.notice}</p>}
      {!shown && !error && <p className="text-sm text-muted-foreground">Loading chart...</p>}

      <PriceChart bars={shown?.candles ?? NO_BARS} timeframe={timeframe} type={type} quote={quote} />

      <dl className="grid grid-cols-1 gap-4 sm:grid-cols-3">
        {stats.map(([label, value]) => (
          <div key={label}>
            <dt className="text-xs text-muted-foreground">{label}</dt>
            <dd className="text-sm font-medium tabular-nums">{value}</dd>
          </div>
        ))}
      </dl>
      {shown?.adjusted && (
        <p className="text-xs text-muted-foreground">Daily prices are adjusted for splits and bonuses.</p>
      )}
    </section>
  );
}

const NO_BARS: CandleData["candles"] = []; // a stable reference, so the chart is not redrawn on every render
