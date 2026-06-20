FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build

# Copy the whole multi-module project so the parent POM and sibling module are
# available for dependency resolution (order-service has no dependency on
# payment-processor-service, but Maven still needs the reactor's parent POM).
COPY pom.xml .
COPY order-service/pom.xml order-service/pom.xml
COPY payment-processor-service/pom.xml payment-processor-service/pom.xml
RUN mvn -q -pl order-service -am dependency:go-offline

COPY order-service/src order-service/src
RUN mvn -q -pl order-service -am package -DskipTests

FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
COPY --from=build /build/order-service/target/order-service-*.jar app.jar
EXPOSE 8081
ENTRYPOINT ["java", "-jar", "app.jar"]
