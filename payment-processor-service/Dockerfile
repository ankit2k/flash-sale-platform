FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build

COPY pom.xml .
COPY order-service/pom.xml order-service/pom.xml
COPY payment-processor-service/pom.xml payment-processor-service/pom.xml
RUN mvn -q -pl payment-processor-service -am dependency:go-offline

COPY payment-processor-service/src payment-processor-service/src
RUN mvn -q -pl payment-processor-service -am package -DskipTests

FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
COPY --from=build /build/payment-processor-service/target/payment-processor-service-*.jar app.jar
EXPOSE 8082
ENTRYPOINT ["java", "-jar", "app.jar"]
