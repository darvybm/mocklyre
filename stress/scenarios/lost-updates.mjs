import { FIELD, ID } from "../lib/api.mjs";

export const about = "Clients that change different fields of a record at once do not undo each other.";

const ROUNDS = 60;
const FIELDS = Array.from({ length: 8 }, (_, i) => `f${i}`);

export async function run({ project, send, check, note }) {
  await project.resource("/carts", [ID, ...FIELDS.map((name) => ({ ...FIELD, name, type: "INTEGER" }))], {
    records: [Object.fromEntries([["id", 1], ...FIELDS.map((name) => [name, 0])])],
  });
  const path = `${project.mock}/carts/1`;
  let lost = 0;
  let failed = 0;
  let rounds = 0;
  for (let round = 1; round <= ROUNDS; round++) {
    const answers = await Promise.all(
      FIELDS.map((name) => send({ method: "PATCH", path, body: { [name]: round } })),
    );
    failed += answers.filter(({ status }) => status !== 200).length;
    const record = JSON.parse((await send({ path })).text);
    const missing = FIELDS.filter((name, i) => answers[i].status === 200 && record[name] !== round).length;
    lost += missing;
    if (missing) rounds++;
  }
  note(`${ROUNDS} rounds of ${FIELDS.length} PATCH, each one of another field`);
  check("every change is answered 200", failed === 0, failed ? `${failed} were not` : "");
  check(
    "every change answered 200 is kept",
    lost === 0,
    lost ? `${lost} of ${ROUNDS * FIELDS.length} lost, in ${rounds} rounds` : "",
  );
}
