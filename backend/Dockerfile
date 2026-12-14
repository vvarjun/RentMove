# Build stage
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q -DskipTests package

# Runtime stage
FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 --create-home rentmove \
 && mkdir -p /data/uploads /app/private-agreements && chown -R rentmove /data /app/private-agreements
WORKDIR /app
COPY --from=build /app/target/rentmove-api-0.1.0.jar app.jar
USER rentmove
ENV UPLOAD_DIR=/data/uploads
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
