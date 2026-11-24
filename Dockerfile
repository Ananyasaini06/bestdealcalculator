FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml .
COPY .mvn/docker-settings.xml .mvn/docker-settings.xml
COPY src ./src
RUN mvn -B -s .mvn/docker-settings.xml clean verify

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /app/target/bestdealcalculator-0.0.1-SNAPSHOT.jar app.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=65.0", "-jar", "/app/app.jar"]
