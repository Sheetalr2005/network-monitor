# syntax=docker/dockerfile:1

FROM maven:3.9-eclipse-temurin-17 AS builder
WORKDIR /workspace

# Cache Maven dependencies before copying application source
COPY pom.xml ./
RUN mvn -B dependency:go-offline

COPY src ./src
RUN mvn -B -DskipTests package \
    && cp target/network-monitor-*.jar /workspace/app.jar

FROM eclipse-temurin:17-jre-jammy AS runtime
WORKDIR /app

# Create an unprivileged non-root system user
RUN groupadd --system appuser \
    && useradd --system --gid appuser --home-dir /app --shell /usr/sbin/nologin appuser

COPY --from=builder --chown=appuser:appuser /workspace/app.jar /app/app.jar

# Default container mode to 'ingest' so macOS telemetry collection is never attempted on Render
ENV PORT=8080 \
    SERVER_ADDRESS=0.0.0.0 \
    TELEMETRY_SOURCE_MODE=ingest

USER appuser

EXPOSE 8080

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-Djava.security.egd=file:/dev/./urandom", "-jar", "/app/app.jar"]
