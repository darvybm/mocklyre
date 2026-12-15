import { FIELD, ID } from "../lib/api.mjs";
import { figures } from "../lib/http.mjs";

export const about = "A resource with the most records it may keep (100 000) answers within half a second.";

const RECORDS = 99_000;

export async function run({ project, load, check, note }) {
  const resource = await project.resource("/products", [
    ID,
    { ...FIELD, name: "name", type: "STRING", generator: "commerce.productName" },
    { ...FIELD, name: "price", type: "NUMBER", generator: "commerce.price", args: [5, 500, 2] },
    { ...FIELD, name: "stock", type: "INTEGER", generator: "number.int", args: [0, 200] },
  ]);
  const started = performance.now();
  await project.regenerate(resource, RECORDS);
  note(`${RECORDS} records generated in ${((performance.now() - started) / 1000).toFixed(1)} s`);
  const uses = {
    // Right after the list is made, before the database has gathered statistics on it.
    "one record": (i) => ({ path: `/${(i % RECORDS) + 1}` }),
    "first page": () => ({ path: "" }),
    "last page": () => ({ path: `?page=${RECORDS / 100}&size=100` }),
    sorted: () => ({ path: "?sort=price,desc" }),
    filtered: (i) => ({ path: `?stock=${i % 200}` }),
    "text search": () => ({ path: "?q=cotton" }),
    "create a record": () => ({ path: "", method: "POST", body: { name: "New", price: 1, stock: 1 } }),
    "change a record": (i) => ({ path: `/${(i % RECORDS) + 1}`, method: "PATCH", body: { stock: 5 } }),
  };
  for (const [name, make] of Object.entries(uses)) {
    const clients = name === "create a record" ? 1 : 5;
    const result = await load({
      clients,
      seconds: 6,
      make: (i) => {
        const request = make(i);
        return { ...request, path: `${project.mock}/products${request.path}` };
      },
    });
    note(`${name}, ${clients} clients: ${figures(result)}`);
    check(`${name}: answered`, result.unexpected(200, 201) === 0);
    check(`${name}: within 500 ms`, result.p95 <= 500, `p95 ${result.p95} ms`);
  }
}
