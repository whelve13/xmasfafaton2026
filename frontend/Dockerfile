FROM node:24-bookworm-slim AS build
WORKDIR /app/frontend
RUN npm install -g pnpm@10.28.2
COPY frontend/package.json frontend/pnpm-lock.yaml frontend/pnpm-workspace.yaml ./
RUN --mount=type=cache,target=/pnpm/store pnpm install --ignore-scripts --store-dir=/pnpm/store --no-frozen-lockfile
COPY backend/src/main/resources/graphql ../backend/src/main/resources/graphql
COPY frontend/ ./
RUN pnpm codegen && pnpm exec ng build --configuration local
FROM nginx:alpine
COPY frontend/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/frontend/dist/volunteerio/browser/ /usr/share/nginx/html/
