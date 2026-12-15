# syntax=docker/dockerfile:1

# ---- Build -------------------------------------------------------------------------------
FROM eclipse-temurin:25-jdk-noble AS build
WORKDIR /workspace

# Dependencies first, so source edits reuse the cached layer.
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -q dependency:go-offline

COPY src/ src/
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -q package -DskipTests \
 && java -Djarmode=tools -jar target/accessflow.jar extract --layers --launcher --destination extracted

# ---- Runtime -----------------------------------------------------------------------------
FROM eclipse-temurin:25-jre-noble
WORKDIR /app

RUN groupadd --system --gid 10001 accessflow \
 && useradd --system --uid 10001 --gid accessflow --no-create-home --shell /usr/sbin/nologin accessflow

# One layer per Spring Boot layer: dependencies change rarely, application classes often.
COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./

USER 10001:10001
EXPOSE 8080
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"

ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
