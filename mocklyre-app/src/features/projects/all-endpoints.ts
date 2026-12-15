import { api, request } from "@/lib/api/client";

/** The most the server gives per page. */
const PAGE_SIZE = 100;

/** A project's endpoints, sorted by path, gathered from as many pages as they take. */
export async function fetchAllEndpoints(projectId: string) {
  const page = (number: number) =>
    request(
      api.GET("/api/projects/{projectId}/endpoints", {
        params: {
          path: { projectId },
          query: { page: number, size: PAGE_SIZE, sort: ["pathTemplate,asc", "method,asc"] },
        },
      }),
    );
  const first = await page(0);
  const rest = await Promise.all(
    Array.from({ length: Math.max(0, first.totalPages - 1) }, (_, index) => page(index + 1)),
  );
  return { ...first, content: [first, ...rest].flatMap((one) => one.content) };
}
