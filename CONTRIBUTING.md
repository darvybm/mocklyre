# Contributing to Mocklyre

Thanks for your interest in Mocklyre. This guide covers how to set up the project, what to check
before sending a change and how commits and pull requests are written.

## Before you start

- For a bug, open an issue with the steps to reproduce it.
- For a new feature or a larger change, open an issue first so we can agree on the approach before
  you write code.

## Setting up

You need JDK 21, Node.js 24 with pnpm 12, and Docker. Then:

```bash
# Server: starts PostgreSQL from compose.yaml and listens on http://localhost:8080
cd mocklyre-server
./gradlew bootRun

# Web app: http://localhost:5173
cd mocklyre-app
pnpm install
pnpm dev
```

Sign in with `admin` / `admin123` (only in the `dev` profile). The web app can also run on its
in-browser mocks with `VITE_USE_MOCKS=true` in `mocklyre-app/.env.local`. The
[README](README.md#getting-started) has the details.

## Making a change

1. Create a branch from `main` named after the kind of change: `feat/...`, `fix/...`, `docs/...`,
   `chore/...`.
2. Keep each pull request to one topic. A large feature can be split into several pull requests
   that build on each other.
3. Write code, identifiers and commit messages in English. The interface text is in Spanish and
   lives in `mocklyre-app/src/i18n/locales/es.json`.
4. If you change an API operation, update the contract in `mocklyre-app/src/lib/api/schema.d.ts`
   and the in-browser mocks in `mocklyre-app/src/mocks/` in the same pull request.
5. Add or update tests for what you change.

## Checks

Run the same checks as CI for the part you changed. A pull request cannot be merged until all of
them pass.

| Part | Command |
|---|---|
| Server | `cd mocklyre-server && ./gradlew spotlessApply build` |
| Web app | `cd mocklyre-app && pnpm lint && pnpm format:check && pnpm test && pnpm build` |
| Contract | `cd mocklyre-server && ./gradlew build`, then `cd mocklyre-app && pnpm contract:check` |

Linting runs with warnings treated as errors, so fix warnings too.

## Commit messages

Commits follow [Conventional Commits](https://www.conventionalcommits.org/):

```text
feat(app): add the templates gallery to the webhooks page
fix(server): keep the copy's path when a template is added twice
docs: describe what Mocklyre does today in the README
```

- Types: `feat`, `fix`, `docs`, `refactor`, `test`, `chore`, `ci`.
- Scope, when it helps: `server` or `app`.
- Use the imperative mood and plain words. Explain the reason in the body when it is not obvious.

## Pull requests

The pull request template asks for these sections. Leave out the ones that do not apply.

- **Summary**: what changes and why, in a few lines.
- **Server (mocklyre-server)** and **Web app (mocklyre-app)**: the changes in each part.
- **Tooling**: build, CI or dependency changes.
- **Testing**: what you ran and what passed, including anything that failed and why.
- **Notes**: what is left for later, known limits, follow-ups.

## License

By contributing, you agree that your contributions are licensed under the [MIT License](LICENSE).
