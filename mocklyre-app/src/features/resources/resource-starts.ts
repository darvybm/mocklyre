/** How a new resource starts: blank, or from a pasted JSON example. */
export const STARTS = ["blank", "json"] as const;
export type Start = (typeof STARTS)[number];

/** How the resource is used: with routes of its own, or as data its endpoints read. */
export const USES = ["api", "data"] as const;
export type Use = (typeof USES)[number];
