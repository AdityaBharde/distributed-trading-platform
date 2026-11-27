import { callAsUser, problem, relay } from "@/lib/server/bff";

export async function GET(request: Request) {
  const symbol = new URL(request.url).searchParams.get("symbol") ?? "";
  try {
    return relay(await callAsUser(request, `/market/candles/summary?${new URLSearchParams({ symbol })}`));
  } catch {
    return problem(503, "The service is unavailable. Try again shortly.");
  }
}
