import { db } from "./db";
import type { DataLocale } from "./resource-data";

/** The data language of a project; Mexican Spanish when it has none yet. */
export const localeOf = (projectId: string): DataLocale =>
  db.state.projects.find((project) => project.id === projectId)?.settings.dataLocale ?? "ES_MX";
