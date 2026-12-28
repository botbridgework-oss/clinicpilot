# ClinicPilot API image.
#
# Build from the repository root, because the database migrations live
# outside this folder:
#   docker build -f backend/Dockerfile -t clinicpilot-api .

# --- build ------------------------------------------------------------------
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /workspace/backend

# Dependencies first, so they are cached until pom.xml changes.
COPY backend/pom.xml .
RUN mvn -B -q dependency:go-offline

COPY database /workspace/database
COPY backend/src src
# The tests need Docker (Testcontainers) and are run before building the image.
RUN mvn -B -q package -DskipTests \
    && cp target/clinicpilot-backend-*.jar /workspace/app.jar

# --- run --------------------------------------------------------------------
FROM eclipse-temurin:17-jre
RUN useradd --system --uid 10001 --no-create-home clinicpilot
WORKDIR /app
COPY --from=build /workspace/app.jar app.jar

# Clinic times are Indian time whatever the host is set to.
ENV TZ=Asia/Kolkata \
    SPRING_PROFILES_ACTIVE=prod \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"

USER 10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
