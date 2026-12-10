"use client";

import { useRouter } from "next/navigation";
import { useCallback, useEffect, useMemo, useState } from "react";
import { IndicatorPanel } from "@/components/indicator-panel";
import { PriceChart, type ChartLine, type ChartType } from "@/components/price-chart";
import { buttonVariants } from "@/components/ui/button";
import {
  TIMEFRAMES,
  type CandleData,
  type IndicatorPoint,
  type IndicatorSeries,
  type SignalData,
  type Summary,
  type Timeframe,
} from "@/lib/market";
import { errorMessage } from "@/lib/schemas";

const CHART_TYPES: ChartType[] = ["candles", "line", "area"];

// Each toggle draws one or more lines from the stored indicator values
type Overlay = { id: string; label: string; lines: { key: keyof IndicatorPoint; color: string; dashed?: boolean }[]; pane?: 1; guides?: number[] };
const OVERLAYS: Overlay[] = [
  { id: "sma20", label: "SMA 20", lines: [{ key: "sma20", color: "#f59e0b" }] },
  { id: "sma50", label: "SMA 50", lines: [{ key: "sma50", color: "#8b5cf6" }] },
  { id: "sma200", label: "SMA 200", lines: [{ key: "sma200", color: "#0ea5e9" }] },
  { id: "ema", label: "EMA 12/26", lines: [{ key: "ema12", color: "#ec4899" }, { key: "ema26", color: "#14b8a6" }] },
  {
    id: "bb",
    label: "Bollinger",
    lines: [
      { key: "bbUpper", color: "#64748b", dashed: true },
      { key: "bbMiddle", color: "#94a3b8" },
      { key: "bbLower", color: "#64748b", dashed: true },
    ],
  },
  { id: "rsi", label: "RSI", lines: [{ key: "rsi14", color: "#7c3aed" }], pane: 1, guides: [30, 70] },
];

/** Turns the chosen overlays into chart lines. Warm-up days (null) are simply left out of a line. */
function toLines(points: IndicatorPoint[], chosen: Set<string>): ChartLine[] {
  return OVERLAYS.filter((o) => chosen.has(o.id)).flatMap((o) =>
    o.lines.map((line, i) => ({
      id: `${o.id}-${line.key}`,
      color: line.color,
      dashed: line.dashed,
      pane: o.pane,
      guides: i === 0 ? o.guides : undefined,
      points: points.flatMap((p) => {
        const value = p[line.key];
        return typeof value === "number" ? [{ time: p.time, value }] : [];
      }),
    })),
  );
}
const NO_BARS: CandleData["candles"] = []; // a stable reference, so the chart is not redrawn on every render

const money = new Intl.NumberFormat("en-IN", { minimumFractionDigits: 2, maximumFractionDigits: 2 });

function format(value: number | null | undefined): string {
  return value == null ? "-" : money.format(value);
}

export function StockWorkspace({ symbol }: { symbol: string }) {
  const router = useRouter();
  const [timeframe, setTimeframe] = useState<Timeframe>("1d");
  const [type, setType] = useState<ChartType>("candles");
  const [data, setData] = useState<CandleData | null>(null);
  const [summary, setSummary] = useState<Summary | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [reload, setReload] = useState(0);
  const [indicators, setIndicators] = useState<IndicatorSeries | null>(null);
  const [signals, setSignals] = useState<SignalData | null>(null);
  const [chosen, setChosen] = useState<Set<string>>(() => new Set(["sma50", "sma200"]));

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

  // Indicators come from analytics-service. If it is down, the price chart still works without them.
  useEffect(() => {
    const controller = new AbortController();
    const query = new URLSearchParams({ symbol });
    getJson<IndicatorSeries>(`/api/indicators?${query}`, controller.signal)
      .then(setIndicators)
      .catch(() => setIndicators(null));
    getJson<SignalData>(`/api/signals?${query}`, controller.signal)
      .then(setSignals)
      .catch(() => {
        if (!controller.signal.aborted) {
          setSignals({ symbol, asOf: null, notice: "Indicators are unavailable right now.", latest: null, signals: [], disclaimer: "Educational project, not investment advice." });
        }
      });
    return () => controller.abort();
  }, [getJson, symbol, reload]);

  // Indicators are daily values: drawing them on weekly bars would put them on the wrong dates
  const lines = useMemo(
    () => (timeframe === "1d" && indicators ? toLines(indicators.points, chosen) : []),
    [indicators, chosen, timeframe],
  );

  const toggle = (id: string) =>
    setChosen((previous) => {
      const next = new Set(previous);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });

  const price = summary?.lastClose ?? null;
  const previous = summary?.previousClose ?? null;
  const change = price != null && previous ? price - previous : null;
  const shown = data?.timeframe === timeframe ? data : null; // never draw one timeframe's bars as another's

  const stats: [string, string][] = [
    ["Day range", `${format(summary?.dayLow)} - ${format(summary?.dayHigh)}`],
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
        {change != null && previous != null && (
          <span className={`text-sm tabular-nums ${change >= 0 ? "text-green-600" : "text-red-600"}`}>
            {change >= 0 ? "+" : ""}
            {money.format(change)} ({((change / previous) * 100).toFixed(2)}%)
          </span>
        )}
        {summary?.lastDate && (
          <span className="text-xs text-muted-foreground">End of day · last close {summary.lastDate}</span>
        )}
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

      <div className="flex flex-wrap items-center gap-1" role="group" aria-label="Indicators on the chart">
        {OVERLAYS.map((overlay) => (
          <button
            key={overlay.id}
            type="button"
            aria-pressed={chosen.has(overlay.id)}
            disabled={timeframe !== "1d"}
            onClick={() => toggle(overlay.id)}
            className={buttonVariants({ variant: chosen.has(overlay.id) ? "secondary" : "ghost", size: "sm" })}
          >
            {overlay.label}
          </button>
        ))}
        {timeframe !== "1d" && <span className="text-xs text-muted-foreground">Indicators show on the 1d chart.</span>}
      </div>

      <PriceChart bars={shown?.candles ?? NO_BARS} timeframe={timeframe} type={type} lines={lines} />

      <dl className="grid grid-cols-1 gap-4 sm:grid-cols-3">
        {stats.map(([label, value]) => (
          <div key={label}>
            <dt className="text-xs text-muted-foreground">{label}</dt>
            <dd className="text-sm font-medium tabular-nums">{value}</dd>
          </div>
        ))}
      </dl>
      {shown?.adjusted && (
        <p className="text-xs text-muted-foreground">Prices are adjusted for splits and bonuses.</p>
      )}

      <IndicatorPanel data={signals} />
    </section>
  );
}
