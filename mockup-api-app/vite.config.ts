/// <reference types="vitest/config" />
import { fileURLToPath, URL } from "node:url";

import mdx from "@mdx-js/rollup";
import rehypeShiki, { type RehypeShikiOptions } from "@shikijs/rehype";
import tailwindcss from "@tailwindcss/vite";
import react from "@vitejs/plugin-react";
import { msw } from "msw/vite";
import icons from "unplugin-icons/vite";
import remarkGfm from "remark-gfm";
import { defineConfig, loadEnv, type Plugin } from "vite";
import svgr from "vite-plugin-svgr";

// Paths answered by the Spring Boot server. In production the Cloudflare Worker routes them;
// in development the Vite server forwards them, so the browser always sees a single origin.
const SERVER_PATHS = ["/api", "/m", "/v3/api-docs", "/swagger-ui"];

/**
 * MDX for the documentation pages, except when a page is imported as text (`?raw`, for the
 * portal's search): the MDX plugin drops the query before its own filter, so it would compile
 * those too.
 */
function docsPages(): Plugin {
  const { transform } = mdx({
    providerImportSource: "@mdx-js/react",
    remarkPlugins: [remarkGfm],
    rehypePlugins: [
      [
        rehypeShiki,
        {
          themes: { light: "github-light", dark: "github-dark-dimmed" },
          defaultColor: false,
          // A `title="..."` after the language is the block's title, for its header.
          parseMetaString: (meta) => {
            const title = /title="([^"]+)"/.exec(meta)?.[1];
            return title ? { title } : {};
          },
          transformers: [
            {
              pre(node) {
                node.properties["data-language"] = this.options.lang;
                const title: unknown = this.options.meta?.title;
                if (typeof title === "string") node.properties["data-title"] = title;
              },
            },
          ],
        } satisfies RehypeShikiOptions,
      ],
    ],
  });
  if (typeof transform !== "function") throw new Error("The MDX plugin has no transform");
  return {
    name: "docs-pages",
    enforce: "pre",
    // Only the code goes on: the plugin makes no source map unless asked for one.
    async transform(code, id) {
      if (id.includes("?raw")) return null;
      const result = await transform.call(this, code, id);
      return result && typeof result === "object" ? { code: result.code } : null;
    },
  };
}

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), "");
  const serverUrl = env.API_PROXY_TARGET ?? "http://localhost:8080";

  return {
    plugins: [
      // The documentation portal's pages (src/docs) are MDX: Markdown with React components.
      // Code blocks are highlighted here, at build time, in both themes at once; the page picks
      // the colors with CSS, so no highlighter ships to the browser.
      docsPages(),
      react({ include: /\.(mdx|js|jsx|ts|tsx)$/ }),
      tailwindcss(),
      svgr(),
      // Icons are compiled into React components at build time; only the ones used ship.
      icons({ compiler: "jsx", jsx: "react" }),
      // Serves the Mock Service Worker script in development only (see src/mocks).
      { ...msw({ mode: "worker-only" }), apply: "serve" },
    ],
    resolve: {
      alias: { "@": fileURLToPath(new URL("./src", import.meta.url)) },
    },
    build: {
      rolldownOptions: {
        output: {
          // Libraries change far less often than the app, so they get their own long-lived chunks
          // that browsers keep cached across releases.
          codeSplitting: {
            groups: [
              { name: "react", test: /node_modules[\\/](react|react-dom|scheduler)[\\/]/ },
              { name: "router", test: /node_modules[\\/]react-router/ },
              { name: "query", test: /node_modules[\\/]@tanstack[\\/]/ },
              { name: "i18n", test: /node_modules[\\/](i18next|react-i18next)/ },
              { name: "radix", test: /node_modules[\\/](@radix-ui|radix-ui|@floating-ui)/ },
            ],
          },
        },
      },
    },
    server: {
      port: 5173,
      strictPort: true,
      proxy: Object.fromEntries(SERVER_PATHS.map((path) => [path, { target: serverUrl }])),
    },
    test: {
      environment: "jsdom",
      setupFiles: ["./src/test/setup.ts"],
      css: true,
      restoreMocks: true,
    },
  };
});
