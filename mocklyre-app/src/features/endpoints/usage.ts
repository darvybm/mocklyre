import { useQuery } from "@tanstack/react-query";

import { api, type Schemas } from "@/lib/api/client";

/** Requests an endpoint received per day, and how they went, over the last days. */
export type EndpointUsage = Schemas["EndpointUsage"];

export type UsageReport = Schemas["UsageReportResponse"];

export const USAGE_DAYS = 7;

/**
 * Usage of a project's endpoints over the last days. When the report cannot be read, the app shows
 * that there is no data instead of an error: usage is extra information, never the main content.
 */
export function useProjectUsage(projectId: string) {
  return useQuery({
    queryKey: ["projects", projectId, "usage", USAGE_DAYS],
    enabled: Boolean(projectId),
    staleTime: 60_000,
    retry: false,
    queryFn: async (): Promise<UsageReport | null> => {
      const { data } = await api.GET("/api/projects/{projectId}/usage", {
        params: { path: { projectId }, query: { days: USAGE_DAYS } },
      });
      return data ?? null;
    },
    select: (report) =>
      report
        ? {
            days: report.days,
            byEndpoint: new Map(report.endpoints.map((usage) => [usage.endpointId, usage])),
          }
        : null,
  });
}

/** Share of the requests, as a whole percentage. */
export const share = (part: number, total: number) =>
  total === 0 ? 0 : Math.round((part / total) * 100);

/** Short day names for the report, such as "lun 1 dic", read in UTC like the report dates. */
export function dayLabels(days: string[], locale: string): string[] {
  const format = new Intl.DateTimeFormat(locale, {
    weekday: "short",
    day: "numeric",
    month: "short",
    timeZone: "UTC",
  });
  return days.map((day) => format.format(new Date(`${day}T00:00:00Z`)));
}
