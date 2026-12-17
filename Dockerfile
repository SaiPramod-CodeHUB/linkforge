# Builds and runs the URL shortener. From the project root: docker build -t shortener .
FROM eclipse-temurin:21-jdk AS build
WORKDIR /build
COPY mvnw ./
COPY .mvn .mvn
COPY service service
RUN ./mvnw -B -q -f service/pom.xml package -DskipTests

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 shortener && mkdir -p /app/data && chown shortener /app/data
WORKDIR /app
COPY --from=build /build/service/target/shortener-service-*.jar app.jar
USER 10001
VOLUME /app/data
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
