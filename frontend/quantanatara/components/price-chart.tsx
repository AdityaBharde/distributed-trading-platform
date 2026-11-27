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
import type { Bar, Timeframe } from "@/lib/market";

export type ChartType = "candles" | "line" | "area";

const UP = "#16a34a";
const DOWN = "#dc2626";
const LINE = "#2563eb";

type Props = { bars: Bar[]; timeframe: Timeframe; type: ChartType };

type Series = { price: ISeriesApi<"Candlestick" | "Line" | "Area">; volume: ISeriesApi<"Histogram"> };

function pricePoint(bar: Bar, type: ChartType) {
  const time = bar.time as UTCTimestamp; // midnight UTC of the trading date
  return type === "candles"
    ? { time, open: bar.open, high: bar.high, low: bar.low, close: bar.close }
    : { time, value: bar.close };
}

function volumePoint(bar: Bar) {
  return {
    time: bar.time as UTCTimestamp,
    value: bar.volume,
    color: bar.close >= bar.open ? `${UP}66` : `${DOWN}66`,
  };
}

export function PriceChart({ bars, timeframe, type }: Props) {
  const container = useRef<HTMLDivElement>(null);
  const chart = useRef<IChartApi | null>(null);
  const series = useRef<Series | null>(null);
  const fitted = useRef<string>("");

  // Effects run in this order: build the chart, then load the history into it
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
    series.current.price.setData(bars.map((bar) => pricePoint(bar, type)));
    series.current.volume.setData(bars.map(volumePoint));
    // Zoom to fit once per timeframe, so changing only the chart type keeps the view sensible
    if (bars.length > 0 && fitted.current !== timeframe) {
      chart.current?.timeScale().fitContent();
      fitted.current = timeframe;
    }
  }, [bars, timeframe, type]);

  return <div ref={container} className="h-[420px] w-full" role="img" aria-label={`Price chart, ${timeframe}`} />;
}
