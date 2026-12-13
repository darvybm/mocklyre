# Mocklyre in one image: the web app is built first and packaged inside the server's jar, so one
# process serves the app, its API and the mocks. Build from the repository root:
#   docker build -t mocklyre .

# The web app
FROM node:24-alpine AS app
WORKDIR /src
RUN corepack enable
COPY mocklyre-app/package.json mocklyre-app/pnpm-lock.yaml ./
RUN pnpm install --frozen-lockfile
COPY mocklyre-app/ ./
RUN pnpm build

# The server, with the app inside
FROM eclipse-temurin:21-jdk AS server
WORKDIR /src
COPY mocklyre-server/gradlew mocklyre-server/settings.gradle.kts mocklyre-server/build.gradle.kts ./
COPY mocklyre-server/gradle ./gradle
RUN sed -i 's/\r$//' gradlew && chmod +x gradlew && ./gradlew --no-daemon dependencies > /dev/null
COPY mocklyre-server/src ./src
COPY --from=app /src/dist /app-dist
RUN ./gradlew --no-daemon bootJar -PappDist=/app-dist \
    && cp build/libs/*[!n].jar /mocklyre.jar

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S mocklyre && adduser -S mocklyre -G mocklyre \
    && mkdir -p /app/data && chown mocklyre:mocklyre /app/data
WORKDIR /app
COPY --from=server /mocklyre.jar /app/mocklyre.jar
USER mocklyre
# The production setup: no sample data, and the administrator from MOCKLYRE_ADMIN_PASSWORD (or
# a generated password, written once to the log). data/ keeps the key of the connection secrets.
ENV SPRING_PROFILES_ACTIVE=prod
VOLUME /app/data
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/mocklyre.jar"]
