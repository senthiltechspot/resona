# syntax=docker/dockerfile:1

# --- build stage --------------------------------------------------------------------------------
# The jar is the same on every architecture: build it on the builder's own platform (no emulation
# when cross-building, e.g. an arm64 image on an Intel machine).
FROM --platform=$BUILDPLATFORM eclipse-temurin:17-jdk AS build
WORKDIR /src
COPY . .
# Skip the Android modules: the server only needs the JVM projects (no Android SDK required).
RUN RESONA_SERVER_ONLY=1 ./gradlew :server:server:installDist --no-daemon

# --- runtime stage ------------------------------------------------------------------------------
FROM eclipse-temurin:17-jre

# The default image bundles the media tools: ffmpeg (MP3 conversion, video thumbnails), aria2
# (magnet links) and a checksum-verified yt-dlp (video and music sites). yt-dlp lives in
# /opt/resona-tools, owned by the server's user, so "Update" in Server settings can keep it
# current. Build a smaller image without them with:
#   docker build --build-arg WITH_TOOLS=false .
ARG WITH_TOOLS=true
RUN set -eux; \
    apt-get update; \
    apt-get install -y --no-install-recommends ca-certificates curl; \
    groupadd --system --gid 10001 resona; \
    useradd --system --uid 10001 --gid resona --home-dir /data --no-create-home resona; \
    mkdir -p /data /opt/resona-tools; \
    if [ "$WITH_TOOLS" = "true" ]; then \
      apt-get install -y --no-install-recommends ffmpeg aria2 python3; \
      curl -fsSL -o /tmp/yt-dlp https://github.com/yt-dlp/yt-dlp/releases/latest/download/yt-dlp; \
      curl -fsSL -o /tmp/SHA2-256SUMS https://github.com/yt-dlp/yt-dlp/releases/latest/download/SHA2-256SUMS; \
      expected="$(awk '$2 == "yt-dlp" {print $1; exit}' /tmp/SHA2-256SUMS)"; \
      echo "$expected  /tmp/yt-dlp" | sha256sum -c -; \
      install -m 0755 /tmp/yt-dlp /opt/resona-tools/yt-dlp; \
      rm -f /tmp/yt-dlp /tmp/SHA2-256SUMS; \
    fi; \
    rm -rf /var/lib/apt/lists/*; \
    chown -R resona:resona /data /opt/resona-tools

WORKDIR /app
COPY --from=build /src/server/server/build/install/resona-server/ /app/

# Inside the container the server listens on all interfaces; docker-compose publishes the
# port on 127.0.0.1 only. Put a TLS reverse proxy in front before exposing it further.
ENV RESONA_HOST=0.0.0.0 \
    RESONA_PORT=8169 \
    RESONA_DATA_DIR=/data \
    PATH="/opt/resona-tools:${PATH}"

USER resona
VOLUME ["/data"]
EXPOSE 8169
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
  CMD curl -fsS http://127.0.0.1:8169/health || exit 1
ENTRYPOINT ["/app/bin/resona-server"]
