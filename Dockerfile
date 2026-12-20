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


FROM runtime AS monitored
ADD --chmod=0444 https://repo.maven.apache.org/maven2/io/opentelemetry/javaagent/opentelemetry-javaagent/2.22.0/opentelemetry-javaagent-2.22.0.jar /app/otel.jar
ENV JAVA_TOOL_OPTIONS="-javaagent:/app/otel.jar"

FROM runtime AS standard
