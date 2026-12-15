# syntax=docker/dockerfile:1

# ---- Build -------------------------------------------------------------------------------
FROM node:24-alpine AS build
WORKDIR /app

COPY package.json package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund

COPY . .
RUN npx ng build --configuration production

# ---- Runtime: unprivileged nginx (runs as uid 101, listens on 8080) ------------------------
FROM nginxinc/nginx-unprivileged:1.30-alpine

# Where /api requests are forwarded. Docker Compose uses the backend service name; on AWS the
# load balancer routes /api itself.
ENV API_UPSTREAM=http://backend:8080

COPY nginx/security-headers.conf /etc/nginx/snippets/security-headers.conf
COPY nginx/default.conf.template /etc/nginx/templates/default.conf.template
COPY --from=build /app/dist/frontend/browser/ /usr/share/nginx/html/

EXPOSE 8080
