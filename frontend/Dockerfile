# DEPLOY-1 frontend image. Railway service "frontend", Root Directory /frontend (build context = this directory).
# React build served by Nginx; /api/ is proxied to the backend over the private network (BACKEND_URL, read at start).
# Local check: docker build -t ax-frontend ./frontend

# --- build: reproducible install from package-lock.json, then the production bundle ---
FROM node:24-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY index.html vite.config.js ./
COPY public public
COPY src src
RUN npm run build

# --- runtime: Nginx (official image entrypoint renders /etc/nginx/templates/*.template with env values) ---
FROM nginx:1.28-alpine
RUN apk add --no-cache openssl \
    && rm -f /etc/nginx/conf.d/default.conf
COPY deploy/nginx/default.conf.template /etc/nginx/templates/default.conf.template
COPY deploy/nginx/18-depth-config.envsh /docker-entrypoint.d/18-depth-config.envsh
RUN sed -i 's/\r$//' /docker-entrypoint.d/18-depth-config.envsh /etc/nginx/templates/default.conf.template \
    && chmod 0755 /docker-entrypoint.d/18-depth-config.envsh
COPY --from=build /app/dist /usr/share/nginx/html

# 15-local-resolvers.envsh (official image) exports NGINX_LOCAL_RESOLVERS from /etc/resolv.conf, so the private
# backend name is resolved again at request time (its address changes on every backend redeploy).
# 30-tune-worker-processes.sh (official image) sizes worker_processes to the container's CPU limit instead of every
# host CPU (fewer idle workers in the 1 GB Trial service).
ENV NGINX_ENTRYPOINT_LOCAL_RESOLVERS=1 \
    NGINX_ENTRYPOINT_WORKER_PROCESSES_AUTOTUNE=1 \
    NGINX_ENTRYPOINT_QUIET_LOGS=1
EXPOSE 8080
