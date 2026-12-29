# ClinicPilot web image: the built React app, served by Caddy, which also
# forwards /api to the API so the browser only ever talks to one address.
#
#   docker build -t clinicpilot-ui frontend

# --- build ------------------------------------------------------------------
FROM node:22-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci
COPY index.html tsconfig.json vite.config.ts ./
COPY public public
COPY src src
RUN npm run build

# --- run --------------------------------------------------------------------
FROM caddy:2-alpine
COPY Caddyfile /etc/caddy/Caddyfile
COPY --from=build /app/dist /srv

# SITE_ADDRESS  ":80" (default) serves plain HTTP, for use behind an AWS load
#               balancer. A domain name such as "clinic.example.com" makes
#               Caddy obtain and renew an HTTPS certificate by itself.
# API_UPSTREAM  where the API listens, as host:port.
ENV SITE_ADDRESS=:80 \
    API_UPSTREAM=api:8080
EXPOSE 80 443
