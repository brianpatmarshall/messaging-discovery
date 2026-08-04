# Messaging Discovery Backend
# ===========================
# Two-stage build: Maven + JDK to compile, matching JRE to run.
# The JDK is set by the JAVA_VERSION build arg (default 21; 25 also verified).
#
# Build context is the repository root (see docker-compose.yml), because the backend
# module needs the parent POM and the core module alongside it.

# JDK to build and run with. Declared before the first FROM so it is in scope for
# every stage. Defaults to 21, matching the POM; override for a newer runtime:
#     JAVA_VERSION=25 docker compose build
ARG JAVA_VERSION=21

# ---------------------------------------------------------------- build
FROM maven:3.9-eclipse-temurin-${JAVA_VERSION} AS builder

# ARGs do not cross FROM boundaries; re-declare to use it inside the stage.
ARG JAVA_VERSION

WORKDIR /build

# POMs first, on their own layer. Dependencies change far less often than source, so
# this layer stays cached across the vast majority of rebuilds.
COPY pom.xml ./
COPY msg-discovery-core/pom.xml ./msg-discovery-core/
COPY msg-discovery-backend/pom.xml ./msg-discovery-backend/

# Optional Maven settings for an internal mirror. The bracket makes it a glob that
# matches zero or one file, so the build works with or without it.
COPY settings.xm[l] /root/.m2/

RUN --mount=type=cache,target=/root/.m2 \
    mvn -B dependency:go-offline -pl msg-discovery-backend -am

COPY msg-discovery-core/src ./msg-discovery-core/src
COPY msg-discovery-backend/src ./msg-discovery-backend/src

# Core's tests run against fixture sources under src/test/resources and need no network,
# so they are worth keeping in the image build - a detector regression fails here rather
# than silently shipping.
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B clean package -pl msg-discovery-backend -am -Djava.version=${JAVA_VERSION}

# ---------------------------------------------------------------- runtime
FROM eclipse-temurin:${JAVA_VERSION}-jre

WORKDIR /app

# The Temurin JRE image ships neither wget nor curl, so a healthcheck using either
# fails permanently with "not found" - the container serves traffic perfectly while
# Docker reports it unhealthy, and `depends_on: service_healthy` never releases.
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*

COPY --from=builder /build/msg-discovery-backend/target/msg-discovery-backend-*.jar app.jar

# Non-root. The container only ever reads source trees, which are mounted read-only.
RUN groupadd --system app && useradd --system --gid app --home /app app \
    && chown -R app:app /app
USER app

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=40s --retries=3 \
    CMD curl -fsS http://localhost:8080/api/stats/health || exit 1

# Container-aware heap sizing: a fixed -Xmx would either waste memory on a large host or
# get the process OOM-killed on a small one.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
