import { callAsUser, isSameOrigin, problem, relay, websocketUrl } from "@/lib/server/bff";

// The browser cannot read its own token (httpOnly), so this server exchanges it for a single-use ticket and
// returns the address of the live-price socket.
export async function POST(request: Request) {
  if (!isSameOrigin(request)) return problem(403, "Cross-site request refused");
  try {
    const response = await callAsUser(request, "/market/ws-ticket", { method: "POST" });
    if (!response.ok) return relay(response);
    const { ticket } = (await response.json()) as { ticket: string };
    return Response.json(
      { url: websocketUrl(`/market/ws/market?ticket=${encodeURIComponent(ticket)}`) },
      { headers: { "Cache-Control": "no-store" } },
    );
  } catch {
    return problem(503, "The service is unavailable. Try again shortly.");
  }
}
