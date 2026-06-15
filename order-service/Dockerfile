# syntax=docker/dockerfile:1
# Build context: repository root — docker build -f order-service/Dockerfile .

# ─────────────────────────────────────────────────────────────────────────────
# Stage 1 — Build
# ─────────────────────────────────────────────────────────────────────────────
FROM maven:3.9-eclipse-temurin-21-alpine AS build

WORKDIR /workspace

# Resolve dependencies first (layer is invalidated only when pom files change,
# not when source changes — saves several minutes on most rebuilds).
COPY pom.xml .
COPY order-service/pom.xml order-service/pom.xml
RUN mvn dependency:go-offline -pl order-service -am -q

# Compile and package (layer invalidated only when source changes).
COPY order-service/src order-service/src
RUN mvn package -pl order-service -am -DskipTests -q

# Extract Spring Boot layered JAR so the runtime stage can cache each layer
# independently (dependencies change far less often than application code).
RUN java -Djarmode=layertools \
         -jar order-service/target/order-service-*.jar \
         extract --destination order-service/target/extracted

# ─────────────────────────────────────────────────────────────────────────────
# Stage 2 — Runtime (JRE 21 slim)
# ─────────────────────────────────────────────────────────────────────────────
FROM eclipse-temurin:21-jre-alpine AS runtime

LABEL org.opencontainers.image.title="order-service" \
      org.opencontainers.image.description="Marketplace order-service — e-commerce backend" \
      org.opencontainers.image.vendor="br.com.marketplace"

# Least-privilege: dedicated system user, no home directory, no shell.
RUN addgroup -S appgroup && adduser -S -G appgroup -H -s /sbin/nologin appuser

WORKDIR /app

# Layers in ascending change frequency: dependencies are almost never rebuilt;
# application code changes on every commit.
COPY --chown=appuser:appgroup --from=build \
     /workspace/order-service/target/extracted/dependencies/ ./
COPY --chown=appuser:appgroup --from=build \
     /workspace/order-service/target/extracted/spring-boot-loader/ ./
COPY --chown=appuser:appgroup --from=build \
     /workspace/order-service/target/extracted/snapshot-dependencies/ ./
COPY --chown=appuser:appgroup --from=build \
     /workspace/order-service/target/extracted/application/ ./

USER appuser

EXPOSE 8080

# Actuator health — gives Compose/k8s time to wait for the app to start (60 s)
# before counting failures.
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
  CMD wget -qO- http://localhost:8080/actuator/health || exit 1

# JVM flags tuned for containers:
#   UseContainerSupport     — reads cgroup CPU/memory limits instead of host values
#   MaxRAMPercentage=75     — leaves 25 % headroom for non-heap (Metaspace, stack, GC)
#   ExitOnOutOfMemoryError  — fail fast so the orchestrator can restart the container
#   urandom                 — avoids SecureRandom blocking in /dev/random on slow VMs
ENTRYPOINT ["java", \
  "-XX:+UseContainerSupport", \
  "-XX:MaxRAMPercentage=75.0", \
  "-XX:+ExitOnOutOfMemoryError", \
  "-Djava.security.egd=file:/dev/./urandom", \
  "org.springframework.boot.loader.launch.JarLauncher"]
