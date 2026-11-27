"use client";

import {
  AreaSeries,
  CandlestickSeries,
  createChart,
  HistogramSeries,
  LineSeries,
  type IChartApi,
  type ISeriesApi,
  type UTCTimestamp,
} from "lightweight-charts";
import { useEffect, useRef } from "react";
import { IST_SECONDS, isIntraday, mergeQuote, type Bar, type Quote, type Timeframe } from "@/lib/market";

export type ChartType = "candles" | "line" | "area";

const UP = "#16a34a";
const DOWN = "#dc2626";
const LINE = "#2563eb";

type Props = { bars: Bar[]; timeframe: Timeframe; type: ChartType; quote: Quote | null };

type Series = { price: ISeriesApi<"Candlestick" | "Line" | "Area">; volume: ISeriesApi<"Histogram"> };

/** The chart library shows UTC, so intraday times are shifted to read as Indian time. Daily times are dates. */
function chartTime(bar: Bar, timeframe: Timeframe): UTCTimestamp {
  return (isIntraday(timeframe) ? bar.time + IST_SECONDS : bar.time) as UTCTimestamp;
}

function pricePoint(bar: Bar, timeframe: Timeframe, type: ChartType) {
  const time = chartTime(bar, timeframe);
  return type === "candles"
    ? { time, open: bar.open, high: bar.high, low: bar.low, close: bar.close }
    : { time, value: bar.close };
}

function volumePoint(bar: Bar, timeframe: Timeframe) {
  return {
    time: chartTime(bar, timeframe),
    value: bar.volume,
    color: bar.close >= bar.open ? `${UP}66` : `${DOWN}66`,
  };
}

export function PriceChart({ bars, timeframe, type, quote }: Props) {
  const container = useRef<HTMLDivElement>(null);
  const chart = useRef<IChartApi | null>(null);
  const series = useRef<Series | null>(null);
  const lastBar = useRef<Bar | undefined>(undefined);
  const fitted = useRef<string>("");

  // Effects run in this order: build the chart, load the history, then apply the live quote
  useEffect(() => {
    const created = createChart(container.current!, {
      autoSize: true,
      layout: { background: { color: "transparent" }, textColor: "#6b7280" },
      grid: { vertLines: { color: "#80808026" }, horzLines: { color: "#80808026" } },
      rightPriceScale: { borderVisible: false },
      timeScale: { borderVisible: false },
    });
    const price =
      type === "candles"
        ? created.addSeries(CandlestickSeries, {
            upColor: UP,
            downColor: DOWN,
            wickUpColor: UP,
            wickDownColor: DOWN,
            borderVisible: false,
          })
        : type === "line"
          ? created.addSeries(LineSeries, { color: LINE, lineWidth: 2 })
          : created.addSeries(AreaSeries, { lineColor: LINE, topColor: `${LINE}55`, bottomColor: `${LINE}05` });
    // Volume sits on its own hidden scale in the bottom fifth
    const volume = created.addSeries(HistogramSeries, { priceScaleId: "", priceFormat: { type: "volume" } });
    volume.priceScale().applyOptions({ scaleMargins: { top: 0.8, bottom: 0 } });
    price.priceScale().applyOptions({ scaleMargins: { top: 0.05, bottom: 0.25 } });

    chart.current = created;
    series.current = { price, volume };
    fitted.current = "";
    return () => {
      created.remove();
      chart.current = null;
      series.current = null;
    };
  }, [type]);

  useEffect(() => {
    if (!series.current) return;
    series.current.price.setData(bars.map((bar) => pricePoint(bar, timeframe, type)));
    series.current.volume.setData(bars.map((bar) => volumePoint(bar, timeframe)));
    lastBar.current = bars.at(-1);
    chart.current?.applyOptions({ timeScale: { timeVisible: isIntraday(timeframe) } });
    // Zoom to fit once per timeframe; a periodic reload must not undo the user's zooming
    if (bars.length > 0 && fitted.current !== timeframe) {
      chart.current?.timeScale().fitContent();
      fitted.current = timeframe;
    }
  }, [bars, timeframe, type]);

  useEffect(() => {
    if (!series.current || !quote) return;
    const bar = mergeQuote(lastBar.current, quote, timeframe);
    if (!bar) return;
    lastBar.current = bar;
    series.current.price.update(pricePoint(bar, timeframe, type));
    series.current.volume.update(volumePoint(bar, timeframe));
  }, [quote, bars, timeframe, type]);

  return <div ref={container} className="h-[420px] w-full" role="img" aria-label={`Price chart, ${timeframe}`} />;
}
