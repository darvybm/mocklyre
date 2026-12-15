import { FIELD, ID } from "../lib/api.mjs";
import { figures } from "../lib/http.mjs";

export const about = "A resource many clients write to at once leaves the other projects answering.";

export async function run({ project, api, load, check, note, pick }) {
  const busy = await project.resource("/orders", [ID, { ...FIELD, name: "note", type: "STRING" }], { records: [] });
  const other = await api.project("stress other project");
  try {
    await other.resource("/books", [ID, { ...FIELD, name: "title", type: "STRING", generator: "book.title" }]);
    const read = () => ({ path: `${other.mock}/books/1` });
    const alone = await load({ clients: 5, seconds: 5, make: read });
    const [writes, reads] = await Promise.all([
      load({
        clients: pick(60, 200),
        seconds: 10,
        make: (i) => ({ method: "POST", path: `${project.mock}/orders`, body: { note: `n${i}` } }),
      }),
      load({ clients: 5, seconds: 10, make: read }),
    ]);
    note(`reads of another project, alone: ${figures(alone)}`);
    note(`reads of another project, meanwhile: ${figures(reads)}`);
    note(`writes to the busy one: ${figures(writes)}`);
    const kept = await project.count(busy);
    check("every record is created", writes.unexpected(201) === 0 && kept === writes.total, `${kept} of ${writes.total}`);
    check("the other project is answered", reads.unexpected(200) === 0);
    check("and quickly", reads.p95 < 300, `p95 ${reads.p95} ms, ${alone.p95} ms alone`);
  } finally {
    await other.remove();
  }
}
