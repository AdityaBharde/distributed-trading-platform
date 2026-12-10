import type { IndicatorPoint, SignalData } from "@/lib/market";

const number = new Intl.NumberFormat("en-IN", { minimumFractionDigits: 2, maximumFractionDigits: 2 });

function show(value: number | null | undefined, suffix = ""): string {
  return value == null ? "Not enough history" : `${number.format(value)}${suffix}`;
}

/** Short "what this means" text, written for someone seeing the indicator for the first time. */
function readings(p: IndicatorPoint): { name: string; value: string; meaning: string }[] {
  const rsiText =
    p.rsi14 == null
      ? "Needs 15 days of prices."
      : p.rsi14 >= 70
        ? "Above 70: the price rose unusually fast recently."
        : p.rsi14 <= 30
          ? "Below 30: the price fell unusually fast recently."
          : "Between 30 and 70: no extreme.";
  const macdText =
    p.macd == null || p.macdSignal == null
      ? "Needs 35 days of prices."
      : p.macd > p.macdSignal
        ? "MACD above its signal line: short-term momentum is up."
        : "MACD below its signal line: short-term momentum is down.";
  return [
    { name: "SMA 20 / 50 / 200", value: `${show(p.sma20)} / ${show(p.sma50)} / ${show(p.sma200)}`, meaning: "Average close of the last 20, 50 and 200 days. Price above an average means it trades above its recent norm." },
    { name: "EMA 12 / 26", value: `${show(p.ema12)} / ${show(p.ema26)}`, meaning: "Averages that weigh recent days more, so they react faster than SMAs." },
    { name: "RSI 14", value: show(p.rsi14), meaning: `Speed of recent gains versus losses, from 0 to 100. ${rsiText}` },
    { name: "MACD (12, 26, 9)", value: `${show(p.macd)} · signal ${show(p.macdSignal)}`, meaning: `EMA 12 minus EMA 26. ${macdText}` },
    { name: "Bollinger Bands (20, 2)", value: `${show(p.bbLower)} - ${show(p.bbUpper)}`, meaning: "20-day average plus and minus two standard deviations. Most closes fall inside; outside is unusual." },
    { name: "ATR 14", value: show(p.atr14), meaning: "Average daily price range, including gaps. Higher means more volatile; often used to size stop-losses." },
    { name: "Relative volume", value: show(p.relVolume20, "x"), meaning: "Today's volume divided by the average of the previous 20 days. 2x or more is unusual." },
  ];
}

const BADGE: Record<string, string> = {
  BULLISH: "bg-green-600/15 text-green-700 dark:text-green-400",
  BEARISH: "bg-red-600/15 text-red-700 dark:text-red-400",
  NEUTRAL: "bg-muted text-muted-foreground",
};

export function IndicatorPanel({ data }: { data: SignalData | null }) {
  if (!data) return <p className="text-sm text-muted-foreground">Loading indicators...</p>;

  return (
    <section className="flex flex-col gap-4" aria-label="Indicators and signals">
      <div className="flex flex-wrap items-baseline justify-between gap-2">
        <h2 className="text-lg font-semibold">Indicators and signals</h2>
        {data.asOf && <span className="text-xs text-muted-foreground">As of close on {data.asOf}</span>}
      </div>

      {data.notice && <p className="text-sm text-muted-foreground">{data.notice}</p>}

      {data.latest && (
        <>
          <div>
            <h3 className="mb-2 text-sm font-medium">Signals today</h3>
            {data.signals.length === 0 ? (
              <p className="text-sm text-muted-foreground">No signal rule matched on the latest day.</p>
            ) : (
              <ul className="flex flex-col gap-3">
                {data.signals.map((signal) => (
                  <li key={signal.code} className="rounded-md border p-3">
                    <div className="flex items-center gap-2">
                      <span className={`rounded px-1.5 py-0.5 text-xs font-medium ${BADGE[signal.direction]}`}>
                        {signal.direction.toLowerCase()}
                      </span>
                      <span className="text-sm font-medium">{signal.title}</span>
                    </div>
                    <p className="mt-1 text-sm text-muted-foreground">{signal.explanation}</p>
                  </li>
                ))}
              </ul>
            )}
          </div>

          <dl className="grid grid-cols-1 gap-3 md:grid-cols-2">
            {readings(data.latest).map((r) => (
              <div key={r.name} className="rounded-md border p-3">
                <dt className="text-xs text-muted-foreground">{r.name}</dt>
                <dd className="text-sm font-medium tabular-nums">{r.value}</dd>
                <dd className="mt-1 text-xs text-muted-foreground">{r.meaning}</dd>
              </div>
            ))}
          </dl>
        </>
      )}

      <p className="text-xs text-muted-foreground">{data.disclaimer}</p>
    </section>
  );
}
