// WebSocket clients in a process of their own: one process cannot read for hundreds of them fast
// enough, and the stream would seem slower than it is.
//
// Started by scenarios/websocket-fanout.mjs with the address, how many clients, and the seconds to
// wait and to count. It sends its parent what each client saw.

const [url, count, settle, seconds] = process.argv.slice(2);
const clients = Array.from({ length: Number(count) }, () => {
  const client = { events: 0, opened: false, cut: false, kept: [] };
  const socket = new WebSocket(url);
  socket.onopen = () => (client.opened = true);
  socket.onclose = () => (client.cut = true);
  socket.onerror = () => {};
  socket.onmessage = ({ data }) => {
    if (!counting) return;
    client.events++;
    if (client.kept.length < 1000) client.kept.push(data);
  };
  return client;
});
let counting = false;
setTimeout(() => (counting = true), settle * 1000);
setTimeout(() => process.send(clients, () => process.exit()), (Number(settle) + Number(seconds)) * 1000);
