// Leaves a compressed copy (.gz) next to each text file of the built app, for a server that sends
// them as they are, such as Mocklyre's own (AppPagesConfig). Images and fonts are already
// compressed. Run it after the build: pnpm build && pnpm compress
import { readdir, readFile, writeFile } from "node:fs/promises";
import { extname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { promisify } from "node:util";
import { constants, gzip } from "node:zlib";

const DIST = fileURLToPath(new URL("../dist", import.meta.url));
const TEXT = new Set([".js", ".css", ".html", ".svg", ".webmanifest", ".json"]);

/** Below this a compressed copy saves next to nothing. */
const MIN_BYTES = 1024;

const entries = await readdir(DIST, { recursive: true, withFileTypes: true });
const sizes = await Promise.all(
  entries
    .filter((entry) => entry.isFile() && TEXT.has(extname(entry.name)))
    .map(async (entry) => {
      const file = join(entry.parentPath, entry.name);
      const content = await readFile(file);
      if (content.length < MIN_BYTES) return null;
      const compressed = await promisify(gzip)(content, { level: constants.Z_BEST_COMPRESSION });
      await writeFile(`${file}.gz`, compressed);
      return { before: content.length, after: compressed.length };
    }),
);

const done = sizes.filter((size) => size !== null);
const total = (key) => done.reduce((sum, size) => sum + size[key], 0);
const kilobytes = (bytes) => `${Math.round(bytes / 1024)} KB`;
console.log(
  `Compressed ${done.length} files: ${kilobytes(total("before"))} to ${kilobytes(total("after"))}`,
);
