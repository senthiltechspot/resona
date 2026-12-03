# syntax=docker/dockerfile:1

# --- build stage --------------------------------------------------------------------------------
FROM eclipse-temurin:17-jdk AS build
WORKDIR /src
COPY . .
# Skip the Android modules: the server only needs the JVM projects (no Android SDK required).
RUN RESONA_SERVER_ONLY=1 ./gradlew :server:server:installDist --no-daemon

# --- runtime stage ------------------------------------------------------------------------------
FROM eclipse-temurin:17-jre

# Link import (yt-dlp) is optional and off by default. Build with
#   docker build --build-arg WITH_LINK_IMPORT=true .
# to bundle ffmpeg + a checksum-verified yt-dlp, then set RESONA_ENABLE_LINK_IMPORT=1.
ARG WITH_LINK_IMPORT=false
RUN set -eux; \
    apt-get update; \
    apt-get install -y --no-install-recommends ca-certificates curl; \
    if [ "$WITH_LINK_IMPORT" = "true" ]; then \
      apt-get install -y --no-install-recommends ffmpeg python3; \
      curl -fsSL -o /tmp/yt-dlp https://github.com/yt-dlp/yt-dlp/releases/latest/download/yt-dlp; \
      curl -fsSL -o /tmp/SHA2-256SUMS https://github.com/yt-dlp/yt-dlp/releases/latest/download/SHA2-256SUMS; \
      expected="$(awk '$2 == "yt-dlp" {print $1; exit}' /tmp/SHA2-256SUMS)"; \
      echo "$expected  /tmp/yt-dlp" | sha256sum -c -; \
      install -m 0755 /tmp/yt-dlp /usr/local/bin/yt-dlp; \
      rm -f /tmp/yt-dlp /tmp/SHA2-256SUMS; \
    fi; \
    rm -rf /var/lib/apt/lists/*; \
    groupadd --system --gid 10001 resona; \
    useradd --system --uid 10001 --gid resona --home-dir /data --no-create-home resona; \
    mkdir -p /data; chown resona:resona /data

WORKDIR /app
COPY --from=build /src/server/server/build/install/resona-server/ /app/

# Inside the container the server listens on all interfaces; docker-compose publishes the
# port on 127.0.0.1 only. Put a TLS reverse proxy in front before exposing it further.
ENV RESONA_HOST=0.0.0.0 \
    RESONA_PORT=8169 \
    RESONA_DATA_DIR=/data

USER resona
VOLUME ["/data"]
EXPOSE 8169
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
  CMD curl -fsS http://127.0.0.1:8169/health || exit 1
ENTRYPOINT ["/app/bin/resona-server"]
