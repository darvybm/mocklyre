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
    galleries: ["project", "endpoint"],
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
    scenarios: 0,
    variables: [
      { key: "email", label: "Correo que entra", defaultValue: "ana@ejemplo.com", options: null },
      { key: "password", label: "Contraseña que entra", defaultValue: "secreto123", options: null },
    ],
  },
  {
    id: "tienda-online",
    kind: "project",
    galleries: ["project"],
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
    scenarios: 0,
    variables: [
      { key: "storeName", label: "Nombre de la tienda", defaultValue: "Mi tienda", options: null },
      { key: "currency", label: "Moneda", defaultValue: "MXN", options: ["MXN", "USD", "EUR"] },
      { key: "coupon", label: "Cupón válido", defaultValue: "DESCUENTO10", options: null },
    ],
  },
  ...pieceTemplates(),
];

/** A few of the templates the server offers for adding to a project, one or two per gallery. */
function pieceTemplates(): TemplateSummary[] {
  const base = { streams: 0, scenarios: 0, tags: [] as string[] };
  return [
    {
      ...base,
      id: "recurso-usuarios",
      kind: "resource",
      galleries: ["resource"],
      title: "Usuarios",
      description:
        "Personas con nombre, correo, avatar, rol y si están activas, con su CRUD completo.",
      category: "datos",
      icon: "user",
      resources: 1,
      endpoints: 0,
      webhooks: 0,
      variables: [],
    },
    {
      ...base,
      id: "recurso-tareas",
      kind: "resource",
      galleries: ["resource"],
      title: "Tareas",
      description:
        "Pendientes con título, prioridad, fecha límite y si están hechas, para una lista de tareas.",
      category: "productividad",
      icon: "task",
      resources: 1,
      endpoints: 0,
      webhooks: 0,
      variables: [],
    },
    {
      ...base,
      id: "pasarela-pagos",
      kind: "project",
      galleries: ["project", "endpoint", "webhook"],
      title: "Pagos tipo pasarela",
      description:
        "Cobros que se guardan al crearlos, una tarjeta que siempre se rechaza, reembolsos y un webhook de pago completado.",
      category: "pagos",
      icon: "card",
      resources: 1,
      endpoints: 4,
      webhooks: 1,
      variables: [
        { key: "currency", label: "Moneda", defaultValue: "MXN", options: ["MXN", "USD", "EUR"] },
        {
          key: "declinedCard",
          label: "Tarjeta que se rechaza",
          defaultValue: "4000000000000002",
          options: null,
        },
        {
          key: "webhookUrl",
          label: "URL que recibe el webhook",
          defaultValue: "https://example.com/webhooks/pagos",
          options: null,
        },
      ],
    },
    {
      ...base,
      id: "latido-programado",
      kind: "webhook",
      galleries: ["webhook"],
      title: "Latido programado",
      description:
        "Un aviso cada minuto para comprobar que tu app recibe, valida la firma y responde a tiempo. Llega pausado.",
      category: "pruebas",
      icon: "clock",
      resources: 0,
      endpoints: 0,
      webhooks: 1,
      variables: [
        {
          key: "webhookUrl",
          label: "URL que lo recibe",
          defaultValue: "https://example.com/webhooks/latido",
          options: null,
        },
      ],
    },
  ];
}

/** The name a template's project takes: its own, with a number when the user has it already. */
function freeName(user: Parameters<typeof nameTaken>[0], name: string) {
  let candidate = name;
  for (let number = 2; nameTaken(user, candidate); number++) {
    candidate = `${name} (${number})`;
  }
  return candidate;
}

export const templateHandlers = [
  http.get("/api/templates", ({ request }) => {
    if (!sessionUser()) {
      return unauthorized();
    }
    const kind = new URL(request.url).searchParams.get("kind");
    return HttpResponse.json(
      kind ? TEMPLATES.filter((template) => template.galleries.includes(kind)) : TEMPLATES,
    );
  }),

  // Like a new project from a template, the mock answers without creating the pieces.
  http.post("/api/projects/:projectId/templates/:id", ({ params }) => {
    if (!sessionUser()) {
      return unauthorized();
    }
    const template = TEMPLATES.find((candidate) => candidate.id === params.id);
    if (!template) {
      return notFound("Template");
    }
    const response: Schemas["ImportResponse"] = {
      format: "YAML",
      source: "MOCKLYRE",
      projectName: null,
      items: [],
      warnings: [],
      projectId: null,
    };
    return HttpResponse.json(response);
  }),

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
