# Mockeus in one image: the web app is built first and packaged inside the server's jar, so one
# process serves the app, its API and the mocks. Build from the repository root:
#   docker build -t mockeus .

# The web app
FROM node:24-alpine AS app
WORKDIR /src
RUN corepack enable
COPY mockup-api-app/package.json mockup-api-app/pnpm-lock.yaml ./
RUN pnpm install --frozen-lockfile
COPY mockup-api-app/ ./
RUN pnpm build

# The server, with the app inside
FROM eclipse-temurin:21-jdk AS server
WORKDIR /src
COPY mockup-api-server/gradlew mockup-api-server/settings.gradle.kts mockup-api-server/build.gradle.kts ./
COPY mockup-api-server/gradle ./gradle
RUN sed -i 's/\r$//' gradlew && chmod +x gradlew && ./gradlew --no-daemon dependencies > /dev/null
COPY mockup-api-server/src ./src
COPY --from=app /src/dist /app-dist
RUN ./gradlew --no-daemon bootJar -PappDist=/app-dist \
    && cp build/libs/*[!n].jar /mockeus.jar

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S mockeus && adduser -S mockeus -G mockeus \
    && mkdir -p /app/data && chown mockeus:mockeus /app/data
WORKDIR /app
COPY --from=server /mockeus.jar /app/mockeus.jar
USER mockeus
# The production setup: no sample data, and the administrator from MOCKUPAPI_ADMIN_PASSWORD (or
# a generated password, written once to the log). data/ keeps the key of the connection secrets.
ENV SPRING_PROFILES_ACTIVE=prod
VOLUME /app/data
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/mockeus.jar"]
