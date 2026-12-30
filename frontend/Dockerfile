# syntax=docker/dockerfile:1
# ---------------------------------------------------------------------------
# Frontend image: Node build stage (vue-tsc + vite build) -> nginx runtime.
# Build context: ./frontend (see docker-compose.yml).
# Vite 7 requires Node ^20.19.0 || >=22.12.0.
# ---------------------------------------------------------------------------

FROM node:22-alpine AS build
WORKDIR /workspace

COPY package.json package-lock.json ./
RUN npm ci

COPY . .
# Production build: the app calls /api/... relative to its own origin, which
# nginx proxies to the backend container (no VITE_API_BASE_URL needed).
RUN npm run build

# ---------------------------------------------------------------------------
FROM nginx:1.27-alpine AS runtime

# nginx.conf is a conf.d-style server {} block that replaces the default site.
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /workspace/dist /usr/share/nginx/html

EXPOSE 80
