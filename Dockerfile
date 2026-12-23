# syntax=docker/dockerfile:1
#
# The image of any of the Spring Boot applications, built from the repository root (the Gradle build spans every
# module). MODULE is the application's Gradle project path, and the target its kind:
#
#   docker build --build-arg MODULE=microservices:users-svc --target grpc-service -t users-svc .
#   docker build --build-arg MODULE=api-gateway --target gateway -t api-gateway .
#
# docker-compose.yaml builds every image this way.

ARG JAVA_VERSION=27

# The build: Ubuntu, not Alpine, since the protobuf plugin runs protoc, which needs glibc
FROM eclipse-temurin:${JAVA_VERSION}-jdk AS build

WORKDIR /workspace

COPY gradlew gradle.properties settings.gradle.kts ./
COPY gradle ./gradle
COPY build-logic ./build-logic
COPY libs ./libs
COPY microservices ./microservices
COPY api-gateway ./api-gateway

ARG MODULE

# The tests run in CI: here, only the application's jar. Its dependencies, its own classes and the rest are split
# into layers, so that a code change leaves the dependency layer as it was.
#
# The Gradle home is a cache that every image build shares, one build at a time. Docker Compose builds the images in
# parallel, and Gradle cannot share its caches across containers: it asks the process holding a lock to release it
# over the loopback interface, and each container has its own, so the other builds would time out waiting. The first
# build downloads the dependencies and compiles the shared libraries; the others reuse them.
RUN --mount=type=cache,target=/root/.gradle,sharing=locked \
    test -n "$MODULE" || { echo "MODULE is required, e.g. --build-arg MODULE=microservices:users-svc" >&2; exit 1; } \
    && ./gradlew --no-daemon --console=plain ":${MODULE}:bootJar" \
    && java -Djarmode=tools -jar "$(echo "$MODULE" | tr : /)/build/libs/app.jar" \
        extract --layers --destination /extracted

# What every application runs on: the JRE, as a user without privileges
FROM eclipse-temurin:${JAVA_VERSION}-jre-alpine AS runtime

RUN addgroup -S -g 10001 spring && adduser -S -D -H -u 10001 -G spring spring

WORKDIR /app

COPY --from=build /extracted/dependencies/ ./
COPY --from=build /extracted/spring-boot-loader/ ./
COPY --from=build /extracted/snapshot-dependencies/ ./
COPY --from=build /extracted/application/ ./

# The heap follows the container's memory limit; an OutOfMemoryError restarts the container rather than leaving it
# half working
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError"

USER 10001

ENTRYPOINT ["java", "-jar", "app.jar"]

# A gRPC microservice, with grpc_health_probe for the health checks of Docker Compose and Kubernetes
FROM runtime AS grpc-service

ARG TARGETARCH=amd64
ARG GRPC_HEALTH_PROBE_VERSION=v0.4.64

# The probe's SHA-256 for each architecture, from the release's checksums.txt, so that a release asset that changed is
# refused rather than run by the health check: update them with the version
ARG GRPC_HEALTH_PROBE_SHA256_AMD64=c31c3681887865fc797338e2c8292c8b4316f608999b0a374d453b3bbc6efdd1
ARG GRPC_HEALTH_PROBE_SHA256_ARM64=40af53764b6991b7865373a56590ffe9794d3b888a345434f7085b7dde14095a

USER root

ADD https://github.com/grpc-ecosystem/grpc-health-probe/releases/download/${GRPC_HEALTH_PROBE_VERSION}/grpc_health_probe-linux-${TARGETARCH} /bin/grpc_health_probe

RUN case "$TARGETARCH" in \
      amd64) sha256="$GRPC_HEALTH_PROBE_SHA256_AMD64" ;; \
      arm64) sha256="$GRPC_HEALTH_PROBE_SHA256_ARM64" ;; \
      *) echo "No checksum of grpc_health_probe for $TARGETARCH" >&2; exit 1 ;; \
    esac \
  && echo "$sha256  /bin/grpc_health_probe" | sha256sum -c - \
  && chmod +x /bin/grpc_health_probe

USER 10001

EXPOSE 50051

# The GraphQL API gateway, in production mode unless SPRING_PROFILES_ACTIVE says otherwise
FROM runtime AS gateway

ENV SPRING_PROFILES_ACTIVE=production

EXPOSE 3000
