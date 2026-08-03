# Messaging Discovery Frontend
# ============================
# Build the React app with Node, serve the static output with nginx.

# ---------------------------------------------------------------- build
FROM node:22-alpine AS builder

WORKDIR /build

# Manifests first so the install layer survives source-only changes.
COPY package*.json ./
COPY .npmr[c] ./

# `npm ci` rather than `npm install`: it installs exactly the lockfile, so a container
# build cannot quietly pick up a different dependency tree than the one that was tested.
RUN npm ci --no-audit --no-fund

COPY . .

RUN npm run build

# ---------------------------------------------------------------- runtime
FROM nginx:alpine

COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=builder /build/dist /usr/share/nginx/html

EXPOSE 80

HEALTHCHECK --interval=15s --timeout=3s --start-period=10s --retries=3 \
    CMD wget -qO- http://127.0.0.1/healthz || exit 1

CMD ["nginx", "-g", "daemon off;"]
