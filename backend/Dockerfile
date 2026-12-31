# Production image for the Tarime Hardware backend.
# Build from the repository root:  docker build -f backend/Dockerfile -t tarime-api .
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY mvnw pom.xml ./
COPY .mvn .mvn
COPY backend/pom.xml backend/pom.xml
# Windows checkouts can carry CRLF line endings, which break the Linux shell script.
RUN sed -i 's/\r$//' mvnw && chmod +x mvnw && ./mvnw -B -q -pl backend -am dependency:go-offline
COPY backend backend
RUN ./mvnw -B -q -pl backend -am package -DskipTests

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 --no-create-home app
WORKDIR /app
COPY --from=build /src/backend/target/finishers-backend-*.jar app.jar
USER app
# The prod profile: secure cookies, no sample data, no .env file import.
# Secrets (the database password and FPA_STAFF_MFA_KEY) come only from environment variables set on the host.
# In this profile the server refuses to start unless FPA_STAFF_MFA_KEY is 32 random bytes of base64.
ENV SPRING_PROFILES_ACTIVE=prod \
    FPA_SERVER_ADDRESS=0.0.0.0 \
    FPA_SERVER_PORT=8080 \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=60 -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -Xss512k -XX:+ExitOnOutOfMemoryError"
EXPOSE 8080
ENTRYPOINT ["java","-jar","/app/app.jar"]
