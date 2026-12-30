# syntax=docker/dockerfile:1
# ---------------------------------------------------------------------------
# Backend image: Maven build stage -> Temurin 17 JRE runtime stage.
# Build context: ./backend (see docker-compose.yml).
# ---------------------------------------------------------------------------

FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /workspace

# Resolve dependencies first so source-only changes reuse the cached layer.
COPY pom.xml ./
RUN mvn -B -q dependency:go-offline

COPY src ./src
RUN mvn -B -q -DskipTests package \
    && cp target/*.jar app.jar

# ---------------------------------------------------------------------------
FROM eclipse-temurin:17-jre AS runtime

# curl is used by the compose healthcheck against /api/v1/health.
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system app \
    && useradd --system --gid app --home-dir /app --shell /usr/sbin/nologin app

WORKDIR /app

# Local runtime data (uploads + Lucene BM25 index) lives under ./data relative
# to the working directory (app.storage.root / app.bm25.index-path). Create it
# before switching users so the named volume inherits the app user ownership.
RUN mkdir -p /app/data/uploads /app/data/bm25-index \
    && chown -R app:app /app

COPY --from=build /workspace/app.jar /app/app.jar

USER app
EXPOSE 8080

ENV TZ=Asia/Shanghai \
    JAVA_OPTS="-XX:MaxRAMPercentage=75.0"

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
