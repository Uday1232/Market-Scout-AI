# Multi-stage Dockerfile for MarketScout AI Backend (Spring Boot / Java 21)
# Supports linux/amd64 and linux/arm64
FROM maven:3.9.9-eclipse-temurin-21-alpine AS builder

WORKDIR /build

# Cache Maven dependencies
COPY pom.xml .
RUN mvn dependency:go-offline -B

# Copy application source and build production artifact
COPY src ./src
RUN mvn -B clean package -DskipTests

# Production runtime stage
FROM eclipse-temurin:24.0.2_12-jre-alpine AS runner

# Security: Non-root user with dedicated UID/GID (10001)
RUN addgroup -g 10001 -S marketscout && \
    adduser -u 10001 -S marketscout -G marketscout

WORKDIR /app

# Copy packaged jar from builder stage
COPY --from=builder --chown=marketscout:marketscout /build/target/marketscout-backend-0.0.1-SNAPSHOT.jar app.jar

USER marketscout:marketscout

EXPOSE 8080

ENV JAVA_TOOL_OPTIONS="-Xmx384m -XX:+ExitOnOutOfMemoryError"

ENTRYPOINT ["java", "-Xmx384m", "-XX:+ExitOnOutOfMemoryError", "-jar", "app.jar"]
