# Nightjar Budget API.
#
# Multi-stage: the build tooling never reaches the published image. Someone running this on a home
# server should not be shipped a JDK, Maven and the whole dependency cache.

FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
# Dependencies first, so a source change does not re-download the internet.
COPY backend/pom.xml .
# Optional Maven Central mirror, for CI only: Central answers shared runners with 429. Empty (the
# default) means plain Central, exactly as before, so a home-server build is unaffected. When set
# it must be https; it is written as a settings file passed with -s (not into ~/.m2, which the
# base image declares a VOLUME), and Maven is told to fail on a checksum mismatch, not warn.
ARG MAVEN_MIRROR_URL=""
RUN if [ -n "$MAVEN_MIRROR_URL" ]; then \
      [ "$(printf '%s' "$MAVEN_MIRROR_URL" | wc -l)" -eq 0 ] \
        && printf '%s' "$MAVEN_MIRROR_URL" | grep -Eqx 'https://[A-Za-z0-9._~:/-]+' \
        || { echo "MAVEN_MIRROR_URL must be an https URL: $MAVEN_MIRROR_URL" >&2; exit 1; }; \
      printf '<settings><mirrors><mirror><id>central-mirror</id><mirrorOf>central</mirrorOf><url>%s</url></mirror></mirrors></settings>\n' \
        "$MAVEN_MIRROR_URL" > /mirror-settings.xml; \
    fi
ENV MAVEN_ARGS=${MAVEN_MIRROR_URL:+"-s /mirror-settings.xml --strict-checksums"}
RUN mvn -B -q dependency:go-offline
COPY backend/src ./src
# The app shows this file as "What's new". The pom reads it from one level above itself.
COPY CHANGELOG.md /CHANGELOG.md
# What the app reports as its version: <VERSION>+<commit> between releases, as deploy/upgrade.sh
# passes it. Empty means the release in pom.xml alone. It reaches Maven's command line, so it is
# held to the characters a version has.
ARG BUILD_VERSION=""
RUN if [ -n "$BUILD_VERSION" ]; then \
      printf '%s' "$BUILD_VERSION" | grep -Eqx '[0-9A-Za-z.+-]{1,64}' \
        || { echo "BUILD_VERSION is not a version: $BUILD_VERSION" >&2; exit 1; }; \
      mvn -B -q package -DskipTests "-Dbudgetowl.version=$BUILD_VERSION"; \
    else \
      mvn -B -q package -DskipTests; \
    fi

FROM eclipse-temurin:21-jre-alpine AS runtime

# Same reasoning as the web image: take Alpine's current security patches rather than whatever
# the base image happened to freeze. This one passed its scan today; it is the same treadmill
# tomorrow.
RUN apk upgrade --no-cache

# Never root. A container escape should not start from uid 0.
RUN addgroup -S owl && adduser -S -G owl owl
# The folder the server keeps its own connections key in (ADR-0077): the app user's, and nobody
# else's. Compose mounts the budgetowl-keys volume here; a new volume takes this owner and mode.
RUN mkdir -p /var/lib/budgetowl/keys \
 && chown owl:owl /var/lib/budgetowl/keys \
 && chmod 700 /var/lib/budgetowl/keys
WORKDIR /app
COPY --from=build --chown=owl:owl /build/target/*.jar app.jar
USER owl

EXPOSE 8080

# Containers get a fraction of the host; let the JVM see the cgroup limit rather than the machine.
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+UseSerialGC"

HEALTHCHECK --interval=30s --timeout=3s --start-period=40s --retries=3 \
  CMD wget -qO- http://localhost:8080/actuator/health | grep -q '"status":"UP"' || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
