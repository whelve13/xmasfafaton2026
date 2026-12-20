# Frontend

Angular 21 single-page app for Cluster, with Apollo GraphQL clients, Angular Material, a PWA manifest and a Capacitor Android build. The easiest way to run it is the full stack from the repository root with `docker compose up --build --wait` (see the [main README](../README.md)).

## Working on the frontend alone

Requires Node 24 and pnpm 10. Start the Compose stack first: the dev server proxies `/api` and `/graphql` to it (`proxy.conf.json`).

```sh
pnpm install --frozen-lockfile
pnpm start            # http://localhost:4201
```

| Command | What it does |
|---|---|
| `pnpm codegen` | Regenerates the typed GraphQL clients from the backend schemas. Run it after any schema change; generated files are never edited by hand. |
| `pnpm lint` | ESLint (`eslint.config.mjs`) with Prettier formatting (`.prettierrc`) |
| `pnpm test` | Vitest unit tests |
| `pnpm build` | Production build into `dist/volunteerio/browser` |
| `pnpm apk:sync` | Builds the app and syncs the Capacitor Android project |

## Layout

| Folder | Contents |
|---|---|
| `src/app/pages` | Routed screens: events, calendar, shift planning, check-in, public schedule, profile, moderation |
| `src/app/service` | Auth, enrollment, shifts, translation and PWA services |
| `src/app/core` | API clients, generated GraphQL code, route guards and utilities |
| `src/app/common` | Shared components and pipes |
| `src/app/config` | Route and role configuration |
| `public/i18n` | Romanian, English and Russian translations |
