plugins {
    java
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.spring.dependency.management)
    alias(libs.plugins.spotless)
}

group = "com.darvybm"
version = "0.1.0-SNAPSHOT"
description = "REST API mocking platform"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

configurations {
    compileOnly {
        extendsFrom(configurations.annotationProcessor.get())
    }
}

repositories {
    mavenCentral()
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-security")

    implementation(libs.springdoc.openapi)

    // Keeps the routes of the projects being called in memory (ProjectRoutesCache)
    implementation("com.github.ben-manes.caffeine:caffeine")

    // Fake data for the records of mock resources
    implementation(libs.datafaker)
    implementation("tools.jackson.dataformat:jackson-dataformat-yaml")

    // Drivers of the services that connections reach (Connectors and destinations)
    implementation("org.apache.kafka:kafka-clients")
    implementation("com.rabbitmq:amqp-client")
    implementation("io.lettuce:lettuce-core")
    implementation(libs.jnats)
    implementation(libs.paho.mqtt)
    implementation(libs.avro)
    implementation(libs.zstd.jni)
    runtimeOnly("com.mysql:mysql-connector-j")

    implementation(libs.jjwt.api)
    runtimeOnly(libs.jjwt.impl)
    runtimeOnly(libs.jjwt.jackson)

    implementation("org.springframework.boot:spring-boot-starter-flyway")
    runtimeOnly("org.flywaydb:flyway-database-postgresql")
    implementation("org.postgresql:postgresql")

    // Starts the PostgreSQL container from compose.yaml when the app runs locally
    developmentOnly("org.springframework.boot:spring-boot-docker-compose")

    compileOnly("org.projectlombok:lombok")
    annotationProcessor("org.projectlombok:lombok")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-security-test")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation("org.testcontainers:testcontainers-kafka")
    testImplementation("org.testcontainers:testcontainers-rabbitmq")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.addAll(listOf("-parameters", "-Xlint:deprecation"))
}

tasks.test {
    useJUnitPlatform()
}

// Packages a built web app (the dist folder of mocklyre-app) inside the jar, so one process
// serves the app, its API and the mocks: ./gradlew bootJar -PappDist=../mocklyre-app/dist
providers.gradleProperty("appDist").orNull?.let { dist ->
    tasks.processResources {
        from(dist) { into("static") }
    }
}

spotless {
    java {
        target("src/**/*.java")
        googleJavaFormat(
            libs.versions.google.java.format
                .get(),
        )
        removeUnusedImports()
        trimTrailingWhitespace()
        endWithNewline()
    }
    kotlinGradle {
        target("*.gradle.kts")
        ktlint()
    }
}
