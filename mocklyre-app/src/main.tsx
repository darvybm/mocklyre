import "@/styles/globals.css";
import "@/i18n";

import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { z } from "zod";

import { App } from "@/app/App";
import { initTheme } from "@/lib/theme";

async function prepare() {
  initTheme();
  // Written inline (not through a shared constant) so production builds can drop this branch
  // and never ship the mocks.
  if (import.meta.env.DEV && import.meta.env.VITE_USE_MOCKS === "true") {
    const { startMocking } = await import("@/mocks/browser");
    await startMocking();
  }
}

// Zod would probe for eval to compile its parsers, which the server's Content-Security-Policy
// refuses and the browser reports as an error; parsing without it is fast enough here.
z.config({ jitless: true });

const rootElement = document.getElementById("root");
if (!rootElement) {
  throw new Error("Missing #root element in index.html");
}

void prepare().then(() => {
  createRoot(rootElement).render(
    <StrictMode>
      <App />
    </StrictMode>,
  );
});
