import { FIELD, ID } from "../lib/api.mjs";
import { figures } from "../lib/http.mjs";

export const about = "While a list is generated again, readers see the old one or the new one, never half of it.";

export async function run({ project, load, check, note, pick }) {
  const SIZES = pick([20_000, 5_000], [99_000, 50_000]);
  const resource = await project.resource("/books", [
    ID,
    { ...FIELD, name: "title", type: "STRING", generator: "commerce.productName" },
  ]);
  await project.regenerate(resource, SIZES[0]);
  let running = true;
  const generating = (async () => {
    for (let i = 1; i <= 8; i++) await project.regenerate(resource, SIZES[i % 2]);
    running = false;
  })();
  const seen = {};
  const readers = [];
  while (running) {
    readers.push(
      await load({
        clients: pick(10, 40),
        seconds: 1,
        make: () => ({ path: `${project.mock}/books?size=20` }),
        onAnswer: ({ status, headers, text }) => {
          const what = status === 200 ? `${headers["x-total-count"]} records, ${JSON.parse(text).length} on the page` : status;
          seen[what] = (seen[what] ?? 0) + 1;
        },
      }),
    );
  }
  await generating;
  note(`while it ran: ${figures(readers.sort((a, b) => b.max - a.max)[0])} in its slowest second`);
  const expected = SIZES.map((size) => `${size} records, 20 on the page`);
  const others = Object.entries(seen).filter(([what]) => !expected.includes(what));
  check("every read finds a whole list", others.length === 0, others.map(([what, count]) => `${count}x ${what}`).slice(0, 6).join("; "));
}
