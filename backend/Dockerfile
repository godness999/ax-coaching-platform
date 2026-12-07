# DEPLOY-1 backend image. Railway service "backend", Root Directory /backend (build context = this directory).
# Local check: docker build -t ax-backend ./backend

# --- build: Gradle Wrapper bootJar (tests are run separately, not in the image build) ---
FROM eclipse-temurin:21-jdk-noble AS build
WORKDIR /workspace
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
# A Windows checkout may have CRLF in gradlew; the wrapper download is cached as its own layer.
RUN sed -i 's/\r$//' gradlew && chmod +x gradlew && ./gradlew --no-daemon --quiet --version
COPY src src
RUN ./gradlew --no-daemon bootJar \
    && cp build/libs/backend-0.0.1-SNAPSHOT.jar /workspace/app.jar

# --- runtime: JRE only, runs as the unprivileged user "app" ---
FROM eclipse-temurin:21-jre-noble
RUN groupadd --system app \
    && useradd --system --gid app --home-dir /app --no-create-home --shell /usr/sbin/nologin app \
    && mkdir -p /app && chown app:app /app
WORKDIR /app
COPY --from=build /workspace/app.jar /app/app.jar
COPY deploy/docker-entrypoint.sh /app/docker-entrypoint.sh
RUN sed -i 's/\r$//' /app/docker-entrypoint.sh && chmod 0755 /app/docker-entrypoint.sh

# prod profile = src/main/resources/application-prod.properties (bind ::, PORT, Secure cookie, proxy headers, small pools).
# JAVA_OPTS keeps the whole JVM well under the Trial 1 GB service limit (heap 400 MB + metaspace/code/threads/native).
# PRODUCT_IMAGE_STORAGE_ROOT is not defaulted here: it must point inside the mounted volume (see RAILWAY.md).
ENV SPRING_PROFILES_ACTIVE=prod \
    MALLOC_ARENA_MAX=2 \
    JAVA_OPTS="-XX:+UseSerialGC -Xms64m -Xmx400m -XX:MaxMetaspaceSize=192m -XX:ReservedCodeCacheSize=64m -XX:MaxDirectMemorySize=64m -XX:+ExitOnOutOfMemoryError"
EXPOSE 8080
ENTRYPOINT ["/app/docker-entrypoint.sh"]
