import { callAsUser, problem, relay } from "@/lib/server/bff";

export async function GET(request: Request) {
  // Only the symbol is passed on, re-encoded, so the browser cannot add other parameters
  const symbol = new URL(request.url).searchParams.get("symbol") ?? "";
  if (!symbol) return problem(400, "Unknown symbol");
  try {
    return relay(await callAsUser(request, `/analytics/indicators?${new URLSearchParams({ symbol })}`));
  } catch {
    return problem(503, "The service is unavailable. Try again shortly.");
  }
}
