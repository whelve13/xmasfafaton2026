FROM eclipse-temurin:21-jdk AS build
WORKDIR /app
COPY . .
RUN --mount=type=cache,id=volunteer-backend,target=/root/.gradle,sharing=locked chmod +x gradlew && ./gradlew bootJar --no-daemon --max-workers=2 -Pkotlin.compiler.execution.strategy=in-process

FROM eclipse-temurin:21-jre
WORKDIR /app
ENV JAVA_TOOL_OPTIONS="-Xms192m -Xmx350m -XX:+UseSerialGC"
COPY --from=build /app/build/libs/*.jar app.jar
EXPOSE 8081
ENTRYPOINT ["java", "-jar", "app.jar"]
