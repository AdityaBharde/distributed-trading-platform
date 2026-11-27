// One WebSocket for the whole app, shared by every component that wants live prices. Browser only.
import type { FeedStatus, Quote } from "@/lib/market";

type QuoteListener = (quote: Quote) => void;
/** null = not connected to our server. */
type StatusListener = (status: FeedStatus | null) => void;

type ServerMessage = ({ type: "status" } & FeedStatus) | { type: "quotes"; quotes: Quote[] };

const HEARTBEAT_TIMEOUT_MS = 25_000; // the server sends a status every 10 seconds
const MAX_BACKOFF_MS = 30_000;

const quoteListeners = new Map<string, Set<QuoteListener>>();
const statusListeners = new Set<StatusListener>();

let socket: WebSocket | null = null;
let connecting = false;
let attempts = 0;
let reconnectTimer: ReturnType<typeof setTimeout> | undefined;
let heartbeatTimer: ReturnType<typeof setTimeout> | undefined;

function wanted(): boolean {
  return quoteListeners.size > 0;
}

function send(action: "subscribe" | "unsubscribe", symbols: string[]) {
  if (socket?.readyState === WebSocket.OPEN && symbols.length > 0) {
    socket.send(JSON.stringify({ action, symbols }));
  }
}

function publishStatus(status: FeedStatus | null) {
  statusListeners.forEach((listener) => listener(status));
}

function scheduleReconnect() {
  if (!wanted() || reconnectTimer) return;
  // Exponential backoff with jitter, so browsers do not all return at the same instant after a restart
  const delay = Math.min(MAX_BACKOFF_MS, 1000 * 2 ** attempts++) * (0.5 + Math.random() / 2);
  reconnectTimer = setTimeout(() => {
    reconnectTimer = undefined;
    void connect();
  }, delay);
}

/** A connection that stopped delivering is dead even if the browser has not noticed. */
function expectHeartbeat() {
  clearTimeout(heartbeatTimer);
  heartbeatTimer = setTimeout(() => socket?.close(), HEARTBEAT_TIMEOUT_MS);
}

async function connect() {
  if (socket || connecting || !wanted()) return;
  connecting = true;
  try {
    // A ticket works once, so every connection attempt needs a new one
    const response = await fetch("/api/ws-ticket", { method: "POST" });
    if (response.status === 401) return; // signed out: stop trying
    if (!response.ok) return scheduleReconnect();
    const { url } = (await response.json()) as { url: string };
    if (!wanted()) return;

    const next = new WebSocket(url);
    socket = next;
    next.onopen = () => {
      attempts = 0;
      expectHeartbeat();
      send("subscribe", [...quoteListeners.keys()]);
    };
    next.onmessage = (event) => {
      expectHeartbeat();
      const message = JSON.parse(event.data as string) as ServerMessage;
      if (message.type === "status") publishStatus(message);
      else message.quotes.forEach((quote) => quoteListeners.get(quote.symbol)?.forEach((listener) => listener(quote)));
    };
    next.onclose = () => {
      if (socket !== next) return;
      socket = null;
      clearTimeout(heartbeatTimer);
      publishStatus(null);
      scheduleReconnect();
    };
  } catch {
    scheduleReconnect();
  } finally {
    connecting = false;
  }
}

function disconnect() {
  clearTimeout(reconnectTimer);
  clearTimeout(heartbeatTimer);
  reconnectTimer = undefined;
  const current = socket;
  socket = null; // its onclose is then ignored
  current?.close();
}

/** Live quotes for one symbol. Call the returned function to stop. */
export function subscribeQuotes(symbol: string, onQuote: QuoteListener, onStatus: StatusListener): () => void {
  let listeners = quoteListeners.get(symbol);
  if (!listeners) {
    listeners = new Set();
    quoteListeners.set(symbol, listeners);
    send("subscribe", [symbol]);
  }
  listeners.add(onQuote);
  statusListeners.add(onStatus);
  void connect();

  return () => {
    statusListeners.delete(onStatus);
    listeners.delete(onQuote);
    if (listeners.size === 0 && quoteListeners.get(symbol) === listeners) {
      quoteListeners.delete(symbol);
      send("unsubscribe", [symbol]);
    }
    if (!wanted()) disconnect();
  };
}
