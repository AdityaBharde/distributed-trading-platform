// F4 load test: many WebSocket clients against market-service. Needs Node 22+ (built-in WebSocket).
//
//   ACCESS_TOKEN=<a valid access token> node backend/load-tests/ws-load.mjs
//
// Optional: CLIENTS (1000), SECONDS (60), SYMBOLS (RELIANCE,TCS,INFY),
// BASE (http://localhost:8082, the service itself: through the gateway the per-user rate limit would apply).
// Outside market hours only status messages and cached quotes arrive.

const base = process.env.BASE ?? "http://localhost:8082";
const token = process.env.ACCESS_TOKEN;
const clients = Number(process.env.CLIENTS ?? 1000);
const seconds = Number(process.env.SECONDS ?? 60);
const symbols = (process.env.SYMBOLS ?? "RELIANCE,TCS,INFY").split(",");

if (!token) {
  console.error("Set ACCESS_TOKEN");
  process.exit(1);
}

const stats = { opened: 0, failed: 0, droppedEarly: 0, status: 0, quotes: 0 };
const sockets = [];
let finishing = false;

async function openClient() {
  const response = await fetch(`${base}/ws-ticket`, { method: "POST", headers: { Authorization: `Bearer ${token}` } });
  if (!response.ok) throw new Error(`ticket: HTTP ${response.status}`);
  const { ticket } = await response.json();

  await new Promise((resolve, reject) => {
    const socket = new WebSocket(`${base.replace(/^http/, "ws")}/ws/market?ticket=${ticket}`);
    let open = false;
    socket.onopen = () => {
      open = true;
      stats.opened++;
      sockets.push(socket);
      socket.send(JSON.stringify({ action: "subscribe", symbols }));
      resolve();
    };
    socket.onmessage = (event) => {
      const message = JSON.parse(event.data);
      if (message.type === "status") stats.status++;
      else stats.quotes += message.quotes.length;
    };
    socket.onerror = () => {
      if (!open) reject(new Error("connect failed"));
    };
    socket.onclose = () => {
      if (open && !finishing) stats.droppedEarly++;
    };
  });
}

const started = Date.now();
const BATCH = 50;
for (let done = 0; done < clients; done += BATCH) {
  const results = await Promise.allSettled(Array.from({ length: Math.min(BATCH, clients - done) }, openClient));
  for (const result of results) {
    if (result.status === "rejected") {
      stats.failed++;
      if (stats.failed <= 3) console.error(result.reason.message);
    }
  }
}
console.log(`Connected ${stats.opened}/${clients} in ${Date.now() - started} ms. Holding for ${seconds} s...`);

await new Promise((resolve) => setTimeout(resolve, seconds * 1000));
finishing = true;
sockets.forEach((socket) => socket.close());

console.log(stats);
const passed = stats.opened === clients && stats.droppedEarly === 0;
console.log(passed ? "PASS" : "FAIL");
process.exit(passed ? 0 : 1);
