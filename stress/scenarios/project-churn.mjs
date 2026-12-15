import { figures } from "../lib/http.mjs";

export const about = "Projects made from a template and deleted while they are called leave nothing behind.";
export const needsDocker = true;

export async function run({ api, target, load, check, note, pick }) {
  const rows = async () =>
    target.sql(
      "SELECT (SELECT count(*) FROM projects) || ' projects, ' || (SELECT count(*) FROM resources) || ' resources, '" +
        " || (SELECT count(*) FROM mock_endpoints) || ' endpoints'",
    );
  const before = await rows();
  const odd = {};
  const problems = [];
  let calls = 0;
  await Promise.all(
    Array.from({ length: pick(4, 12) }, async () => {
      for (let i = 0; i < pick(5, 15); i++) {
        try {
          const { project } = await create(api);
          const calling = load({
            clients: 5,
            seconds: 1.5,
            make: () => ({ path: `/m/${project.publicId}/products` }),
            onAnswer: ({ status }) => {
              calls++;
              if (status !== 200 && status !== 404) odd[status] = (odd[status] ?? 0) + 1;
            },
          });
          await new Promise((resolve) => setTimeout(resolve, 700));
          await api.call("DELETE", `/api/projects/${project.id}`);
          await calling;
        } catch (error) {
          problems.push(error.message.slice(0, 200));
        }
      }
    }),
  );
  note(`${calls} calls meanwhile`);
  check("every project is created and deleted", problems.length === 0, `${problems.length} problems ${problems[0] ?? ""}`);
  check("calls find the project or a 404", Object.keys(odd).length === 0, JSON.stringify(odd));
  const after = await rows();
  check("nothing is left behind", after === before, `before ${before}; after ${after}`);
}

async function create(api) {
  const made = await api.call("POST", "/api/templates/tienda-online/projects", {
    variables: { storeName: `Churn ${Math.random().toString(36).slice(2)}` },
  });
  const id = made.projectId ?? made.project?.id;
  if (!id) throw new Error(`no project id in ${JSON.stringify(Object.keys(made))}`);
  return { project: await api.call("GET", `/api/projects/${id}`) };
}
