# syntax=docker/dockerfile:1
#
# The website as a container image for a server (docs/deploy-staging.md). Built from the root of the
# repository, because the website needs the npm workspaces and packages/config:
#
#   docker build --file web/Dockerfile \
#     --build-arg SITE_URL=https://example.org --build-arg NEXT_PUBLIC_API_URL=https://example.org .
#
# SITE_URL, NEXT_PUBLIC_API_URL and STAGING are written into the build (web/next.config.ts), so each
# address needs its own image. None of them is secret: the browser sees all three. Everything else
# is read when the server starts: PORT, HOSTNAME and the optional API_UPSTREAM_URL
# (docs/deployment-contract.md).

FROM node:22.24.0-trixie-slim AS build
ENV NEXT_TELEMETRY_DISABLED=1
WORKDIR /repo
# The libraries first, so a change of the code does not install them again.
COPY package.json package-lock.json ./
COPY web/package.json web/
COPY packages/config/package.json packages/config/
RUN npm ci --no-audit --no-fund
COPY packages/config packages/config
COPY web web
ARG SITE_URL
ARG NEXT_PUBLIC_API_URL
ARG STAGING=""
# An image without its addresses would point to localhost.
RUN test -n "$SITE_URL" && test -n "$NEXT_PUBLIC_API_URL"
ENV SITE_URL=$SITE_URL NEXT_PUBLIC_API_URL=$NEXT_PUBLIC_API_URL STAGING=$STAGING NEXT_OUTPUT=standalone
RUN npm run check:config && npm run build

FROM node:22.24.0-trixie-slim
ENV NODE_ENV=production NEXT_TELEMETRY_DISABLED=1 PORT=3000 HOSTNAME=0.0.0.0
WORKDIR /app
# The files belong to root and can only be read by the user node, so the server cannot change
# itself. Next.js writes only to web/.next/cache, a tmpfs in compose.
COPY --from=build /repo/web/.next/standalone ./
COPY --from=build /repo/web/.next/static ./web/.next/static
COPY --from=build /repo/web/public ./web/public
USER node
EXPOSE 3000
HEALTHCHECK --interval=15s --timeout=5s --start-period=30s --retries=4 \
    CMD ["node", "-e", "fetch('http://127.0.0.1:' + (process.env.PORT || 3000) + '/robots.txt').then((r) => process.exit(r.ok ? 0 : 1), () => process.exit(1))"]
CMD ["node", "web/server.js"]
