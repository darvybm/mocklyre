import { FIELD } from "../lib/api.mjs";

export const about = "Of several records created at once with the same unique value, only one gets in.";

const ROUNDS = 60;
const RIVALS = 10;

export async function run({ project, send, check, note }) {
  await project.resource(
    "/users",
    [
      { ...FIELD, name: "id", type: "UUID", unique: true },
      { ...FIELD, name: "email", type: "STRING", unique: true },
    ],
    { records: [] },
  );
  let repeated = 0;
  let worst = 1;
  let failed = 0;
  for (let round = 0; round < ROUNDS; round++) {
    const body = { email: `user${round}@example.com` };
    const answers = await Promise.all(
      Array.from({ length: RIVALS }, () => send({ method: "POST", path: `${project.mock}/users`, body })),
    );
    const created = answers.filter(({ status }) => status === 201).length;
    failed += answers.filter(({ status }) => status !== 201 && status !== 409).length;
    if (created !== 1) repeated++;
    worst = Math.max(worst, created);
  }
  note(`${ROUNDS} rounds of ${RIVALS} requests with the same email`);
  check("the rest are refused with 409", failed === 0, failed ? `${failed} other answers` : "");
  check("only one is created", repeated === 0, repeated ? `not in ${repeated} of ${ROUNDS} rounds, up to ${worst} with the same email` : "");
}
