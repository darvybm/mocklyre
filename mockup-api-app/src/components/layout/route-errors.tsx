import type { RouteObject } from "react-router";

import { RouteError } from "./RouteError";

/** The routes, each with RouteError for its failures, so an error lands as close as possible. */
export function withRouteErrors(routes: RouteObject[]): RouteObject[] {
  return routes.map((route) =>
    route.index
      ? { ...route, errorElement: route.errorElement ?? <RouteError /> }
      : {
          ...route,
          errorElement: route.errorElement ?? <RouteError />,
          children: route.children && withRouteErrors(route.children),
        },
  );
}
