FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
COPY gsctl-core/pom.xml gsctl-core/
COPY gsctl-cli/pom.xml gsctl-cli/
RUN mvn -B -q dependency:go-offline
COPY gsctl-core/src gsctl-core/src
COPY gsctl-cli/src gsctl-cli/src
RUN mvn -B -DskipTests package

FROM eclipse-temurin:21-jre-alpine
WORKDIR /work
COPY --from=build /app/gsctl-cli/target/gsctl.jar /usr/local/lib/gsctl.jar
ENTRYPOINT ["java", "-jar", "/usr/local/lib/gsctl.jar"]
