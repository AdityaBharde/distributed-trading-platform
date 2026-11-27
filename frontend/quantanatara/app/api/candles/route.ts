import { TIMEFRAMES } from "@/lib/market";
import { callAsUser, problem, relay } from "@/lib/server/bff";

export async function GET(request: Request) {
  // Only symbol and tf are passed on, re-encoded, so the browser cannot add other parameters
  const params = new URL(request.url).searchParams;
  const symbol = params.get("symbol") ?? "";
  const tf = params.get("tf") ?? "1d";
  if (!symbol || !(TIMEFRAMES as readonly string[]).includes(tf)) return problem(400, "Unknown symbol or timeframe");
  try {
    return relay(await callAsUser(request, `/market/candles?${new URLSearchParams({ symbol, tf })}`));
  } catch {
    return problem(503, "The service is unavailable. Try again shortly.");
  }
}
