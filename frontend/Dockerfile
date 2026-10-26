# syntax=docker/dockerfile:1
# Three stages (Decision 90; v2 plan 6.2, item 1.9). `dev` is the Vite dev server, used only in development (Compose profile `dev`).
# `build` makes the static files. `web` is Caddy with those files in /srv: the image the server runs, so a phone is sent a minified
# production build and not hundreds of unminified modules (gotcha T21).
FROM node:24-alpine AS dev
WORKDIR /app
COPY package.json package-lock.json ./
# The lockfile is the install record (AGENTS.md section 10): npm ci installs exactly it, or fails.
RUN npm ci
COPY . .
EXPOSE 5173
CMD ["npm", "run", "dev", "--", "--host", "0.0.0.0"]

FROM dev AS build
RUN npm run build

FROM caddy:2-alpine AS web
COPY --from=build /app/dist /srv
