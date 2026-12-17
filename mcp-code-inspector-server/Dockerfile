FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /workspace

COPY gradlew settings.gradle build.gradle ./
COPY gradle ./gradle
COPY mcp-code-inspector-server ./mcp-code-inspector-server
COPY pr-review-orchestrator ./pr-review-orchestrator

RUN sed -i 's/\r$//' gradlew \
    && chmod +x gradlew \
    && ./gradlew :mcp-code-inspector-server:bootJar --no-daemon \
    && jar_path="$(find mcp-code-inspector-server/build/libs -maxdepth 1 -name '*.jar' ! -name '*-plain.jar' -print -quit)" \
    && test -n "$jar_path" \
    && cp "$jar_path" /app.jar

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /app.jar app.jar

ENV JAVA_TOOL_OPTIONS="-Xmx192m -XX:+UseSerialGC"
EXPOSE 8081
ENTRYPOINT ["java", "-jar", "app.jar"]
