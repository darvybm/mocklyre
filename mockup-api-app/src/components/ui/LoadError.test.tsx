import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http } from "msw";
import { createMemoryRouter } from "react-router";
import { RouterProvider } from "react-router/dom";
import { afterEach, describe, expect, it, vi } from "vitest";

import { ApiError } from "@/lib/api/api-error";
import { renderApp } from "@/test/render";
import { problem, server } from "@/test/server";

import { LoadError, OFFLINE_RETRY_MS } from "./LoadError";

/** The first render loads the lazy routes cold, which takes a few seconds on a busy machine. */
const COLD = { timeout: 15_000 };

function show(props: Partial<Parameters<typeof LoadError>[0]> & { error: unknown }) {
  const router = createMemoryRouter(
    [{ path: "*", element: <LoadError what="No pudimos cargar los recursos." {...props} /> }],
    { initialEntries: ["/app/projects/p1/resources"] },
  );
  return render(<RouterProvider router={router} />);
}

afterEach(() => {
  vi.useRealTimers();
});

describe("LoadError", () => {
  it("says the server is unreachable and tries again on its own", async () => {
    vi.useFakeTimers();
    const onRetry = vi.fn<() => void>();
    show({ error: ApiError.network(new TypeError("Failed to fetch")), onRetry });

    expect(screen.getByRole("heading", { name: "No hay conexión con el servidor" })).toBeVisible();
    expect(screen.getByText(/No pudimos cargar los recursos\. Comprueba/)).toBeVisible();
    expect(onRetry).not.toHaveBeenCalled();

    await act(async () => {
      vi.advanceTimersByTime(OFFLINE_RETRY_MS * 2);
    });

    expect(onRetry).toHaveBeenCalledTimes(2);
  });

  it("offers to copy the details of a server failure", async () => {
    const user = userEvent.setup();
    const writeText = vi.fn<(text: string) => Promise<void>>().mockResolvedValue(undefined);
    Object.defineProperty(navigator, "clipboard", { value: { writeText }, configurable: true });
    const onRetry = vi.fn<() => void>();
    show({ error: new ApiError(503, { title: "Service Unavailable" }), onRetry });

    expect(screen.getByRole("heading", { name: "Algo falló en el servidor" })).toBeVisible();
    await user.click(screen.getByRole("button", { name: "Reintentar" }));
    await user.click(screen.getByRole("button", { name: "Copiar detalle" }));

    expect(onRetry).toHaveBeenCalledOnce();
    expect(writeText).toHaveBeenCalledWith(
      expect.stringContaining("Status: 503\nType: http-503\nError: Service Unavailable\n"),
    );
    expect(writeText.mock.calls[0]?.[0]).toContain("Page: /app/projects/p1/resources");
    expect(await screen.findByRole("button", { name: "Copiado" })).toBeVisible();
  });

  it("leads back when the thing is gone, and to the projects without access", () => {
    const { unmount } = show({
      error: new ApiError(404),
      onRetry: vi.fn<() => void>(),
      back: { to: "/app/projects/p1/endpoints", label: "Volver a p-endpoints" },
    });

    expect(screen.getByRole("heading", { name: "Esto ya no existe" })).toBeVisible();
    expect(screen.getByRole("link", { name: "Volver a p-endpoints" })).toHaveAttribute(
      "href",
      "/app/projects/p1/endpoints",
    );
    expect(screen.queryByRole("button", { name: "Reintentar" })).not.toBeInTheDocument();
    unmount();

    show({ error: new ApiError(403), onRetry: vi.fn<() => void>() });

    expect(screen.getByRole("heading", { name: "No tienes acceso a esto" })).toBeVisible();
    expect(screen.getByRole("link", { name: "Ir a tus proyectos" })).toHaveAttribute(
      "href",
      "/app/projects",
    );
  });
});

describe("a view whose data fails to load", COLD, () => {
  it("explains the failure in place of the content", async () => {
    server.use(
      http.get("*/api/me", () =>
        Response.json({
          id: "8b1f1c4e-2f4a-4a51-9a63-1d4b3c2e7f10",
          name: "Ana Torres",
          username: "ana",
          email: "ana@example.com",
          role: "USER",
          enabled: true,
        }),
      ),
      http.get("*/api/projects", () => problem(500, "internal-error", { title: "Boom" })),
    );

    renderApp("/app/projects");

    expect(
      await screen.findByRole("heading", { name: "Algo falló en el servidor" }, COLD),
    ).toBeVisible();
    expect(screen.getByText(/No pudimos cargar tus proyectos\./)).toBeVisible();
  });
});
