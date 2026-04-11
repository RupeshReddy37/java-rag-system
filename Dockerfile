FROM maven:3.9-eclipse-temurin-21-alpine AS builder

WORKDIR /workspace
COPY pom.xml .
RUN mvn --batch-mode dependency:go-offline
COPY src ./src
RUN mvn --batch-mode clean package -DskipTests

FROM eclipse-temurin:21-jre-alpine

RUN apk add --no-cache clamav wget \
    && addgroup -S -g 10001 rag \
    && adduser -S -D -H -u 10001 -G rag rag \
    && mkdir -p /app /tmp/rag \
    && chown -R 10001:10001 /app /tmp/rag

WORKDIR /app
COPY --from=builder --chown=10001:10001 /workspace/target/java-rag-system-0.0.1-SNAPSHOT.jar app.jar

USER 10001:10001
EXPOSE 8080

ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:InitialRAMPercentage=25 -XX:+ExitOnOutOfMemoryError -Djava.io.tmpdir=/tmp/rag"

HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
  CMD wget --quiet --spider http://127.0.0.1:8080/actuator/health/readiness || exit 1

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
