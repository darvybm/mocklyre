<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/brand/logo-dark-bg.svg">
    <img src="docs/brand/logo.svg" alt="Mocklyre" height="56">
  </picture>
</p>

<p align="center">
  Self-hosted platform to simulate the flow of your data: mock REST APIs with realistic records,
  live streams, webhooks and whole scenarios, ready while the real backend is being built.
</p>

<p align="center">
  <a href="https://github.com/darvybm/mocklyre/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/darvybm/mocklyre/ci.yml?branch=main&style=flat-square&label=CI&labelColor=0E1116" alt="CI status"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-E66933?style=flat-square&labelColor=0E1116" alt="MIT License"></a>
  <img src="https://img.shields.io/badge/status-MVP-E66933?style=flat-square&labelColor=0E1116" alt="Status: MVP">
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Java_21-0E1116?style=for-the-badge&logo=openjdk&logoColor=white" alt="Java 21">
  <img src="https://img.shields.io/badge/Spring_Boot_4-0E1116?style=for-the-badge&logo=springboot&logoColor=6DB33F" alt="Spring Boot 4">
  <img src="https://img.shields.io/badge/PostgreSQL_18-0E1116?style=for-the-badge&logo=postgresql&logoColor=4169E1" alt="PostgreSQL 18">
  <img src="https://img.shields.io/badge/React_19-0E1116?style=for-the-badge&logo=react&logoColor=61DAFB" alt="React 19">
  <img src="https://img.shields.io/badge/TypeScript-0E1116?style=for-the-badge&logo=typescript&logoColor=3178C6" alt="TypeScript">
  <img src="https://img.shields.io/badge/Tailwind_CSS-0E1116?style=for-the-badge&logo=tailwindcss&logoColor=06B6D4" alt="Tailwind CSS">
</p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/brand/banner-dark.png">
    <img src="docs/brand/banner-light.png" alt="Your backend, before it exists: mock APIs, live streams, webhooks and whole scenarios" width="100%">
  </picture>
</p>

## Table of contents

- [What it does](#what-it-does)
- [Architecture](#architecture)
- [Self-hosting](#self-hosting)
- [Getting started](#getting-started)
- [Project structure](#project-structure)
- [Development](#development)
- [Roadmap](#roadmap)
- [Contributing](#contributing)
- [License](#license)

## What it does

Create a project and call its API right away at a base URL such as
`https://your-host/m/k3x9q2/books`. Any client can use it: a web or mobile app, Postman, a test
suite, a script or another backend. When the real service is ready, only the base URL changes.

**APIs**

- **Resources**: describe the data once (or paste a JSON example) and get a full CRUD with
  pagination, filters, sorting, relations with `_expand`, and realistic records from a data
  generator in Spanish, English or Portuguese.
- **p-endpoints**: any route and method, with several responses chosen by rules on headers, query,
  path or body, response templates with request variables, and responses that read or write a
  resource's records.
- **For your tests**: HMAC signature checks, failing the first N calls, and a control API to see
  what each endpoint received and reset it.
- **Behavior**: simulated latency and failures, per-project authentication (API key, Bearer JWT or
  Basic), CORS, and a configurable contract (pagination style, envelope, naming, error format).

**Beyond request and response**

- **Streams** over Server-Sent Events and WebSocket, with sources, event types, rhythm, recording
  and replay, and chaos on the connection and the data.
- **Webhooks** sent to your app when a record changes, a stream emits, on a schedule or by hand,
  signed, with retries and chaos such as duplicates, delays and broken payloads.
- **Scenarios** that switch the whole project at once (slow network, flaky server, empty data,
  expired session) and sequences that change them over time.
- **Connectors** that also deliver events to HTTP, Kafka, RabbitMQ, NATS, Redis, MQTT and
  PostgreSQL.

**Around the project**

- **Templates** to start a project or add ready-made resources, services and webhooks, such as a
  store, a JWT login or a payment gateway.
- **Import and export**: OpenAPI, Swagger, Postman and cURL in; whole projects or single pieces as
  JSON or YAML, with or without records, in and out.
- **Live inspector**, an in-app **console**, **snapshots** of the data, and **documentation** of
  each project that can be shared by a public link, plus a documentation portal at `/docs`.
- **Accounts and roles**: users manage their own projects, administrators manage users, and
  personal access tokens work in `Authorization: Bearer`.

## Architecture

Mocklyre is a monorepo with two independent applications, deployed separately and served under
the same domain.

The **web app** is a single-page React application. It holds the public pages (`/` and `/login`)
and the console under `/app`, where users manage their projects. It has no data of its own: every
screen reads and writes through the management API.

The **server** is a Spring Boot application with two public faces. The **management API**
(`/api/...`) is what the web app uses to sign in and to manage everything in a project; it keeps
the session in a cookie and protects every change with a CSRF token, or takes a personal access
token instead. The **mock engine** (`/m/{publicId}/...`) answers the mock APIs themselves: it finds
the resource route or p-endpoint that matches each request, applies the active scenario, checks the
project's authentication, evaluates the response rules, reads or writes records, applies the
simulated latency and failures, and returns the response. Streams and webhooks run in the same
process. Mock routes are stateless and open to any
client, so they can be called from a browser, a mobile app or another service. Both faces work on
the same **PostgreSQL** database.

| Part | Stack |
|---|---|
| **Server** (`mocklyre-server`) | Java 21, Spring Boot 4, Spring Security (session and CSRF cookie), Spring Data JPA, Flyway, PostgreSQL, springdoc-openapi, Datafaker |
| **Web app** (`mocklyre-app`) | React 19, TypeScript, Vite, Tailwind CSS, React Router, TanStack Query, React Hook Form with Zod, i18next, CodeMirror, MDX |
| **Quality** | JUnit 5 and Testcontainers, Vitest with Testing Library and MSW, Spotless, Oxlint, Prettier, GitHub Actions |

Both applications share an origin: in development the Vite server forwards `/api`, `/m` and the API
docs to Spring Boot, so the session cookie and CSRF protection work without CORS. The web app types
its API calls with TypeScript types generated from the server's OpenAPI document.

## Self-hosting

Run Mocklyre and its database with Docker, from the repository root:

```bash
MOCKLYRE_ADMIN_PASSWORD=change-me-1 docker compose up -d
```

Then open http://localhost:8080 and sign in as `admin`. The image packages the web app inside the
server, so one process serves the app, its API and the mocks. Without `MOCKLYRE_ADMIN_PASSWORD`, a
generated password is written once to the log (`docker compose logs mocklyre`).

| Variable | Default | Purpose |
| --- | --- | --- |
| `MOCKLYRE_PORT` | `8080` | Port on the host |
| `MOCKLYRE_ADMIN_PASSWORD` | generated | Password of the first administrator |
| `POSTGRES_PASSWORD` | `mocklyre` | Password of the bundled database |
| `MOCKLYRE_SECRET_KEY` | kept in a volume | Key that encrypts the connections' secrets |
| `MOCKLYRE_RESOURCES_MAX_RECORDS` | `100000` | Records each resource keeps at most |
| `MOCKLYRE_MEMORY` | `1g` | Memory the server takes at most (the database is apart) |

To build the same single jar without Docker, build the web app and pass its folder to Gradle:
`pnpm build && pnpm compress` in `mocklyre-app`, then `./gradlew bootJar -PappDist=../mocklyre-app/dist` in
`mocklyre-server`. Run it with `SPRING_PROFILES_ACTIVE=prod` and a PostgreSQL datasource.

## Getting started

### Requirements

- **JDK 21**
- **Node.js 24** and **pnpm 12**
- **Docker**, used to run PostgreSQL in development

### 1. Start the server

```bash
cd mocklyre-server
./gradlew bootRun
```

Spring Boot starts PostgreSQL from `compose.yaml` on its own, applies the database migrations and
loads sample projects. The server listens on `http://localhost:8080`.

In development you can sign in with:

| Username | Password |
|---|---|
| `admin` | `admin123` |

These credentials exist only in the `dev` profile. In any other environment the administrator gets
a generated password, printed once in the log, or the one set in `MOCKLYRE_ADMIN_PASSWORD`.

### 2. Start the web app

```bash
cd mocklyre-app
pnpm install
pnpm dev
```

Open `http://localhost:5173`. If the server runs on another port, copy `.env.example` to
`.env.local` and set `API_PROXY_TARGET`.

The web app can also run without the server, on in-browser mocks: set `VITE_USE_MOCKS=true` in
`.env.local` and sign in with `admin` / `admin123`. The mocks implement every screen; the server
implements a growing part of them (see [The API contract](#the-api-contract)).

### 3. Explore the API

- Product documentation: `http://localhost:5173/docs`
- Interactive API docs: `http://localhost:8080/swagger-ui.html`
- OpenAPI document: `http://localhost:8080/v3/api-docs`

## Project structure

```
mocklyre/
├── mocklyre-server/          Spring Boot server
│   └── src/main/
│       ├── java/.../
│       │   ├── controller/     management API (api/) and mock engine (engine/)
│       │   ├── engine/         route matching, rules, auth, resources, latency and failures
│       │   ├── datagen/        realistic data generator
│       │   ├── stream/         SSE and WebSocket streams
│       │   ├── webhook/        webhook delivery, signing and chaos
│       │   ├── scenario/       scenarios and sequences
│       │   ├── connector/      delivery to external systems
│       │   ├── portability/    import and export (Mocklyre, OpenAPI, Postman, cURL)
│       │   ├── template/       bundled templates
│       │   ├── service/        business logic
│       │   ├── security/, config/
│       │   └── model/, dto/, mapper/, validation/, exception/
│       └── resources/
│           ├── db/migration/   Flyway migrations
│           └── templates/      template documents (YAML)
├── mocklyre-app/             React web app
│   └── src/
│       ├── app/                providers and routes
│       ├── features/           one folder per feature (resources, endpoints, streams, ...)
│       ├── components/         shared UI and icons
│       ├── docs/               documentation portal pages (MDX)
│       ├── lib/api/            typed API client and the contract
│       ├── mocks/              in-browser mocks (MSW)
│       └── i18n/               interface texts
├── docs/                       design notes and brand assets
├── Dockerfile, compose.yaml    self-hosting
```

## Development

| Task | Server (`mocklyre-server`) | Web app (`mocklyre-app`) |
|---|---|---|
| Run | `./gradlew bootRun` | `pnpm dev` |
| Test | `./gradlew test` | `pnpm test` |
| Format | `./gradlew spotlessApply` | `pnpm format` |
| Lint and type-check | `./gradlew build` | `pnpm lint` and `pnpm typecheck` |
| Full check (as in CI) | `./gradlew build` | `pnpm lint && pnpm format:check && pnpm test && pnpm build` |
| Contract check | `./gradlew build` first | `pnpm contract:check` |

### The API contract

`mocklyre-app/src/lib/api/schema.d.ts` is the contract between the web app and the server. It
describes every operation the screens use, including those the server does not implement yet, and
it is edited by hand: the server implements it, not the other way around.

The server's build exports the OpenAPI document it publishes to `build/openapi.json`. The contract
check compares both and fails when an operation the server implements differs from the contract,
or when the server serves one the contract does not describe. Operations still to implement are
listed, not reported as errors.

```bash
cd mocklyre-server && ./gradlew build
cd ../mocklyre-app && pnpm contract:check
```

CI runs the same check after the server build.

## Roadmap

- Identity simulation: a fake OAuth 2.0 / OpenID Connect provider, then LDAP on the same users
- Kafka and RabbitMQ as simulated brokers, and streams over MQTT
- Saving your own templates, and templates for streams and scenarios in the same gallery
- GraphQL over the same resources
- A command line tool and easier installation
- More connectors, each one verified against the real service before it is offered

## Contributing

Contributions are welcome. Please open an issue to discuss larger changes first. Before sending a
pull request, run the full check for the part you changed (see [Development](#development)); CI
runs the same commands. [CONTRIBUTING.md](CONTRIBUTING.md) covers setup, commit messages and the
pull request format.

### Contributors

<table>
  <tr>
    <td align="center" width="120">
      <a href="https://github.com/darvybm">
        <img src="https://images.weserv.nl/?url=github.com/darvybm.png&w=88&h=88&fit=cover&mask=circle" width="88" alt="darvybm"><br>
        <sub><b>darvybm</b></sub>
      </a>
    </td>
    <td align="center" width="120">
      <a href="https://github.com/AnthonyBeato">
        <img src="https://images.weserv.nl/?url=github.com/AnthonyBeato.png&w=88&h=88&fit=cover&mask=circle" width="88" alt="AnthonyBeato"><br>
        <sub><b>AnthonyBeato</b></sub>
      </a>
    </td>
    <td align="center" width="120">
      <a href="https://github.com/rubemvieira">
        <img src="https://images.weserv.nl/?url=github.com/rubemvieira.png&w=88&h=88&fit=cover&mask=circle" width="88" alt="rubemvieira"><br>
        <sub><b>rubemvieira</b></sub>
      </a>
    </td>
  </tr>
</table>

## License

This project is licensed under the MIT License. See the [LICENSE](LICENSE) file for details.

## Contact

<p align="center">
  <a href="https://www.linkedin.com/in/darvybm"><img src="https://img.shields.io/badge/LinkedIn-darvybm-0E1116?style=for-the-badge&logo=linkedin&logoColor=white&labelColor=0A66C2" alt="LinkedIn: darvybm"></a>
  <a href="https://github.com/darvybm"><img src="https://img.shields.io/badge/GitHub-darvybm-0E1116?style=for-the-badge&logo=github&logoColor=white&labelColor=24292F" alt="GitHub: darvybm"></a></p>
