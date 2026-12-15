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
RUN pnpm build && pnpm compress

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

# Java with what a server may use and no more: every standard module (java.se) and those of the JDK
# that libraries look for while running. What stays out is for writing Java: compiler, debugger,
# documentation. A library that needs another module fails with a ClassNotFoundException that names
# it: "java --list-modules" in a full JDK tells which one to add here.
FROM eclipse-temurin:21-jdk-alpine AS java
RUN jlink --output /java \
      --add-modules java.se,jdk.charsets,jdk.crypto.cryptoki,jdk.crypto.ec,jdk.httpserver,jdk.jfr,jdk.localedata,jdk.management,jdk.management.agent,jdk.naming.dns,jdk.net,jdk.nio.mapmode,jdk.random,jdk.security.auth,jdk.security.jgss,jdk.unsupported,jdk.xml.dom,jdk.zipfs \
      --include-locales=en,es,pt --no-header-files --no-man-pages --compress=zip-6 \
      --generate-cds-archive \
    # Only for heaps over 32 GB
    && rm /java/lib/server/classes_nocoops.jsa

FROM alpine:3.24
COPY --from=java /java /opt/java
ENV JAVA_HOME=/opt/java PATH=/opt/java/bin:$PATH LANG=C.UTF-8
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
# Of the container's memory, 60 % is for data; the rest of Java takes some 300 MB more
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=60", "-jar", "/app/mocklyre.jar"]
