# syntax=docker/dockerfile:1
FROM eclipse-temurin:25-jdk-noble@sha256:4ddc1a8bdaf283421df5487411aff10b797ccf1e06a339041005114c8f489b5c AS build
WORKDIR /build
COPY pom.xml mvnw ./
COPY .mvn .mvn
RUN sed -i 's/\r$//' mvnw .mvn/wrapper/maven-wrapper.properties && chmod 755 mvnw
COPY src/main src/main
COPY data/shared/public.json catalog/public.json
RUN --mount=type=cache,target=/root/.m2,sharing=locked \
    ./mvnw -B -ntp -Dmaven.test.skip=true -Dproject.build.outputTimestamp=2026-01-01T00:00:00Z package && \
    cp target/qaryati-0.0.1-SNAPSHOT.jar application.jar && \
    java -Dloader.main=com.group11.qaryati.locality.CloudCatalogCli -cp application.jar \
      org.springframework.boot.loader.launch.PropertiesLauncher verify catalog/public.json

FROM eclipse-temurin:25-jre-noble@sha256:f3dd0838e69b881cc382237d5901e74ae3705b1056ad964b2e0e523b174fef99
WORKDIR /app
COPY --from=build /build/application.jar /app/application.jar
COPY --from=build /build/catalog/public.json /app/catalog/public.json
ENV SPRING_PROFILES_ACTIVE=render
USER 10001:10001
EXPOSE 10000
ENTRYPOINT ["java", "-Xms32m", "-Xmx176m", "-XX:+UseSerialGC", "-XX:ActiveProcessorCount=1", "-XX:MaxDirectMemorySize=24m", "-XX:ReservedCodeCacheSize=32m", "-XX:+ExitOnOutOfMemoryError", "-jar", "/app/application.jar", "--spring.profiles.active=render"]
