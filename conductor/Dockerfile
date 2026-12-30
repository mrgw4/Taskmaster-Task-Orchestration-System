FROM gradle:9.7.1-jdk25 AS build

WORKDIR /workspace
COPY gradlew settings.gradle build.gradle ./
COPY gradle ./gradle
RUN chmod +x gradlew && ./gradlew dependencies --no-daemon
COPY src ./src
RUN ./gradlew bootJar --no-daemon

FROM eclipse-temurin:25-jre

WORKDIR /app

RUN groupadd --system conductor && useradd --system --gid conductor conductor

COPY --from=build --chown=conductor:conductor /workspace/build/libs/conductor.jar ./app.jar

USER conductor

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]