# syntax=docker/dockerfile:1.7
# Builds one service of the reactor into a small, non-root image with Spring Boot's layered jar.
# Build context: the repository root.
#   docker build -f infra/docker/java-service.Dockerfile --build-arg MODULE=ledger-service .

FROM eclipse-temurin:25-jdk AS build
WORKDIR /workspace
COPY . .
ARG MODULE
# Linters and tests run in CI; the image build only compiles and packages.
RUN --mount=type=cache,target=/root/.m2 \
    ./mvnw -B -q -pl "services/${MODULE}" -am package \
      -DskipTests -Dspotless.check.skip=true -Dcheckstyle.skip=true -Djacoco.skip=true \
    && java -Djarmode=tools -jar "services/${MODULE}/target/${MODULE}.jar" \
      extract --layers --launcher --destination /workspace/extracted

FROM eclipse-temurin:25-jre
RUN groupadd --system --gid 10001 app && useradd --system --uid 10001 --gid app --no-create-home app
WORKDIR /app
# Least-changing layers first, so a code change only rebuilds the last one.
COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./
USER 10001
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
EXPOSE 8080 8081
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
