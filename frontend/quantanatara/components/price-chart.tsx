"use client";

import {
  AreaSeries,
  CandlestickSeries,
  createChart,
  HistogramSeries,
  LineSeries,
  LineStyle,
  type IChartApi,
  type ISeriesApi,
  type UTCTimestamp,
} from "lightweight-charts";
import { useEffect, useRef } from "react";
import type { Bar, Timeframe } from "@/lib/market";

export type ChartType = "candles" | "line" | "area";

/** An extra line, e.g. a moving average. pane 0 shares the price scale; pane 1 is a separate panel below (RSI). */
export type ChartLine = {
  id: string;
  color: string;
  points: { time: number; value: number }[];
  pane?: 0 | 1;
  dashed?: boolean;
  guides?: number[]; // horizontal reference levels, e.g. RSI 30 and 70
};

const NO_LINES: ChartLine[] = [];

const UP = "#16a34a";
const DOWN = "#dc2626";
const LINE = "#2563eb";

type Props = { bars: Bar[]; timeframe: Timeframe; type: ChartType; lines?: ChartLine[] };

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

export function PriceChart({ bars, timeframe, type, lines = NO_LINES }: Props) {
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

  // Indicator lines live on the same chart. When they change, remove the old ones and add the new ones.
  // Declared after the effects above, so on a chart-type change the chart is rebuilt first, then lines are added.
  useEffect(() => {
    const current = chart.current;
    if (!current) return;
    const added = lines.map((line) => {
      const series = current.addSeries(
        LineSeries,
        {
          color: line.color,
          lineWidth: 1,
          lineStyle: line.dashed ? LineStyle.Dashed : LineStyle.Solid,
          priceLineVisible: false,
          lastValueVisible: false,
          crosshairMarkerVisible: false,
        },
        line.pane ?? 0,
      );
      series.setData(line.points.map((p) => ({ time: p.time as UTCTimestamp, value: p.value })));
      for (const price of line.guides ?? []) {
        series.createPriceLine({ price, color: "#9ca3af", lineWidth: 1, lineStyle: LineStyle.Dotted, axisLabelVisible: true, title: "" });
      }
      return series;
    });
    if (current.panes().length > 1) current.panes()[1].setHeight(110);
    return () => {
      if (chart.current !== current) return; // the whole chart was already removed (type change or unmount)
      for (const series of added) current.removeSeries(series);
      while (current.panes().length > 1) current.removePane(current.panes().length - 1);
    };
  }, [lines, type]);

  return <div ref={container} className="h-[420px] w-full" role="img" aria-label={`Price chart, ${timeframe}`} />;
}
