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
COPY --chmod=0555 backend/docker/healthcheck.sh /app/healthcheck.sh
USER 10001:10001
EXPOSE 8080
# Reachable from other containers only through the network of compose; set SERVER_ADDRESS=0.0.0.0
# there. The API's own default is 127.0.0.1.
HEALTHCHECK --interval=15s --timeout=6s --start-period=120s --retries=4 CMD ["/app/healthcheck.sh"]
# Memory: a share of the container's limit (mem_limit in compose), so the same image fits a VM of
# 6 GB or 12 GB. The API stops on OutOfMemoryError, and Docker starts it again, rather than running
# on in a broken state. No performance files in /tmp (the root file system is read-only).
ENTRYPOINT ["java", \
    "-XX:MaxRAMPercentage=65", \
    "-XX:InitialRAMPercentage=25", \
    "-XX:+ExitOnOutOfMemoryError", \
    "-XX:-UsePerfData", \
    "-Djava.io.tmpdir=/tmp", \
    "-jar", "/app/api.jar"]
