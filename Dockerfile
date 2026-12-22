FROM eclipse-temurin:25-jdk AS build
ARG SERVICE
WORKDIR /src
COPY savings-service/gradle/ ./gradle/
COPY savings-service/gradlew ./
COPY ${SERVICE}/ ./
RUN sh gradlew --no-daemon bootJar

FROM eclipse-temurin:25-jre AS runtime
WORKDIR /app
COPY --from=build /src/build/libs/*-SNAPSHOT.jar app.jar
USER 10001
ENTRYPOINT ["java", "-jar", "app.jar"]


FROM curlimages/curl:8.12.1 AS telemetry
WORKDIR /tmp
RUN curl -fsSL --retry 3 --retry-max-time 90 --max-time 60 \
      https://github.com/open-telemetry/opentelemetry-java-instrumentation/releases/download/v2.22.0/opentelemetry-javaagent.jar -o otel.jar \
    || curl -fsSL --retry 4 --retry-max-time 120 --max-time 60 \
      https://repo.maven.apache.org/maven2/io/opentelemetry/javaagent/opentelemetry-javaagent/2.22.0/opentelemetry-javaagent-2.22.0.jar -o otel.jar

FROM runtime AS monitored
COPY --from=telemetry --chmod=0444 /tmp/otel.jar /app/otel.jar
ENV JAVA_TOOL_OPTIONS="-javaagent:/app/otel.jar"

FROM runtime AS standard
