# syntax=docker/dockerfile:1
#
# The API as a container image for a server (docs/deploy-staging.md). Built from the root of the
# repository, because the build needs packages/config next to backend:
#
#   docker build --file backend/Dockerfile .
#
# The tests do not run here: the Backend check of the pipeline runs them against PostgreSQL and
# Redis on every pull request. Exact versions; Dependabot proposes new ones (.github/dependabot.yml).

FROM eclipse-temurin:21.0.13.1_2-jdk-noble AS build
WORKDIR /build
COPY packages/config/settings.json packages/config/
COPY backend backend
WORKDIR /build/backend
RUN ./mvnw -B -ntp -DskipTests package \
    && find target -maxdepth 1 -name 'api-*.jar' ! -name '*-plain.jar' -exec cp {} /build/api.jar \; \
    && test -s /build/api.jar

FROM eclipse-temurin:21.0.13.1_2-jre-noble
# A user without a home, a shell or a password. The files of the image belong to root and can only
# be read, so the API cannot change itself.
RUN groupadd --system --gid 10001 api \
    && useradd --system --uid 10001 --gid api --no-create-home --home-dir /nonexistent \
        --shell /usr/sbin/nologin api
WORKDIR /app
COPY --from=build --chmod=0444 /build/api.jar /app/api.jar
COPY --chmod=0555 backend/docker/healthcheck.sh backend/docker/start.sh /app/
USER 10001:10001
EXPOSE 8080
# Reachable from other containers only through the network of compose; set SERVER_ADDRESS=0.0.0.0
# there. The API's own default is 127.0.0.1. The port is SERVER_PORT, else PORT, else 8080
# (docs/deployment-contract.md).
HEALTHCHECK --interval=15s --timeout=6s --start-period=120s --retries=4 CMD ["/app/healthcheck.sh"]
# Memory: start.sh gives the heap a share of the container's limit (mem_limit in compose, the
# instance type of a platform), so the same image fits 512 MB on Render and 1.5 GB on the Oracle
# VM; with 1 GB or less it also caps what is not heap. The API stops on OutOfMemoryError, and the
# platform starts it again, rather than running on in a broken state. JAVA_OPTS adds flags.
ENTRYPOINT ["/app/start.sh"]
