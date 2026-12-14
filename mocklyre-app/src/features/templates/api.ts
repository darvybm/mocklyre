import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";

import { api, request, type Schemas } from "@/lib/api/client";

export type TemplateSummary = Schemas["TemplateSummary"];

/** Where a template is offered: the "new" of each kind of piece that has a gallery. */
export type Gallery = "resource" | "endpoint" | "webhook";

/** The templates offered in a gallery, fetched once it opens. */
export function useTemplates(gallery: Gallery, enabled: boolean) {
  return useQuery({
    queryKey: ["templates", gallery] as const,
    queryFn: () => request(api.GET("/api/templates", { params: { query: { kind: gallery } } })),
    enabled,
    staleTime: Infinity,
  });
}

/**
 * Adds a template's pieces to the project, with the values it asks for. A template can bring
 * resources, p-endpoints and webhooks at once, so every list of the project is refreshed.
 */
export function useAddTemplate(projectId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ id, variables }: { id: string; variables: Record<string, string> }) =>
      request(
        api.POST("/api/projects/{projectId}/templates/{templateId}", {
          params: { path: { projectId, templateId: id } },
          body: { variables },
        }),
      ),
    onSuccess: () => void queryClient.invalidateQueries(),
  });
}
