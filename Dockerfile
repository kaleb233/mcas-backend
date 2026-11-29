# syntax=docker/dockerfile:1.7

# Build stages run on the build machine's architecture: the web bundle and JVM bytecode are
# platform independent, so multi-arch images do not have to compile under QEMU emulation.
FROM --platform=$BUILDPLATFORM node:22-bookworm-slim AS web
WORKDIR /src/web
COPY web/package.json web/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY web/ ./
RUN npm run build

FROM --platform=$BUILDPLATFORM eclipse-temurin:21-jdk AS server
WORKDIR /src
COPY gradlew settings.gradle.kts build.gradle.kts gradle.properties ./
COPY gradle ./gradle
COPY core/build.gradle.kts core/
COPY server/build.gradle.kts server/
RUN ./gradlew --no-daemon -q :server:resolveDependencies
COPY core/src core/src
COPY server/src server/src
RUN ./gradlew --no-daemon :server:installDist -x test

FROM eclipse-temurin:21-jre
ARG MCAS_VERSION=dev
ENV MCAS_VERSION=$MCAS_VERSION \
    MCAS_DATA_DIR=/data \
    MCAS_WEB_DIR=/app/web \
    MCAS_PORT=8420 \
    JAVA_OPTS="-XX:MaxRAMPercentage=50 -XX:+UseSerialGC -XX:+ExitOnOutOfMemoryError"
WORKDIR /app
COPY --from=server /src/server/build/install/mcas-server /app
COPY --from=web /src/web/dist /app/web
COPY LICENSE /app/LICENSE
COPY docker/entrypoint.sh /usr/local/bin/mcas-entrypoint
RUN chmod 0755 /usr/local/bin/mcas-entrypoint && mkdir -p /data

LABEL org.opencontainers.image.title="MCAS Tracker Server" \
      org.opencontainers.image.description="Self-hosted backend and web app for the MCAS Tracker Android app" \
      org.opencontainers.image.source="https://github.com/kaleb233/mcas-backend" \
      org.opencontainers.image.licenses="AGPL-3.0-only"

EXPOSE 8420
VOLUME ["/data"]
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
  CMD bash -c 'exec 3<>/dev/tcp/127.0.0.1/${MCAS_PORT:-8420} && printf "GET /healthz HTTP/1.0\r\n\r\n" >&3 && grep -q "^ok" <&3' || exit 1
ENTRYPOINT ["/usr/local/bin/mcas-entrypoint"]
