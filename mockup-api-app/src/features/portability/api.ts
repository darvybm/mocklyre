import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";

import { api, request, type Schemas } from "@/lib/api/client";

export type ExportRequest = Schemas["ExportRequest"];
export type ImportResponse = Schemas["ImportResponse"];
export type ImportItem = Schemas["ImportItem"];
export type ImportAction = Schemas["ImportAction"];
export type PortableWarning = Schemas["PortableWarning"];

/**
 * A MockupAPI document of some pieces of the project, or of all of it, written again whenever the
 * format or the records choice changes; never kept, so it always shows the project as it is.
 */
export function useExportDocument(projectId: string, body: ExportRequest, enabled: boolean) {
  return useQuery({
    queryKey: ["projects", projectId, "export", body],
    queryFn: () =>
      request(
        api.POST("/api/projects/{projectId}/export", { params: { path: { projectId } }, body }),
      ),
    enabled,
    gcTime: 0,
    staleTime: 0,
  });
}

/**
 * Reads a document into the project, or into a new one without a project id. With `preview` it
 * only tells what would happen; otherwise everything the project shows is read again.
 */
export function useImport(projectId: string | null) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (body: Schemas["ImportRequest"] & { file?: File }) =>
      body.file
        ? importFile(projectId, body.file, { preview: body.preview, actions: body.actions })
        : projectId
          ? request(
              api.POST("/api/projects/{projectId}/import", {
                params: { path: { projectId } },
                body,
              }),
            )
          : request(api.POST("/api/projects/import", { body })),
    onSuccess: (_, body) =>
      body.preview ? undefined : queryClient.invalidateQueries({ queryKey: ["projects"] }),
  });
}

/**
 * Sends a document file as it is, with the options next to it: the server reads it as it arrives
 * and streams its records to the database, so a large file never goes through the browser as text.
 */
function importFile(projectId: string | null, file: File, options: Schemas["ImportOptions"]) {
  const form = new FormData();
  form.append("file", file);
  form.append("options", new Blob([JSON.stringify(options)], { type: "application/json" }));
  // The form goes as it is (the body below only names its parts); the browser writes its boundary.
  const sent = { body: { file: file.name, options }, bodySerializer: () => form };
  return projectId
    ? request(
        api.POST("/api/projects/{projectId}/import/file", {
          params: { path: { projectId } },
          ...sent,
        }),
      )
    : request(api.POST("/api/projects/import/file", sent));
}

/**
 * Downloads the document as a file the server writes as it reads the records, so a project with
 * many of them never sits whole in memory, here or there.
 */
export async function downloadExport(projectId: string, body: ExportRequest, filename: string) {
  const { data } = await api.POST("/api/projects/{projectId}/export/file", {
    params: { path: { projectId } },
    body,
    parseAs: "blob",
  });
  if (!data) throw new Error("export failed");
  saveBlob(filename, data);
}

/** Saves text as a file the browser downloads. */
export function download(filename: string, content: string) {
  const type = filename.endsWith(".json") ? "application/json" : "application/yaml";
  saveBlob(filename, new Blob([content], { type }));
}

function saveBlob(filename: string, blob: Blob) {
  const url = URL.createObjectURL(blob);
  const link = document.createElement("a");
  link.href = url;
  link.download = filename;
  link.click();
  URL.revokeObjectURL(url);
}
