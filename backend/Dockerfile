FROM maven:3-eclipse-temurin-25-alpine AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src src
RUN mvn -B -q package -DskipTests && java -Djarmode=tools -jar target/*.jar extract --destination app && mv app/*.jar app/app.jar

FROM eclipse-temurin:25-jre-alpine
WORKDIR /app
# Security fixes released since the base image was built.
RUN apk upgrade --no-cache && adduser -D -u 10001 payflow
# Libraries change rarely, so they get their own layer.
COPY --from=build /src/app/lib lib
COPY --from=build /src/app/app.jar app.jar
USER 10001
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=70", "-XX:TieredStopAtLevel=1", "-XX:+UseSerialGC", "-jar", "app.jar"]
