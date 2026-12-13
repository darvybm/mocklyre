import { http, HttpResponse } from "msw";

import type { Schemas } from "@/lib/api/client";

import { db } from "../db";
import { notFound, readJson, sessionUser, unauthorized } from "../http";
import { nameTaken, newProject } from "./projects";

type TemplateSummary = Schemas["TemplateSummary"];

/** The templates the server comes with, as it lists them (see resources/templates). */
const TEMPLATES: TemplateSummary[] = [
  {
    id: "autenticacion-jwt",
    kind: "project",
    title: "Autenticación con JWT",
    description:
      "Login con usuario y contraseña, perfil que pide el token, renovarlo y cerrar sesión, con sus errores.",
    category: "autenticación",
    icon: "lock",
    tags: ["login", "jwt", "sesión"],
    resources: 0,
    endpoints: 4,
    streams: 0,
    webhooks: 0,
    variables: [
      { key: "email", label: "Correo que entra", defaultValue: "ana@ejemplo.com", options: null },
      { key: "password", label: "Contraseña que entra", defaultValue: "secreto123", options: null },
    ],
  },
  {
    id: "tienda-online",
    kind: "project",
    title: "Tienda online",
    description:
      "Catálogo de productos, pedidos que se guardan al crearlos y pagarlos, y un cupón de descuento para probar el carrito.",
    category: "comercio",
    icon: "cart",
    tags: ["e-commerce", "catálogo", "pedidos"],
    resources: 2,
    endpoints: 5,
    streams: 0,
    webhooks: 0,
    variables: [
      { key: "storeName", label: "Nombre de la tienda", defaultValue: "Mi tienda", options: null },
      { key: "currency", label: "Moneda", defaultValue: "MXN", options: ["MXN", "USD", "EUR"] },
      { key: "coupon", label: "Cupón válido", defaultValue: "DESCUENTO10", options: null },
    ],
  },
];

/** The name a template's project takes: its own, with a number when the user has it already. */
function freeName(user: Parameters<typeof nameTaken>[0], name: string) {
  let candidate = name;
  for (let number = 2; nameTaken(user, candidate); number++) {
    candidate = `${name} (${number})`;
  }
  return candidate;
}

export const templateHandlers = [
  http.get("/api/templates", () => (sessionUser() ? HttpResponse.json(TEMPLATES) : unauthorized())),

  // The mock creates the project empty: the pieces a template brings are the server's to make.
  http.post("/api/templates/:id/projects", async ({ params, request }) => {
    const user = sessionUser();
    if (!user) {
      return unauthorized();
    }
    const template = TEMPLATES.find((candidate) => candidate.id === params.id);
    if (!template) {
      return notFound("Template");
    }
    const body = await readJson<Schemas["TemplateProjectRequest"]>(request);
    if (body instanceof Response) {
      return body;
    }
    const name = freeName(
      user,
      template.id === "tienda-online"
        ? (body.variables?.storeName?.trim() ?? "") || "Mi tienda"
        : "Autenticación",
    );
    const project = newProject(user, {
      name,
      description: `${template.title}, creado desde la plantilla.`,
      color: null,
      icon: null,
    });
    db.state.projects.push(project);
    db.commit();
    const response: Schemas["ImportResponse"] = {
      format: "YAML",
      source: "MOCKLYRE",
      projectName: name,
      items: [],
      warnings: [],
      projectId: project.id,
    };
    return HttpResponse.json(response);
  }),
];
